package ee.tlu.partnerservice.agreement.application

import ee.tlu.partnerservice.agreement.domain.Agreement
import ee.tlu.partnerservice.agreement.domain.AgreementType
import ee.tlu.partnerservice.agreement.domain.SourceSystem
import ee.tlu.partnerservice.partner.application.PartnerService
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.partnerservice.shared.application.DomainEvent
import ee.tlu.partnerservice.shared.application.DomainEventPublisher
import ee.tlu.platform.kernel.IdGenerator
import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.BusinessRuleViolation
import ee.tlu.platform.kernel.NotFoundException
import ee.tlu.platform.kernel.Role
import ee.tlu.platform.kernel.ValidityPeriod
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

interface AgreementRepository {
    fun findById(id: UUID): Agreement?
    fun findByPartner(partnerId: UUID): List<Agreement>
    fun existsByPartnerAndNumber(partnerId: UUID, agreementNumber: String): Boolean
    fun findApprovedEndedBefore(date: LocalDate): List<Agreement>
    fun save(agreement: Agreement): Agreement
}

data class CreateAgreementCommand(
    val partnerId: UUID,
    val agreementNumber: String?,
    val sourceSystem: SourceSystem,
    val documentReference: String?,
    val type: AgreementType,
    val validFrom: LocalDate,
    val validUntil: LocalDate,
    val responsiblePersonId: String?,
    /** What the work is, e.g. "Lectures of mathematics" or "Cleaning". */
    val description: String? = null,
)

data class UpdateAgreementCommand(
    val validUntil: LocalDate?,
    val responsiblePersonId: String?,
    val documentReference: String?,
    val expectedVersion: Long?,
    val agreementNumber: String? = null,
    val description: String? = null,
)

/** Published when an approved agreement's end date is moved (renewal, P1.6). */
data class AgreementValidityChanged(val agreementId: UUID, val previousUntil: LocalDate, val newUntil: LocalDate, val actor: Actor) : DomainEvent

/** Published when an agreement is terminated early; all access under it must end. */
data class AgreementTerminated(val agreementId: UUID, val actor: Actor) : DomainEvent

/** Published by the lifecycle run when an agreement has expired. */
data class AgreementExpired(val agreementId: UUID) : DomainEvent

@Transactional
class AgreementService(
    private val agreements: AgreementRepository,
    private val partners: PartnerService,
    private val events: DomainEventPublisher,
    private val audit: AuditTrail,
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** P1.3: recorded as PENDING_APPROVAL; grants nothing yet. */
    fun create(command: CreateAgreementCommand, actor: Actor): Agreement {
        val partner = partners.get(command.partnerId)
        if (!partner.isActive) throw BusinessRuleViolation("PARTNER_NOT_ACTIVE", "Agreements can only be added to an active partner")
        val number = command.agreementNumber?.trim()?.ifEmpty { null } ?: nextNumber(partner.id)
        if (agreements.existsByPartnerAndNumber(partner.id, number)) {
            throw BusinessRuleViolation("DUPLICATE_AGREEMENT", "The partner already has an agreement with this number")
        }
        val agreement = Agreement.create(
            ids.newId(), partner.id, number, command.sourceSystem, command.documentReference, command.type,
            ValidityPeriod(command.validFrom, command.validUntil), command.responsiblePersonId?.trim()?.ifEmpty { null } ?: actor.id,
            actor, clock.instant(), command.description,
        )
        val saved = agreements.save(agreement)
        audit.record(
            actor, "AGREEMENT_CREATED", AGGREGATE, saved.id,
            mapOf("partnerId" to partner.id.toString(), "validFrom" to "${command.validFrom}", "validUntil" to "${command.validUntil}"),
        )
        log.info("Agreement {} created for partner {}", saved.id, partner.id)
        return saved
    }

    /** AG-<year>-001, AG-<year>-002, ... per partner; the real number can be entered later. */
    private fun nextNumber(partnerId: UUID): String {
        val year = LocalDate.now(clock).year
        var n = agreements.findByPartner(partnerId).size + 1
        while (agreements.existsByPartnerAndNumber(partnerId, "AG-$year-%03d".format(n))) n++
        return "AG-$year-%03d".format(n)
    }

    fun approve(id: UUID, actor: Actor): Agreement {
        val agreement = load(id)
        agreement.approve(actor, clock.instant())
        val saved = agreements.save(agreement)
        audit.record(actor, "AGREEMENT_APPROVED", AGGREGATE, id, mapOf("approvedVersion" to "${agreement.approvedVersion}"))
        log.info("Agreement {} approved", id)
        return saved
    }

    fun update(id: UUID, command: UpdateAgreementCommand, actor: Actor): Agreement {
        val agreement = load(id)
        if (command.expectedVersion != null && command.expectedVersion != agreement.version) {
            throw BusinessRuleViolation("STALE_VERSION", "The agreement was changed by someone else; reload and try again")
        }
        command.agreementNumber?.trim()?.ifEmpty { null }?.takeIf { it != agreement.agreementNumber }?.let { number ->
            if (agreements.existsByPartnerAndNumber(agreement.partnerId, number)) {
                throw BusinessRuleViolation("DUPLICATE_AGREEMENT", "The partner already has an agreement with this number")
            }
            agreement.renumber(number)
        }
        val change = agreement.change(
            command.validUntil, command.responsiblePersonId, command.documentReference, command.description,
        )
        val saved = agreements.save(agreement)
        audit.record(
            actor, "AGREEMENT_UPDATED", AGGREGATE, id,
            buildMap { change?.let { put("previousUntil", "${it.previousUntil}"); put("newUntil", "${it.newUntil}") } },
        )
        if (change != null && saved.status == ee.tlu.partnerservice.agreement.domain.AgreementStatus.APPROVED) {
            events.publish(AgreementValidityChanged(id, change.previousUntil, change.newUntil, actor))
        }
        return saved
    }

    fun terminate(id: UUID, reason: String, actor: Actor): Agreement {
        val agreement = load(id)
        agreement.terminate(reason, LocalDate.now(clock))
        val saved = agreements.save(agreement)
        audit.record(actor, "AGREEMENT_TERMINATED", AGGREGATE, id)
        events.publish(AgreementTerminated(id, actor))
        log.info("Agreement {} terminated", id)
        return saved
    }

    /** Daily lifecycle step. */
    fun expireEnded(today: LocalDate): Int {
        val ended = agreements.findApprovedEndedBefore(today)
        ended.forEach { agreement ->
            if (agreement.expireIfEnded(today)) {
                agreements.save(agreement)
                audit.record(Actor.SYSTEM, "AGREEMENT_EXPIRED", AGGREGATE, agreement.id)
                events.publish(AgreementExpired(agreement.id))
            }
        }
        return ended.size
    }

    @Transactional(readOnly = true)
    fun get(id: UUID): Agreement = load(id)

    @Transactional(readOnly = true)
    fun listByPartner(partnerId: UUID): List<Agreement> {
        partners.get(partnerId)
        return agreements.findByPartner(partnerId)
    }

    private fun load(id: UUID) = agreements.findById(id) ?: throw NotFoundException("Agreement")

    companion object {
        const val AGGREGATE = "Agreement"
    }
}
