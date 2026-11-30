package ee.tlu.partnerservice.shared.domain

import java.time.LocalDate

/** Inclusive date range [validFrom, validUntil]. */
data class ValidityPeriod(val validFrom: LocalDate, val validUntil: LocalDate) {
    init {
        input(!validUntil.isBefore(validFrom), "validUntil") { "validUntil must not be before validFrom" }
    }

    fun contains(date: LocalDate) = !date.isBefore(validFrom) && !date.isAfter(validUntil)

    fun isWithin(other: ValidityPeriod) = !validFrom.isBefore(other.validFrom) && !validUntil.isAfter(other.validUntil)

    fun endedBefore(date: LocalDate) = validUntil.isBefore(date)

    fun startsAfter(date: LocalDate) = validFrom.isAfter(date)

    fun withUntil(newUntil: LocalDate) = ValidityPeriod(validFrom, newUntil)
}
