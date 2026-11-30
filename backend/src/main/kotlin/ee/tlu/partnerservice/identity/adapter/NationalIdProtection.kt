package ee.tlu.partnerservice.identity.adapter

import ee.tlu.partnerservice.identity.application.NationalIdProtector
import ee.tlu.partnerservice.identity.domain.NationalIdHash
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class NationalIdMode {
    /** Keep a keyed hash for deterministic matching (default). */
    HASH,

    /** Do not keep national identifiers at all; matching falls back to e-mail and name. */
    DISCARD,
}

/**
 * HMAC-SHA256 over "COUNTRY:VALUE". Without the secret key the hash cannot be reversed
 * or brute-forced from the small space of personal codes. Rotate the key = rehash plan.
 */
class HmacNationalIdProtector(secret: String, private val mode: NationalIdMode) : NationalIdProtector {
    private val key: SecretKeySpec?

    init {
        require(mode == NationalIdMode.DISCARD || secret.length >= 32) {
            "portal.identity.national-id-hmac-secret must be at least 32 characters"
        }
        key = if (mode == NationalIdMode.HASH) SecretKeySpec(secret.toByteArray(), ALGORITHM) else null
    }

    override fun protect(country: String, value: String): NationalIdHash? {
        if (key == null) return null
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(key)
        val normalised = "${country.trim().uppercase()}:${value.trim().uppercase()}"
        return NationalIdHash(HexFormat.of().formatHex(mac.doFinal(normalised.toByteArray())))
    }

    companion object {
        private const val ALGORITHM = "HmacSHA256"
    }
}
