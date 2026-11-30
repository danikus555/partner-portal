package ee.tlu.partnerservice.access.application

import ee.tlu.partnerservice.access.domain.AccessRequest
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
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
import ee.tlu.partnerservice.identity.application.NationalIdProtector
import ee.tlu.partnerservice.identity.domain.IdentityClaim
import ee.tlu.partnerservice.identity.domain.MatchResult
import ee.tlu.partnerservice.provisioning.application.ProvisioningService
import ee.tlu.partnerservice.provisioning.domain.AccountStatus
import ee.tlu.partnerservice.provisioning.domain.DesiredAccess
import ee.tlu.partnerservice.provisioning.domain.ProvisioningJob
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.partnerservice.shared.application.IdGenerator
import ee.tlu.partnerservice.shared.application.Page
import ee.tlu.partnerservice.shared.application.PageRequest
import ee.tlu.partnerservice.shared.domain.Actor
import ee.tlu.partnerservice.shared.domain.EmailAddress
import ee.tlu.partnerservice.shared.domain.InvalidInputException
import ee.tlu.partnerservice.shared.domain.NotFoundException
import ee.tlu.partnerservice.shared.domain.PersonName
import ee.tlu.partnerservice.shared.domain.ValidityPeriod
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
    fun findApprovedStartedNotActivated(onOrBefore: LocalDate): List<AccessRequest>
    fun save(request: AccessRequest): AccessRequest
}

data class CreateAccessRequestCommand(
    val agreementId: UUID,
    val firstName: String,
    val lastName: String,
    val email: String,
    val nationalIdCountry: String?,
    val nationalIdValue: String?,
    val affiliations: Set<AffiliationType>,
    val entitlements: Set<String>,
    val validFrom: LocalDate,
    val validUntil: LocalDate,
) {
    override fun toString() = "CreateAccessRequestCommand(agreementId=$agreementId, ***)"
}

data class ProvisioningOutcome(val request: AccessRequest, val job: ProvisioningJob?)

data class PersonAccessView(val desired: DesiredAccess, val accountStatus: AccountStatus, val asOf: LocalDate)

@Transactional
class AccessService(
    private val requests: AccessRequestRepository,
    private val agreements: AgreementService,
    private val identity: IdentityService,
    private val nationalIds: NationalIdProtector,
    private val provisioning: ProvisioningService,
    private val audit: AuditTrail,
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** P1.4 + P1.7: match the person deterministically; ambiguous matches go to manual review. */
    fun create(command: CreateAccessRequestCommand, actor: Actor): AccessRequest {
        val agreement = agreements.get(command.agreementId)
        val hash = if (command.nationalIdCountry != null && command.nationalIdValue != null) {
            nationalIds.protect(command.nationalIdCountry, command.nationalIdValue)
        } else {
            null
        }
        val claim = IdentityClaim(PersonName(command.firstName, command.lastName), EmailAddress.of(command.email, "person.email"), hash)
        // Everything runs in one transaction: if the request below is invalid, a new person is rolled back too.
        val (status, personId, candidates) = when (val match = identity.match(claim)) {
            is MatchResult.Matched -> Triple(IdentityMatchStatus.MATCHED, identity.linkExisting(match.personId, hash).id, emptyList())
            is MatchResult.Ambiguous -> Triple(IdentityMatchStatus.AMBIGUOUS, null, match.candidateIds)
            MatchResult.NoMatch -> Triple(IdentityMatchStatus.NEW_PERSON, identity.create(claim, actor).id, emptyList())
        }
        val request = AccessRequest.create(
            id = ids.newId(),
            terms = agreement.terms(),
            person = RequestedPerson(claim.name, claim.email, hash),
            match = status,
            personId = personId,
            candidates = candidates,
            affiliations = command.affiliations,
            entitlements = command.entitlements,
            period = ValidityPeriod(command.validFrom, command.validUntil),
            actor = actor,
            now = clock.instant(),
        )
        val saved = requests.save(request)
        audit.record(
            actor, "ACCESS_REQUESTED", AGGREGATE, saved.id,
            mapOf(
                "agreementId" to "${saved.agreementId}", "identityMatch" to saved.identityMatch.name,
                "status" to saved.status.name, "validFrom" to "${saved.period.validFrom}", "validUntil" to "${saved.period.validUntil}",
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
            identity.linkExisting(existingPersonId, request.requestedPerson.nationalIdHash).id
        } else {
            val email = request.requestedPerson.email ?: throw InvalidInputException("person.email", "E-mail is missing")
            identity.create(IdentityClaim(request.requestedPerson.name, email, request.requestedPerson.nationalIdHash), actor).id
        }
        request.resolveIdentity(personId, actor)
        val saved = requests.save(request)
        audit.record(actor, "IDENTITY_RESOLVED", AGGREGATE, id, mapOf("personId" to "$personId", "newPerson" to "$createNew"))
        return saved
    }

    /** P1.5: approval starts provisioning; a future start prepares a blocked account. */
    fun approve(id: UUID, actor: Actor): ProvisioningOutcome {
        val request = load(id)
        val agreement = agreements.get(request.agreementId)
        request.approve(actor, clock.instant(), agreement.status == AgreementStatus.APPROVED)
        val today = LocalDate.now(clock)
        if (!request.period.startsAfter(today)) request.markActivated()
        val saved = requests.save(request)
        audit.record(actor, "ACCESS_APPROVED", AGGREGATE, id)
        val job = synchronise(saved.personId!!, actor)
        return ProvisioningOutcome(saved, job)
    }

    fun revoke(id: UUID, reason: String, actor: Actor): ProvisioningOutcome {
        val request = load(id)
        val wasApproved = request.status == AccessRequestStatus.APPROVED
        request.revoke(actor, reason, clock.instant())
        val saved = requests.save(request)
        audit.record(actor, "ACCESS_REVOKED", AGGREGATE, id)
        val job = if (wasApproved) synchronise(saved.personId!!, actor) else null
        return ProvisioningOutcome(saved, job)
    }

    /** Recomputes the person's access from all relationships and queues the directory change. */
    fun synchronise(personId: UUID, actor: Actor): ProvisioningJob? {
        val desired = EffectiveAccessCalculator.calculate(personId, requests.findByPerson(personId), LocalDate.now(clock))
        return provisioning.synchronise(desired, actor)
    }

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
            provisioning.accountStatus(personId),
            today,
        )
    }

    private fun load(id: UUID) = requests.findById(id) ?: throw NotFoundException("Access request")

    private fun Agreement.terms() = AgreementTerms(
        id, partnerId, status == AgreementStatus.APPROVED, type == AgreementType.TEACHING, period,
    )

    companion object {
        const val AGGREGATE = "AccessRequest"
    }
}
