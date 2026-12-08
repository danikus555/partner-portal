package ee.tlu.partnerservice.agreement.adapter.web

import ee.tlu.partnerservice.agreement.application.AgreementService
import ee.tlu.partnerservice.agreement.application.CreateAgreementCommand
import ee.tlu.partnerservice.agreement.application.UpdateAgreementCommand
import ee.tlu.partnerservice.agreement.domain.Agreement
import ee.tlu.partnerservice.agreement.domain.AgreementType
import ee.tlu.partnerservice.agreement.domain.SourceSystem
import ee.tlu.partnerservice.api.AgreementsApi
import ee.tlu.partnerservice.api.model.AgreementDto
import ee.tlu.partnerservice.api.model.AgreementStatusDto
import ee.tlu.partnerservice.api.model.AgreementTypeDto
import ee.tlu.partnerservice.api.model.CreateAgreementRequestDto
import ee.tlu.partnerservice.api.model.ReasonRequestDto
import ee.tlu.partnerservice.api.model.SourceSystemDto
import ee.tlu.partnerservice.api.model.UpdateAgreementRequestDto
import ee.tlu.platform.security.CurrentActor
import ee.tlu.partnerservice.shared.adapter.web.toOffset
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.util.UUID

@RestController
class AgreementController(private val agreements: AgreementService, private val actor: CurrentActor) : AgreementsApi {
    override fun createAgreement(createAgreementRequestDto: CreateAgreementRequestDto): ResponseEntity<AgreementDto> {
        val r = createAgreementRequestDto
        val created = agreements.create(
            CreateAgreementCommand(
                r.partnerId, r.agreementNumber, SourceSystem.valueOf((r.sourceSystem ?: SourceSystemDto.PARTNER_PORTAL).value),
                r.documentReference, AgreementType.valueOf(r.agreementType.value), r.validFrom, r.validUntil, r.responsiblePersonId,
                r.description,
            ),
            actor.get(),
        )
        return ResponseEntity.created(URI.create("/api/v1/agreements/${created.id}")).body(created.toDto())
    }

    override fun getAgreement(agreementId: UUID) = ResponseEntity.ok(agreements.get(agreementId).toDto())

    override fun updateAgreement(agreementId: UUID, updateAgreementRequestDto: UpdateAgreementRequestDto): ResponseEntity<AgreementDto> {
        val r = updateAgreementRequestDto
        val command = UpdateAgreementCommand(r.validUntil, r.responsiblePersonId, r.documentReference, r.expectedVersion, r.agreementNumber, r.description)
        return ResponseEntity.ok(agreements.update(agreementId, command, actor.get()).toDto())
    }

    override fun approveAgreement(agreementId: UUID) = ResponseEntity.ok(agreements.approve(agreementId, actor.get()).toDto())

    override fun terminateAgreement(agreementId: UUID, reasonRequestDto: ReasonRequestDto) =
        ResponseEntity.ok(agreements.terminate(agreementId, reasonRequestDto.reason, actor.get()).toDto())

    override fun listPartnerAgreements(partnerId: UUID) = ResponseEntity.ok(agreements.listByPartner(partnerId).map { it.toDto() })
}

internal fun Agreement.toDto() = AgreementDto(
    id = id,
    partnerId = partnerId,
    agreementNumber = agreementNumber,
    sourceSystem = SourceSystemDto.forValue(sourceSystem.name),
    agreementType = AgreementTypeDto.forValue(type.name),
    validFrom = period.validFrom,
    validUntil = period.validUntil,
    responsiblePersonId = responsiblePersonId,
    status = AgreementStatusDto.forValue(status.name),
    createdBy = createdBy,
    createdAt = createdAt.toOffset(),
    version = version,
    documentReference = documentReference,
    description = description,
    approvedBy = approvedBy,
    approvedAt = approvedAt?.toOffset(),
    approvedVersion = approvedVersion,
    terminationReason = terminationReason,
)
