package ee.tlu.partnerservice.access.adapter.web

import ee.tlu.partnerservice.access.domain.AdditionalAccess
import ee.tlu.partnerservice.access.domain.ExternalSystem
import ee.tlu.partnerservice.access.domain.SystemEnvironment
import ee.tlu.partnerservice.api.model.SystemEnvironmentDto
import ee.tlu.partnerservice.api.model.AdditionalAccessDto
import ee.tlu.partnerservice.api.model.ExternalSystemDto
import ee.tlu.partnerservice.access.application.AccessService
import ee.tlu.partnerservice.access.application.CreateAccessRequestCommand
import ee.tlu.partnerservice.access.application.DecisionOutcome
import ee.tlu.partnerservice.access.domain.AccessRequest
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.access.domain.AffiliationType
import ee.tlu.partnerservice.api.AccessRequestsApi
import ee.tlu.partnerservice.api.PersonsApi
import ee.tlu.partnerservice.api.model.AccessRequestDto
import ee.tlu.partnerservice.api.model.AccessRequestPageDto
import ee.tlu.partnerservice.api.model.AccessRequestStatusDto
import ee.tlu.partnerservice.api.model.AccountStatusDto
import ee.tlu.partnerservice.api.model.AffiliationTypeDto
import ee.tlu.partnerservice.api.model.AffiliationViewDto
import ee.tlu.partnerservice.api.model.CreateAccessRequestDto
import ee.tlu.partnerservice.api.model.EffectiveEntitlementsDto
import ee.tlu.partnerservice.api.model.IdentityMatchStatusDto
import ee.tlu.partnerservice.api.model.PersonSummaryDto
import ee.tlu.partnerservice.api.model.ProcessingAcceptedDto
import ee.tlu.partnerservice.api.model.ReasonRequestDto
import ee.tlu.partnerservice.api.model.ResolveIdentityRequestDto
import ee.tlu.partnerservice.api.model.ServiceAccountDto
import ee.tlu.partnerservice.accountsync.application.AccountView
import ee.tlu.platform.security.CurrentActor
import ee.tlu.partnerservice.shared.adapter.web.toOffset
import ee.tlu.platform.kernel.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.time.LocalDate
import java.util.UUID

@RestController
class AccessRequestController(private val access: AccessService, private val actor: CurrentActor) : AccessRequestsApi {
    override fun createAccessRequest(createAccessRequestDto: CreateAccessRequestDto): ResponseEntity<AccessRequestDto> {
        val r = createAccessRequestDto
        val created = access.create(
            CreateAccessRequestCommand(
                agreementId = r.agreementId,
                firstName = r.person.firstName,
                lastName = r.person.lastName,
                email = r.person.email,
                nationalIdCountry = r.person.nationalIdentifier.country,
                nationalIdValue = r.person.nationalIdentifier.value,
                affiliations = r.affiliations.map { AffiliationType.valueOf(it.value) }.toSet(),
                entitlements = r.requestedEntitlements.orEmpty().toSet(),
                validFrom = r.validFrom,
                validUntil = r.validUntil,
                additionalAccess = r.additionalAccess?.let { a ->
                    AdditionalAccess.of(
                        a.systems.orEmpty().map { ExternalSystem.valueOf(it.value) }.toSet(), a.otherSystems, a.comment,
                        a.environments.orEmpty().map { SystemEnvironment.valueOf(it.value) }.toSet(),
                    )
                } ?: AdditionalAccess.NONE,
                serviceSystem = r.serviceSystem,
                serviceEnvironment = r.serviceEnvironment?.let { SystemEnvironment.valueOf(it.value) },
            ),
            actor.get(),
        )
        return ResponseEntity.created(URI.create("/api/v1/access-requests/${created.id}")).body(created.toDto())
    }

    override fun getAccessRequest(accessRequestId: UUID) = ResponseEntity.ok(access.get(accessRequestId).withAccount())

    override fun listAccessRequests(status: AccessRequestStatusDto?, page: Int, size: Int): ResponseEntity<AccessRequestPageDto> {
        val result = access.list(status?.let { AccessRequestStatus.valueOf(it.value) }, PageRequest(page, size))
        return ResponseEntity.ok(AccessRequestPageDto(result.items.map { it.withAccount() }, result.page, result.size, result.totalElements))
    }

    override fun listAgreementAccessRequests(agreementId: UUID) =
        ResponseEntity.ok(access.listByAgreement(agreementId).map { it.withAccount() })

