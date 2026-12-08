package ee.tlu.partnerservice.agreement.domain

import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.ValidityPeriod
import ee.tlu.platform.kernel.input
import ee.tlu.platform.kernel.rule
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

enum class AgreementStatus { PENDING_APPROVAL, APPROVED, EXPIRED, TERMINATED }

/**
 * SERVICE: work such as electricity, cleaning or a café (a named account at most, no roles or systems).
 * COOPERATION: teaching and development (lectures, a system), with Lecturer or Developer roles and systems.
 * OTHER: anything else, described in the agreement's description.
 */
enum class AgreementType { SERVICE, COOPERATION, OTHER }

enum class SourceSystem { PARTNER_PORTAL, WEBDESKTOP }

/** Result of a change, so that the application layer can react (P1.6 renewal). */
data class ValidityChange(val previousUntil: LocalDate, val newUntil: LocalDate) {
    val isExtension get() = newUntil.isAfter(previousUntil)
}

/**
 * Access-relevant agreement (P1.3). Grants nothing until APPROVED.
 * The partner manager creates and approves it (one role does all confirmations).
 */
class Agreement private constructor(
    val id: UUID,
    val partnerId: UUID,
    agreementNumber: String,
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
    description: String? = null,
) {
    /** What the work is, e.g. "Lectures of mathematics", "Cleaning of the Mare building". */
    var description = description?.trim()?.ifEmpty { null }; private set
    var agreementNumber = agreementNumber; private set
    var documentReference = documentReference; private set
    var period = period; private set
    var responsiblePersonId = responsiblePersonId; private set
    var status = status; private set
    var approvedBy = approvedBy; private set
    var approvedAt = approvedAt; private set
    var approvedVersion = approvedVersion; private set
    var terminationReason = terminationReason; private set

    init {
        checkNumber(agreementNumber)
    }

    /** The real number (e.g. from the document register) can replace the generated one while the agreement is open. */
    fun renumber(number: String) {
        rule(status == AgreementStatus.PENDING_APPROVAL || status == AgreementStatus.APPROVED, "AGREEMENT_CLOSED") {
            "A ${status.name.lowercase()} agreement cannot be changed"
        }
        checkNumber(number)
        agreementNumber = number
    }

    private fun checkNumber(number: String) =
        input(Regex("^[A-Za-z0-9/._-]{1,64}$").matches(number), "agreementNumber") { "Use letters, digits and / . _ - only (at most 64)" }

    fun isActiveOn(date: LocalDate) = status == AgreementStatus.APPROVED && period.contains(date)

    fun approve(actor: Actor, now: Instant) {
        rule(status == AgreementStatus.PENDING_APPROVAL, "AGREEMENT_NOT_PENDING") { "Only a pending agreement can be approved" }
        status = AgreementStatus.APPROVED
        approvedBy = actor.id
        approvedAt = now
        approvedVersion = version
    }

    /** Changes details. Moving the end date of an approved agreement is a renewal or a shortening. */
    fun change(newUntil: LocalDate?, newResponsible: String?, newDocumentReference: String?, newDescription: String? = null): ValidityChange? {
        rule(status == AgreementStatus.PENDING_APPROVAL || status == AgreementStatus.APPROVED, "AGREEMENT_CLOSED") {
            "A ${status.name.lowercase()} agreement cannot be changed"
        }
        newResponsible?.let { responsiblePersonId = it }
        newDocumentReference?.let { documentReference = it }
        newDescription?.let { description = it.trim().ifEmpty { null } }
        if (newUntil == null || newUntil == period.validUntil) return null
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
            description: String? = null,
        ) = Agreement(
            id, partnerId, agreementNumber.trim(), sourceSystem, documentReference?.trim()?.ifEmpty { null }, type, period,
            responsiblePersonId, AgreementStatus.PENDING_APPROVAL, actor.id, now, null, null, null, null, 0, description,
        )

        fun restore(
            id: UUID, partnerId: UUID, agreementNumber: String, sourceSystem: SourceSystem, documentReference: String?,
            type: AgreementType, period: ValidityPeriod, responsiblePersonId: String, status: AgreementStatus,
            createdBy: String, createdAt: Instant, approvedBy: String?, approvedAt: Instant?, approvedVersion: Long?,
            terminationReason: String?, version: Long, description: String? = null,
        ) = Agreement(
            id, partnerId, agreementNumber, sourceSystem, documentReference, type, period, responsiblePersonId, status,
            createdBy, createdAt, approvedBy, approvedAt, approvedVersion, terminationReason, version, description,
        )
    }
}
