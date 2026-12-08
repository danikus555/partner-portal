package ee.tlu.accountservice.application

import ee.tlu.accountservice.domain.Account
import ee.tlu.accountservice.domain.AccountNameTemplate
import ee.tlu.accountservice.domain.PortalEnvironment
import ee.tlu.accountservice.domain.ServiceAccountNameTemplate
import ee.tlu.accountservice.domain.AccountRole
import ee.tlu.accountservice.domain.AccountStatus
import ee.tlu.accountservice.domain.JobStatus
import ee.tlu.accountservice.domain.ProvisioningAction
import ee.tlu.accountservice.domain.ProvisioningJob
import ee.tlu.accountservice.domain.Relationship
import ee.tlu.accountservice.domain.SourceSystem
import ee.tlu.platform.kernel.IdGenerator
import ee.tlu.platform.kernel.Page
import ee.tlu.platform.kernel.PageRequest
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MovableClock(var at: LocalDateTime) : Clock() {
    override fun getZone(): ZoneId = ZONE
    override fun withZone(zone: ZoneId?) = this
    override fun instant(): Instant = at.atZone(ZONE).toInstant()

    companion object {
        val ZONE: ZoneId = ZoneId.of("Europe/Tallinn")
    }
}

class InMemoryAccounts : AccountRepository {
    val items = linkedMapOf<UUID, Account>()
    override fun find(source: SourceSystem, sourcePersonId: String) = items.values.firstOrNull { it.source == source && it.sourcePersonId == sourcePersonId }
    override fun findById(id: UUID) = items[id]
    override fun list(status: AccountStatus?, page: PageRequest) = items.values.filter { status == null || it.status == status }.let { Page(it, 0, it.size, it.size.toLong()) }
    override fun findToReconcile() = items.values.filter { it.status == AccountStatus.PLANNED || it.status == AccountStatus.ACTIVE }
    override fun findInactiveSince(onOrBefore: LocalDate) = items.values.filter { it.status == AccountStatus.INACTIVE && !it.statusSince.isAfter(onOrBefore) }
    override fun isNameTaken(name: String) = items.values.any { it.accountName == name }
    override fun save(account: Account) = account.also { items[it.id] = it }
}

class InMemoryJobs(private val clock: Clock) : ProvisioningJobRepository {
    val items = linkedMapOf<UUID, ProvisioningJob>()
    override fun findById(id: UUID) = items[id]
    override fun list(status: JobStatus?, page: PageRequest) = items.values.filter { status == null || it.status == status }.let { Page(it, 0, it.size, it.size.toLong()) }
    override fun lockDue(limit: Int) = items.values.filter { (it.status == JobStatus.PENDING || it.status == JobStatus.FAILED) && !it.nextAttemptAt.isAfter(clock.instant()) }.take(limit)
    override fun save(job: ProvisioningJob) = job.also { items[it.id] = it }
    fun forAccount(id: UUID) = items.values.filter { it.accountId == id }
}

class RecordingDirectory : DirectoryGateway {
    override val target = "TEST"
    var failWith: Exception? = null
    val commands = mutableListOf<DirectoryCommand>()
    override fun apply(command: DirectoryCommand) {
        failWith?.let { throw it }
        commands += command
    }
}

class AccountServiceTest {
    private val day = LocalDate.of(2026, 12, 14)
    private val clock = MovableClock(day.minusDays(10).atTime(14, 0))
    private val settings = LifecycleSettings(MovableClock.ZONE, target = "TEST", accountRetention = Duration.ofDays(90))
    private val accounts = InMemoryAccounts()
    private val jobs = InMemoryJobs(clock)
    private val directory = RecordingDirectory()
    private val service = AccountService(accounts, jobs, AccountNameTemplate("{firstName}.{lastName}@tlu.ee"),
        ServiceAccountNameTemplate(PortalEnvironment.TEST, "{system}.test.partner@tlu.ee", "{system}.partner@tlu.ee"), AccountClock(clock, settings), clock, IdGenerator.RANDOM, settings)
    private val provisioning = ProvisioningService(jobs, accounts, directory, clock, WorkerSettings(3, Duration.ofMinutes(1), 50))
    private var version = 0L

