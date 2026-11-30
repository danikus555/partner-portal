package ee.tlu.partnerservice.provisioning.domain

import ee.tlu.partnerservice.shared.domain.rule
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

enum class ProvisioningAction { PREPARE_ACCOUNT, ACTIVATE_ACCOUNT, UPDATE_ENTITLEMENTS, DEACTIVATE_ACCOUNT, DELETE_ACCOUNT }

enum class JobStatus { PENDING, CONFIRMED, FAILED, DEAD_LETTER }

/** Desired account state, PLANNED = prepared but blocked for sign-in. */
enum class AccountStatus { NONE, PLANNED, ACTIVE, INACTIVE, DELETED }

/**
 * What a person's access should look like, computed from all their relationships.
 * Roles are the sum of the roles of the active relationships; they are derived, never input.
 */
data class DesiredAccess(
    val personId: UUID,
    val roles: Set<String>,
    val entitlements: Set<String>,
    val activeNow: Boolean,
    val nextStart: LocalDate?,
)

data class PlannedChange(
    val action: ProvisioningAction,
    val desiredEnabled: Boolean,
    val activationAt: Instant?,
    val resultingStatus: AccountStatus,
)

/**
 * Decides which directory command brings the account from its current state to the
 * desired one (P1.5, P1.6). The account is deactivated only when no other basis remains.
 */
object ProvisioningPlanner {
    fun plan(current: AccountStatus, desired: DesiredAccess, activationAt: (LocalDate) -> Instant): PlannedChange? = when {
        desired.activeNow && current == AccountStatus.ACTIVE ->
            PlannedChange(ProvisioningAction.UPDATE_ENTITLEMENTS, true, null, AccountStatus.ACTIVE)
        desired.activeNow ->
            PlannedChange(ProvisioningAction.ACTIVATE_ACCOUNT, true, null, AccountStatus.ACTIVE)
        desired.nextStart != null && current == AccountStatus.ACTIVE ->
            PlannedChange(ProvisioningAction.DEACTIVATE_ACCOUNT, false, activationAt(desired.nextStart), AccountStatus.PLANNED)
        desired.nextStart != null ->
            PlannedChange(ProvisioningAction.PREPARE_ACCOUNT, false, activationAt(desired.nextStart), AccountStatus.PLANNED)
        current == AccountStatus.ACTIVE || current == AccountStatus.PLANNED ->
            PlannedChange(ProvisioningAction.DEACTIVATE_ACCOUNT, false, null, AccountStatus.INACTIVE)
        else -> null
    }
}

/** The single account a person has in the directory, as this service intends it to be. */
class DirectoryAccount private constructor(val personId: UUID, status: AccountStatus, statusSince: LocalDate, val version: Long) {
    var status = status; private set
    var statusSince = statusSince; private set

    fun moveTo(newStatus: AccountStatus, today: LocalDate) {
        if (newStatus != status) {
            status = newStatus
            statusSince = today
        }
    }

    /** Accounts are first closed and deleted only 90 days (configurable) after the last end date. */
    fun isDueForDeletion(today: LocalDate, retention: Duration) =
        status == AccountStatus.INACTIVE && !statusSince.plusDays(retention.toDays()).isAfter(today)

    companion object {
        fun new(personId: UUID, today: LocalDate) = DirectoryAccount(personId, AccountStatus.NONE, today, 0)
        fun restore(personId: UUID, status: AccountStatus, statusSince: LocalDate, version: Long) =
            DirectoryAccount(personId, status, statusSince, version)
    }
}

/** Outbox record of a desired directory change. Processed asynchronously by the provisioning worker. */
class ProvisioningJob private constructor(
    val id: UUID,
    val personId: UUID,
    val action: ProvisioningAction,
    val target: String,
    val desiredEnabled: Boolean,
    val activationAt: Instant?,
    val roles: Set<String>,
    val entitlements: Set<String>,
    status: JobStatus,
    attempts: Int,
    nextAttemptAt: Instant,
    lastError: String?,
    val requestedAt: Instant,
    confirmedAt: Instant?,
    val version: Long,
) {
    var status = status; private set
    var attempts = attempts; private set
    var nextAttemptAt = nextAttemptAt; private set
    var lastError = lastError; private set
    var confirmedAt = confirmedAt; private set

    fun confirm(now: Instant) {
        status = JobStatus.CONFIRMED
        confirmedAt = now
        lastError = null
    }

    /** Exponential back-off; after [maxAttempts] the job goes to the dead-letter state for a human. */
    fun fail(error: String, now: Instant, maxAttempts: Int, baseDelay: Duration) {
        attempts += 1
        lastError = error.take(500)
        if (attempts >= maxAttempts) {
            status = JobStatus.DEAD_LETTER
        } else {
            status = JobStatus.FAILED
            nextAttemptAt = now.plus(baseDelay.multipliedBy(1L shl (attempts - 1).coerceAtMost(10)))
        }
    }

    fun retry(now: Instant) {
        rule(status == JobStatus.FAILED || status == JobStatus.DEAD_LETTER, "JOB_NOT_RETRYABLE") { "Only failed jobs can be retried" }
        status = JobStatus.PENDING
        attempts = 0
        nextAttemptAt = now
    }

    override fun toString() = "ProvisioningJob(id=$id, action=$action, status=$status)"

    companion object {
        fun create(id: UUID, personId: UUID, change: PlannedChange, target: String, desired: DesiredAccess, now: Instant) =
            ProvisioningJob(
                id, personId, change.action, target, change.desiredEnabled, change.activationAt,
                if (change.desiredEnabled) desired.roles else emptySet(),
                if (change.desiredEnabled) desired.entitlements else emptySet(),
                JobStatus.PENDING, 0, now, null, now, null, 0,
            )

        fun delete(id: UUID, personId: UUID, target: String, now: Instant) = ProvisioningJob(
            id, personId, ProvisioningAction.DELETE_ACCOUNT, target, false, null, emptySet(), emptySet(),
            JobStatus.PENDING, 0, now, null, now, null, 0,
        )

        fun restore(
            id: UUID, personId: UUID, action: ProvisioningAction, target: String, desiredEnabled: Boolean,
            activationAt: Instant?, roles: Set<String>, entitlements: Set<String>, status: JobStatus, attempts: Int,
            nextAttemptAt: Instant, lastError: String?, requestedAt: Instant, confirmedAt: Instant?, version: Long,
        ) = ProvisioningJob(
            id, personId, action, target, desiredEnabled, activationAt, roles, entitlements, status, attempts,
            nextAttemptAt, lastError, requestedAt, confirmedAt, version,
        )
    }
}
