package ee.tlu.partnerservice.partner.domain

import ee.tlu.platform.kernel.InvalidInputException

/**
 * Business registry code (registrikood) as shown on the registry: digits only, up to 10.
 * No check digit validation, because older and foreign codes do not follow one rule.
 */
@JvmInline
value class RegistryCode private constructor(val value: String) {
    override fun toString() = value

    companion object {
        const val MAX_LENGTH = 10
        private val FORMAT = Regex("^[0-9]{1,$MAX_LENGTH}$")

        fun of(raw: String): RegistryCode {
            val value = raw.trim()
            if (!FORMAT.matches(value)) {
                throw InvalidInputException("organization.registryCode", "Registry code must be a number of up to $MAX_LENGTH digits")
            }
            return RegistryCode(value)
        }
    }
}
