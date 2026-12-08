package ee.tlu.partnerservice.identity.domain

import ee.tlu.platform.kernel.InvalidInputException

/** Validation of national identifiers before they are protected: format and length, no check digit. */
object NationalIdentifier {
    private val COUNTRY = Regex("^[A-Z]{2}$")
    private val GENERIC = Regex("^[A-Z0-9-]{4,32}$")

    /** Estonian personal code: 11 digits. Only the length is checked, so test codes can be typed in. */
    private val ESTONIAN = Regex("^[0-9]{11}$")

    /** Returns the normalised value or throws. Only the format and length are checked, no check digit. */
    fun normalise(country: String, value: String): Pair<String, String> {
        val c = country.trim().uppercase()
        val v = value.trim().uppercase()
        if (!COUNTRY.matches(c)) throw InvalidInputException("person.nationalIdentifier.country", "Country must be a 2-letter ISO code")
        if (c == "EE") {
            if (!ESTONIAN.matches(v)) {
                throw InvalidInputException("person.nationalIdentifier.value", "An Estonian personal code has 11 digits")
            }
        } else if (!GENERIC.matches(v)) {
            throw InvalidInputException("person.nationalIdentifier.value", "Invalid national identifier: 4 to 32 letters, digits or '-'")
        }
        return c to v
    }

    /** Country and the last 4 characters only, e.g. "EE *******6526". */
    fun mask(country: String, value: String) = "$country " + "*".repeat((value.length - 4).coerceAtLeast(0)) + value.takeLast(4)
}
