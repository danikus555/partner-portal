package ee.tlu.partnerservice.identity.domain

import ee.tlu.platform.kernel.InvalidInputException

/** Validation of national identifiers before they are protected. */
object NationalIdentifier {
    private val COUNTRY = Regex("^[A-Z]{2}$")
    private val GENERIC = Regex("^[A-Z0-9-]{4,32}$")
    private val WEIGHTS_1 = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 1)
    private val WEIGHTS_2 = intArrayOf(3, 4, 5, 6, 7, 8, 9, 1, 2, 3)

    /** Returns the normalised value or throws. Estonian personal codes are checked digit by digit. */
    fun normalise(country: String, value: String): Pair<String, String> {
        val c = country.trim().uppercase()
        val v = value.trim().uppercase()
        if (!COUNTRY.matches(c)) throw InvalidInputException("person.nationalIdentifier.country", "Country must be a 2-letter ISO code")
        if (c == "EE") {
            if (!isValidEstonianPersonalCode(v)) {
                throw InvalidInputException("person.nationalIdentifier.value", "Invalid Estonian personal code")
            }
        } else if (!GENERIC.matches(v)) {
            throw InvalidInputException("person.nationalIdentifier.value", "Invalid national identifier")
        }
        return c to v
    }

    /** Isikukood: 11 digits, first digit 1..6, valid birth date, modulus-11 check digit. */
    fun isValidEstonianPersonalCode(code: String): Boolean {
        if (!Regex("^[1-6][0-9]{10}$").matches(code)) return false
        val month = code.substring(3, 5).toInt()
        val day = code.substring(5, 7).toInt()
        if (month !in 1..12 || day !in 1..31) return false
        val digits = code.take(10).map { it.digitToInt() }
        var check = digits.indices.sumOf { digits[it] * WEIGHTS_1[it] } % 11
        if (check == 10) {
            check = digits.indices.sumOf { digits[it] * WEIGHTS_2[it] } % 11
            if (check == 10) check = 0
        }
        return check == code[10].digitToInt()
    }

    /** Country and the last 4 characters only, e.g. "EE *******6526". */
    fun mask(country: String, value: String) = "$country " + "*".repeat((value.length - 4).coerceAtLeast(0)) + value.takeLast(4)
}
