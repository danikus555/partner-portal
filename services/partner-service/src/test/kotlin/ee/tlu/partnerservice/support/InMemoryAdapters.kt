package ee.tlu.partnerservice.support

import ee.tlu.partnerservice.access.application.AccessRequestRepository
import ee.tlu.partnerservice.access.domain.AccessRequest
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.accountsync.application.AccountReply
import ee.tlu.partnerservice.accountsync.application.AccountServiceGateway
import ee.tlu.partnerservice.accountsync.application.AccountSyncRepository
import ee.tlu.partnerservice.accountsync.application.RelationshipSnapshot
import ee.tlu.partnerservice.accountsync.domain.AccountSync
import ee.tlu.partnerservice.accountsync.domain.AccountSyncStatus
import ee.tlu.partnerservice.accountsync.domain.ReportedAccountStatus
import ee.tlu.partnerservice.agreement.application.AgreementDocumentRepository
import ee.tlu.partnerservice.agreement.application.DocumentArchive
import ee.tlu.partnerservice.agreement.application.AgreementRepository
import ee.tlu.partnerservice.agreement.domain.Agreement
import ee.tlu.partnerservice.agreement.domain.AgreementDocument
import ee.tlu.partnerservice.agreement.domain.AgreementStatus
import ee.tlu.partnerservice.identity.application.PersonRepository
import ee.tlu.partnerservice.identity.domain.NationalIdHash
import ee.tlu.partnerservice.identity.domain.Person
import ee.tlu.partnerservice.partner.application.PartnerRepository
import ee.tlu.partnerservice.partner.domain.Partner
import ee.tlu.partnerservice.partner.domain.PartnerStatus
import ee.tlu.partnerservice.partner.domain.RegistryCode
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.Page
import ee.tlu.platform.kernel.PageRequest
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Test doubles for the outbound ports, so that use cases are tested without Spring or a database. */
private fun <T> List<T>.page(p: PageRequest) = Page(drop(p.page * p.size).take(p.size), p.page, p.size, size.toLong())

