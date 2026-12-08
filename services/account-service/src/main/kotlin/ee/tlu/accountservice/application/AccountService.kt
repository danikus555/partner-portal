package ee.tlu.accountservice.application

import ee.tlu.accountservice.domain.Account
import ee.tlu.accountservice.domain.AccountNameTemplate
import ee.tlu.accountservice.domain.ServiceAccountNameTemplate
import ee.tlu.accountservice.domain.PortalEnvironment
import ee.tlu.accountservice.domain.AccountStatus
import ee.tlu.accountservice.domain.DesiredState
import ee.tlu.accountservice.domain.ProvisioningAction
import ee.tlu.accountservice.domain.JobStatus
import ee.tlu.accountservice.domain.Moment
import ee.tlu.accountservice.domain.ProvisioningJob
import ee.tlu.accountservice.domain.ProvisioningPlanner
import ee.tlu.accountservice.domain.Relationship
import ee.tlu.accountservice.domain.SourceSystem
import ee.tlu.platform.kernel.IdGenerator
import ee.tlu.platform.kernel.InvalidInputException
import ee.tlu.platform.kernel.NotFoundException
import ee.tlu.platform.kernel.Page
import ee.tlu.platform.kernel.PageRequest
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

interface AccountRepository {
    fun find(source: SourceSystem, sourcePersonId: String): Account?
    fun findById(id: UUID): Account?
    fun list(status: AccountStatus?, page: PageRequest): Page<Account>
    /** Accounts that a date can change: PLANNED (a start comes) and ACTIVE (an end comes). */
    fun findToReconcile(): List<Account>
    fun findInactiveSince(onOrBefore: LocalDate): List<Account>
    fun isNameTaken(name: String): Boolean
    fun save(account: Account): Account
}

interface ProvisioningJobRepository {
    fun findById(id: UUID): ProvisioningJob?
    fun list(status: JobStatus?, page: PageRequest): Page<ProvisioningJob>
    fun lockDue(limit: Int): List<ProvisioningJob>
    fun save(job: ProvisioningJob): ProvisioningJob
}

/** Account lifecycle settings (account.lifecycle.*). */
data class LifecycleSettings(
    val zone: ZoneId = ZoneId.of("Europe/Tallinn"),
    /** Accounts of starting relationships are enabled at this time on the start date. */
    val activationTime: LocalTime = LocalTime.of(5, 0),
    /** Accounts of ending relationships are disabled at this time on the end date. */
    val closingTime: LocalTime = LocalTime.of(23, 59),
    /** An inactive account is deleted after this period. */
    val accountRetention: Duration = Duration.ofDays(90),
    /** Directory target name recorded on the jobs, e.g. LOGGING, AD_DS, ENTRA. */
    val target: String = "LOGGING",
)

/** Turns "now" into the days that have been activated and closed. */
class AccountClock(private val clock: Clock, private val settings: LifecycleSettings) {
    fun now(): Moment {
        val local = LocalDateTime.ofInstant(clock.instant(), settings.zone)
        val today = local.toLocalDate()
        val activated = if (local.toLocalTime() >= settings.activationTime) today else today.minusDays(1)
        val closed = if (local.toLocalTime() >= settings.closingTime) today else today.minusDays(1)
        return Moment(activated, closed)
    }

    fun today(): LocalDate = LocalDate.ofInstant(clock.instant(), settings.zone)

    /** The next activation instant for a relationship starting on [date]. */
    fun activationAt(date: LocalDate) = date.atTime(settings.activationTime).atZone(settings.zone).toInstant()
}

data class RelationshipSetCommand(
    val requestId: UUID,
    val stateVersion: Long,
    val firstName: String,
    val lastName: String,
    val relationships: List<Relationship>,
    /** A service account for this system (e.g. "moodle") instead of the person's own account. */
    val serviceSystem: String? = null,
    /** TEST or LIVE system environment of a service account; null uses the portal's environment. */
    val serviceEnvironment: PortalEnvironment? = null,
    /** Name of the partner organisation a service account is for; it goes into the account name. */
    val partnerName: String? = null,
) {
    override fun toString() = "RelationshipSetCommand(requestId=$requestId, stateVersion=$stateVersion, relationships=${relationships.size})"
}

