package ee.tlu.partnerservice.access.domain

import ee.tlu.partnerservice.identity.domain.ProtectedNationalId
import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.InvalidInputException
import ee.tlu.platform.kernel.PersonName
import ee.tlu.platform.kernel.ValidityPeriod
import ee.tlu.platform.kernel.rule
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** PARTNER is the relationship; LECTURER and DEVELOPER are functional classifications that coexist with it. */
enum class AffiliationType { PARTNER, LECTURER, DEVELOPER }

enum class AccessRequestStatus { MANUAL_REVIEW, PENDING_APPROVAL, APPROVED, REVOKED, EXPIRED }

enum class IdentityMatchStatus { NEW_PERSON, MATCHED, AMBIGUOUS, RESOLVED_MANUALLY }

/** What the agreement allows; the access module's view of an agreement (anti-corruption). */
data class AgreementTerms(
    val agreementId: UUID,
    val partnerId: UUID,
    val approved: Boolean,
    /** A COOPERATION agreement (teaching or development): Lecturer or Developer roles and systems may be given. */
    val allowsRoles: Boolean,
    val period: ValidityPeriod,
)

/** Person data as submitted with the request. Kept until the retention period ends. */
class RequestedPerson(val name: PersonName, val email: EmailAddress?, val nationalId: ProtectedNationalId?) {
    override fun toString() = "RequestedPerson(***)"
}

/**
 * A named person's access under an agreement (P1.4..P1.7). Once APPROVED it is the
 * access grant: the person's relationship to TLÜ with its own validity.
 */
