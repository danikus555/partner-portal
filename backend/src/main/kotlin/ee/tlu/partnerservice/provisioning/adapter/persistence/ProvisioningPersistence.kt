package ee.tlu.partnerservice.provisioning.adapter.persistence

import ee.tlu.partnerservice.provisioning.application.DirectoryAccountRepository
import ee.tlu.partnerservice.provisioning.application.ProvisioningJobRepository
import ee.tlu.partnerservice.provisioning.domain.AccountStatus
import ee.tlu.partnerservice.provisioning.domain.DirectoryAccount
import ee.tlu.partnerservice.provisioning.domain.JobStatus
import ee.tlu.partnerservice.provisioning.domain.ProvisioningAction
import ee.tlu.partnerservice.provisioning.domain.ProvisioningJob
import ee.tlu.partnerservice.shared.adapter.persistence.StringSetConverter
import ee.tlu.partnerservice.shared.adapter.persistence.toPage
import ee.tlu.partnerservice.shared.adapter.persistence.toSpring
import ee.tlu.partnerservice.shared.application.Page
import ee.tlu.partnerservice.shared.application.PageRequest
import jakarta.persistence.Convert
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Entity
@Table(name = "provisioning_job")
class ProvisioningJobEntity(
    @Id var id: UUID,
    var personId: UUID,
    @Enumerated(EnumType.STRING) var action: ProvisioningAction,
    var target: String,
    var desiredEnabled: Boolean,
    var activationAt: Instant?,
    @Convert(converter = StringSetConverter::class) var roles: Set<String>,
    @Convert(converter = StringSetConverter::class) var entitlements: Set<String>,
    @Enumerated(EnumType.STRING) var status: JobStatus,
    var attempts: Int,
    var nextAttemptAt: Instant,
    var lastError: String?,
    var requestedAt: Instant,
    var confirmedAt: Instant?,
    @Version var version: Long? = null,
)

@Entity
@Table(name = "directory_account")
class DirectoryAccountEntity(
    @Id var personId: UUID,
    @Enumerated(EnumType.STRING) var status: AccountStatus,
    var statusSince: LocalDate,
    @Version var version: Long? = null,
)

interface ProvisioningJobJpaRepository : JpaRepository<ProvisioningJobEntity, UUID> {
    fun findByStatus(status: JobStatus, pageable: org.springframework.data.domain.Pageable): org.springframework.data.domain.Page<ProvisioningJobEntity>

    @Query(
        value = """select * from provisioning_job
                   where status in ('PENDING', 'FAILED') and next_attempt_at <= :now
                   order by next_attempt_at limit :limit
                   for update skip locked""",
        nativeQuery = true,
    )
    fun lockDue(@Param("now") now: Instant, @Param("limit") limit: Int): List<ProvisioningJobEntity>
}

interface DirectoryAccountJpaRepository : JpaRepository<DirectoryAccountEntity, UUID> {
    fun findByStatusAndStatusSinceLessThanEqual(status: AccountStatus, date: LocalDate): List<DirectoryAccountEntity>
}

@Component
class ProvisioningJobPersistenceAdapter(private val jpa: ProvisioningJobJpaRepository) : ProvisioningJobRepository {
    override fun findById(id: UUID) = jpa.findById(id).orElse(null)?.toDomain()

    override fun list(status: JobStatus?, page: PageRequest): Page<ProvisioningJob> {
        val pageable = page.toSpring(Sort.by("requestedAt").descending())
        val result = if (status == null) jpa.findAll(pageable) else jpa.findByStatus(status, pageable)
        return result.toPage().map { it.toDomain() }
    }

    override fun lockDue(now: Instant, limit: Int) = jpa.lockDue(now, limit).map { it.toDomain() }

    override fun save(job: ProvisioningJob): ProvisioningJob {
        val entity = jpa.findById(job.id).orElseGet {
            ProvisioningJobEntity(
                job.id, job.personId, job.action, job.target, job.desiredEnabled, job.activationAt, job.roles, job.entitlements,
                job.status, job.attempts, job.nextAttemptAt, job.lastError, job.requestedAt, job.confirmedAt,
            )
        }
        entity.status = job.status
        entity.attempts = job.attempts
        entity.nextAttemptAt = job.nextAttemptAt
        entity.lastError = job.lastError
        entity.confirmedAt = job.confirmedAt
        return jpa.saveAndFlush(entity).toDomain()
    }

    private fun ProvisioningJobEntity.toDomain() = ProvisioningJob.restore(
        id, personId, action, target, desiredEnabled, activationAt, roles, entitlements, status, attempts, nextAttemptAt,
        lastError, requestedAt, confirmedAt, version ?: 0,
    )
}

@Component
class DirectoryAccountPersistenceAdapter(private val jpa: DirectoryAccountJpaRepository) : DirectoryAccountRepository {
    override fun find(personId: UUID) = jpa.findById(personId).orElse(null)?.toDomain()

    override fun findInactiveSince(onOrBefore: LocalDate) =
        jpa.findByStatusAndStatusSinceLessThanEqual(AccountStatus.INACTIVE, onOrBefore).map { it.toDomain() }

    override fun save(account: DirectoryAccount): DirectoryAccount {
        val entity = jpa.findById(account.personId).orElseGet { DirectoryAccountEntity(account.personId, account.status, account.statusSince) }
        entity.status = account.status
        entity.statusSince = account.statusSince
        return jpa.saveAndFlush(entity).toDomain()
    }

    private fun DirectoryAccountEntity.toDomain() = DirectoryAccount.restore(personId, status, statusSince, version ?: 0)
}
