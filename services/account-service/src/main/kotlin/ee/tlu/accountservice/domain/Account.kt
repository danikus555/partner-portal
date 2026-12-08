package ee.tlu.accountservice.domain

import ee.tlu.platform.kernel.InvalidInputException
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Systems that tell the account service about relationships. */
enum class SourceSystem { PARTNER_PORTAL, VIROSOFT, OIS }

enum class AccountRole { PARTNER, LECTURER, DEVELOPER, EMPLOYEE, STUDENT }

enum class AccountStatus { NONE, PLANNED, ACTIVE, INACTIVE, DELETED }

/** One relationship of a person with TLÜ as a source system reports it. */
data class Relationship(
    val relationshipId: String,
    val roles: Set<AccountRole>,
    val entitlements: Set<String>,
    val validFrom: LocalDate,
    val validUntil: LocalDate,
) {
    init {
        if (roles.isEmpty()) throw InvalidInputException("relationships.roles", "At least one role")
        if (validUntil.isBefore(validFrom)) throw InvalidInputException("relationships.validUntil", "Must not be before validFrom")
    }

    /**
     * Active when it has been switched on (its start day has reached the activation run) and not
     * switched off yet (its end day has not been closed by the 23:59 run).
     */
    fun isActive(activatedThrough: LocalDate, closedThrough: LocalDate) =
        !validFrom.isAfter(activatedThrough) && validUntil.isAfter(closedThrough)
}

/** The point in time an evaluation is made for, in days. See [AccountClock]. */
data class Moment(
    /** Relationships starting on or before this day are switched on. */
    val activatedThrough: LocalDate,
    /** Relationships ending on or before this day are switched off. */
    val closedThrough: LocalDate,
)

/** What the account should look like right now. */
data class DesiredState(
    val status: AccountStatus,
    val roles: Set<String>,
    val entitlements: Set<String>,
    val nextStart: LocalDate?,
)

/**
 * One account per person and source. The account service is the only writer to the directory,
 * so all status decisions are made here, from the relationships and the date.
 */
