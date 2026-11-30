package ee.tlu.partnerservice.provisioning.application

import ee.tlu.partnerservice.provisioning.domain.AccountStatus
import ee.tlu.partnerservice.provisioning.domain.DesiredAccess
import ee.tlu.partnerservice.provisioning.domain.DirectoryAccount
import ee.tlu.partnerservice.provisioning.domain.JobStatus
import ee.tlu.partnerservice.provisioning.domain.ProvisioningJob
import ee.tlu.partnerservice.provisioning.domain.ProvisioningPlanner
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.partnerservice.shared.application.IdGenerator
import ee.tlu.partnerservice.shared.application.Page
import ee.tlu.partnerservice.shared.application.PageRequest
import ee.tlu.partnerservice.shared.domain.Actor
import ee.tlu.partnerservice.shared.domain.NotFoundException
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

data class ProvisioningSettings(
    val activationTime: LocalTime,
    val zone: ZoneId,
    val maxAttempts: Int,
    val retryBaseDelay: Duration,
    val accountRetention: Duration,
    val batchSize: Int,
)

/**
 * Provisioning module facade: turns desired access into outbox jobs and processes them.
 * Other modules use only [synchronise], [deleteAccount], [accountsDueForDeletion] and [accountStatus].
 */
@Transactional
class ProvisioningService(
    private val jobs: ProvisioningJobRepository,
    private val accounts: DirectoryAccountRepository,
    private val directory: DirectoryGateway,
    private val holders: AccountHolderLookup,
    private val audit: AuditTrail,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val settings: ProvisioningSettings,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Enqueues the command that moves the person's account towards [desired]. Returns the job, or null if nothing changes. */
    fun synchronise(desired: DesiredAccess, actor: Actor): ProvisioningJob? {
        val today = LocalDate.now(clock)
        val account = accounts.find(desired.personId) ?: DirectoryAccount.new(desired.personId, today)
        val change = ProvisioningPlanner.plan(account.status, desired) { date ->
            date.atTime(settings.activationTime).atZone(settings.zone).toInstant()
        } ?: return null
        val job = jobs.save(ProvisioningJob.create(ids.newId(), desired.personId, change, directory.target, desired, clock.instant()))
        account.moveTo(change.resultingStatus, today)
        accounts.save(account)
        audit.record(
            actor, "PROVISIONING_REQUESTED", AGGREGATE, job.id,
            mapOf("personId" to "${desired.personId}", "action" to change.action.name, "accountStatus" to change.resultingStatus.name),
        )
        log.info("Provisioning job {} queued: {} for person {}", job.id, change.action, desired.personId)
        return job
    }

    @Transactional(readOnly = true)
    fun accountsDueForDeletion(today: LocalDate): List<UUID> =
        accounts.findInactiveSince(today.minusDays(settings.accountRetention.toDays()))
            .filter { it.isDueForDeletion(today, settings.accountRetention) }
            .map { it.personId }

    fun deleteAccount(personId: UUID): ProvisioningJob {
        val account = accounts.find(personId) ?: throw NotFoundException("Directory account")
        val job = jobs.save(ProvisioningJob.delete(ids.newId(), personId, directory.target, clock.instant()))
        account.moveTo(AccountStatus.DELETED, LocalDate.now(clock))
        accounts.save(account)
        audit.record(Actor.SYSTEM, "PROVISIONING_REQUESTED", AGGREGATE, job.id, mapOf("personId" to "$personId", "action" to job.action.name))
        return job
    }

    @Transactional(readOnly = true)
    fun accountStatus(personId: UUID): AccountStatus = accounts.find(personId)?.status ?: AccountStatus.NONE

    /**
     * Worker step: processes due jobs in one transaction with row locks (SKIP LOCKED).
     * Directory calls are idempotent, so a crash after the call but before commit only causes a repeat.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun processDueJobs(): Int {
        val due = jobs.lockDue(clock.instant(), settings.batchSize)
        due.forEach { job ->
            try {
                val holder = holders.find(job.personId)
                directory.apply(
                    DirectoryCommand(
                        job.id, job.personId, job.action, job.desiredEnabled, job.activationAt, job.roles, job.entitlements,
                        holder?.firstName, holder?.lastName, holder?.email,
                    ),
                )
                job.confirm(clock.instant())
                audit.record(Actor.SYSTEM, "PROVISIONING_CONFIRMED", AGGREGATE, job.id, mapOf("target" to job.target))
            } catch (e: Exception) {
                job.fail(e.javaClass.simpleName + ": " + (e.message ?: ""), clock.instant(), settings.maxAttempts, settings.retryBaseDelay)
                log.warn("Provisioning job {} failed (attempt {}), status {}", job.id, job.attempts, job.status)
                if (job.status == JobStatus.DEAD_LETTER) {
                    audit.record(Actor.SYSTEM, "PROVISIONING_DEAD_LETTER", AGGREGATE, job.id)
                }
            }
            jobs.save(job)
        }
        return due.size
    }

    fun retry(jobId: UUID, actor: Actor): ProvisioningJob {
        val job = load(jobId)
        job.retry(clock.instant())
        audit.record(actor, "PROVISIONING_RETRY", AGGREGATE, jobId)
        return jobs.save(job)
    }

    @Transactional(readOnly = true)
    fun get(jobId: UUID) = load(jobId)

    @Transactional(readOnly = true)
    fun list(status: JobStatus?, page: PageRequest): Page<ProvisioningJob> = jobs.list(status, page)

    private fun load(id: UUID) = jobs.findById(id) ?: throw NotFoundException("Provisioning job")

    companion object {
        const val AGGREGATE = "ProvisioningJob"
    }
}
