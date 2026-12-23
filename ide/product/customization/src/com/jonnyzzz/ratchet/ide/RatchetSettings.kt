package com.jonnyzzz.ratchet.ide

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import java.time.Instant
import java.util.Properties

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
    if (use == Use.WORK && !Config.PREVIEW && data.trialStart == 0L) data.trialStart = Instant.now().epochSecond
  }

  companion object {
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
  /** A preview is free for every use, as the terms say. It starts no trial and reminds of nothing. False from the first real release on. */
  const val PREVIEW: Boolean = true
  const val WEBSITE: String = "https://ratchet-ide.dev"
  const val BUY: String = "$WEBSITE/#pricing"
  /** For companies that need more than single subscriptions. */
  const val CONTACT: String = "ratchet@jonnyzzz.com"
}
