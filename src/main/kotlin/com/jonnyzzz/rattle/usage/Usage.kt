package com.jonnyzzz.rattle.usage

import com.intellij.ide.BrowserUtil
import com.intellij.ide.plugins.cl.PluginAwareClassLoader
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.ex.AnActionListener
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogPanel
import com.intellij.openapi.util.SystemInfoRt
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.io.HttpRequests
import com.jonnyzzz.rattle.RattleFileType
import com.jonnyzzz.rattle.antt.AnttFileType
import com.jonnyzzz.rattle.tools.ToolsSettings
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ThreadLocalRandom

/**
 * One event, at most every 12 hours, that the plugin is in use, for PostHog Cloud US.
 *
 * JetBrains Marketplace's approval guidelines, 2.2, set the conditions: only after an explicit yes, and only while the plugin is in use.
 * So typing or an action in a Rattle or AnTT file is what starts a report. https://ratchet-ide.dev/privacy.html lists all that is sent.
 */
internal object Usage {
  const val PERIOD_SECONDS: Long = 12 * 60 * 60
  const val ADDRESS: String = "https://us.i.posthog.com/i/v1/analytics/events"
  const val PRIVACY: String = "https://ratchet-ide.dev/privacy.html"
  /** It can only send events, and nobody can read any with it, so it isn't a secret. */
  private const val PROJECT_TOKEN = "phc_IPtbjwwy9YIGg0YNHNxYBePijvTvHEcKAjohah6obYW"

  /** True if it is time for a report. Then the next one is due 12 hours later, even if sending this one fails. */
  @Synchronized
  fun takeTurn(now: Long): Boolean {
    if (answer.value != true) return false
    // Also report if the clock was ahead at the last one
    if (now - answer.sentAt in 0 until PERIOD_SECONDS) return false
    answer.sentAt = now
    return true
  }

  /** False if [takeTurn] can't succeed, and there is no question to ask. */
  fun mayBeDue(now: Long): Boolean = when (answer.value) {
    null -> !answer.asked
    false -> false
    true -> now - answer.sentAt !in 0 until PERIOD_SECONDS
  }

  /** In the background. The user may have said no since, and then nothing goes out. A test replaces it. */
  var deliver: (String, Instant) -> Unit = { id, now ->
    ApplicationManager.getApplication().executeOnPooledThread {
      if (answer.value == true && answer.id == id) send(ADDRESS, body(id, now), now)
    }
  }

  /** PostHog's capture API, version 1, as its Java library uses it. */
  fun body(id: String, now: Instant): String {
    val info = ApplicationInfo.getInstance()
    val properties = mapOf(
      "plugin_version" to version,
      "ide" to info.versionName,
      "ide_product" to info.build.productCode,
      "ide_version" to info.fullVersion,
      "ide_build" to info.build.asString(),
      "system" to when { SystemInfoRt.isMac -> "macOS"; SystemInfoRt.isWindows -> "Windows"; else -> "Linux" },
      "processor" to System.getProperty("os.arch"),
    ).entries.joinToString(",") { "${json(it.key)}:${json(it.value)}" }
    val time = json(now.toString())
    // No profile of a person, and no place from the network address
    return """{"created_at":$time,"batch":[{"event":"plugin used","uuid":"${eventId(now)}","distinct_id":${json(id)},"timestamp":$time,""" +
           """"options":{"process_person_profile":false},"properties":{$properties,"${'$'}geoip_disable":true}}]}"""
  }

  /** Blocks. The IDE's HTTP client uses the proxy and the certificates from the IDE's settings. */
  fun send(address: String, body: String, now: Instant) {
    try {
      HttpRequests.post(address, "application/json").userAgent("ij-rattle/$version").connectTimeout(10_000).readTimeout(20_000)
        .tuner {
          it.setRequestProperty("Authorization", "Bearer $PROJECT_TOKEN")
          it.setRequestProperty("PostHog-Sdk-Info", "ij-rattle/$version")
          it.setRequestProperty("PostHog-Request-Id", UUID.randomUUID().toString())
          it.setRequestProperty("PostHog-Attempt", "1")
          it.setRequestProperty("PostHog-Request-Timestamp", now.toString())
        }
        .connect { it.write(body); it.readString() }
    }
    catch (e: IOException) {
      logger<Usage>().info("The usage report wasn't sent: ${e.javaClass.simpleName}")
    }
  }

  /** `RATCHET_IDE_ANALYTICS=0` or `DO_NOT_TRACK=1` forbids it on a computer. */
  fun forbidden(environment: Map<String, String>): Boolean {
    if (environment["RATCHET_IDE_ANALYTICS"]?.trim()?.lowercase() in setOf("0", "false", "off", "no")) return true
    return environment["DO_NOT_TRACK"]?.trim()?.lowercase() !in setOf(null, "", "0", "false")
  }

  private val version: String get() = (Usage::class.java.classLoader as? PluginAwareClassLoader)?.pluginDescriptor?.version ?: "unknown"

  /** A UUID of version 7, which starts with the time. */
  private fun eventId(now: Instant): UUID {
    val random = ThreadLocalRandom.current()
    return UUID((now.toEpochMilli() shl 16) or 0x7000L or random.nextLong(0x1000), (random.nextLong() ushr 2) or Long.MIN_VALUE)
  }

  private fun json(text: String): String =
    text.asSequence().joinToString("", "\"", "\"") { if (it == '"' || it == '\\') "\\$it" else if (it < ' ') " " else it.toString() }
}

