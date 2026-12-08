package ee.tlu.partnerservice.access.domain

import ee.tlu.platform.kernel.InvalidInputException

/** Other systems a person may need besides the account (ÕIS, Moodle, ...). */
enum class ExternalSystem { OIS, MOODLE, VIROSOFT, OTHER }

/** Environment of a system: a developer may need the test system, the live one, or both. */
enum class SystemEnvironment { TEST, LIVE }

/**
 * A request for extra roles, rights or access in other systems, filled in by the partner manager.
 * Kept with the access request for the people who grant it; not sent to the account service yet.
 */
data class AdditionalAccess(
    val systems: Set<ExternalSystem> = emptySet(),
    val otherSystems: String? = null,
    val comment: String? = null,
    /** For a developer: the TEST and/or LIVE environments of the systems above. */
    val environments: Set<SystemEnvironment> = emptySet(),
) {
    init {
        if (otherSystems != null && otherSystems.length > MAX_OTHER) {
            throw InvalidInputException("additionalAccess.otherSystems", "At most $MAX_OTHER characters")
        }
        if (comment != null && comment.length > MAX_COMMENT) {
            throw InvalidInputException("additionalAccess.comment", "At most $MAX_COMMENT characters")
        }
        if (ExternalSystem.OTHER in systems && otherSystems.isNullOrBlank()) {
            throw InvalidInputException("additionalAccess.otherSystems", "Name the other system")
        }
    }

    val isRequested get() = systems.isNotEmpty() || !comment.isNullOrBlank()

    companion object {
        const val MAX_OTHER = 200
        const val MAX_COMMENT = 1000
        val NONE = AdditionalAccess()

        fun of(systems: Set<ExternalSystem>, otherSystems: String?, comment: String?, environments: Set<SystemEnvironment> = emptySet()) =
            AdditionalAccess(
                systems,
                otherSystems?.trim()?.ifEmpty { null }?.takeIf { ExternalSystem.OTHER in systems },
                comment?.trim()?.ifEmpty { null },
                environments,
            )
    }
}
