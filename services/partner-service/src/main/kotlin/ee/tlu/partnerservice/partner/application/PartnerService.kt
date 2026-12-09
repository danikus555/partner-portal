package ee.tlu.partnerservice.partner.application

import ee.tlu.partnerservice.partner.domain.ContactPerson
import ee.tlu.partnerservice.partner.domain.Partner
import ee.tlu.partnerservice.partner.domain.PartnerStatus
import ee.tlu.partnerservice.partner.domain.ProposedWorker
import ee.tlu.partnerservice.partner.domain.RegistryCode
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
import java.util.UUID

/** Use cases of the partner registry module. */
@Transactional
class PartnerService(
    private val partners: PartnerRepository,
    private val audit: AuditTrail,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val privacyNoticeVersion: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** P1.1 and P1.2. */
    fun register(command: RegisterPartnerCommand, actor: Actor): RegistrationOutcome {
        val code = RegistryCode.of(command.registryCode)
        partners.findByRegistryCode(code)?.let {
            log.info("Partner registration matched existing partner {}", it.id)
            audit.record(actor, "PARTNER_DUPLICATE_DETECTED", AGGREGATE, it.id)
            return RegistrationOutcome(it, created = false)
        }
        val partner = Partner.registerByStaff(
            id = ids.newId(),
            registryCode = code,
            name = command.name,
            tluOwnerId = command.tluOwnerId,
            contacts = command.contacts.map { it.toContact() },
            actor = actor,
            now = clock.instant(),
        ).apply { describeWork(command.work) }
        val saved = partners.save(partner)
        audit.record(actor, "PARTNER_REGISTERED", AGGREGATE, saved.id, mapOf("source" to saved.source.name))
        log.info("Partner {} registered by staff", saved.id)
        return RegistrationOutcome(saved, created = true)
    }

    /**
     * Public self-registration. Returns a receipt id in every case and never reveals whether
     * the registry code already exists (prevents enumeration through the public endpoint).
     */
    fun selfRegister(command: SelfRegistrationCommand): UUID {
        if (!command.privacyNoticeAccepted) {
            throw InvalidInputException("privacyNoticeAccepted", "The privacy notice must be accepted")
        }
        val code = RegistryCode.of(command.registryCode)
        val existing = partners.findByRegistryCode(code)
        if (existing != null) {
            audit.record(Actor.PUBLIC_REGISTRATION, "PARTNER_SELF_REGISTRATION_DUPLICATE", AGGREGATE, existing.id)
            log.info("Self-registration for an existing partner {} recorded for review", existing.id)
            return ids.newId()
        }
        val partner = Partner.selfRegister(
            id = ids.newId(),
            registryCode = code,
            name = command.name,
            contact = command.contact.toContact(),
            tluContactEmail = command.tluContactEmail?.let { EmailAddress.of(it, "tluContactEmail") },
            proposedWorkers = command.proposedWorkers.map {
                ProposedWorker(
                    ids.newId(), PersonName(it.firstName, it.lastName), EmailAddress.of(it.email),
                    it.workDescription?.trim()?.take(500), ValidityPeriod(it.validFrom, it.validUntil), it.suggestedRole,
                )
            },
            privacyNoticeVersion = privacyNoticeVersion,
            now = clock.instant(),
        ).apply { describeWork(command.work) }
        val saved = partners.save(partner)
        audit.record(
            Actor.PUBLIC_REGISTRATION, "PARTNER_SELF_REGISTERED", AGGREGATE, saved.id,
            mapOf("privacyNoticeVersion" to privacyNoticeVersion, "proposedWorkers" to saved.proposedWorkers.size.toString()),
        )
        log.info("Partner {} self-registered, pending approval", saved.id)
        return saved.id
    }

    fun approve(id: UUID, actor: Actor): Partner {
        val partner = load(id)
        partner.approve(actor, clock.instant())
        val saved = partners.save(partner)
        audit.record(actor, "PARTNER_APPROVED", AGGREGATE, id)
        return saved
    }

    fun reject(id: UUID, reason: String, actor: Actor): Partner {
        val partner = load(id)
        partner.reject(actor, reason, clock.instant())
        val saved = partners.save(partner)
        audit.record(actor, "PARTNER_REJECTED", AGGREGATE, id)
        return saved
    }

    fun addContact(id: UUID, contact: ContactInput, actor: Actor): Partner {
        val partner = load(id)
        partner.addContact(contact.toContact())
        val saved = partners.save(partner)
        audit.record(actor, "PARTNER_CONTACT_ADDED", AGGREGATE, id)
        return saved
    }

    @Transactional(readOnly = true)
    fun get(id: UUID): Partner = load(id)

    @Transactional(readOnly = true)
    fun search(query: String?, status: PartnerStatus?, page: PageRequest): Page<Partner> =
        partners.search(query?.trim()?.takeIf { it.isNotEmpty() }, status, page)

    private fun load(id: UUID) = partners.findById(id) ?: throw NotFoundException("Partner")

    private fun ContactInput.toContact() =
        ContactPerson(ids.newId(), PersonName(firstName, lastName), EmailAddress.of(email), phone?.trim()?.ifEmpty { null })

    /** Retention: personal data of rejected registrations is removed after the retention period. */
    fun anonymiseRejectedBefore(cutoff: java.time.Instant): Int {
        val changed = partners.anonymiseRejectedBefore(cutoff)
        if (changed > 0) log.info("Anonymised {} contact rows of rejected partners", changed)
        return changed
    }

    companion object {
        const val AGGREGATE = "Partner"
    }
}