    override fun approveAccessRequest(accessRequestId: UUID) =
        accepted(access.approve(accessRequestId, actor.get()), "Access approved; directory change accepted for processing")

    override fun revokeAccessRequest(accessRequestId: UUID, reasonRequestDto: ReasonRequestDto) =
        accepted(access.revoke(accessRequestId, reasonRequestDto.reason, actor.get()), "Access revoked; the account service is informed")

    override fun resolveAccessRequestIdentity(accessRequestId: UUID, resolveIdentityRequestDto: ResolveIdentityRequestDto) =
        ResponseEntity.ok(
            access.resolveIdentity(
                accessRequestId, resolveIdentityRequestDto.existingPersonId, resolveIdentityRequestDto.createNewPerson == true, actor.get(),
            ).toDto(),
        )

    private fun AccessRequest.withAccount() = toDto(access.serviceAccount(this))

    /** 202: the account service is told asynchronously; the account status follows. */
    private fun accepted(outcome: DecisionOutcome, message: String) = ResponseEntity.status(HttpStatus.ACCEPTED).body(
        ProcessingAcceptedDto(
            requestId = outcome.request.id,
            status = ProcessingAcceptedDto.Status.ACCEPTED,
            message = if (outcome.sync == null) "$message (no account change needed)" else message,
            personId = outcome.request.personId,
            accountSyncId = outcome.sync?.id,
        ),
    )
}

@RestController
class PersonController(private val access: AccessService) : PersonsApi {
    override fun getPersonAffiliations(personId: UUID): ResponseEntity<List<AffiliationViewDto>> {
        val today = LocalDate.now()
        return ResponseEntity.ok(
            access.affiliations(personId).map {
                AffiliationViewDto(
                    it.id, it.agreementId, it.partnerId, it.affiliations.map { a -> AffiliationTypeDto.forValue(a.name) },
                    it.period.validFrom, it.period.validUntil, it.isEffectiveOn(today),
                )
            },
        )
    }

    override fun getPersonEntitlements(personId: UUID): ResponseEntity<EffectiveEntitlementsDto> {
        val view = access.effectiveAccess(personId)
        return ResponseEntity.ok(
            EffectiveEntitlementsDto(
                personId, view.asOf, view.desired.roles.toList(), view.desired.entitlements.toList(), view.desired.activeNow,
                AccountStatusDto.forValue(view.account.status.name),
                view.account.accountName,
                view.account.syncPending,
            ),
        )
    }
}

internal fun AccessRequest.toDto(serviceAccount: AccountView? = null) = AccessRequestDto(
    id = id,
    agreementId = agreementId,
    partnerId = partnerId,
    person = PersonSummaryDto(
        firstName = requestedPerson.name.firstName,
        lastName = requestedPerson.name.lastName,
        email = requestedPerson.email?.value ?: "",
        nationalIdentifierProvided = requestedPerson.nationalId != null,
        nationalIdentifierMasked = requestedPerson.nationalId?.masked,
        id = personId,
    ),
    affiliations = affiliations.sorted().map { AffiliationTypeDto.forValue(it.name) },
    requestedEntitlements = entitlements.sorted(),
    validFrom = period.validFrom,
    validUntil = period.validUntil,
    status = AccessRequestStatusDto.forValue(status.name),
    identityMatch = IdentityMatchStatusDto.forValue(identityMatch.name),
    requestedBy = requestedBy,
    createdAt = createdAt.toOffset(),
    version = version,
    candidatePersonIds = candidatePersonIds.takeIf { it.isNotEmpty() },
    additionalAccess = additionalAccess.takeIf { it.isRequested }?.let { a ->
        AdditionalAccessDto(
            a.systems.sorted().map { ExternalSystemDto.forValue(it.name) }.toCollection(LinkedHashSet()), a.otherSystems, a.comment,
            a.environments.sorted().map { SystemEnvironmentDto.forValue(it.name) }.toCollection(LinkedHashSet()).takeIf { it.isNotEmpty() },
        )
    },
    decidedBy = decidedBy,
    decidedAt = decidedAt?.toOffset(),
    decisionReason = decisionReason,
    serviceSystem = serviceSystem,
    serviceEnvironment = serviceEnvironment?.let { SystemEnvironmentDto.forValue(it.name) },
    serviceAccount = serviceAccount?.let { ServiceAccountDto(AccountStatusDto.forValue(it.status.name), it.syncPending, it.accountName) },
)
