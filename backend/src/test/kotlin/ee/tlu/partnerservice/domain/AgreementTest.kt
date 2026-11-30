package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.agreement.domain.Agreement
import ee.tlu.partnerservice.agreement.domain.AgreementStatus
import ee.tlu.partnerservice.agreement.domain.AgreementType
import ee.tlu.partnerservice.agreement.domain.SourceSystem
import ee.tlu.partnerservice.shared.domain.BusinessRuleViolation
import ee.tlu.partnerservice.shared.domain.ForbiddenActionException
import ee.tlu.partnerservice.shared.domain.InvalidInputException
import ee.tlu.partnerservice.shared.domain.ValidityPeriod
import ee.tlu.partnerservice.support.Fixtures
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgreementTest {
    private val from = LocalDate.of(2026, 12, 1)
    private val until = LocalDate.of(2027, 6, 30)

    private fun agreement(createdBy: ee.tlu.partnerservice.shared.domain.Actor = Fixtures.MANAGER) = Agreement.create(
        UUID.randomUUID(), UUID.randomUUID(), "WD-2026-145", SourceSystem.PARTNER_PORTAL, null, AgreementType.SERVICE,
        ValidityPeriod(from, until), "TLU-1001", createdBy, Fixtures.NOW,
    )

    @Nested
    inner class `P1_3 registration and approval` {
        @Test
        fun `new agreement is pending and grants nothing`() {
            val a = agreement()
            assertEquals(AgreementStatus.PENDING_APPROVAL, a.status)
            assertFalse(a.isActiveOn(from))
        }

        @Test
        fun `approval records approver, time and version`() {
            val a = agreement()
            a.approve(Fixtures.APPROVER, Fixtures.NOW)
            assertEquals(AgreementStatus.APPROVED, a.status)
            assertEquals("approver1", a.approvedBy)
            assertEquals(Fixtures.NOW, a.approvedAt)
            assertEquals(0, a.approvedVersion)
            assertTrue(a.isActiveOn(from))
        }

        @Test
        fun `creator cannot approve (four-eyes)`() {
            val a = agreement(createdBy = Fixtures.MANAGER_AND_APPROVER)
            assertFailsWith<ForbiddenActionException> { a.approve(Fixtures.MANAGER_AND_APPROVER, Fixtures.NOW) }
        }

        @Test
        fun `validity end must not be before start`() {
            assertFailsWith<InvalidInputException> { ValidityPeriod(until, from) }
        }
    }

    @Nested
    inner class `P1_6 renewal and expiry` {
        @Test
        fun `approver extends an approved agreement`() {
            val a = agreement().also { it.approve(Fixtures.APPROVER, Fixtures.NOW) }
            val change = a.change(LocalDate.of(2027, 12, 31), null, null, actorIsApprover = true)!!
            assertTrue(change.isExtension)
            assertEquals(until, change.previousUntil)
            assertEquals(LocalDate.of(2027, 12, 31), a.period.validUntil)
        }

        @Test
        fun `a manager cannot move the end date of an approved agreement`() {
            val a = agreement().also { it.approve(Fixtures.APPROVER, Fixtures.NOW) }
            assertFailsWith<ForbiddenActionException> { a.change(LocalDate.of(2027, 12, 31), null, null, actorIsApprover = false) }
        }

        @Test
        fun `changing other details returns no validity change`() {
            val a = agreement()
            assertNull(a.change(null, "TLU-2002", "WD://doc/1", actorIsApprover = false))
            assertEquals("TLU-2002", a.responsiblePersonId)
        }

        @Test
        fun `expires only after the end date`() {
            val a = agreement().also { it.approve(Fixtures.APPROVER, Fixtures.NOW) }
            assertFalse(a.expireIfEnded(until))
            assertTrue(a.expireIfEnded(until.plusDays(1)))
            assertEquals(AgreementStatus.EXPIRED, a.status)
        }

        @Test
        fun `termination ends validity today and closes the agreement`() {
            val a = agreement().also { it.approve(Fixtures.APPROVER, Fixtures.NOW) }
            a.terminate("Contract cancelled", LocalDate.of(2027, 1, 15))
            assertEquals(AgreementStatus.TERMINATED, a.status)
            assertEquals(LocalDate.of(2027, 1, 15), a.period.validUntil)
            assertFailsWith<BusinessRuleViolation> { a.change(LocalDate.of(2028, 1, 1), null, null, true) }
        }
    }
}
