package ee.tlu.accountservice.domain

import java.time.Duration
import java.time.Instant
import java.util.UUID

enum class ProvisioningAction { PREPARE_ACCOUNT, ACTIVATE_ACCOUNT, UPDATE_ENTITLEMENTS, DEACTIVATE_ACCOUNT, DELETE_ACCOUNT }

enum class JobStatus { PENDING, CONFIRMED, FAILED, DEAD_LETTER }

/** Decides the directory change between what was applied and what is desired now. Null: nothing to do. */
object ProvisioningPlanner {
    fun plan(current: AccountStatus, applied: Pair<Set<String>, Set<String>>, desired: DesiredState): ProvisioningAction? {
        val accessChanged = applied != (desired.roles to desired.entitlements)
        return when (desired.status) {
            AccountStatus.ACTIVE -> when {
                current != AccountStatus.ACTIVE -> ProvisioningAction.ACTIVATE_ACCOUNT
                accessChanged -> ProvisioningAction.UPDATE_ENTITLEMENTS
                else -> null
            }
            AccountStatus.PLANNED -> when (current) {
                AccountStatus.ACTIVE -> ProvisioningAction.DEACTIVATE_ACCOUNT
                AccountStatus.PLANNED -> null
                else -> ProvisioningAction.PREPARE_ACCOUNT
            }
            AccountStatus.INACTIVE -> if (current == AccountStatus.ACTIVE || current == AccountStatus.PLANNED) ProvisioningAction.DEACTIVATE_ACCOUNT else null
            AccountStatus.DELETED -> if (current != AccountStatus.DELETED) ProvisioningAction.DELETE_ACCOUNT else null
            AccountStatus.NONE -> null
        }
    }
}

/** Transactional outbox of directory changes. The worker reads the account when it applies the job. */
class ProvisioningJob private constructor(
    val id: UUID,
    val accountId: UUID,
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

    fun fail(error: String, now: Instant, maxAttempts: Int, baseDelay: Duration) {
        attempts += 1
        lastError = error.take(500)
        if (attempts >= maxAttempts) {
            status = JobStatus.DEAD_LETTER
        } else {
            status = JobStatus.FAILED
            nextAttemptAt = now.plus(baseDelay.multipliedBy(1L shl (attempts - 1).coerceAtMost(16)))
        }
    }

    /** Controlled retry by a human after the cause was fixed. */
    fun retry(now: Instant) {
        ee.tlu.platform.kernel.rule(status == JobStatus.FAILED || status == JobStatus.DEAD_LETTER, "JOB_NOT_FAILED") {
            "Only a failed or dead-lettered job can be retried"
        }
        status = JobStatus.PENDING
        attempts = 0
        nextAttemptAt = now
    }

    override fun toString() = "ProvisioningJob(id=$id, accountId=$accountId, action=$action, status=$status)"

    companion object {
        fun create(
            id: UUID, accountId: UUID, action: ProvisioningAction, target: String, state: DesiredState, activationAt: Instant?, now: Instant,
        ) = ProvisioningJob(
            id, accountId, action, target, state.status == AccountStatus.ACTIVE, activationAt, state.roles, state.entitlements,
            JobStatus.PENDING, 0, now, null, now, null, 0,
        )

        fun restore(
            id: UUID, accountId: UUID, action: ProvisioningAction, target: String, desiredEnabled: Boolean, activationAt: Instant?,
            roles: Set<String>, entitlements: Set<String>, status: JobStatus, attempts: Int, nextAttemptAt: Instant, lastError: String?,
            requestedAt: Instant, confirmedAt: Instant?, version: Long,
        ) = ProvisioningJob(
            id, accountId, action, target, desiredEnabled, activationAt, roles, entitlements, status, attempts, nextAttemptAt,
            lastError, requestedAt, confirmedAt, version,
        )
    }
}
