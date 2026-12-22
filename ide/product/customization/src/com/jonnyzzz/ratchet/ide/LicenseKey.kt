package com.jonnyzzz.ratchet.ide

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.time.Instant
import java.util.Base64

/**
 * A license key: `base64url(text) + "." + base64url(signature)`, where the text has a line `name=value` for each field.
 *
 * The license service signs it with a private Ed25519 key that only the service has. The IDE has the public one, so it checks a
 * key without a network. The source is open, so anybody can build an IDE without this check. What nobody can do is make a key.
 */
internal class LicenseKey private constructor(val text: String, private val fields: Map<String, String>) {
  /** Stripe's ID of the subscription. */
  val subscription: String get() = fields.getValue("subscription")
  val plan: String get() = fields.getValue("plan")
  val expires: Instant get() = Instant.ofEpochSecond(fields.getValue("expires").toLong())

  companion object {
    private const val PRODUCT = "ratchet-ide"

    /** The key in [text], or null if it isn't one that the owner of [publicKey] (X.509, Base64) has signed for this product. */
    fun read(text: String, publicKey: String): LicenseKey? {
      val key = text.filterNot { it.isWhitespace() }
      val parts = key.split('.')
      if (parts.size != 2 || publicKey.isBlank()) return null
      try {
        val content = Base64.getUrlDecoder().decode(parts[0])
        val verifier = Signature.getInstance("Ed25519")
        verifier.initVerify(KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey.trim()))))
        verifier.update(content)
        if (!verifier.verify(Base64.getUrlDecoder().decode(parts[1]))) return null

        val fields = content.decodeToString().lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        if (fields["version"] != "1" || fields["product"] != PRODUCT || fields["expires"]?.toLongOrNull() == null) return null
        if (fields["subscription"].isNullOrBlank() || fields["plan"].isNullOrBlank()) return null
        return LicenseKey(key, fields)
      }
      catch (_: GeneralSecurityException) { return null }
      catch (_: IllegalArgumentException) { return null }
    }
  }
}
