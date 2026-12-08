package ee.tlu.partnerservice.access.application

import ee.tlu.partnerservice.access.domain.AccessRequest
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.access.domain.AdditionalAccess
import ee.tlu.partnerservice.access.domain.SystemEnvironment
import ee.tlu.partnerservice.access.domain.AffiliationType
import ee.tlu.partnerservice.access.domain.AgreementTerms
import ee.tlu.partnerservice.access.domain.EffectiveAccessCalculator
import ee.tlu.partnerservice.access.domain.IdentityMatchStatus
import ee.tlu.partnerservice.access.domain.RequestedPerson
import ee.tlu.partnerservice.agreement.application.AgreementService
import ee.tlu.partnerservice.agreement.domain.Agreement
import ee.tlu.partnerservice.agreement.domain.AgreementStatus
import ee.tlu.partnerservice.agreement.domain.AgreementType
import ee.tlu.partnerservice.identity.application.IdentityService
import ee.tlu.partnerservice.identity.application.NationalIdVault
import ee.tlu.partnerservice.identity.domain.IdentityClaim
import ee.tlu.partnerservice.identity.domain.MatchResult
import ee.tlu.partnerservice.access.domain.DesiredAccess
import ee.tlu.partnerservice.accountsync.application.AccountSyncService
import ee.tlu.partnerservice.accountsync.application.AccountView
import ee.tlu.partnerservice.accountsync.domain.AccountSync
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.platform.kernel.IdGenerator
import ee.tlu.platform.kernel.Page
import ee.tlu.platform.kernel.PageRequest
import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.InvalidInputException
import ee.tlu.platform.kernel.NotFoundException
import ee.tlu.platform.kernel.PersonName
import ee.tlu.platform.kernel.ValidityPeriod
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

interface AccessRequestRepository {
    fun findById(id: UUID): AccessRequest?
    fun findByAgreement(agreementId: UUID): List<AccessRequest>
    fun findByPerson(personId: UUID): List<AccessRequest>
    fun list(status: AccessRequestStatus?, page: PageRequest): Page<AccessRequest>
    fun findApprovedEndedBefore(date: LocalDate): List<AccessRequest>
    fun findApprovedByPerson(personId: UUID): List<AccessRequest>
    /** Persons whose relationships all ended before [cutoff] and whose data is still kept. */
    fun findPersonsEndedBefore(cutoff: LocalDate, zone: java.time.ZoneId): List<UUID>
    /** Revoked requests that never got a person (manual review rejected) decided before [cutoff]. */
    fun findUnlinkedRevokedBefore(cutoff: java.time.Instant): List<AccessRequest>
    fun save(request: AccessRequest): AccessRequest
}

data class CreateAccessRequestCommand(
    val agreementId: UUID,
    val firstName: String,
    val lastName: String,
    val email: String,
    val nationalIdCountry: String,
    val nationalIdValue: String,
    val affiliations: Set<AffiliationType>,
    val entitlements: Set<String>,
    val validFrom: LocalDate,
    val validUntil: LocalDate,
    val additionalAccess: AdditionalAccess = AdditionalAccess.NONE,
    /** Null for a named account; a system slug (e.g. moodle) for a service account. */
    val serviceSystem: String? = null,
    /** TEST or LIVE system environment of the service account. */
    val serviceEnvironment: SystemEnvironment? = null,
) {
    override fun toString() = "CreateAccessRequestCommand(agreementId=$agreementId, ***)"
}

/** The decision is stored; the account service is told asynchronously ([sync] is the queued message). */
data class DecisionOutcome(val request: AccessRequest, val sync: AccountSync?)

data class PersonAccessView(val desired: DesiredAccess, val account: AccountView, val asOf: LocalDate)