data class UpdateResult(val accepted: Boolean, val account: Account, val job: ProvisioningJob?)

data class ReconcileReport(val checked: Int, val jobs: Int, val deleted: Int)

/**
 * The account lifecycle. Sources say which relationships a person has; this service decides
 * the account state and queues the directory change. Called by the API and by the daily runs.
 */
@Transactional
class AccountService(
    private val accounts: AccountRepository,
    private val jobs: ProvisioningJobRepository,
    private val names: AccountNameTemplate,
    private val serviceNames: ServiceAccountNameTemplate,
    private val time: AccountClock,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val settings: LifecycleSettings,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun putRelationships(source: SourceSystem, sourcePersonId: String, command: RelationshipSetCommand): UpdateResult {
        if (command.firstName.isBlank() || command.lastName.isBlank()) throw InvalidInputException("firstName", "Names are required")
        val account = accounts.find(source, sourcePersonId)
            ?: accounts.save(Account.open(ids.newId(), source, sourcePersonId, time.today(), clock.instant()))
        if (!account.replaceRelationships(command.stateVersion, command.firstName, command.lastName, command.relationships, command.serviceSystem, command.serviceEnvironment, command.partnerName)) {
            log.info("Ignored stale update {} for account {}", command.requestId, account.id)
            return UpdateResult(false, account, null)
        }
        val job = reconcile(account, command.requestId)
        val saved = accounts.save(account)
        log.info("Relationships of account {} replaced ({}), status {}", saved.id, command.relationships.size, saved.status)
        return UpdateResult(true, saved, job)
    }

    /** The 05:00 and 23:59 runs: switch accounts on and off as relationship dates are reached. */
    fun reconcileAll(): ReconcileReport {
        var count = 0
        val candidates = accounts.findToReconcile()
        candidates.forEach { account ->
            val before = account.status
            val job = reconcile(account, null)
            if (job != null) count++
            if (job != null || account.status != before) accounts.save(account)
        }
        val deleted = deleteExpired()
        val report = ReconcileReport(candidates.size, count, deleted)
        log.info("Account reconciliation finished: {}", report)
        return report
    }

    @Transactional(readOnly = true)
    fun get(source: SourceSystem, sourcePersonId: String) = accounts.find(source, sourcePersonId) ?: throw NotFoundException("Account")

    @Transactional(readOnly = true)
    fun list(status: AccountStatus?, page: PageRequest) = accounts.list(status, page)

    @Transactional(readOnly = true)
    fun nextActivation(account: Account) = account.desired(time.now()).nextStart?.let(time::activationAt)

    /** GDPR: inactive accounts are deleted from the directory after the retention period. */
    private fun deleteExpired(): Int {
        val cutoff = time.today().minusDays(settings.accountRetention.toDays())
        val due = accounts.findInactiveSince(cutoff)
        due.forEach { account ->
            val state = DesiredState(AccountStatus.DELETED, emptySet(), emptySet(), null)
            jobs.save(ProvisioningJob.create(ids.newId(), account.id, ProvisioningAction.DELETE_ACCOUNT, settings.target, state, null, clock.instant()))
            account.markDeleted(time.today())
            accounts.save(account)
        }
        return due.size
    }

    private fun reconcile(account: Account, requestId: UUID?): ProvisioningJob? {
        val desired = account.desired(time.now())
        val action = ProvisioningPlanner.plan(account.status, account.appliedRoles to account.appliedEntitlements, desired)
        if (action == null) {
            account.applied(desired, time.today())
            return null
        }
        if (account.accountName == null) {
            val system = account.serviceSystem
            account.assignName(
                if (system != null) serviceNames.nameFor(system, accounts::isNameTaken, account.serviceEnvironment, account.servicePartner)
                else names.nameFor(account.firstName, account.lastName, accounts::isNameTaken),
            )
        }
        val activationAt = if (desired.status == AccountStatus.PLANNED) desired.nextStart?.let(time::activationAt) else null
        val job = jobs.save(ProvisioningJob.create(requestId ?: ids.newId(), account.id, action, settings.target, desired, activationAt, clock.instant()))
        account.applied(desired, time.today())
        log.info("Provisioning job {} queued: {} for account {}", job.id, action, account.id)
        return job
    }
}
