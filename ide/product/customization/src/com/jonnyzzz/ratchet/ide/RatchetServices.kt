package com.jonnyzzz.ratchet.ide

import com.intellij.openapi.diagnostic.logger
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant

/**
 * All that Ratchet IDE itself sends. It blocks, is done at most once a day, and may fail without a consequence.
 * The usage analytics are in the bundled Rattle and AnTT plugin, which reports the IDE's version too.
 */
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
