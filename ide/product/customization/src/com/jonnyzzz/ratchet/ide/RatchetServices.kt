package com.jonnyzzz.ratchet.ide

import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.util.SystemInfoRt
import com.intellij.util.system.CpuArch
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant

/** All that Ratchet IDE itself sends. Both calls block, are made at most once a day, and may fail without a consequence. */
internal object RatchetServices {
  private val DAY = Duration.ofDays(1).toSeconds()

  /** Gets a key with a later end while the subscription is active. It sends the license key and nothing else. */
  fun renewLicense(settings: RatchetSettings) {
    val data = settings.state
    val key = settings.key ?: return
    val now = Instant.now()
    if (Config.licenseService.isEmpty() || now.epochSecond - data.licenseChecked < DAY) return
    // From 20 days before the end of the key until 30 days after it. Then the user has to enter a new one
    val left = Duration.between(now, key.expires)
    if (left > Duration.ofDays(20) || left < Duration.ofDays(-30)) return
    data.licenseChecked = now.epochSecond
    val answer = post("${Config.licenseService}/license/renew", "text/plain", key.text) ?: return
    val renewed = LicenseKey.read(answer, Config.licensePublicKey) ?: return
    if (renewed.subscription == key.subscription && renewed.expires > key.expires) data.licenseKey = renewed.text
  }

  /** That this installation was used today, with versions and the kind of system. Only after a yes. website/privacy.html lists each field. */
  fun reportUse(settings: RatchetSettings) {
    // Forbidden on this computer: an earlier yes and its ID go away for good
    if (Config.analyticsForbidden(System.getenv())) settings.setAnalytics(false)
    val data = settings.state
    val now = Instant.now().epochSecond
    if (!Config.analyticsAvailable || !data.analytics || data.analyticsId.isEmpty() || now - data.analyticsSent < DAY) return
    data.analyticsSent = now
    post("${Config.analyticsAddress}/i/v0/e/", "application/json", useEvent(data.analyticsId))
  }

  fun useEvent(id: String): String {
    val info = ApplicationInfo.getInstance()
    val system = when { SystemInfoRt.isMac -> "macOS"; SystemInfoRt.isWindows -> "Windows"; else -> "Linux" }
    val properties = mapOf("ide_version" to info.fullVersion, "platform_build" to info.build.asStringWithoutProductCode(),
                           "system" to system, "processor" to CpuArch.CURRENT.name)
    return """{"api_key":${json(Config.analyticsToken)},"distinct_id":${json(id)},"event":"ide used","properties":{""" +
           properties.entries.joinToString("") { "${json(it.key)}:${json(it.value)}," } +
           // No profile of a person, and no place from the network address
           """"${'$'}process_person_profile":false,"${'$'}geoip_disable":true}}"""
  }

  private fun json(text: String): String =
    text.asSequence().joinToString("", "\"", "\"") { if (it == '"' || it == '\\') "\\$it" else if (it < ' ') " " else it.toString() }

  private fun post(address: String, type: String, body: String): String? {
    try {
      val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
      val request = HttpRequest.newBuilder(URI(address)).timeout(Duration.ofSeconds(20)).header("Content-Type", type)
        .header("User-Agent", "RatchetIDE").POST(HttpRequest.BodyPublishers.ofString(body)).build()
      val answer = client.send(request, HttpResponse.BodyHandlers.ofString())
      if (answer.statusCode() == 200) return answer.body()
      logger<RatchetServices>().info("${URI(address).host} has answered ${answer.statusCode()}")
    }
    catch (e: IOException) {
      logger<RatchetServices>().info("${URI(address).host} can't be reached: ${e.javaClass.simpleName}")
    }
    return null
  }
}
