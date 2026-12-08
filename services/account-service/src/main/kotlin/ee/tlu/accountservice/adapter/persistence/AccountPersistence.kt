package ee.tlu.accountservice.adapter.persistence

import ee.tlu.accountservice.application.AccountRepository
import ee.tlu.accountservice.application.ProvisioningJobRepository
import ee.tlu.accountservice.domain.Account
import ee.tlu.accountservice.domain.PortalEnvironment
import ee.tlu.accountservice.domain.AccountRole
import ee.tlu.accountservice.domain.AccountStatus
import ee.tlu.accountservice.domain.JobStatus
import ee.tlu.accountservice.domain.ProvisioningAction
import ee.tlu.accountservice.domain.ProvisioningJob
import ee.tlu.accountservice.domain.Relationship
import ee.tlu.accountservice.domain.SourceSystem
import ee.tlu.platform.kernel.Page
import ee.tlu.platform.kernel.PageRequest
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

private fun Set<String>.joined() = sorted().joinToString(",")
private fun String.split() = if (isBlank()) emptySet() else split(',').toSet()

private fun <T : Any> org.springframework.data.domain.Page<T>.toPage() = Page(content, number, size, totalElements)

private fun PageRequest.toSpring(sort: Sort): Pageable = org.springframework.data.domain.PageRequest.of(page, size, sort)

@Entity
@Table(name = "account")
class AccountEntity(
    @Id var id: UUID,
    @Enumerated(EnumType.STRING) var source: SourceSystem,
    var sourcePersonId: String,
    var firstName: String,
    var lastName: String,
    var accountName: String?,
    var serviceSystem: String? = null,
    @Enumerated(EnumType.STRING) var status: AccountStatus,
    var statusSince: LocalDate,
    var stateVersion: Long,
    /** JSON array of relationships (dates and roles only). */
    @Column(columnDefinition = "text") var relationships: String,
    var appliedRoles: String,
    var appliedEntitlements: String,
    var createdAt: Instant,
    @Version var version: Long? = null,
    @Enumerated(EnumType.STRING) var serviceEnvironment: PortalEnvironment? = null,
    var servicePartner: String? = null,
)

/** Relationship as stored in the JSON column. */
data class RelationshipJson(
    val relationshipId: String = "",
    val roles: List<String> = emptyList(),
    val entitlements: List<String> = emptyList(),
    val validFrom: LocalDate = LocalDate.MIN,
    val validUntil: LocalDate = LocalDate.MIN,
)

interface AccountJpaRepository : JpaRepository<AccountEntity, UUID> {
    fun findBySourceAndSourcePersonId(source: SourceSystem, sourcePersonId: String): AccountEntity?
    fun findByStatus(status: AccountStatus, pageable: Pageable): org.springframework.data.domain.Page<AccountEntity>
    fun findByStatusIn(statuses: Collection<AccountStatus>): List<AccountEntity>
    fun existsByAccountName(accountName: String): Boolean

    @Query("select a from AccountEntity a where a.status = :status and a.statusSince <= :date")
    fun findByStatusSince(@Param("status") status: AccountStatus, @Param("date") date: LocalDate): List<AccountEntity>
}

@Component
class AccountPersistenceAdapter(private val jpa: AccountJpaRepository, private val json: JsonMapper) : AccountRepository {
    override fun find(source: SourceSystem, sourcePersonId: String) = jpa.findBySourceAndSourcePersonId(source, sourcePersonId)?.toDomain()

    override fun findById(id: UUID) = jpa.findById(id).orElse(null)?.toDomain()

    override fun list(status: AccountStatus?, page: PageRequest): Page<Account> {
        val pageable = page.toSpring(Sort.by("createdAt").descending())
        val result = if (status == null) jpa.findAll(pageable) else jpa.findByStatus(status, pageable)
        return result.toPage().map { it.toDomain() }
    }

    override fun findToReconcile() = jpa.findByStatusIn(listOf(AccountStatus.PLANNED, AccountStatus.ACTIVE)).map { it.toDomain() }

    override fun findInactiveSince(onOrBefore: LocalDate) = jpa.findByStatusSince(AccountStatus.INACTIVE, onOrBefore).map { it.toDomain() }

    override fun isNameTaken(name: String) = jpa.existsByAccountName(name)