    private fun put(personId: String, vararg relationships: Relationship, first: String = "Annika", last: String = "Martinson") =
        service.putRelationships(SourceSystem.PARTNER_PORTAL, personId, RelationshipSetCommand(UUID.randomUUID(), ++version, first, last, relationships.toList()))

    private fun rel(id: String, from: LocalDate, until: LocalDate) = Relationship(id, setOf(AccountRole.PARTNER), setOf("APP-WIFI"), from, until)

    private fun at(date: LocalDate, hour: Int, minute: Int = 0) {
        clock.at = date.atTime(hour, minute)
    }

    @Test
    fun `future work prepares a named, disabled account and enables it at 05 00 on the start date`() {
        val result = put("p1", rel("r1", day, day.plusDays(60)))
        assertEquals(AccountStatus.PLANNED, result.account.status)
        assertEquals("annika.martinson@tlu.ee", result.account.accountName)
        val prepare = assertNotNull(result.job)
        assertEquals(ProvisioningAction.PREPARE_ACCOUNT, prepare.action)
        assertEquals(false, prepare.desiredEnabled)
        assertEquals(day.atTime(5, 0).atZone(MovableClock.ZONE).toInstant(), prepare.activationAt)

        at(day, 4, 59)
        service.reconcileAll()
        assertEquals(AccountStatus.PLANNED, accounts.find(SourceSystem.PARTNER_PORTAL, "p1")!!.status)

        at(day, 5, 0)
        service.reconcileAll()
        val account = accounts.find(SourceSystem.PARTNER_PORTAL, "p1")!!
        assertEquals(AccountStatus.ACTIVE, account.status)
        assertEquals(ProvisioningAction.ACTIVATE_ACCOUNT, jobs.forAccount(account.id).last().action)

        provisioning.processDue()
        assertEquals(listOf(ProvisioningAction.PREPARE_ACCOUNT, ProvisioningAction.ACTIVATE_ACCOUNT), directory.commands.map { it.action })
        assertEquals("annika.martinson@tlu.ee", directory.commands.last().accountName)
    }

    @Test
    fun `the account is closed at 23 59 of the last day and deleted after the retention period`() {
        at(day, 10)
        val end = day.plusDays(5)
        val id = put("p1", rel("r1", day, end)).account.id
        assertEquals(AccountStatus.ACTIVE, accounts.findById(id)!!.status)

        at(end, 23, 58)
        service.reconcileAll()
        assertEquals(AccountStatus.ACTIVE, accounts.findById(id)!!.status)
        at(end, 23, 59)
        service.reconcileAll()
        assertEquals(AccountStatus.INACTIVE, accounts.findById(id)!!.status)
        assertEquals(ProvisioningAction.DEACTIVATE_ACCOUNT, jobs.forAccount(id).last().action)

        at(end.plusDays(91), 5)
        service.reconcileAll()
        val deleted = accounts.findById(id)!!
        assertEquals(AccountStatus.DELETED, deleted.status)
        assertEquals("DELETED", deleted.firstName)
        assertEquals(ProvisioningAction.DELETE_ACCOUNT, jobs.forAccount(id).last().action)
    }

    @Test
    fun `the same name for another person gets a number`() {
        put("p1", rel("r1", day, day.plusDays(60)))
        val second = put("p2", rel("r2", day, day.plusDays(60)))
        assertEquals("annika.martinson2@tlu.ee", second.account.accountName)
    }

