package ee.tlu.partnerservice.accountsync.application

import ee.tlu.partnerservice.accountsync.domain.AccountSync
import ee.tlu.partnerservice.accountsync.domain.AccountSyncStatus
import ee.tlu.partnerservice.accountsync.domain.ReportedAccountStatus
import ee.tlu.platform.kernel.IdGenerator
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

interface AccountSyncRepository {
    fun findPending(personId: UUID): AccountSync?
    fun findLatestSent(personId: UUID): AccountSync?
    /** Locks due rows (SKIP LOCKED) so that several instances can run the worker. */
    fun lockDue(limit: Int): List<AccountSync>
    fun save(sync: AccountSync): AccountSync
}

/** One relationship of a person as the account service understands it. */
data class RelationshipItem(
    val relationshipId: String,
    val roles: Set<String>,
    val entitlements: Set<String>,
    val validFrom: LocalDate,
    val validUntil: LocalDate,
)

/**
 * Everything the account service receives about one account: names and relationships, no national id.
 * serviceSystem is set for a service account (named after the system, not the person).
 */
data class RelationshipSnapshot(
    val firstName: String,
    val lastName: String,
    val relationships: List<RelationshipItem>,
    val serviceSystem: String? = null,
    /** TEST or LIVE for a service account. */
    val serviceEnvironment: String? = null,
    /** Name of the partner organisation a service account is for. */
    val partnerName: String? = null,
) {
    override fun toString() = "RelationshipSnapshot(relationships=${relationships.size})"
}

/** Reads the current relationships of a person at send time. Null when the person no longer exists. */
fun interface RelationshipSource {
    fun snapshot(personId: UUID): RelationshipSnapshot?
}

data class AccountReply(val accountStatus: ReportedAccountStatus, val accountName: String?)

/** Port to the account service (REST with client credentials in production, a fake in tests). */
fun interface AccountServiceGateway {
    fun putRelationships(personId: UUID, requestId: UUID, stateVersion: Long, snapshot: RelationshipSnapshot): AccountReply
}

data class AccountSyncSettings(val maxAttempts: Int = 8, val retryBaseDelay: Duration = Duration.ofMinutes(1), val batchSize: Int = 20)

/** What the portal knows about a person's account. */
data class AccountView(val status: ReportedAccountStatus, val accountName: String?, val syncPending: Boolean)

/**
 * Keeps the account service informed. Writes happen in the business transaction (outbox),
 * sending happens later in [processDue], so a down account service never blocks an approval.
 */
@Transactional
class AccountSyncService(
    private val syncs: AccountSyncRepository,
    private val source: RelationshipSource,
    private val gateway: AccountServiceGateway,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val settings: AccountSyncSettings,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Queues a sync for the person; an already pending one is reused. */
    fun request(personId: UUID): AccountSync =
        syncs.findPending(personId) ?: syncs.save(AccountSync.request(ids.newId(), personId, clock.instant()))

    @Transactional(readOnly = true)
    fun view(personId: UUID): AccountView {
        val sent = syncs.findLatestSent(personId)
        return AccountView(sent?.accountStatus ?: ReportedAccountStatus.NONE, sent?.accountName, syncs.findPending(personId) != null)
    }

    /** Sends the due rows. One transaction per batch keeps the row locks until the outcome is stored. */
    fun processDue(): Int {
        val due = syncs.lockDue(settings.batchSize)
        due.forEach(::send)
        return due.size
    }

    private fun send(sync: AccountSync) {
        val now = clock.instant()
        try {
            val snapshot = source.snapshot(sync.personId) ?: RelationshipSnapshot("-", "-", emptyList())
            // send time in microseconds: monotonic per person, as one person has at most one pending row
            val stateVersion = now.epochSecond * 1_000_000 + now.nano / 1_000
            val reply = gateway.putRelationships(sync.personId, sync.id, stateVersion, snapshot)
            sync.markSent(reply.accountStatus, reply.accountName, now)
            log.info("Account sync {} sent, account status {}", sync.id, reply.accountStatus)
        } catch (e: Exception) {
            sync.markFailed(e.javaClass.simpleName + ": " + (e.message ?: ""), now, settings.maxAttempts, settings.retryBaseDelay)
            if (sync.status == AccountSyncStatus.DEAD_LETTER) {
                log.warn("Account sync {} moved to dead letter after {} attempts", sync.id, sync.attempts)
            } else {
                log.info("Account sync {} failed (attempt {}), retry at {}", sync.id, sync.attempts, sync.nextAttemptAt)
            }
        }
        syncs.save(sync)
    }
}