class AccessRequest private constructor(
    val id: UUID,
    val agreementId: UUID,
    val partnerId: UUID,
    personId: UUID?,
    requestedPerson: RequestedPerson,
    val affiliations: Set<AffiliationType>,
    val entitlements: Set<String>,
    period: ValidityPeriod,
    status: AccessRequestStatus,
    identityMatch: IdentityMatchStatus,
    candidatePersonIds: List<UUID>,
    val requestedBy: String,
    val createdAt: Instant,
    decidedBy: String?,
    decidedAt: Instant?,
    decisionReason: String?,
    val version: Long,
    additionalAccess: AdditionalAccess,
    /** Set when the request is for a service account of this system (e.g. moodle) instead of a named account. */
    val serviceSystem: String?,
    /** TEST or LIVE environment of the system the service account is for. */
    val serviceEnvironment: SystemEnvironment?,
) {
    init {
        if (serviceSystem != null && !SERVICE_SYSTEM.matches(serviceSystem)) {
            throw InvalidInputException("serviceSystem", "Use 1-32 lowercase letters, digits or dashes")
        }
    }

    val isServiceAccount get() = serviceSystem != null

    /**
     * Who the account service keeps the account for: the person for a named account,
     * the request itself for a service account (one service account per request).
     */
    val accountSubjectId: UUID? get() = if (isServiceAccount) id else personId

    var additionalAccess = additionalAccess; private set
    var personId = personId; private set
    var requestedPerson = requestedPerson; private set
    var period = period; private set
    var status = status; private set
    var identityMatch = identityMatch; private set
    var candidatePersonIds = candidatePersonIds; private set
    var decidedBy = decidedBy; private set
    var decidedAt = decidedAt; private set
    var decisionReason = decisionReason; private set

    fun isEffectiveOn(date: LocalDate) = status == AccessRequestStatus.APPROVED && period.contains(date)

    fun isUpcomingAfter(date: LocalDate) = status == AccessRequestStatus.APPROVED && period.startsAfter(date)

    /** P1.7: a person chosen by a human after an ambiguous match, or a newly created one. */
    fun resolveIdentity(chosenPersonId: UUID, actor: Actor) {
        rule(status == AccessRequestStatus.MANUAL_REVIEW, "NOT_IN_MANUAL_REVIEW") { "Identity is not under manual review" }
        personId = chosenPersonId
        identityMatch = IdentityMatchStatus.RESOLVED_MANUALLY
        candidatePersonIds = emptyList()
        status = AccessRequestStatus.PENDING_APPROVAL
    }

    /** P1.5: the partner manager confirms the access. */
    fun approve(actor: Actor, now: Instant, agreementStillApproved: Boolean) {
        rule(status == AccessRequestStatus.PENDING_APPROVAL, "ACCESS_NOT_PENDING") { "Only a pending request can be approved" }
        rule(personId != null, "IDENTITY_UNRESOLVED") { "Identity must be resolved first" }
        rule(agreementStillApproved, "AGREEMENT_NOT_APPROVED") { "The agreement is no longer approved" }
        status = AccessRequestStatus.APPROVED
        decidedBy = actor.id
        decidedAt = now
    }

    fun revoke(actor: Actor, reason: String, now: Instant) {
        rule(status in setOf(AccessRequestStatus.MANUAL_REVIEW, AccessRequestStatus.PENDING_APPROVAL, AccessRequestStatus.APPROVED), "ACCESS_CLOSED") {
            "This access has already ended"
        }
        if (reason.isBlank()) throw InvalidInputException("reason", "Reason is required")
        status = AccessRequestStatus.REVOKED
        decidedBy = actor.id
        decidedAt = now
        decisionReason = reason.trim()
    }

    /** The last day of the relationship: the end date, or the revocation day if that came first. */
    fun endedOn(zone: java.time.ZoneId): LocalDate? = when (status) {
        AccessRequestStatus.EXPIRED -> period.validUntil
        AccessRequestStatus.REVOKED -> decidedAt?.atZone(zone)?.toLocalDate()?.let { minOf(it, period.validUntil) } ?: period.validUntil
        else -> null
    }

    /** P1.6: daily run. */
    fun expireIfEnded(today: LocalDate): Boolean {
        if (status != AccessRequestStatus.APPROVED || !period.endedBefore(today)) return false
        status = AccessRequestStatus.EXPIRED
        return true
    }

    /** P1.6 renewal: a grant that ended with the agreement follows the agreement's new end date. */
    fun followAgreementRenewal(previousAgreementUntil: LocalDate, newAgreementUntil: LocalDate): Boolean {
        val open = status == AccessRequestStatus.APPROVED || status == AccessRequestStatus.PENDING_APPROVAL || status == AccessRequestStatus.MANUAL_REVIEW
        return when {
            !open -> false
            period.validUntil == previousAgreementUntil && newAgreementUntil.isAfter(previousAgreementUntil) -> {
                period = period.withUntil(newAgreementUntil); true
            }
            period.validUntil.isAfter(newAgreementUntil) -> {
                period = ValidityPeriod(minOf(period.validFrom, newAgreementUntil), newAgreementUntil); true
            }
            else -> false
        }
    }

    /** GDPR retention: personal data in the request snapshot is removed. */
    fun anonymise() {
        requestedPerson = RequestedPerson(PersonName(ANONYMISED, ANONYMISED), null, null)
        // free text may name the person, so it goes too; the chosen systems stay for statistics
        additionalAccess = AdditionalAccess(additionalAccess.systems - ExternalSystem.OTHER, environments = additionalAccess.environments)
    }

    override fun toString() = "AccessRequest(id=$id, agreementId=$agreementId, status=$status)"

    companion object {
        const val ANONYMISED = "ANONYMISED"
        private val SERVICE_SYSTEM = Regex("^[a-z0-9-]{1,32}$")

        fun create(
            id: UUID,
            terms: AgreementTerms,
            person: RequestedPerson,
            match: IdentityMatchStatus,
            personId: UUID?,
            candidates: List<UUID>,
            affiliations: Set<AffiliationType>,
            entitlements: Set<String>,
            period: ValidityPeriod,
            actor: Actor,
            now: Instant,
            additionalAccess: AdditionalAccess = AdditionalAccess.NONE,
            serviceSystem: String? = null,
            serviceEnvironment: SystemEnvironment? = null,
        ): AccessRequest {
            rule(terms.approved, "AGREEMENT_NOT_APPROVED") { "Persons can only be added to an approved agreement" }
            if (!period.isWithin(terms.period)) {
                throw InvalidInputException("validUntil", "Access validity must be within the agreement validity")
            }
            checkRoleAndAccess(terms, affiliations, additionalAccess, serviceSystem, serviceEnvironment)
            val ambiguous = match == IdentityMatchStatus.AMBIGUOUS
            require(ambiguous == (personId == null)) { "personId must be set unless the match is ambiguous" }
            return AccessRequest(
                id, terms.agreementId, terms.partnerId, personId, person,
                affiliations + AffiliationType.PARTNER, entitlements, period,
                if (ambiguous) AccessRequestStatus.MANUAL_REVIEW else AccessRequestStatus.PENDING_APPROVAL,
                match, if (ambiguous) candidates else emptyList(), actor.id, now, null, null, null, 0, additionalAccess,
                serviceSystem?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }, serviceEnvironment,
            )
        }

        /**
         * What a person may get under each kind of agreement:
         * SERVICE or OTHER: the partner relationship only, no functional role and no access to other systems.
         * COOPERATION (teaching or development): Lecturer or Developer, with access to other systems.
         * A developer names the TEST/LIVE environments, and may get a service (machine-to-machine) account instead of a named one.
         */
        private fun checkRoleAndAccess(
            terms: AgreementTerms, affiliations: Set<AffiliationType>, access: AdditionalAccess,
            serviceSystem: String?, serviceEnvironment: SystemEnvironment?,
        ) {
            val developer = AffiliationType.DEVELOPER in affiliations
            if (!terms.allowsRoles) {
                if ((affiliations - AffiliationType.PARTNER).isNotEmpty()) {
                    throw InvalidInputException("affiliations", "Only a COOPERATION agreement gives a Lecturer or Developer role")
                }
                if (access.isRequested) throw InvalidInputException("additionalAccess", "Only a COOPERATION agreement gives access to other systems")
            }
            if (!serviceSystem.isNullOrBlank() && !developer) {
                throw InvalidInputException("serviceSystem", "A service account is only for a Developer")
            }
            if (!serviceSystem.isNullOrBlank() && serviceEnvironment == null) {
                throw InvalidInputException("serviceEnvironment", "Choose TEST or LIVE for the service account")
            }
            if (serviceSystem.isNullOrBlank() && serviceEnvironment != null) {
                throw InvalidInputException("serviceEnvironment", "Only a service account has one environment")
            }
            if (access.environments.isNotEmpty() && !developer) {
                throw InvalidInputException("additionalAccess.environments", "Environments are chosen for a Developer only")
            }
            if (developer && access.systems.isNotEmpty() && access.environments.isEmpty()) {
                throw InvalidInputException("additionalAccess.environments", "Choose TEST, LIVE or both")
            }
        }

        fun restore(
            id: UUID, agreementId: UUID, partnerId: UUID, personId: UUID?, requestedPerson: RequestedPerson,
            affiliations: Set<AffiliationType>, entitlements: Set<String>, period: ValidityPeriod, status: AccessRequestStatus,
            identityMatch: IdentityMatchStatus, candidatePersonIds: List<UUID>, requestedBy: String, createdAt: Instant,
            decidedBy: String?, decidedAt: Instant?, decisionReason: String?, version: Long,
            additionalAccess: AdditionalAccess = AdditionalAccess.NONE,
            serviceSystem: String? = null,
            serviceEnvironment: SystemEnvironment? = null,
        ) = AccessRequest(
            id, agreementId, partnerId, personId, requestedPerson, affiliations, entitlements, period, status, identityMatch,
            candidatePersonIds, requestedBy, createdAt, decidedBy, decidedAt, decisionReason, version, additionalAccess, serviceSystem,
            serviceEnvironment,
        )
    }
}
