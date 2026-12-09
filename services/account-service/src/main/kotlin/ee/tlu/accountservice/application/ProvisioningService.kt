package ee.tlu.accountservice.application

import ee.tlu.platform.logging.AuditLog
import ee.tlu.accountservice.domain.JobStatus
import ee.tlu.accountservice.domain.ProvisioningAction
import ee.tlu.accountservice.domain.ProvisioningJob
import ee.tlu.platform.kernel.NotFoundException
import ee.tlu.platform.kernel.PageRequest
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** The minimum a directory needs to create or change an account. */
data class DirectoryCommand(
    val jobId: UUID,
    val action: ProvisioningAction,
    val accountName: String,
    val firstName: String,
    val lastName: String,
    val enabled: Boolean,
    val activationAt: Instant?,
    val roles: Set<String>,
    val entitlements: Set<String>,
) {
    override fun toString() = "DirectoryCommand(jobId=$jobId, action=$action, enabled=$enabled)"
}

/** The account is not in the directory (e.g. a development Keycloak was reset); it can be created again. */
class DirectoryAccountMissing(accountName: String) : RuntimeException("The account $accountName is not in the directory")

/** Port to AD DS (LDAPS) or Microsoft Graph. Must be idempotent per job id. */
interface DirectoryGateway {
    val target: String
    fun apply(command: DirectoryCommand)

    /** Whether [setInitialPassword] works with this directory. */
    val setsPasswords: Boolean get() = false

    /**
     * Sets a one-time password that must be changed at the first sign-in
     * (AD: pwdLastSet=0, Entra: forceChangePasswordNextSignIn, Keycloak: temporary).
     * The password is never stored or logged by the caller or the adapter.
     */
    fun setInitialPassword(accountName: String, password: CharArray): Unit =
        throw UnsupportedOperationException("The $target directory cannot set passwords")
}

data class WorkerSettings(val maxAttempts: Int = 8, val retryBaseDelay: Duration = Duration.ofMinutes(1), val batchSize: Int = 20)

@Transactional
class ProvisioningService(
    private val jobs: ProvisioningJobRepository,
    private val accounts: AccountRepository,
    private val directory: DirectoryGateway,
    private val clock: Clock,
    private val settings: WorkerSettings,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun processDue(): Int {
        val due = jobs.lockDue(settings.batchSize)
        due.forEach(::apply)
        return due.size
    }

    @Transactional(readOnly = true)
    fun get(id: UUID) = jobs.findById(id) ?: throw NotFoundException("Provisioning job")

    @Transactional(readOnly = true)
    fun list(status: JobStatus?, page: PageRequest) = jobs.list(status, page)

    @Transactional(readOnly = true)
    fun accountName(job: ProvisioningJob) = accounts.findById(job.accountId)?.accountName

    fun retry(id: UUID): ProvisioningJob {
        val job = get(id)
        job.retry(clock.instant())
        log.info("Provisioning job {} re-queued by a person", id)
        return jobs.save(job)
    }

    private fun apply(job: ProvisioningJob) {
        val now = clock.instant()
        try {
            val account = accounts.findById(job.accountId) ?: error("Account not found")
            directory.apply(
                DirectoryCommand(
                    job.id, job.action, account.accountName ?: error("Account has no name"), account.firstName, account.lastName,
                    job.desiredEnabled, job.activationAt, job.roles, job.entitlements,
                ),
            )
            job.confirm(now)
            log.info("Provisioning job {} confirmed by {}", job.id, directory.target)
            AuditLog.record(
                "ACCOUNT_${job.action}", "system", "Account", account.id.toString(),
                mapOf("job" to job.id.toString(), "target" to directory.target, "status" to (if (job.desiredEnabled) "ENABLED" else "DISABLED")),
            )
        } catch (e: Exception) {
            job.fail(e.javaClass.simpleName + ": " + (e.message ?: ""), now, settings.maxAttempts, settings.retryBaseDelay)
            if (job.status == JobStatus.DEAD_LETTER) {
                log.error("Provisioning job {} failed for good after {} attempts: {}", job.id, job.attempts, e.javaClass.simpleName)
            } else {
                log.warn("Provisioning job {} failed (attempt {}), status {}", job.id, job.attempts, job.status)
            }
        }
        jobs.save(job)
    }
}
