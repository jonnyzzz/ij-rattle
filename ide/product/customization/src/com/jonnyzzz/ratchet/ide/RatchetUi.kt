package com.jonnyzzz.ratchet.ide

import com.intellij.ide.AppLifecycleListener
import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.util.Disposer
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBRadioButton
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.concurrency.AppExecutorUtil
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.TimeUnit
import javax.swing.Action
import javax.swing.JComponent

/** Asks for the terms at the first start, reminds about a subscription, and starts the daily renewal of the license key. */
internal class RatchetStart : AppLifecycleListener {
  override fun appStarted() {
    val application = ApplicationManager.getApplication()
    if (application.isHeadlessEnvironment || application.isUnitTestMode) return
    application.invokeLater({
      val settings = RatchetSettings.getInstance()
      if (!settings.termsAccepted && !WelcomeDialog(settings).showAndGet()) {
        application.exit(true, true, false)
        return@invokeLater
      }
      if (!Config.analyticsAvailable && settings.analytics) settings.analytics = false
      remind(settings.status)
      val calls = AppExecutorUtil.getAppScheduledExecutorService().scheduleWithFixedDelay({
        RatchetServices.renewLicense(settings)
      }, 1, 60, TimeUnit.MINUTES)
      Disposer.register(application) { calls.cancel(false) }
    }, ModalityState.nonModal())
  }

  private fun remind(status: SupportStatus) {
    val text = when (status) {
      is SupportStatus.Trial -> if (status.daysLeft > 7) return else "Your trial for use at work ends in ${status.daysLeft} days."
      SupportStatus.TrialOver -> "Your trial has ended. Use at work needs a subscription. Everything keeps working."
      is SupportStatus.SubscriptionOver -> "Your subscription has ended. Use at work needs one. Everything keeps working."
      else -> return
    }
    NotificationGroupManager.getInstance().getNotificationGroup("Ratchet IDE").createNotification("Ratchet IDE", text, NotificationType.INFORMATION)
      .addAction(NotificationAction.createSimpleExpiring("Subscribe") { BrowserUtil.browse(Config.BUY) })
      .addAction(NotificationAction.createSimpleExpiring("Enter a key") { SubscriptionDialog(RatchetSettings.getInstance()).show() })
      .notify(null)
  }
}

/** Help | Ratchet IDE Subscription and Privacy. */
internal class SubscriptionAction : DumbAwareAction() {
  override fun actionPerformed(e: AnActionEvent) { SubscriptionDialog(RatchetSettings.getInstance()).show() }
}

private const val CREDITS =
  "Built on the open-source <a href='https://github.com/JetBrains/intellij-community'>IntelliJ Community</a> by JetBrains. " +
  "<a href='https://github.com/anthropics/rattle'>Rattle</a> is an open-source language by Anthropic.<br>" +
  "Ratchet IDE is unofficial, and isn't affiliated with either of them."

private const val BUY =
  "Buy a subscription: <a href='${Config.BUY}'>ratchet-ide.dev/#pricing</a><br>" +
  "Enterprise: <a href='mailto:${Config.CONTACT}'>contact us</a> at ${Config.CONTACT}"

private const val ANALYTICS = "Send usage analytics to help improve Ratchet IDE"
private const val ANALYTICS_COMMENT =
  "While you use Rattle or AnTT files, at most every 12 hours: a random ID that stays the same for this installation, the versions of the plugin and the IDE, and the kind of system. Never your code, file names or name. " +
  "It goes to PostHog in the USA. You can change this at any time in the Help menu, or set RATCHET_IDE_ANALYTICS=0. <a href='${Config.WEBSITE}/privacy.html'>Privacy policy</a>"

