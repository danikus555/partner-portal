package ee.tlu.partnerservice.accountsync.adapter.persistence

import ee.tlu.partnerservice.accountsync.application.AccountSyncRepository
import ee.tlu.partnerservice.accountsync.domain.AccountSync
import ee.tlu.partnerservice.accountsync.domain.AccountSyncStatus
import ee.tlu.partnerservice.accountsync.domain.ReportedAccountStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "account_sync")
class AccountSyncEntity(
    @Id var id: UUID,
    var personId: UUID,
    @Enumerated(EnumType.STRING) var status: AccountSyncStatus,
    var attempts: Int,
    var nextAttemptAt: Instant,
    var lastError: String?,
    var createdAt: Instant,
    var sentAt: Instant?,
    @Enumerated(EnumType.STRING) var accountStatus: ReportedAccountStatus?,
    var accountName: String?,
    @Version var version: Long? = null,
)

interface AccountSyncJpaRepository : JpaRepository<AccountSyncEntity, UUID> {
    fun findFirstByPersonIdAndStatus(personId: UUID, status: AccountSyncStatus): AccountSyncEntity?
    fun findFirstByPersonIdAndStatusOrderBySentAtDescCreatedAtDesc(personId: UUID, status: AccountSyncStatus): AccountSyncEntity?

    @Query(
        nativeQuery = true,
        value = """select * from account_sync where status = 'PENDING' and next_attempt_at <= :now
                   order by created_at limit :limit for update skip locked""",
    )
    fun lockDue(@Param("now") now: Instant, @Param("limit") limit: Int): List<AccountSyncEntity>
}

@Component
class AccountSyncPersistenceAdapter(private val jpa: AccountSyncJpaRepository, private val clock: java.time.Clock) : AccountSyncRepository {
    override fun findPending(personId: UUID) = jpa.findFirstByPersonIdAndStatus(personId, AccountSyncStatus.PENDING)?.toDomain()

    override fun findLatestSent(personId: UUID) =
        jpa.findFirstByPersonIdAndStatusOrderBySentAtDescCreatedAtDesc(personId, AccountSyncStatus.SENT)?.toDomain()

    override fun lockDue(limit: Int) = jpa.lockDue(clock.instant(), limit).map { it.toDomain() }

    override fun save(sync: AccountSync): AccountSync {
        val entity = jpa.findById(sync.id).orElseGet {
            AccountSyncEntity(sync.id, sync.personId, sync.status, 0, sync.nextAttemptAt, null, sync.createdAt, null, null, null)
        }
        entity.status = sync.status
        entity.attempts = sync.attempts
        entity.nextAttemptAt = sync.nextAttemptAt
        entity.lastError = sync.lastError
        entity.sentAt = sync.sentAt
        entity.accountStatus = sync.accountStatus
        entity.accountName = sync.accountName
        return jpa.saveAndFlush(entity).toDomain()
    }

    private fun AccountSyncEntity.toDomain() = AccountSync.restore(
        id, personId, status, attempts, nextAttemptAt, lastError, createdAt, sentAt, accountStatus, accountName, version ?: 0,
    )
}
