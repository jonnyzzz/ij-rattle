package com.jonnyzzz.ratchet.ide

import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import java.time.Instant
import java.util.Properties
import java.util.UUID

/** The terms that the user has accepted, and the license key. It stays on this computer. */
@Service
@State(name = "RatchetIde", storages = [Storage("ratchet-ide.xml", roamingType = RoamingType.DISABLED)])
internal class RatchetSettings : PersistentStateComponent<RatchetSettings.Data> {
  class Data {
    @JvmField var acceptedTerms: Int = 0
    @JvmField var use: Use = Use.UNDECIDED
    @JvmField var trialStart: Long = 0
    @JvmField var licenseKey: String = ""
    @JvmField var licenseChecked: Long = 0
  }

  private var data = Data()

  override fun getState(): Data = data
  override fun loadState(state: Data) { data = state }

  val termsAccepted: Boolean get() = data.acceptedTerms >= TERMS_VERSION
  val key: LicenseKey? get() = LicenseKey.read(data.licenseKey, Config.licensePublicKey)
  val status: SupportStatus
    get() = SupportStatus.of(data.use, data.trialStart.takeIf { it > 0 }?.let(Instant::ofEpochSecond), key, Instant.now())

  fun choose(use: Use) {
    data.use = use
    // A trial starts once, and not again after a change to personal use and back
    if (use == Use.WORK && data.trialStart == 0L) data.trialStart = Instant.now().epochSecond
  }

  /**
   * The answer about analytics. The bundled Rattle and AnTT plugin makes the reports, and reads these names, as in its Usage.kt.
   * It has a random ID only after a yes. With a no, the ID goes.
   */
  var analytics: Boolean
    get() = PropertiesComponent.getInstance().getValue(ANALYTICS) == "yes"
    set(answer) {
      val store = PropertiesComponent.getInstance()
      if (store.getValue(ANALYTICS) == (if (answer) "yes" else "no")) return
      store.setValue(ANALYTICS, if (answer) "yes" else "no")
      store.setValue("$ANALYTICS.id", if (answer) UUID.randomUUID().toString() else null)
      store.setValue("$ANALYTICS.since", if (answer) Instant.now().toString() else null)
      store.setValue("$ANALYTICS.notice", if (answer) "1" else null)
      store.setValue("$ANALYTICS.sent", null)
    }
  val analyticsId: String? get() = PropertiesComponent.getInstance().getValue("$ANALYTICS.id")

  companion object {
    private const val ANALYTICS = "com.jonnyzzz.rattle.analytics"
    /** Raise it when the terms change in a way that users have to accept anew. */
    const val TERMS_VERSION: Int = 1
    fun getInstance(): RatchetSettings = service()
  }
}

/** Public values that the services need. An empty one turns its feature off, so a build from source talks to no service. */
internal object Config {
  private val values = Properties().apply { Config::class.java.getResourceAsStream("/ratchet-ide.properties")?.use(::load) }

  val licensePublicKey: String get() = values.getProperty("license.public.key", "").trim()
  val licenseService: String get() = values.getProperty("license.service", "").trim()
  /** False if somebody has forbidden analytics on this computer. */
  val analyticsAvailable: Boolean get() = !analyticsForbidden(System.getenv())

  /**
   * `RATCHET_IDE_ANALYTICS=0` turns analytics off, whatever the settings say, and the IDE doesn't ask then. A company can set it for all
   * its computers. `DO_NOT_TRACK=1`, which many tools know, does the same.
   */
  fun analyticsForbidden(environment: Map<String, String>): Boolean {
    val own = environment["RATCHET_IDE_ANALYTICS"]?.trim()?.lowercase()
    if (own != null && own in setOf("0", "false", "off", "no")) return true
    val common = environment["DO_NOT_TRACK"]?.trim()?.lowercase()
    return !common.isNullOrEmpty() && common != "0" && common != "false"
  }

  const val WEBSITE: String = "https://ratchet-ide.dev"
  const val BUY: String = "$WEBSITE/#pricing"
  /** For companies that need more than single subscriptions. */
  const val CONTACT: String = "ratchet@jonnyzzz.com"
}