private abstract class RatchetDialog(protected val settings: RatchetSettings) : DialogWrapper(null, false) {
  protected val personal = JBRadioButton("Personal use, unpaid learning, teaching or open source: free", settings.state.use == Use.PERSONAL)
  protected val work = JBRadioButton("Paid work or use in production: free for 30 days, then with a subscription", settings.state.use == Use.WORK)
  // Never selected for the user: consent has to be an action of theirs
  protected val analytics = JBCheckBox(ANALYTICS, settings.analytics)

  protected fun save() {
    settings.choose(if (work.isSelected) Use.WORK else Use.PERSONAL)
    settings.analytics = Config.analyticsAvailable && analytics.isSelected
  }
}

private class WelcomeDialog(settings: RatchetSettings) : RatchetDialog(settings) {
  private val terms = JBCheckBox("I have read and accept the terms")

  init {
    title = "Welcome to Ratchet IDE"
    setOKButtonText("Continue")
    setCancelButtonText("Quit")
    init()
    val update = { isOKActionEnabled = terms.isSelected && (personal.isSelected || work.isSelected) }
    listOf(terms, personal, work).forEach { it.addItemListener { update() } }
    update()
  }

  override fun createCenterPanel(): JComponent = panel {
    row { text(CREDITS) }
    buttonsGroup("How will you use it?") {
      row { cell(personal) }
      row { cell(work) }
      indent { row { text(BUY) } }
    }
    if (Config.analyticsAvailable) row { cell(analytics).comment(ANALYTICS_COMMENT) }
    row { cell(terms).comment("<a href='${Config.WEBSITE}/terms.html'>Terms for the ready-made builds</a>. The source code stays under its open-source licenses.") }
  }

  override fun doOKAction() {
    save()
    settings.state.acceptedTerms = RatchetSettings.TERMS_VERSION
    super.doOKAction()
  }
}

private class SubscriptionDialog(settings: RatchetSettings) : RatchetDialog(settings) {
  private val key = JBTextArea(settings.state.licenseKey, 4, 50).apply { lineWrap = true }

  init {
    title = "Ratchet IDE Subscription and Privacy"
    init()
  }

  override fun createActions(): Array<Action> = arrayOf(okAction, cancelAction)

  override fun createCenterPanel(): JComponent = panel {
    row { text(describe(settings.status)) }
    buttonsGroup("How do you use it?") {
      row { cell(personal) }
      row { cell(work) }
      indent { row { text(BUY) } }
    }
    row { label("License key:") }
    row { scrollCell(key).align(Align.FILL).validationOnApply {
      if (it.text.isNotBlank() && LicenseKey.read(it.text, Config.licensePublicKey) == null) error("This isn't a valid key for Ratchet IDE") else null
    } }.resizableRow()
    row { browserLink("Terms", "${Config.WEBSITE}/terms.html"); browserLink("Privacy policy", "${Config.WEBSITE}/privacy.html") }
    if (Config.analyticsAvailable) row { cell(analytics).comment(ANALYTICS_COMMENT) }
    // For a request to see or delete the data: PostHog has nothing else to find it by
    settings.analyticsId?.let { id -> row("Analytics ID:") { textField().applyToComponent { text = id; isEditable = false }.align(Align.FILL) } }
    row { comment(CREDITS) }
  }

  override fun doOKAction() {
    save()
    settings.state.licenseKey = key.text.filterNot { it.isWhitespace() }
    super.doOKAction()
  }

  private fun describe(status: SupportStatus): String = when (status) {
    SupportStatus.Undecided, SupportStatus.Personal -> "You use Ratchet IDE for free, for personal use."
    is SupportStatus.Trial -> "Your trial for use at work ends in ${status.daysLeft} days."
    SupportStatus.TrialOver -> "Your trial has ended. Use at work needs a subscription."
    is SupportStatus.Subscribed -> "You have a subscription. This key is valid until ${date(status.until)}, and renews itself."
    is SupportStatus.SubscriptionOver -> "Your subscription ended on ${date(status.since)}."
  }

  private fun date(time: java.time.Instant): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).format(time.atZone(ZoneId.systemDefault()))
}
