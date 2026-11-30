package ee.tlu.partnerservice.identity.adapter

import ee.tlu.partnerservice.identity.application.NationalIdVault
import ee.tlu.partnerservice.identity.domain.NationalIdHash
import ee.tlu.partnerservice.identity.domain.NationalIdentifier
import ee.tlu.partnerservice.identity.domain.ProtectedNationalId
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * HMAC-SHA256 over "COUNTRY:VALUE" for matching (not reversible or brute-forceable without the key)
 * and AES-256-GCM for the value itself. Keys come from configuration (a secret store in production).
 * Stored ciphertext format: "v1:" + base64(iv || ciphertext+tag).
 */
class AesGcmNationalIdVault(hmacSecret: String, encryptionKeyBase64: String) : NationalIdVault {
    private val hmacKey: SecretKeySpec
    private val aesKey: SecretKeySpec
    private val random = SecureRandom()

    init {
        require(hmacSecret.length >= 32) { "portal.identity.national-id-hmac-secret must be at least 32 characters" }
        val keyBytes = runCatching { Base64.getDecoder().decode(encryptionKeyBase64) }.getOrDefault(ByteArray(0))
        require(keyBytes.size == 32) { "portal.identity.national-id-encryption-key must be a base64 encoded 256-bit key" }
        hmacKey = SecretKeySpec(hmacSecret.toByteArray(), HMAC)
        aesKey = SecretKeySpec(keyBytes, "AES")
    }

    override fun protect(country: String, value: String): ProtectedNationalId {
        val (c, v) = NationalIdentifier.normalise(country, value)
        val mac = Mac.getInstance(HMAC).apply { init(hmacKey) }
        val hash = HexFormat.of().formatHex(mac.doFinal("$c:$v".toByteArray()))
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(128, iv)) }
        cipher.updateAAD(c.toByteArray())
        val encrypted = "v1:" + Base64.getEncoder().encodeToString(iv + cipher.doFinal(v.toByteArray()))
        return ProtectedNationalId(c, NationalIdHash(hash), encrypted, NationalIdentifier.mask(c, v))
    }

    override fun reveal(id: ProtectedNationalId): String {
        require(id.encrypted.startsWith("v1:")) { "Unknown ciphertext version" }
        val bytes = Base64.getDecoder().decode(id.encrypted.removePrefix("v1:"))
        val cipher = Cipher.getInstance(AES).apply { init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(128, bytes, 0, 12)) }
        cipher.updateAAD(id.country.toByteArray())
        return String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }

    companion object {
        private const val HMAC = "HmacSHA256"
        private const val AES = "AES/GCM/NoPadding"
    }
}
