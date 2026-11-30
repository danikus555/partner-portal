package ee.tlu.partnerservice.shared.domain

/** Base type for all business errors. Messages must never contain personal data. */
sealed class DomainException(message: String) : RuntimeException(message)

/** The referenced aggregate does not exist (HTTP 404). */
class NotFoundException(what: String) : DomainException("$what not found")

/** A business rule or state transition was violated (HTTP 409). */
class BusinessRuleViolation(val code: String, message: String) : DomainException(message)

/** Input is syntactically fine but semantically invalid (HTTP 400). */
class InvalidInputException(val field: String, message: String) : DomainException(message)

/** The caller is authenticated but this action is not allowed for them, e.g. four-eyes (HTTP 403). */
class ForbiddenActionException(message: String) : DomainException(message)

internal fun rule(condition: Boolean, code: String, message: () -> String) {
    if (!condition) throw BusinessRuleViolation(code, message())
}

internal fun input(condition: Boolean, field: String, message: () -> String) {
    if (!condition) throw InvalidInputException(field, message())
}
