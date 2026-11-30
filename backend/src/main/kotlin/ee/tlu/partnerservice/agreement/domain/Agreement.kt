package ee.tlu.partnerservice.agreement.domain

import ee.tlu.partnerservice.shared.domain.Actor
import ee.tlu.partnerservice.shared.domain.ForbiddenActionException
import ee.tlu.partnerservice.shared.domain.ValidityPeriod
import ee.tlu.partnerservice.shared.domain.input
import ee.tlu.partnerservice.shared.domain.rule
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

enum class AgreementStatus { PENDING_APPROVAL, APPROVED, EXPIRED, TERMINATED }

enum class AgreementType { SERVICE, TEACHING, COOPERATION, OTHER }

enum class SourceSystem { PARTNER_PORTAL, WEBDESKTOP }

/** Result of a change, so that the application layer can react (P1.6 renewal). */
data class ValidityChange(val previousUntil: LocalDate, val newUntil: LocalDate) {
    val isExtension get() = newUntil.isAfter(previousUntil)
}

/**
 * Access-relevant agreement (P1.3). Grants nothing until APPROVED.
 * Approval follows the four-eyes principle: the creator cannot approve.
 */
class Agreement private constructor(
    val id: UUID,
    val partnerId: UUID,
    val agreementNumber: String,
    val sourceSystem: SourceSystem,
    documentReference: String?,
    val type: AgreementType,
    period: ValidityPeriod,
    responsiblePersonId: String,
    status: AgreementStatus,
    val createdBy: String,
    val createdAt: Instant,
    approvedBy: String?,
    approvedAt: Instant?,
    approvedVersion: Long?,
    terminationReason: String?,
    val version: Long,
) {
    var documentReference = documentReference; private set
    var period = period; private set
    var responsiblePersonId = responsiblePersonId; private set
    var status = status; private set
    var approvedBy = approvedBy; private set
    var approvedAt = approvedAt; private set
    var approvedVersion = approvedVersion; private set
    var terminationReason = terminationReason; private set

    init {
        input(Regex("^[A-Za-z0-9/._-]{1,64}$").matches(agreementNumber), "agreementNumber") { "Invalid agreement number" }
    }

    fun isActiveOn(date: LocalDate) = status == AgreementStatus.APPROVED && period.contains(date)

    fun approve(actor: Actor, now: Instant) {
        rule(status == AgreementStatus.PENDING_APPROVAL, "AGREEMENT_NOT_PENDING") { "Only a pending agreement can be approved" }
        if (actor.id == createdBy) throw ForbiddenActionException("The creator of an agreement cannot approve it")
        status = AgreementStatus.APPROVED
        approvedBy = actor.id
        approvedAt = now
        approvedVersion = version
    }

    /**
     * Changes details. Moving the end date of an approved agreement is a renewal or a
     * shortening and must be done by an approver (checked by the caller's role).
     */
    fun change(newUntil: LocalDate?, newResponsible: String?, newDocumentReference: String?, actorIsApprover: Boolean): ValidityChange? {
        rule(status == AgreementStatus.PENDING_APPROVAL || status == AgreementStatus.APPROVED, "AGREEMENT_CLOSED") {
            "A ${status.name.lowercase()} agreement cannot be changed"
        }
        newResponsible?.let { responsiblePersonId = it }
        newDocumentReference?.let { documentReference = it }
        if (newUntil == null || newUntil == period.validUntil) return null
        if (status == AgreementStatus.APPROVED && !actorIsApprover) {
            throw ForbiddenActionException("Only an access approver can change the validity of an approved agreement")
        }
        val previous = period.validUntil
        period = period.withUntil(newUntil)
        return ValidityChange(previous, newUntil)
    }

    fun terminate(reason: String, today: LocalDate) {
        rule(status == AgreementStatus.APPROVED || status == AgreementStatus.PENDING_APPROVAL, "AGREEMENT_CLOSED") {
            "Only a pending or approved agreement can be terminated"
        }
        input(reason.isNotBlank(), "reason") { "Reason is required" }
        status = AgreementStatus.TERMINATED
        terminationReason = reason.trim()
        if (period.validUntil.isAfter(today)) {
            period = ValidityPeriod(minOf(period.validFrom, today), today)
        }
    }

    /** P1.6: called by the daily lifecycle run. Returns true if the agreement expired now. */
    fun expireIfEnded(today: LocalDate): Boolean {
        if (status != AgreementStatus.APPROVED || !period.endedBefore(today)) return false
        status = AgreementStatus.EXPIRED
        return true
    }

    override fun toString() = "Agreement(id=$id, partnerId=$partnerId, status=$status)"

    companion object {
        fun create(
            id: UUID, partnerId: UUID, agreementNumber: String, sourceSystem: SourceSystem, documentReference: String?,
            type: AgreementType, period: ValidityPeriod, responsiblePersonId: String, actor: Actor, now: Instant,
        ) = Agreement(
            id, partnerId, agreementNumber.trim(), sourceSystem, documentReference?.trim()?.ifEmpty { null }, type, period,
            responsiblePersonId, AgreementStatus.PENDING_APPROVAL, actor.id, now, null, null, null, null, 0,
        )

        fun restore(
            id: UUID, partnerId: UUID, agreementNumber: String, sourceSystem: SourceSystem, documentReference: String?,
            type: AgreementType, period: ValidityPeriod, responsiblePersonId: String, status: AgreementStatus,
            createdBy: String, createdAt: Instant, approvedBy: String?, approvedAt: Instant?, approvedVersion: Long?,
            terminationReason: String?, version: Long,
        ) = Agreement(
            id, partnerId, agreementNumber, sourceSystem, documentReference, type, period, responsiblePersonId, status,
            createdBy, createdAt, approvedBy, approvedAt, approvedVersion, terminationReason, version,
        )
    }
}