    override fun save(account: Account): Account {
        val entity = jpa.findById(account.id).orElseGet {
            AccountEntity(
                account.id, account.source, account.sourcePersonId, "", "", null, null, account.status, account.statusSince,
                account.stateVersion, "[]", "", "", account.createdAt,
            )
        }
        entity.apply {
            firstName = account.firstName
            lastName = account.lastName
            accountName = account.accountName
            serviceSystem = account.serviceSystem
            serviceEnvironment = account.serviceEnvironment
            servicePartner = account.servicePartner
            status = account.status
            statusSince = account.statusSince
            stateVersion = account.stateVersion
            relationships = json.writeValueAsString(
                account.relationships.map {
                    RelationshipJson(it.relationshipId, it.roles.map { r -> r.name }.sorted(), it.entitlements.sorted(), it.validFrom, it.validUntil)
                },
            )
            appliedRoles = account.appliedRoles.joined()
            appliedEntitlements = account.appliedEntitlements.joined()
        }
        return jpa.saveAndFlush(entity).toDomain()
    }

    private fun AccountEntity.toDomain() = Account.restore(
        id, source, sourcePersonId, firstName, lastName, accountName, serviceSystem, status, statusSince, stateVersion,
        json.readValue<List<RelationshipJson>>(relationships).map {
            Relationship(it.relationshipId, it.roles.map(AccountRole::valueOf).toSet(), it.entitlements.toSet(), it.validFrom, it.validUntil)
        },
        appliedRoles.split(), appliedEntitlements.split(), createdAt, version ?: 0, serviceEnvironment, servicePartner,
    )
}

@Entity
@Table(name = "provisioning_job")
class ProvisioningJobEntity(
    @Id var id: UUID,
    var accountId: UUID,
    @Enumerated(EnumType.STRING) var action: ProvisioningAction,
    var target: String,
    var desiredEnabled: Boolean,
    var activationAt: Instant?,
    var roles: String,
    var entitlements: String,
    @Enumerated(EnumType.STRING) var status: JobStatus,
    var attempts: Int,
    var nextAttemptAt: Instant,
    var lastError: String?,
    var requestedAt: Instant,
    var confirmedAt: Instant?,
    @Version var version: Long? = null,
)

interface ProvisioningJobJpaRepository : JpaRepository<ProvisioningJobEntity, UUID> {
    fun findByStatus(status: JobStatus, pageable: Pageable): org.springframework.data.domain.Page<ProvisioningJobEntity>

    @Query(
        nativeQuery = true,
        value = """select * from provisioning_job where status in ('PENDING', 'FAILED') and next_attempt_at <= :now
                   order by requested_at limit :limit for update skip locked""",
    )
    fun lockDue(@Param("now") now: Instant, @Param("limit") limit: Int): List<ProvisioningJobEntity>
}

@Component
class ProvisioningJobPersistenceAdapter(private val jpa: ProvisioningJobJpaRepository, private val clock: Clock) : ProvisioningJobRepository {
    override fun findById(id: UUID) = jpa.findById(id).orElse(null)?.toDomain()

    override fun list(status: JobStatus?, page: PageRequest): Page<ProvisioningJob> {
        val pageable = page.toSpring(Sort.by("requestedAt").descending())
        val result = if (status == null) jpa.findAll(pageable) else jpa.findByStatus(status, pageable)
        return result.toPage().map { it.toDomain() }
    }

    override fun lockDue(limit: Int) = jpa.lockDue(clock.instant(), limit).map { it.toDomain() }

    override fun save(job: ProvisioningJob): ProvisioningJob {
        val entity = jpa.findById(job.id).orElseGet {
            ProvisioningJobEntity(
                job.id, job.accountId, job.action, job.target, job.desiredEnabled, job.activationAt, job.roles.joined(),
                job.entitlements.joined(), job.status, 0, job.nextAttemptAt, null, job.requestedAt, null,
            )
        }
        entity.apply {
            status = job.status
            attempts = job.attempts
            nextAttemptAt = job.nextAttemptAt
            lastError = job.lastError
            confirmedAt = job.confirmedAt
        }
        return jpa.saveAndFlush(entity).toDomain()
    }

    private fun ProvisioningJobEntity.toDomain() = ProvisioningJob.restore(
        id, accountId, action, target, desiredEnabled, activationAt, roles.split(), entitlements.split(), status, attempts,
        nextAttemptAt, lastError, requestedAt, confirmedAt, version ?: 0,
    )
}
