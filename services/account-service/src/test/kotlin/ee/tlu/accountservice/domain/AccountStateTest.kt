package ee.tlu.accountservice.domain

import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountStateTest {
    private val d = LocalDate.of(2026, 12, 14)

    private fun account(vararg r: Relationship) = Account.open(UUID.randomUUID(), SourceSystem.PARTNER_PORTAL, "p-1", d, Instant.EPOCH)
        .also { it.replaceRelationships(1, "Mari", "Kask", r.toList()) }

    private fun rel(id: String, from: LocalDate, until: LocalDate, vararg roles: AccountRole) =
        Relationship(id, roles.toSet(), setOf("APP-$id"), from, until)

    /** Before 05:00 on [day]: neither the start nor the end of [day] has happened. */
    private fun night(day: LocalDate) = Moment(day.minusDays(1), day.minusDays(1))
    private fun morning(day: LocalDate) = Moment(day, day.minusDays(1))
    private fun lateEvening(day: LocalDate) = Moment(day, day)

    @Test
    fun `a relationship starting on a day is switched on at the morning run, not before`() {
        val a = account(rel("r1", d, d.plusDays(30), AccountRole.PARTNER))
        assertEquals(AccountStatus.PLANNED, a.desired(night(d)).status)
        assertEquals(d, a.desired(night(d)).nextStart)
        val active = a.desired(morning(d))
        assertEquals(AccountStatus.ACTIVE, active.status)
        assertEquals(setOf("PARTNER"), active.roles)
        assertNull(active.nextStart)
    }

    @Test
    fun `a relationship ending on a day is switched off at 23 59 of that day`() {
        val end = d.plusDays(30)
        val a = account(rel("r1", d, end, AccountRole.PARTNER))
        a.applied(a.desired(morning(end)), end)
        assertEquals(AccountStatus.ACTIVE, a.status)
        assertEquals(AccountStatus.INACTIVE, a.desired(lateEvening(end)).status)
    }

    @Test
    fun `an account that never existed needs nothing when its relationships end`() {
        val a = account(rel("r1", d, d, AccountRole.PARTNER))
        assertEquals(AccountStatus.NONE, a.desired(lateEvening(d)).status)
    }

    @Test
    fun `roles are the sum of the active relationships and each ends on its own`() {
        val a = account(
            rel("service", d, d.plusDays(10), AccountRole.PARTNER),
            rel("teaching", d, d.plusDays(100), AccountRole.PARTNER, AccountRole.LECTURER),
        )
        assertEquals(setOf("LECTURER", "PARTNER"), a.desired(morning(d)).roles)
        assertEquals(setOf("APP-service", "APP-teaching"), a.desired(morning(d)).entitlements)
        val later = a.desired(morning(d.plusDays(11)))
        assertEquals(AccountStatus.ACTIVE, later.status)
        assertEquals(setOf("APP-teaching"), later.entitlements)
    }

    @Test
    fun `older state versions are ignored`() {
        val a = account(rel("r1", d, d.plusDays(30), AccountRole.PARTNER))
        assertFalse(a.replaceRelationships(1, "Mari", "Kask", emptyList()))
        assertTrue(a.replaceRelationships(2, "Mari", "Kask", emptyList()))
        assertTrue(a.relationships.isEmpty())
    }

    @Test
    fun `the planner picks the directory change`() {
        val none = emptySet<String>() to emptySet<String>()
        val active = DesiredState(AccountStatus.ACTIVE, setOf("PARTNER"), setOf("APP"), null)
        val planned = DesiredState(AccountStatus.PLANNED, emptySet(), emptySet(), d)
        val inactive = DesiredState(AccountStatus.INACTIVE, emptySet(), emptySet(), null)
        assertEquals(ProvisioningAction.PREPARE_ACCOUNT, ProvisioningPlanner.plan(AccountStatus.NONE, none, planned))
        assertEquals(ProvisioningAction.ACTIVATE_ACCOUNT, ProvisioningPlanner.plan(AccountStatus.PLANNED, none, active))
        assertEquals(ProvisioningAction.ACTIVATE_ACCOUNT, ProvisioningPlanner.plan(AccountStatus.INACTIVE, none, active))
        assertNull(ProvisioningPlanner.plan(AccountStatus.ACTIVE, setOf("PARTNER") to setOf("APP"), active))
        assertEquals(ProvisioningAction.UPDATE_ENTITLEMENTS, ProvisioningPlanner.plan(AccountStatus.ACTIVE, setOf("PARTNER") to emptySet(), active))
        assertEquals(ProvisioningAction.DEACTIVATE_ACCOUNT, ProvisioningPlanner.plan(AccountStatus.ACTIVE, none, inactive))
        assertNull(ProvisioningPlanner.plan(AccountStatus.INACTIVE, none, inactive))
    }
}