@Transactional
class AccessService(
    private val requests: AccessRequestRepository,
    private val agreements: AgreementService,
    private val identity: IdentityService,
    private val nationalIds: NationalIdVault,
    private val accounts: AccountSyncService,
    private val audit: AuditTrail,
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** P1.4 + P1.7: match the person deterministically; ambiguous matches go to manual review. */
    fun create(command: CreateAccessRequestCommand, actor: Actor): AccessRequest {
        val agreement = agreements.get(command.agreementId)
        val nationalId = nationalIds.protect(command.nationalIdCountry, command.nationalIdValue)
        val claim = IdentityClaim(PersonName(command.firstName, command.lastName), EmailAddress.of(command.email, "person.email"), nationalId)
        // Everything runs in one transaction: if the request below is invalid, a new person is rolled back too.
        val (status, personId, candidates) = when (val match = identity.match(claim)) {
            is MatchResult.Matched -> Triple(IdentityMatchStatus.MATCHED, identity.linkExisting(match.personId, nationalId).id, emptyList())
            is MatchResult.Ambiguous -> Triple(IdentityMatchStatus.AMBIGUOUS, null, match.candidateIds)
            MatchResult.NoMatch -> Triple(IdentityMatchStatus.NEW_PERSON, identity.create(claim, actor).id, emptyList())
            is MatchResult.NationalIdTaken -> error("refused by IdentityService.match")
        }
        val request = AccessRequest.create(
            id = ids.newId(),
            terms = agreement.terms(),
            person = RequestedPerson(claim.name, claim.email, nationalId),
            match = status,
            personId = personId,
            candidates = candidates,
            affiliations = command.affiliations,
            entitlements = command.entitlements,
            period = ValidityPeriod(command.validFrom, command.validUntil),
            actor = actor,
            now = clock.instant(),
            additionalAccess = command.additionalAccess,
            serviceSystem = command.serviceSystem,
            serviceEnvironment = command.serviceEnvironment,
        )
        val saved = requests.save(request)
        audit.record(
            actor, "ACCESS_REQUESTED", AGGREGATE, saved.id,
            mapOf(
                "agreementId" to "${saved.agreementId}", "identityMatch" to saved.identityMatch.name,
                "status" to saved.status.name, "validFrom" to "${saved.period.validFrom}", "validUntil" to "${saved.period.validUntil}",
                "additionalSystems" to saved.additionalAccess.systems.sorted().joinToString(","),
                "accountType" to if (saved.isServiceAccount) "SERVICE:${saved.serviceSystem}:${saved.serviceEnvironment}" else "NAMED",
                "environments" to saved.additionalAccess.environments.sorted().joinToString(","),
            ),
        )
        log.info("Access request {} created, identity match {}", saved.id, saved.identityMatch)
        return saved
    }

    /** P1.7 manual resolution: link to one of the candidates or create a new person. */
    fun resolveIdentity(id: UUID, existingPersonId: UUID?, createNew: Boolean, actor: Actor): AccessRequest {
        val request = load(id)
        if ((existingPersonId != null) == createNew) {
            throw InvalidInputException("existingPersonId", "Give either existingPersonId or createNewPerson=true")
        }
        val personId = if (existingPersonId != null) {
            if (existingPersonId !in request.candidatePersonIds) {
                throw InvalidInputException("existingPersonId", "The person is not one of the match candidates")
            }
            identity.linkExisting(existingPersonId, request.requestedPerson.nationalId).id
        } else {
            val email = request.requestedPerson.email ?: throw InvalidInputException("person.email", "E-mail is missing")
            identity.create(IdentityClaim(request.requestedPerson.name, email, request.requestedPerson.nationalId), actor).id
        }
        request.resolveIdentity(personId, actor)
        val saved = requests.save(request)
        audit.record(actor, "IDENTITY_RESOLVED", AGGREGATE, id, mapOf("personId" to "$personId", "newPerson" to "$createNew"))
        return saved
    }

    /**
     * P1.5: approval tells the account service about the new relationship. The account service
     * decides the dates: the account is prepared now and enabled at 05:00 on the start date.
     */
    fun approve(id: UUID, actor: Actor): DecisionOutcome {
        val request = load(id)
        val agreement = agreements.get(request.agreementId)
        request.approve(actor, clock.instant(), agreement.status == AgreementStatus.APPROVED)
        val saved = requests.save(request)
        audit.record(actor, "ACCESS_APPROVED", AGGREGATE, id)
        return DecisionOutcome(saved, synchronise(saved.accountSubjectId!!))
    }

    fun revoke(id: UUID, reason: String, actor: Actor): DecisionOutcome {
        val request = load(id)
        val wasApproved = request.status == AccessRequestStatus.APPROVED
        request.revoke(actor, reason, clock.instant())
        val saved = requests.save(request)
        audit.record(actor, "ACCESS_REVOKED", AGGREGATE, id)
        return DecisionOutcome(saved, if (wasApproved) synchronise(saved.accountSubjectId!!) else null)
    }

    /** Queues a message with the current relationships of a person (or of a service account's request). */
    fun synchronise(subjectId: UUID): AccountSync = accounts.request(subjectId)

    /** The service account of a request as last reported by the account service; null for named accounts. */
    @Transactional(readOnly = true)
    fun serviceAccount(request: AccessRequest): AccountView? = if (request.isServiceAccount) accounts.view(request.id) else null

    @Transactional(readOnly = true)
    fun get(id: UUID) = load(id)

    @Transactional(readOnly = true)
    fun list(status: AccessRequestStatus?, page: PageRequest) = requests.list(status, page)

    @Transactional(readOnly = true)
    fun listByAgreement(agreementId: UUID): List<AccessRequest> {
        agreements.get(agreementId)
        return requests.findByAgreement(agreementId)
    }

    @Transactional(readOnly = true)
    fun affiliations(personId: UUID): List<AccessRequest> {
        if (!identity.exists(personId)) throw NotFoundException("Person")
        return requests.findByPerson(personId).filter {
            it.status == AccessRequestStatus.APPROVED || it.status == AccessRequestStatus.EXPIRED || it.status == AccessRequestStatus.REVOKED
        }
    }

    @Transactional(readOnly = true)
    fun effectiveAccess(personId: UUID): PersonAccessView {
        if (!identity.exists(personId)) throw NotFoundException("Person")
        val today = LocalDate.now(clock)
        return PersonAccessView(
            EffectiveAccessCalculator.calculate(personId, requests.findByPerson(personId), today),
            accounts.view(personId),
            today,
        )
    }

    private fun load(id: UUID) = requests.findById(id) ?: throw NotFoundException("Access request")

    private fun Agreement.terms() = AgreementTerms(
        id, partnerId, status == AgreementStatus.APPROVED, type == AgreementType.TEACHING, period,
        cooperation = type == AgreementType.COOPERATION,
    )

    companion object {
        const val AGGREGATE = "AccessRequest"
    }
}
