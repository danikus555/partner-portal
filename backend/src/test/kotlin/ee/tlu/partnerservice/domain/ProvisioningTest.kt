package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.provisioning.domain.AccountStatus
import ee.tlu.partnerservice.provisioning.domain.DesiredAccess
import ee.tlu.partnerservice.provisioning.domain.DirectoryAccount
import ee.tlu.partnerservice.provisioning.domain.JobStatus
import ee.tlu.partnerservice.provisioning.domain.ProvisioningAction
import ee.tlu.partnerservice.provisioning.domain.ProvisioningJob
import ee.tlu.partnerservice.provisioning.domain.ProvisioningPlanner
import ee.tlu.partnerservice.shared.domain.BusinessRuleViolation
import ee.tlu.partnerservice.support.Fixtures
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProvisioningTest {
    private val personId = UUID.randomUUID()
    private val at: (LocalDate) -> Instant = { it.atTime(5, 0).atZone(Fixtures.ZONE).toInstant() }

    private fun desired(active: Boolean, next: LocalDate? = null) =
        DesiredAccess(personId, if (active) setOf("PARTNER") else emptySet(), emptySet(), active, next)

    @Test
    fun `P1_5 future start prepares a blocked account with planned activation`() {
        val change = ProvisioningPlanner.plan(AccountStatus.NONE, desired(false, LocalDate.of(2027, 1, 10)), at)!!
        assertEquals(ProvisioningAction.PREPARE_ACCOUNT, change.action)
        assertFalse(change.desiredEnabled)
        assertEquals(at(LocalDate.of(2027, 1, 10)), change.activationAt)
        assertEquals(AccountStatus.PLANNED, change.resultingStatus)
    }

    @Test
    fun `active relationship activates, or only updates an already active account`() {
        assertEquals(ProvisioningAction.ACTIVATE_ACCOUNT, ProvisioningPlanner.plan(AccountStatus.PLANNED, desired(true), at)!!.action)
        assertEquals(ProvisioningAction.UPDATE_ENTITLEMENTS, ProvisioningPlanner.plan(AccountStatus.ACTIVE, desired(true), at)!!.action)
    }

    @Test
    fun `P1_6 account is deactivated only when no basis remains`() {
        assertEquals(ProvisioningAction.DEACTIVATE_ACCOUNT, ProvisioningPlanner.plan(AccountStatus.ACTIVE, desired(false), at)!!.action)
        assertNull(ProvisioningPlanner.plan(AccountStatus.INACTIVE, desired(false), at))
        assertNull(ProvisioningPlanner.plan(AccountStatus.NONE, desired(false), at))
    }

    @Test
    fun `failed jobs back off and end in the dead letter state`() {
        val job = ProvisioningJob.create(UUID.randomUUID(), personId,
            ProvisioningPlanner.plan(AccountStatus.NONE, desired(true), at)!!, "LOGGING", desired(true), Fixtures.NOW)
        job.fail("timeout", Fixtures.NOW, maxAttempts = 3, baseDelay = Duration.ofMinutes(1))
        assertEquals(JobStatus.FAILED, job.status)
        assertEquals(Fixtures.NOW.plusSeconds(60), job.nextAttemptAt)
        job.fail("timeout", Fixtures.NOW, 3, Duration.ofMinutes(1))
        assertEquals(Fixtures.NOW.plusSeconds(120), job.nextAttemptAt)
        job.fail("timeout", Fixtures.NOW, 3, Duration.ofMinutes(1))
        assertEquals(JobStatus.DEAD_LETTER, job.status)

        job.retry(Fixtures.NOW)
        assertEquals(JobStatus.PENDING, job.status)
        assertEquals(0, job.attempts)
        job.confirm(Fixtures.NOW)
        assertFailsWith<BusinessRuleViolation> { job.retry(Fixtures.NOW) }
    }

    @Test
    fun `accounts are deleted 90 days after they became inactive`() {
        val account = DirectoryAccount.new(personId, LocalDate.of(2027, 1, 1))
        account.moveTo(AccountStatus.INACTIVE, LocalDate.of(2027, 1, 1))
        assertFalse(account.isDueForDeletion(LocalDate.of(2027, 3, 31), Duration.ofDays(90)))
        assertTrue(account.isDueForDeletion(LocalDate.of(2027, 4, 1), Duration.ofDays(90)))
    }
}
