package ee.tlu.partnerservice.shared.domain

/**
 * Masking helpers for personal data. Value objects holding personal data use these in
 * toString(), so that accidentally logging a domain object never leaks the raw value.
 */
object Mask {
    fun email(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val at = value.indexOf('@')
        if (at <= 0) return "***"
        return value.first() + "***" + value.substring(at)
    }

    fun name(value: String?): String = if (value.isNullOrBlank()) "" else value.first() + "***"
}

class EmailAddress private constructor(val value: String) {
    override fun equals(other: Any?) = other is EmailAddress && other.value == value
    override fun hashCode() = value.hashCode()
    override fun toString() = Mask.email(value)

    companion object {
        private val PATTERN = Regex("^[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]{2,}$")

        fun of(raw: String, field: String = "email"): EmailAddress {
            val normalised = raw.trim().lowercase()
            input(normalised.length <= 254 && PATTERN.matches(normalised), field) { "Invalid e-mail address" }
            return EmailAddress(normalised)
        }
    }
}

class PersonName(firstName: String, lastName: String) {
    val firstName: String = firstName.trim()
    val lastName: String = lastName.trim()

    init {
        input(this.firstName.isNotEmpty() && this.firstName.length <= 100, "firstName") { "First name is required" }
        input(this.lastName.isNotEmpty() && this.lastName.length <= 100, "lastName") { "Last name is required" }
    }

    fun sameAs(other: PersonName) =
        firstName.equals(other.firstName, ignoreCase = true) && lastName.equals(other.lastName, ignoreCase = true)

    override fun equals(other: Any?) = other is PersonName && other.firstName == firstName && other.lastName == lastName
    override fun hashCode() = 31 * firstName.hashCode() + lastName.hashCode()
    override fun toString() = "${Mask.name(firstName)} ${Mask.name(lastName)}"
}