internal val answer: Answer get() = service()

/** The user's answer, in a file of its own that no settings sync takes to another computer. */
@Service
@State(name = "RattleUsageStatistics", storages = [Storage("rattle-usage.xml", roamingType = RoamingType.DISABLED)])
internal class Answer : PersistentStateComponent<Answer.Data> {
  enum class Consent { UNANSWERED, YES, NO }

  class Data {
    @JvmField var consent: Consent = Consent.UNANSWERED
    @JvmField var asked: Boolean = false
    /** Random, made only after a yes, and removed with a no. It comes from nothing about the computer or the user. */
    @JvmField var id: String = ""
    /** To be able to show when the user has said yes, and to what. */
    @JvmField var since: String = ""
    @JvmField var notice: Int = 0
    @JvmField var sentAt: Long = 0
  }

  @Volatile private var data = Data()

  override fun getState(): Data = data
  override fun loadState(state: Data) { data = state }

  /** Null until the user answers. */
  var value: Boolean?
    get() = when (data.consent) { Consent.UNANSWERED -> null; Consent.YES -> true; Consent.NO -> false }
    set(answer) {
      if (answer == value) return
      data = Data().also {
        it.asked = data.asked
        it.consent = when (answer) { null -> Consent.UNANSWERED; true -> Consent.YES; false -> Consent.NO }
        if (answer == true) {
          it.id = UUID.randomUUID().toString()
          it.since = Instant.now().toString()
          it.notice = NOTICE
        }
      }
    }

  /** Null without a yes. A yes that has come without an ID, such as from a company's settings, gets one. */
  val id: String?
    @Synchronized get() {
      if (data.consent != Consent.YES) return null
      if (data.id.isEmpty()) data.id = UUID.randomUUID().toString()
      return data.id
    }
  var asked: Boolean
    get() = data.asked
    set(value) { data.asked = value }
  var sentAt: Long
    get() = data.sentAt
    set(value) { data.sentAt = value }

  private companion object {
    /** What the user has said yes to. Raise it, and ask again, if the plugin is to send more. */
    const val NOTICE = 1
  }
}

/** Typing, or any action, in an editor with a Rattle or AnTT file. An open file alone isn't use: the IDE also opens files by itself. */
internal class SourceFilesInUse : AnActionListener {
  override fun beforeEditorTyping(c: Char, dataContext: DataContext) = used(dataContext)
  override fun beforeActionPerformed(action: AnAction, event: AnActionEvent) = used(event.dataContext)

  private fun used(context: DataContext) {
    // Cheap, because it is called for each key
    if (!Usage.mayBeDue(Instant.now().epochSecond)) return
    if (CommonDataKeys.EDITOR.getData(context) == null) return
    val type = CommonDataKeys.VIRTUAL_FILE.getData(context)?.fileType
    if (type != RattleFileType && type != AnttFileType) return
    val project = CommonDataKeys.PROJECT.getData(context) ?: return
    if (ApplicationManager.getApplication().isHeadlessEnvironment && !ApplicationManager.getApplication().isUnitTestMode) return
    if (Usage.forbidden(System.getenv())) {
      if (answer.value == true) answer.value = false
      return
    }
    if (answer.value == null) return ask(project)
    val now = Instant.now()
    if (Usage.takeTurn(now.epochSecond)) Usage.deliver(answer.id ?: return, now)
  }

  /** Once. Closing the question without an answer is no permission. */
  private fun ask(project: Project) {
    if (answer.asked) return
    answer.asked = true
    NotificationGroupManager.getInstance().getNotificationGroup("Rattle and AnTT")
      .createNotification("Help improve the Rattle and AnTT plugin?", WHAT, NotificationType.INFORMATION)
      .addAction(NotificationAction.createSimpleExpiring("Allow") { answer.value = true })
      .addAction(NotificationAction.createSimpleExpiring("Don't allow") { answer.value = false })
      .addAction(NotificationAction.createSimple("Privacy policy") { BrowserUtil.browse(Usage.PRIVACY) })
      .notify(project)
  }
}

private const val WHAT =
  "While you use it, at most every 12 hours, the plugin would send a random ID that stays the same for this installation, the versions of the " +
  "plugin and the IDE, and the kind of system to PostHog in the USA. Never your code, file names or name. " +
  "You can change your answer at any time in Settings | Languages & Frameworks | Rattle and AnTT."

/** Settings | Languages & Frameworks | Rattle and AnTT. */
internal class UsageSettings : BoundConfigurable("Rattle and AnTT") {
  override fun createPanel(): DialogPanel = panel {
    val forbidden = Usage.forbidden(System.getenv())
    row {
      checkBox("Send usage statistics to help improve the plugin")
        .bindSelected({ answer.value == true && !forbidden }, { answer.value = it })
        .enabled(!forbidden)
        .comment("$WHAT <a href='${Usage.PRIVACY}'>Privacy policy</a>")
    }
    if (forbidden) row { comment("The environment variable RATCHET_IDE_ANALYTICS or DO_NOT_TRACK forbids it on this computer.") }
    // For a request to see or delete the data: PostHog has nothing else to find it by
    answer.id?.let { id -> row("Random ID:") { textField().applyToComponent { text = id; isEditable = false }.align(Align.FILL) } }
    ToolsSettings.addTo(this)
  }
}
