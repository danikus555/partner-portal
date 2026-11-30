package ee.tlu.partnerservice.accountsync.domain

import java.time.Duration
import java.time.Instant
import java.util.UUID

enum class AccountSyncStatus { PENDING, SENT, DEAD_LETTER }

/** Account status as the account service last reported it. */
enum class ReportedAccountStatus { NONE, PLANNED, ACTIVE, INACTIVE, DELETED }

/**
 * Outbox row: "send the current relationships of this person to the account service".
 * It carries no personal data; the worker reads the current state when it sends, so several
 * changes before a send collapse into one message.
 */
class AccountSync private constructor(
    val id: UUID,
    val personId: UUID,
    status: AccountSyncStatus,
    attempts: Int,
    nextAttemptAt: Instant,
    lastError: String?,
    val createdAt: Instant,
    sentAt: Instant?,
    accountStatus: ReportedAccountStatus?,
    accountName: String?,
    val version: Long,
) {
    var status = status; private set
    var attempts = attempts; private set
    var nextAttemptAt = nextAttemptAt; private set
    var lastError = lastError; private set
    var sentAt = sentAt; private set
    var accountStatus = accountStatus; private set
    var accountName = accountName; private set

    fun markSent(reportedStatus: ReportedAccountStatus, reportedName: String?, now: Instant) {
        status = AccountSyncStatus.SENT
        sentAt = now
        lastError = null
        accountStatus = reportedStatus
        accountName = reportedName
    }

    /** Exponential back-off; after [maxAttempts] the row is parked for a human. */
    fun markFailed(error: String, now: Instant, maxAttempts: Int, baseDelay: Duration) {
        attempts += 1
        lastError = error.take(500)
        if (attempts >= maxAttempts) {
            status = AccountSyncStatus.DEAD_LETTER
        } else {
            nextAttemptAt = now.plus(baseDelay.multipliedBy(1L shl (attempts - 1).coerceAtMost(16)))
        }
    }

    override fun toString() = "AccountSync(id=$id, personId=$personId, status=$status)"

    companion object {
        fun request(id: UUID, personId: UUID, now: Instant) =
            AccountSync(id, personId, AccountSyncStatus.PENDING, 0, now, null, now, null, null, null, 0)

        fun restore(
            id: UUID, personId: UUID, status: AccountSyncStatus, attempts: Int, nextAttemptAt: Instant, lastError: String?,
            createdAt: Instant, sentAt: Instant?, accountStatus: ReportedAccountStatus?, accountName: String?, version: Long,
        ) = AccountSync(id, personId, status, attempts, nextAttemptAt, lastError, createdAt, sentAt, accountStatus, accountName, version)
    }
}