class Account private constructor(
    val id: UUID,
    val source: SourceSystem,
    val sourcePersonId: String,
    firstName: String,
    lastName: String,
    accountName: String?,
    serviceSystem: String?,
    serviceEnvironment: PortalEnvironment?,
    servicePartner: String?,
    status: AccountStatus,
    statusSince: LocalDate,
    stateVersion: Long,
    relationships: List<Relationship>,
    appliedRoles: Set<String>,
    appliedEntitlements: Set<String>,
    val createdAt: Instant,
    val version: Long,
) {
    var firstName = firstName; private set
    var lastName = lastName; private set
    var accountName = accountName; private set
    /** Set for a service account: the system it is for (e.g. "moodle"); null for a person's own account. */
    var serviceSystem = serviceSystem; private set
    val isServiceAccount get() = serviceSystem != null
    /** TEST or LIVE environment of the system a service account is for; null means the portal's own environment. */
    var serviceEnvironment = serviceEnvironment; private set
    /** The partner organisation a service account is for (its name is part of the account name). */
    var servicePartner = servicePartner; private set
    var status = status; private set
    var statusSince = statusSince; private set
    var stateVersion = stateVersion; private set
    var relationships = relationships; private set
    /** Roles and entitlements as last sent to the directory. */
    var appliedRoles = appliedRoles; private set
    var appliedEntitlements = appliedEntitlements; private set

    val displayName get() = "$firstName $lastName"

    /** Replaces this source's relationships. Returns false when [version] is older than what is stored. */
    fun replaceRelationships(
        version: Long, first: String, last: String, items: List<Relationship>, system: String? = null, environment: PortalEnvironment? = null,
        partner: String? = null,
    ): Boolean {
        if (version <= stateVersion) return false
        if (system != null && !SYSTEM.matches(system)) throw InvalidInputException("serviceSystem", "Lower-case letters, digits or '-', up to 32")
        // the kind of account is fixed once it has a name
        if (accountName != null && system != serviceSystem) throw InvalidInputException("serviceSystem", "The account kind cannot change")
        if (accountName != null && system != null && environment != serviceEnvironment) {
            throw InvalidInputException("serviceEnvironment", "The environment of a service account cannot change")
        }
        if (partner != null && partner.length > MAX_PARTNER_NAME) throw InvalidInputException("partnerName", "At most $MAX_PARTNER_NAME characters")
        if (system == null && environment != null) throw InvalidInputException("serviceEnvironment", "Only a service account has an environment")
        if (items.size > MAX_RELATIONSHIPS) throw InvalidInputException("relationships", "At most $MAX_RELATIONSHIPS relationships")
        if (items.map { it.relationshipId }.toSet().size != items.size) {
            throw InvalidInputException("relationships", "Relationship ids must be unique")
        }
        stateVersion = version
        firstName = first.trim()
        lastName = last.trim()
        serviceSystem = system
        serviceEnvironment = environment
        servicePartner = if (system != null) partner?.trim()?.takeIf { it.isNotEmpty() } ?: servicePartner else null
        relationships = items.sortedBy { it.relationshipId }
        return true
    }

    fun desired(at: Moment): DesiredState {
        val active = relationships.filter { it.isActive(at.activatedThrough, at.closedThrough) }
        val nextStart = relationships.filter { it.validFrom.isAfter(at.activatedThrough) }.minOfOrNull { it.validFrom }
        val status = when {
            this.status == AccountStatus.DELETED && active.isEmpty() && nextStart == null -> AccountStatus.DELETED
            active.isNotEmpty() -> AccountStatus.ACTIVE
            nextStart != null -> AccountStatus.PLANNED
            this.status == AccountStatus.NONE -> AccountStatus.NONE
            else -> AccountStatus.INACTIVE
        }
        return DesiredState(
            status,
            active.flatMap { r -> r.roles.map { it.name } }.toSortedSet(),
            active.flatMap { it.entitlements }.toSortedSet(),
            nextStart,
        )
    }

    fun assignName(name: String) {
        check(accountName == null) { "The account already has a name" }
        accountName = name
    }

    /** Records what has been queued for the directory. */
    fun applied(state: DesiredState, today: LocalDate) {
        if (state.status != status) {
            status = state.status
            statusSince = today
        }
        appliedRoles = state.roles
        appliedEntitlements = state.entitlements
    }

    fun markDeleted(today: LocalDate) {
        status = AccountStatus.DELETED
        statusSince = today
        appliedRoles = emptySet()
        appliedEntitlements = emptySet()
        relationships = emptyList()
        firstName = DELETED
        lastName = DELETED
    }

    override fun toString() = "Account(id=$id, source=$source, status=$status)"

    companion object {
        const val MAX_RELATIONSHIPS = 50
        const val DELETED = "DELETED"
        private val SOURCE_ID = Regex("^[A-Za-z0-9._-]{1,64}$")
        const val MAX_PARTNER_NAME = 200
        private val SYSTEM = Regex("^[a-z0-9-]{1,32}$")

        fun open(id: UUID, source: SourceSystem, sourcePersonId: String, today: LocalDate, now: Instant): Account {
            if (!SOURCE_ID.matches(sourcePersonId)) throw InvalidInputException("sourcePersonId", "Invalid source person id")
            return Account(id, source, sourcePersonId, "", "", null, null, null, null, AccountStatus.NONE, today, Long.MIN_VALUE, emptyList(), emptySet(), emptySet(), now, 0)
        }

        fun restore(
            id: UUID, source: SourceSystem, sourcePersonId: String, firstName: String, lastName: String, accountName: String?,
            serviceSystem: String?, status: AccountStatus, statusSince: LocalDate, stateVersion: Long, relationships: List<Relationship>,
            appliedRoles: Set<String>, appliedEntitlements: Set<String>, createdAt: Instant, version: Long,
            serviceEnvironment: PortalEnvironment? = null,
            servicePartner: String? = null,
        ) = Account(
            id, source, sourcePersonId, firstName, lastName, accountName, serviceSystem, serviceEnvironment, servicePartner, status, statusSince, stateVersion, relationships,
            appliedRoles, appliedEntitlements, createdAt, version,
        )
    }
}
