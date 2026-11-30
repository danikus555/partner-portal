package ee.tlu.partnerservice.partner.domain

import ee.tlu.partnerservice.shared.domain.InvalidInputException

/**
 * Estonian business registry code: 8 digits, the last one a modulus-11 check digit
 * (same algorithm as the Estonian personal code, weights 1..7 then 3..9).
 */
@JvmInline
value class RegistryCode private constructor(val value: String) {
    override fun toString() = value

    companion object {
        private val WEIGHTS_1 = intArrayOf(1, 2, 3, 4, 5, 6, 7)
        private val WEIGHTS_2 = intArrayOf(3, 4, 5, 6, 7, 8, 9)

        fun of(raw: String): RegistryCode {
            val value = raw.trim()
            if (!Regex("^[0-9]{8}$").matches(value)) {
                throw InvalidInputException("organization.registryCode", "Registry code must have 8 digits")
            }
            if (checkDigit(value) != value[7].digitToInt()) {
                throw InvalidInputException("organization.registryCode", "Registry code check digit is invalid")
            }
            return RegistryCode(value)
        }

        internal fun checkDigit(value: String): Int {
            val digits = value.take(7).map { it.digitToInt() }
            val first = digits.indices.sumOf { digits[it] * WEIGHTS_1[it] } % 11
            if (first < 10) return first
            val second = digits.indices.sumOf { digits[it] * WEIGHTS_2[it] } % 11
            return if (second < 10) second else 0
        }
    }
}
