package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.access.domain.AccessRequest
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.access.domain.AdditionalAccess
import ee.tlu.partnerservice.access.domain.ExternalSystem
import ee.tlu.partnerservice.access.domain.AffiliationType
import ee.tlu.partnerservice.access.domain.AgreementTerms
import ee.tlu.partnerservice.access.domain.EffectiveAccessCalculator
import ee.tlu.partnerservice.access.domain.IdentityMatchStatus
import ee.tlu.partnerservice.access.domain.RequestedPerson
import ee.tlu.platform.kernel.BusinessRuleViolation
import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.InvalidInputException
import ee.tlu.platform.kernel.PersonName
import ee.tlu.platform.kernel.ValidityPeriod
import ee.tlu.partnerservice.support.Fixtures
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccessRequestTest {
    private val agreementPeriod = ValidityPeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 6, 30))
    private val person = RequestedPerson(PersonName("Mari", "Kask"), EmailAddress.of("mari@firma.ee"), null)
    private val personId = UUID.randomUUID()

    private fun terms(approved: Boolean = true, allowsRoles: Boolean = false) =
        AgreementTerms(UUID.randomUUID(), UUID.randomUUID(), approved, allowsRoles, agreementPeriod)

    private fun request(
        terms: AgreementTerms = terms(),
        affiliations: Set<AffiliationType> = setOf(AffiliationType.PARTNER),
        period: ValidityPeriod = agreementPeriod,
        match: IdentityMatchStatus = IdentityMatchStatus.NEW_PERSON,
        pid: UUID? = personId,
    ) = AccessRequest.create(
        UUID.randomUUID(), terms, person, match, pid, if (pid == null) listOf(UUID.randomUUID()) else emptyList(),
        affiliations, setOf("APP-TEACHING-PORTAL"), period, Fixtures.MANAGER, Fixtures.NOW,
    )

    @Test
    fun `persons can only be added to an approved agreement`() {
        assertFailsWith<BusinessRuleViolation> { request(terms = terms(approved = false)) }
    }

    @Test
    fun `access must stay within the agreement validity`() {
        assertFailsWith<InvalidInputException> {
            request(period = ValidityPeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 7, 1)))
        }
    }

    @Test
    fun `LECTURER only under a COOPERATION agreement, and PARTNER is always included`() {
        assertFailsWith<InvalidInputException> { request(affiliations = setOf(AffiliationType.LECTURER)) }
        val lecturer = request(terms = terms(allowsRoles = true), affiliations = setOf(AffiliationType.LECTURER))
        assertEquals(setOf(AffiliationType.PARTNER, AffiliationType.LECTURER), lecturer.affiliations)
    }

    @Test
    fun `ambiguous identity goes to manual review without a person`() {
        val r = request(match = IdentityMatchStatus.AMBIGUOUS, pid = null)
        assertEquals(AccessRequestStatus.MANUAL_REVIEW, r.status)
        assertNull(r.personId)
        assertFailsWith<BusinessRuleViolation> { r.approve(Fixtures.APPROVER, Fixtures.NOW, true) }
    }

    @Test
    fun `manual resolution waits for approval afterwards`() {
        val r = request(match = IdentityMatchStatus.AMBIGUOUS, pid = null)
        r.resolveIdentity(personId, Fixtures.MANAGER)
        assertEquals(AccessRequestStatus.PENDING_APPROVAL, r.status)
        assertEquals(IdentityMatchStatus.RESOLVED_MANUALLY, r.identityMatch)
    }

    @Test
    fun `the manager who requested it can approve it`() {
        val r = request()
        r.approve(Fixtures.MANAGER, Fixtures.NOW, true)
        assertEquals(AccessRequestStatus.APPROVED, r.status)
    }

    @Test
    fun `renewal extends access that ended with the agreement`() {
        val r = request().also { it.approve(Fixtures.APPROVER, Fixtures.NOW, true) }
        assertTrue(r.followAgreementRenewal(agreementPeriod.validUntil, LocalDate.of(2027, 12, 31)))
        assertEquals(LocalDate.of(2027, 12, 31), r.period.validUntil)
    }

    @Test
    fun `access that ends earlier than the agreement is not extended`() {
        val r = request(period = ValidityPeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31)))
        assertFalse(r.followAgreementRenewal(agreementPeriod.validUntil, LocalDate.of(2027, 12, 31)))
        assertEquals(LocalDate.of(2027, 1, 31), r.period.validUntil)
    }

    @Test
    fun `effective roles are the sum of all active relationships`() {
        val partnerOnly = request().also { it.approve(Fixtures.APPROVER, Fixtures.NOW, true) }
        val lecturer = request(terms = terms(allowsRoles = true), affiliations = setOf(AffiliationType.LECTURER),
            period = ValidityPeriod(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 6, 30)))
            .also { it.approve(Fixtures.APPROVER, Fixtures.NOW, true) }

        val december = EffectiveAccessCalculator.calculate(personId, listOf(partnerOnly, lecturer), LocalDate.of(2026, 12, 15))
        assertEquals(setOf("PARTNER"), december.roles)
        assertTrue(december.activeNow)

        val march = EffectiveAccessCalculator.calculate(personId, listOf(partnerOnly, lecturer), LocalDate.of(2027, 3, 1))
        assertEquals(setOf("LECTURER", "PARTNER"), march.roles)
    }

    @Test
    fun `before the start date nothing is active but the next start is known`() {
        val future = request(period = ValidityPeriod(LocalDate.of(2027, 1, 10), LocalDate.of(2027, 3, 1)))
            .also { it.approve(Fixtures.APPROVER, Fixtures.NOW, true) }
        val access = EffectiveAccessCalculator.calculate(personId, listOf(future), LocalDate.of(2026, 12, 1))
        assertFalse(access.activeNow)
        assertEquals(LocalDate.of(2027, 1, 10), access.nextStart)
    }

    @Test
    fun `extra access to other systems is kept with the request and free text goes on anonymisation`() {
        val extra = AdditionalAccess.of(setOf(ExternalSystem.OIS, ExternalSystem.OTHER), " Zoom ", " Teacher role in ÕIS ")
        val r = AccessRequest.create(
            UUID.randomUUID(), terms(allowsRoles = true), person, IdentityMatchStatus.NEW_PERSON, personId, emptyList(),
            setOf(AffiliationType.PARTNER, AffiliationType.LECTURER), emptySet(), agreementPeriod, Fixtures.MANAGER, Fixtures.NOW, extra,
        )
        assertEquals(setOf(ExternalSystem.OIS, ExternalSystem.OTHER), r.additionalAccess.systems)
        assertEquals("Zoom", r.additionalAccess.otherSystems)
        assertEquals("Teacher role in ÕIS", r.additionalAccess.comment)
        r.anonymise()
        assertEquals(setOf(ExternalSystem.OIS), r.additionalAccess.systems)
        assertNull(r.additionalAccess.comment)
        assertNull(r.additionalAccess.otherSystems)
    }

    @Test
    fun `choosing another system needs its name`() {
        assertFailsWith<InvalidInputException> { AdditionalAccess.of(setOf(ExternalSystem.OTHER), " ", null) }
        assertFailsWith<InvalidInputException> { AdditionalAccess.of(emptySet(), null, "x".repeat(1001)) }
        assertNull(AdditionalAccess.of(setOf(ExternalSystem.MOODLE), "ignored", null).otherSystems)
    }
}