    @Test
    fun `a service account is named after the system and the environment`() {
        fun service(id: String, system: String, env: PortalEnvironment? = null) = service.putRelationships(
            SourceSystem.PARTNER_PORTAL, id,
            RelationshipSetCommand(UUID.randomUUID(), ++version, "Annika", "Martinson", listOf(rel("r-$id", day, day.plusDays(60))), system, env),
        )
        assertEquals("moodle.test.partner@tlu.ee", service("s1", "moodle").account.accountName)
        assertEquals("moodle.test.partner2@tlu.ee", service("s2", "moodle").account.accountName)
        assertEquals("ois.test.partner@tlu.ee", service("s3", "ois").account.accountName)
        val live = ServiceAccountNameTemplate(PortalEnvironment.LIVE, "{system}.test.partner@tlu.ee", "{system}.partner@tlu.ee")
        assertEquals("virosoft.partner@tlu.ee", live.nameFor("Virosoft", { false }))
        // ordered for a given environment, whatever the portal's own environment is
        assertEquals("moodle.partner@tlu.ee", service("s4", "moodle", PortalEnvironment.LIVE).account.accountName)
        assertEquals("ois.test.partner2@tlu.ee", service("s5", "ois", PortalEnvironment.TEST).account.accountName)
    }

    @Test
    fun `a service account name shows the partner organisation it is for`() {
        val named = AccountService(
            InMemoryAccounts(), InMemoryJobs(clock), AccountNameTemplate("{firstName}.{lastName}@tlu.ee"),
            ServiceAccountNameTemplate(PortalEnvironment.TEST, "{system}.test.{partner}@tlu.ee", "{system}.{partner}@tlu.ee"),
            AccountClock(clock, settings), clock, IdGenerator.RANDOM, settings,
        )
        fun service(id: String, partner: String?, env: PortalEnvironment) = named.putRelationships(
            SourceSystem.PARTNER_PORTAL, id,
            RelationshipSetCommand(UUID.randomUUID(), ++version, "Annika", "Martinson", listOf(rel("r-$id", day, day.plusDays(60))), "moodle", env, partner),
        ).account
        val test = service("p1", "Virosoft OÜ", PortalEnvironment.TEST)
        assertEquals("moodle.test.virosoft@tlu.ee", test.accountName)
        assertEquals("Virosoft OÜ", test.servicePartner)
        assertEquals("moodle.virosoft@tlu.ee", service("p2", "Virosoft OÜ", PortalEnvironment.LIVE).accountName)
        assertEquals("moodle.tartu-ulikool@tlu.ee", service("p3", "Tartu Ülikool", PortalEnvironment.LIVE).accountName)
        assertEquals("moodle.virosoft2@tlu.ee", service("p4", "AS Virosoft", PortalEnvironment.LIVE).accountName)
    }

    @Test
    fun `a stale update changes nothing and the request id becomes the job id`() {
        val requestId = UUID.randomUUID()
        val first = service.putRelationships(SourceSystem.PARTNER_PORTAL, "p1", RelationshipSetCommand(requestId, 10, "Annika", "Martinson", listOf(rel("r1", day, day.plusDays(60)))))
        assertEquals(requestId, first.job!!.id)
        val stale = service.putRelationships(SourceSystem.PARTNER_PORTAL, "p1", RelationshipSetCommand(UUID.randomUUID(), 9, "Annika", "Martinson", emptyList()))
        assertEquals(false, stale.accepted)
        assertNull(stale.job)
        assertEquals(1, accounts.find(SourceSystem.PARTNER_PORTAL, "p1")!!.relationships.size)
    }

    @Test
    fun `an empty relationship set deactivates an active account at once`() {
        at(day, 10)
        put("p1", rel("r1", day, day.plusDays(60)))
        val result = put("p1")
        assertEquals(AccountStatus.INACTIVE, result.account.status)
        assertEquals(ProvisioningAction.DEACTIVATE_ACCOUNT, result.job!!.action)
    }

    @Test
    fun `directory failures back off, dead-letter and can be retried by a person`() {
        at(day, 10)
        val job = put("p1", rel("r1", day, day.plusDays(60))).job!!
        directory.failWith = IllegalStateException("LDAP down")
        provisioning.processDue()
        assertEquals(JobStatus.FAILED, jobs.findById(job.id)!!.status)
        repeat(2) {
            clock.at = clock.at.plusHours(1)
            provisioning.processDue()
        }
        assertEquals(JobStatus.DEAD_LETTER, jobs.findById(job.id)!!.status)

        directory.failWith = null
        provisioning.retry(job.id)
        provisioning.processDue()
        assertEquals(JobStatus.CONFIRMED, jobs.findById(job.id)!!.status)
    }
}
