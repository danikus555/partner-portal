package ee.tlu.partnerservice.partner.adapter.web

import ee.tlu.partnerservice.partner.domain.IntendedWork
import ee.tlu.partnerservice.partner.domain.WorkType
import ee.tlu.partnerservice.api.model.SuggestedRoleDto
import ee.tlu.partnerservice.api.model.AgreementTypeDto
import ee.tlu.partnerservice.partner.domain.SuggestedRole
import ee.tlu.partnerservice.api.PartnersApi
import ee.tlu.partnerservice.api.RegistrationApi
import ee.tlu.partnerservice.api.model.ContactPersonDto
import ee.tlu.partnerservice.api.model.ContactPersonInputDto
import ee.tlu.partnerservice.api.model.OrganizationTypeDto
import ee.tlu.partnerservice.api.model.PartnerDto
import ee.tlu.partnerservice.api.model.PartnerOrganizationDto
import ee.tlu.partnerservice.api.model.PartnerPageDto
import ee.tlu.partnerservice.api.model.PartnerSelfRegistrationRequestDto
import ee.tlu.partnerservice.api.model.PartnerSourceDto
import ee.tlu.partnerservice.api.model.PartnerStatusDto
import ee.tlu.partnerservice.api.model.ProposedWorkerDto
import ee.tlu.partnerservice.api.model.ReasonRequestDto
import ee.tlu.partnerservice.api.model.RegisterPartnerRequestDto
import ee.tlu.partnerservice.api.model.RegistrationReceiptDto
import ee.tlu.partnerservice.partner.application.ContactInput
import ee.tlu.partnerservice.partner.application.PartnerService
import ee.tlu.partnerservice.partner.application.ProposedWorkerInput
import ee.tlu.partnerservice.partner.application.RegisterPartnerCommand
import ee.tlu.partnerservice.partner.application.SelfRegistrationCommand
import ee.tlu.partnerservice.partner.domain.Partner
import ee.tlu.partnerservice.partner.domain.PartnerStatus
import ee.tlu.platform.security.CurrentActor
import ee.tlu.partnerservice.shared.adapter.web.toOffset
import ee.tlu.platform.kernel.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.util.UUID

@RestController
class PartnerController(private val partners: PartnerService, private val actor: CurrentActor) : PartnersApi {
    override fun registerPartner(registerPartnerRequestDto: RegisterPartnerRequestDto): ResponseEntity<PartnerDto> {
        val r = registerPartnerRequestDto
        val outcome = partners.register(
            RegisterPartnerCommand(
                r.organization.registryCode, r.organization.name, r.tluOwnerId, r.contactPersons.orEmpty().map { it.toInput() },
                work(r.agreementType, r.workDescription),
            ),
            actor.get(),
        )
        val body = outcome.partner.toDto()
        return if (outcome.created) {
            ResponseEntity.created(URI.create("/api/v1/partners/${body.id}")).body(body)
        } else {
            ResponseEntity.ok(body)
        }
    }

    override fun listPartners(q: String?, status: PartnerStatusDto?, page: Int, size: Int): ResponseEntity<PartnerPageDto> {
        val result = partners.search(q, status?.let { PartnerStatus.valueOf(it.value) }, PageRequest(page, size))
        return ResponseEntity.ok(PartnerPageDto(result.items.map { it.toDto() }, result.page, result.size, result.totalElements))
    }

    override fun getPartner(partnerId: UUID) = ResponseEntity.ok(partners.get(partnerId).toDto())

    override fun approvePartner(partnerId: UUID) = ResponseEntity.ok(partners.approve(partnerId, actor.get()).toDto())

    override fun rejectPartner(partnerId: UUID, reasonRequestDto: ReasonRequestDto) =
        ResponseEntity.ok(partners.reject(partnerId, reasonRequestDto.reason, actor.get()).toDto())

    override fun addContactPerson(partnerId: UUID, contactPersonInputDto: ContactPersonInputDto) =
        ResponseEntity.status(HttpStatus.CREATED).body(partners.addContact(partnerId, contactPersonInputDto.toInput(), actor.get()).toDto())
}

@RestController
class RegistrationController(private val partners: PartnerService) : RegistrationApi {
    override fun submitPartnerRegistration(partnerSelfRegistrationRequestDto: PartnerSelfRegistrationRequestDto): ResponseEntity<RegistrationReceiptDto> {
        val r = partnerSelfRegistrationRequestDto
        val reference = partners.selfRegister(
            SelfRegistrationCommand(
                registryCode = r.organization.registryCode,
                name = r.organization.name,
                contact = r.contactPerson.toInput(),
                tluContactEmail = r.tluContactEmail,
                proposedWorkers = r.proposedWorkers.orEmpty().map {
                    ProposedWorkerInput(
                        it.firstName, it.lastName, it.email, it.workDescription, it.validFrom, it.validUntil,
                        it.suggestedRole?.let { r -> SuggestedRole.valueOf(r.value) },
                    )
                },
                privacyNoticeAccepted = r.privacyNoticeAccepted,
                work = work(r.agreementType, r.workDescription),
            ),
        )
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(
            RegistrationReceiptDto(reference, "Thank you. We will review the registration and contact you."),
        )
    }
}

internal fun ContactPersonInputDto.toInput() = ContactInput(firstName, lastName, email, phone)

internal fun Partner.toDto() = PartnerDto(
    id = id,
    organization = PartnerOrganizationDto(OrganizationTypeDto.LEGAL_ENTITY, registryCode.value, name),
    status = PartnerStatusDto.forValue(status.name),
    source = PartnerSourceDto.forValue(source.name),
    contactPersons = contacts.map { ContactPersonDto(it.id, it.name.firstName, it.name.lastName, it.email.value, it.phone) },
    proposedWorkers = proposedWorkers.map {
        ProposedWorkerDto(
            it.name.firstName, it.name.lastName, it.email.value, it.period.validFrom, it.period.validUntil, it.id, it.workDescription,
            it.suggestedRole?.let { r -> SuggestedRoleDto.forValue(r.name) },
        )
    },
    createdAt = createdAt.toOffset(),
    version = version,
    tluOwnerId = tluOwnerId,
    tluContactEmail = tluContactEmail?.value,
    decisionReason = decisionReason,
    agreementType = intendedWork?.let { AgreementTypeDto.forValue(it.type.name) },
    workDescription = intendedWork?.description,
)

private fun work(type: AgreementTypeDto?, description: String?) =
    type?.let { IntendedWork(WorkType.valueOf(it.value), description) }
