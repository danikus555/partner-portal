package ee.tlu.partnerservice.partner.domain

import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.PersonName
import ee.tlu.platform.kernel.ValidityPeriod
import ee.tlu.platform.kernel.input
import ee.tlu.platform.kernel.rule
import java.time.Instant
import java.util.UUID

enum class PartnerStatus { PENDING_APPROVAL, ACTIVE, REJECTED }

enum class PartnerSource { SELF_REGISTRATION, TLU_STAFF }

class ContactPerson(val id: UUID, val name: PersonName, val email: EmailAddress, val phone: String?) {
    init {
        input(phone == null || Regex("^[+0-9 ()-]{5,30}$").matches(phone), "phone") { "Invalid phone number" }
    }

    override fun toString() = "ContactPerson(id=$id, name=$name, email=$email)"
}

/** What the partner suggests the person will do; the manager decides the actual roles. */
enum class SuggestedRole { LECTURER, DEVELOPER, OTHER }

/** A person the partner intends to send to work at TLÜ. Not an identity until TLÜ creates an access request. */
class ProposedWorker(
    val id: UUID,
    val name: PersonName,
    val email: EmailAddress,
    val workDescription: String?,
    val period: ValidityPeriod,
    val suggestedRole: SuggestedRole? = null,
) {
    override fun toString() = "ProposedWorker(id=$id, name=$name)"
}

/**
 * Aggregate root of the partner registry (P1.1, P1.2).
 * One partner per registry code. Staff-registered partners are active at once;
 * self-registered ones wait for a TLÜ decision.
 */
/** The kind of work the partner does for TLÜ; the agreement is made of this type (see AgreementType). */
enum class WorkType { SERVICE, COOPERATION, OTHER }

/** What the partner does: e.g. SERVICE "Café in the Mare building", COOPERATION "Lectures of chemistry". */
data class IntendedWork(val type: WorkType, val description: String?) {
    init {
        input((description?.length ?: 0) <= 500, "workDescription") { "At most 500 characters" }
    }
}

class Partner private constructor(
    val id: UUID,
    val registryCode: RegistryCode,
    val name: String,
    status: PartnerStatus,
    val source: PartnerSource,
    val tluOwnerId: String?,
    val tluContactEmail: EmailAddress?,
    contacts: List<ContactPerson>,
    val proposedWorkers: List<ProposedWorker>,
    val privacyNoticeVersion: String?,
    val createdBy: String,
    val createdAt: Instant,
    decidedBy: String?,
    decidedAt: Instant?,
    decisionReason: String?,
    val version: Long,
    intendedWork: IntendedWork? = null,
) {
    /** The agreement type and work the partner or the manager named at registration; prefills the agreement. */
    var intendedWork: IntendedWork? = intendedWork
        private set

    fun describeWork(work: IntendedWork?) {
        intendedWork = work?.let { it.copy(description = it.description?.trim()?.ifEmpty { null }) }
    }

    var status: PartnerStatus = status
        private set
    var decidedBy: String? = decidedBy
        private set
    var decidedAt: Instant? = decidedAt
        private set
    var decisionReason: String? = decisionReason
        private set

    private val _contacts = contacts.toMutableList()
    val contacts: List<ContactPerson> get() = _contacts.toList()

    init {
        input(name.isNotBlank() && name.length in 2..200, "organization.name") { "Company name must be 2..200 characters" }
        input(proposedWorkers.size <= MAX_PROPOSED_WORKERS, "proposedWorkers") { "At most $MAX_PROPOSED_WORKERS proposed workers" }
        input(_contacts.size <= MAX_CONTACTS, "contactPersons") { "At most $MAX_CONTACTS contact persons" }
    }

    val isActive get() = status == PartnerStatus.ACTIVE

    fun approve(actor: Actor, now: Instant) {
        rule(status == PartnerStatus.PENDING_APPROVAL, "PARTNER_NOT_PENDING") { "Only a pending partner can be approved" }
        status = PartnerStatus.ACTIVE
        decidedBy = actor.id
        decidedAt = now
    }

    fun reject(actor: Actor, reason: String, now: Instant) {
        rule(status == PartnerStatus.PENDING_APPROVAL, "PARTNER_NOT_PENDING") { "Only a pending partner can be rejected" }
        input(reason.isNotBlank(), "reason") { "Reason is required" }
        status = PartnerStatus.REJECTED
        decidedBy = actor.id
        decidedAt = now
        decisionReason = reason.trim()
    }

    fun addContact(contact: ContactPerson) {
        rule(status != PartnerStatus.REJECTED, "PARTNER_REJECTED") { "Cannot add contacts to a rejected partner" }
        rule(_contacts.size < MAX_CONTACTS, "TOO_MANY_CONTACTS") { "At most $MAX_CONTACTS contact persons" }
        rule(_contacts.none { it.email == contact.email }, "DUPLICATE_CONTACT") { "Contact with this e-mail already exists" }
        _contacts += contact
    }

    override fun toString() = "Partner(id=$id, registryCode=$registryCode, status=$status)"

    companion object {
        const val MAX_CONTACTS = 20
        const val MAX_PROPOSED_WORKERS = 50

        /** P1.1: a TLÜ partner manager registers the company; it is active immediately. */
        fun registerByStaff(
            id: UUID,
            registryCode: RegistryCode,
            name: String,
            tluOwnerId: String,
            contacts: List<ContactPerson>,
            actor: Actor,
            now: Instant,
        ) = Partner(
            id, registryCode, name.trim(), PartnerStatus.ACTIVE, PartnerSource.TLU_STAFF, tluOwnerId, null,
            contacts, emptyList(), null, actor.id, now, actor.id, now, null, 0,
        )

        /** The partner registers itself in the portal; TLÜ must approve before any agreement. */
        fun selfRegister(
            id: UUID,
            registryCode: RegistryCode,
            name: String,
            contact: ContactPerson,
            tluContactEmail: EmailAddress?,
            proposedWorkers: List<ProposedWorker>,
            privacyNoticeVersion: String,
            now: Instant,
        ) = Partner(
            id, registryCode, name.trim(), PartnerStatus.PENDING_APPROVAL, PartnerSource.SELF_REGISTRATION, null,
            tluContactEmail, listOf(contact), proposedWorkers, privacyNoticeVersion, Actor.PUBLIC_REGISTRATION.id, now,
            null, null, null, 0,
        )

        /** Rehydration from persistence. */
        fun restore(
            id: UUID, registryCode: RegistryCode, name: String, status: PartnerStatus, source: PartnerSource,
            tluOwnerId: String?, tluContactEmail: EmailAddress?, contacts: List<ContactPerson>,
            proposedWorkers: List<ProposedWorker>, privacyNoticeVersion: String?, createdBy: String, createdAt: Instant,
            decidedBy: String?, decidedAt: Instant?, decisionReason: String?, version: Long,
            intendedWork: IntendedWork? = null,
        ) = Partner(
            id, registryCode, name, status, source, tluOwnerId, tluContactEmail, contacts, proposedWorkers,
            privacyNoticeVersion, createdBy, createdAt, decidedBy, decidedAt, decisionReason, version, intendedWork,
        )
    }
}