class InMemoryPartners : PartnerRepository {
    val items = linkedMapOf<UUID, Partner>()
    val anonymisedCutoffs = mutableListOf<Instant>()
    override fun findById(id: UUID) = items[id]
    override fun findByRegistryCode(code: RegistryCode) = items.values.firstOrNull { it.registryCode == code }
    override fun search(query: String?, status: PartnerStatus?, page: PageRequest) =
        items.values.filter { (status == null || it.status == status) && (query == null || it.name.contains(query, true)) }.page(page)
    override fun save(partner: Partner) = partner.also { items[it.id] = it }
    override fun anonymiseRejectedBefore(cutoff: Instant): Int {
        anonymisedCutoffs += cutoff
        return 0
    }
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

class InMemoryDocuments(private val agreements: InMemoryAgreements) : AgreementDocumentRepository {
    val items = linkedMapOf<UUID, AgreementDocument>()
    val contents = mutableMapOf<UUID, ByteArray>()
    override fun save(document: AgreementDocument, content: ByteArray?) = document.also {
        items[it.id] = it
        if (content != null) contents[it.id] = content
    }
    override fun findById(id: UUID) = items[id]
    override fun findByAgreement(agreementId: UUID) = items.values.filter { it.agreementId == agreementId }
    override fun content(id: UUID) = contents[id]
    override fun countByAgreement(agreementId: UUID) = findByAgreement(agreementId).size
    override fun deleteForAgreementsEndedBefore(cutoff: LocalDate): Int {
        val gone = items.values.filter {
            val a = agreements.items.getValue(it.agreementId)
            a.status in setOf(AgreementStatus.EXPIRED, AgreementStatus.TERMINATED) && a.period.validUntil.isBefore(cutoff)
        }
        gone.forEach { items.remove(it.id); contents.remove(it.id) }
        return gone.size
    }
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
    override fun findApprovedByPerson(personId: UUID) = findByPerson(personId).filter { it.status == AccessRequestStatus.APPROVED }
    override fun findPersonsEndedBefore(cutoff: LocalDate, zone: ZoneId) = items.values
        .filter { it.personId != null }
        .groupBy { it.personId!! }
        .filter { (_, grants) ->
            grants.all { it.endedOn(zone) != null } &&
                grants.maxOf { it.endedOn(zone)!! }.isBefore(cutoff) &&
                grants.any { it.requestedPerson.name.firstName != AccessRequest.ANONYMISED }
        }
        .keys.toList()
    override fun findUnlinkedRevokedBefore(cutoff: Instant) = items.values.filter {
        it.personId == null && it.status == AccessRequestStatus.REVOKED && it.decidedAt!!.isBefore(cutoff) &&
            it.requestedPerson.name.firstName != AccessRequest.ANONYMISED
    }
    override fun save(request: AccessRequest) = request.also { items[it.id] = it }
}

class InMemoryAccountSyncs(private val clock: Clock) : AccountSyncRepository {
    val items = linkedMapOf<UUID, AccountSync>()
    override fun findPending(personId: UUID) = items.values.firstOrNull { it.personId == personId && it.status == AccountSyncStatus.PENDING }
    override fun findLatestSent(personId: UUID) =
        items.values.filter { it.personId == personId && it.status == AccountSyncStatus.SENT }.sortedBy { it.sentAt!! }.lastOrNull()
    override fun lockDue(limit: Int) =
        items.values.filter { it.status == AccountSyncStatus.PENDING && !it.nextAttemptAt.isAfter(clock.instant()) }.take(limit)
    override fun save(sync: AccountSync) = sync.also { items[it.id] = it }
}

/** Records what would be sent to the account service and answers roughly like it would. */
class FakeAccountService(var failWith: Exception? = null) : AccountServiceGateway {
    data class Call(val personId: UUID, val requestId: UUID, val stateVersion: Long, val snapshot: RelationshipSnapshot)
    val calls = mutableListOf<Call>()
    var today: () -> LocalDate = { LocalDate.MIN }

    override fun putRelationships(personId: UUID, requestId: UUID, stateVersion: Long, snapshot: RelationshipSnapshot): AccountReply {
        failWith?.let { throw it }
        val earlier = calls.any { it.personId == personId }
        calls += Call(personId, requestId, stateVersion, snapshot)
        val day = today()
        val status = when {
            snapshot.relationships.any { !it.validFrom.isAfter(day) && !it.validUntil.isBefore(day) } -> ReportedAccountStatus.ACTIVE
            snapshot.relationships.any { it.validFrom.isAfter(day) } -> ReportedAccountStatus.PLANNED
            earlier -> ReportedAccountStatus.INACTIVE
            else -> ReportedAccountStatus.NONE
        }
        return AccountReply(status, "${snapshot.firstName}.${snapshot.lastName}@tlu.ee".lowercase())
    }

    fun lastFor(personId: UUID) = calls.last { it.personId == personId }.snapshot
}

class RecordingAudit : AuditTrail {
    data class Entry(val actor: String, val action: String, val aggregateId: UUID, val details: Map<String, String>)
    val entries = mutableListOf<Entry>()
    override fun record(actor: Actor, action: String, aggregateType: String, aggregateId: UUID, details: Map<String, String>) {
        entries += Entry(actor.id, action, aggregateId, details)
    }
    fun actions() = entries.map { it.action }
}

/** The document register: not connected unless a test connects it. */
class FakeDocumentRegister(override var connected: Boolean = false, var accepts: Boolean = true) : DocumentArchive {
    override val name = "WebDesktop"
    val sent = mutableListOf<UUID>()
    override fun send(document: AgreementDocument, content: ByteArray): Boolean {
        if (accepts) sent += document.id
        return accepts
    }
}
