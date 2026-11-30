package ee.tlu.partnerservice.support

import ee.tlu.partnerservice.access.application.AccessRequestRepository
import ee.tlu.partnerservice.access.domain.AccessRequest
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.agreement.application.AgreementRepository
import ee.tlu.partnerservice.agreement.domain.Agreement
import ee.tlu.partnerservice.agreement.domain.AgreementStatus
import ee.tlu.partnerservice.identity.application.PersonRepository
import ee.tlu.partnerservice.identity.domain.NationalIdHash
import ee.tlu.partnerservice.identity.domain.Person
import ee.tlu.partnerservice.partner.application.PartnerRepository
import ee.tlu.partnerservice.partner.domain.Partner
import ee.tlu.partnerservice.partner.domain.PartnerStatus
import ee.tlu.partnerservice.partner.domain.RegistryCode
import ee.tlu.partnerservice.provisioning.application.DirectoryAccountRepository
import ee.tlu.partnerservice.provisioning.application.DirectoryCommand
import ee.tlu.partnerservice.provisioning.application.DirectoryGateway
import ee.tlu.partnerservice.provisioning.application.ProvisioningJobRepository
import ee.tlu.partnerservice.provisioning.domain.AccountStatus
import ee.tlu.partnerservice.provisioning.domain.DirectoryAccount
import ee.tlu.partnerservice.provisioning.domain.JobStatus
import ee.tlu.partnerservice.provisioning.domain.ProvisioningJob
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.partnerservice.shared.application.Page
import ee.tlu.partnerservice.shared.application.PageRequest
import ee.tlu.partnerservice.shared.domain.Actor
import ee.tlu.partnerservice.shared.domain.EmailAddress
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Test doubles for the outbound ports, so that use cases are tested without Spring or a database. */
private fun <T> List<T>.page(p: PageRequest) = Page(drop(p.page * p.size).take(p.size), p.page, p.size, size.toLong())

class InMemoryPartners : PartnerRepository {
    val items = linkedMapOf<UUID, Partner>()
    override fun findById(id: UUID) = items[id]
    override fun findByRegistryCode(code: RegistryCode) = items.values.firstOrNull { it.registryCode == code }
    override fun search(query: String?, status: PartnerStatus?, page: PageRequest) =
        items.values.filter { (status == null || it.status == status) && (query == null || it.name.contains(query, true)) }.page(page)
    override fun save(partner: Partner) = partner.also { items[it.id] = it }
}

class InMemoryAgreements : AgreementRepository {
    val items = linkedMapOf<UUID, Agreement>()
    override fun findById(id: UUID) = items[id]
    override fun findByPartner(partnerId: UUID) = items.values.filter { it.partnerId == partnerId }
    override fun existsByPartnerAndNumber(partnerId: UUID, agreementNumber: String) =
        items.values.any { it.partnerId == partnerId && it.agreementNumber == agreementNumber }
    override fun findApprovedEndedBefore(date: LocalDate) =
        items.values.filter { it.status == AgreementStatus.APPROVED && it.period.validUntil.isBefore(date) }
    override fun save(agreement: Agreement) = agreement.also { items[it.id] = it }
}

class InMemoryPersons : PersonRepository {
    val items = linkedMapOf<UUID, Person>()
    override fun findById(id: UUID) = items[id]
    override fun findByNationalIdHash(hash: NationalIdHash) = items.values.firstOrNull { it.nationalIdHash == hash }
    override fun findOverlapping(email: EmailAddress, firstName: String, lastName: String) = items.values.filter {
        !it.isAnonymised && (it.email == email || (it.name.firstName.equals(firstName, true) && it.name.lastName.equals(lastName, true)))
    }
    override fun save(person: Person) = person.also { items[it.id] = it }
}

class InMemoryAccessRequests : AccessRequestRepository {
    val items = linkedMapOf<UUID, AccessRequest>()
    override fun findById(id: UUID) = items[id]
    override fun findByAgreement(agreementId: UUID) = items.values.filter { it.agreementId == agreementId }
    override fun findByPerson(personId: UUID) = items.values.filter { it.personId == personId }
    override fun list(status: AccessRequestStatus?, page: PageRequest) = items.values.filter { status == null || it.status == status }.page(page)
    override fun findApprovedEndedBefore(date: LocalDate) =
        items.values.filter { it.status == AccessRequestStatus.APPROVED && it.period.validUntil.isBefore(date) }
    override fun findApprovedStartedNotActivated(onOrBefore: LocalDate) =
        items.values.filter { it.status == AccessRequestStatus.APPROVED && !it.activated && !it.period.validFrom.isAfter(onOrBefore) }
    override fun save(request: AccessRequest) = request.also { items[it.id] = it }
}

class InMemoryJobs : ProvisioningJobRepository {
    val items = linkedMapOf<UUID, ProvisioningJob>()
    override fun findById(id: UUID) = items[id]
    override fun list(status: JobStatus?, page: PageRequest) = items.values.filter { status == null || it.status == status }.page(page)
    override fun lockDue(now: Instant, limit: Int) =
        items.values.filter { (it.status == JobStatus.PENDING || it.status == JobStatus.FAILED) && !it.nextAttemptAt.isAfter(now) }.take(limit)
    override fun save(job: ProvisioningJob) = job.also { items[it.id] = it }
    fun forPerson(personId: UUID) = items.values.filter { it.personId == personId }
}

class InMemoryAccounts : DirectoryAccountRepository {
    val items = linkedMapOf<UUID, DirectoryAccount>()
    override fun find(personId: UUID) = items[personId]
    override fun findInactiveSince(onOrBefore: LocalDate) =
        items.values.filter { it.status == AccountStatus.INACTIVE && !it.statusSince.isAfter(onOrBefore) }
    override fun save(account: DirectoryAccount) = account.also { items[it.personId] = it }
}

class RecordingAudit : AuditTrail {
    data class Entry(val actor: String, val action: String, val aggregateId: UUID, val details: Map<String, String>)
    val entries = mutableListOf<Entry>()
    override fun record(actor: Actor, action: String, aggregateType: String, aggregateId: UUID, details: Map<String, String>) {
        entries += Entry(actor.id, action, aggregateId, details)
    }
    fun actions() = entries.map { it.action }
}

class RecordingDirectory(var failWith: Exception? = null) : DirectoryGateway {
    override val target = "TEST"
    val commands = mutableListOf<DirectoryCommand>()
    override fun apply(command: DirectoryCommand) {
        failWith?.let { throw it }
        commands += command
    }
}
