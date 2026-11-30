package ee.tlu.partnerservice.application

import ee.tlu.partnerservice.access.application.CreateAccessRequestCommand
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.access.domain.AffiliationType
import ee.tlu.partnerservice.access.domain.IdentityMatchStatus
import ee.tlu.partnerservice.agreement.application.CreateAgreementCommand
import ee.tlu.partnerservice.agreement.application.UpdateAgreementCommand
import ee.tlu.partnerservice.agreement.domain.Agreement
import ee.tlu.partnerservice.agreement.domain.AgreementStatus
import ee.tlu.partnerservice.agreement.domain.AgreementType
import ee.tlu.partnerservice.agreement.domain.SourceSystem
import ee.tlu.partnerservice.partner.application.RegisterPartnerCommand
import ee.tlu.partnerservice.provisioning.domain.AccountStatus
import ee.tlu.partnerservice.provisioning.domain.JobStatus
import ee.tlu.partnerservice.provisioning.domain.ProvisioningAction
import ee.tlu.partnerservice.shared.domain.BusinessRuleViolation
import ee.tlu.partnerservice.support.Fixtures
import ee.tlu.partnerservice.support.TestWorld
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** End-to-end phase 1 scenarios on the use cases (P1.3 to P1.7), with a movable clock. */
class Phase1LifecycleTest {
    private val world = TestWorld(start = LocalDate.of(2026, 12, 1))

    private fun approvedAgreement(
        registryCode: String = "12345678",
        type: AgreementType = AgreementType.SERVICE,
        from: LocalDate = LocalDate.of(2026, 12, 1),
        until: LocalDate = LocalDate.of(2027, 6, 30),
    ): Agreement {
        val partner = world.partners.register(RegisterPartnerCommand(registryCode, "Partner $registryCode", "TLU-1001", emptyList()), Fixtures.MANAGER).partner
        val agreement = world.agreements.create(
            CreateAgreementCommand(partner.id, "WD-$registryCode", SourceSystem.WEBDESKTOP, null, type, from, until, "TLU-1001"), Fixtures.MANAGER,
        )
        return world.agreements.approve(agreement.id, Fixtures.APPROVER)
    }

    private fun request(
        agreement: Agreement,
        from: LocalDate,
        until: LocalDate,
        first: String = "Mari",
        email: String = "mari@firma.ee",
        nationalId: String? = "49403136526",
        affiliations: Set<AffiliationType> = setOf(AffiliationType.PARTNER),
    ) = world.access.create(
        CreateAccessRequestCommand(agreement.id, first, "Kask", email, nationalId?.let { "EE" }, nationalId, affiliations, setOf("APP-WIFI"), from, until),
        Fixtures.MANAGER,
    )

    @Test
    fun `P1_3 an agreement that is not approved cannot take persons`() {
        val partner = world.partners.register(RegisterPartnerCommand("12345678", "Matemaatika OÜ", "TLU-1001", emptyList()), Fixtures.MANAGER).partner
        val pending = world.agreements.create(
            CreateAgreementCommand(partner.id, "WD-1", SourceSystem.WEBDESKTOP, null, AgreementType.SERVICE,
                LocalDate.of(2026, 12, 1), LocalDate.of(2027, 6, 30), "TLU-1001"), Fixtures.MANAGER,
        )
        assertEquals(AgreementStatus.PENDING_APPROVAL, pending.status)
        assertFailsWith<BusinessRuleViolation> { request(pending, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31)) }
    }

    @Test
    fun `P1_5 future work prepares a blocked account and activates it on the start morning`() {
        val agreement = approvedAgreement()
        val req = request(agreement, LocalDate.of(2026, 12, 14), LocalDate.of(2027, 2, 28))
        assertEquals(IdentityMatchStatus.NEW_PERSON, req.identityMatch)

        val outcome = world.access.approve(req.id, Fixtures.APPROVER)
        val prepare = assertNotNull(outcome.job)
        assertEquals(ProvisioningAction.PREPARE_ACCOUNT, prepare.action)
        assertEquals(false, prepare.desiredEnabled)
        assertEquals(LocalDate.of(2026, 12, 14).atTime(5, 0).atOffset(ZoneOffset.ofHours(2)).toInstant(), prepare.activationAt)
        assertEquals(AccountStatus.PLANNED, world.provisioning.accountStatus(req.personId!!))

        world.provisioning.processDueJobs()
        assertEquals(JobStatus.CONFIRMED, world.jobsRepo.items.getValue(prepare.id).status)
        assertEquals("Mari", world.directory.commands.single().firstName)

        world.clock.date = LocalDate.of(2026, 12, 14)
        world.lifecycle.runDaily()

        val activate = world.jobsRepo.forPerson(req.personId!!).last()
        assertEquals(ProvisioningAction.ACTIVATE_ACCOUNT, activate.action)
        assertEquals(setOf("PARTNER"), activate.roles)
        assertEquals(AccountStatus.ACTIVE, world.provisioning.accountStatus(req.personId!!))
    }

    @Test
    fun `P1_6 expiry removes only that relationship and keeps the account while another is active`() {
        val service = approvedAgreement("12345678")
        val teaching = approvedAgreement("10137319", AgreementType.TEACHING, until = LocalDate.of(2027, 8, 31))

        val electrician = request(service, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        world.access.approve(electrician.id, Fixtures.APPROVER)
        val lecturer = request(teaching, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 8, 31), affiliations = setOf(AffiliationType.LECTURER))
        assertEquals(IdentityMatchStatus.MATCHED, lecturer.identityMatch)
        assertEquals(electrician.personId, lecturer.personId)
        world.access.approve(lecturer.id, Fixtures.APPROVER)

        world.clock.date = LocalDate.of(2027, 2, 1)
        world.lifecycle.runDaily()

        assertEquals(AccessRequestStatus.EXPIRED, world.access.get(electrician.id).status)
        val last = world.jobsRepo.forPerson(lecturer.personId!!).last()
        assertEquals(ProvisioningAction.UPDATE_ENTITLEMENTS, last.action)
        assertEquals(setOf("LECTURER", "PARTNER"), last.roles)
        assertEquals(AccountStatus.ACTIVE, world.provisioning.accountStatus(lecturer.personId!!))

        world.clock.date = LocalDate.of(2027, 9, 1)
        world.lifecycle.runDaily()
        assertEquals(ProvisioningAction.DEACTIVATE_ACCOUNT, world.jobsRepo.forPerson(lecturer.personId!!).last().action)
        assertEquals(AccountStatus.INACTIVE, world.provisioning.accountStatus(lecturer.personId!!))
    }

    @Test
    fun `P1_6 renewal extends access that ended with the agreement, without suspension`() {
        val agreement = approvedAgreement(until = LocalDate.of(2027, 1, 31))
        val req = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        world.access.approve(req.id, Fixtures.APPROVER)

        world.agreements.update(agreement.id, UpdateAgreementCommand(LocalDate.of(2027, 6, 30), null, null, null), Fixtures.APPROVER)

        assertEquals(LocalDate.of(2027, 6, 30), world.access.get(req.id).period.validUntil)
        world.clock.date = LocalDate.of(2027, 2, 1)
        world.lifecycle.runDaily()
        assertEquals(AccessRequestStatus.APPROVED, world.access.get(req.id).status)
        assertEquals(AccountStatus.ACTIVE, world.provisioning.accountStatus(req.personId!!))
    }

    @Test
    fun `P1_7 partial overlap goes to manual review and is resolved by an approver`() {
        val agreement = approvedAgreement()
        val first = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31), nationalId = null)
        val second = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31), first = "Maria", nationalId = null)

        assertEquals(IdentityMatchStatus.AMBIGUOUS, second.identityMatch)
        assertEquals(AccessRequestStatus.MANUAL_REVIEW, second.status)
        assertNull(second.personId)
        assertEquals(listOf(first.personId!!), second.candidatePersonIds)
        assertEquals(1, world.personsRepo.items.size)

        val resolved = world.access.resolveIdentity(second.id, null, createNew = true, actor = Fixtures.APPROVER)
        assertEquals(AccessRequestStatus.PENDING_APPROVAL, resolved.status)
        assertEquals(2, world.personsRepo.items.size)
    }

    @Test
    fun `terminating an agreement revokes its access and deactivates the account`() {
        val agreement = approvedAgreement()
        val req = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        world.access.approve(req.id, Fixtures.APPROVER)

        world.agreements.terminate(agreement.id, "Contract cancelled", Fixtures.APPROVER)

        assertEquals(AccessRequestStatus.REVOKED, world.access.get(req.id).status)
        assertEquals(ProvisioningAction.DEACTIVATE_ACCOUNT, world.jobsRepo.forPerson(req.personId!!).last().action)
    }

    @Test
    fun `GDPR retention deletes the account and anonymises the person 90 days after the end`() {
        val agreement = approvedAgreement()
        val req = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))
        world.access.approve(req.id, Fixtures.APPROVER)

        world.clock.date = LocalDate.of(2027, 1, 1)
        world.lifecycle.runDaily()
        assertEquals(AccountStatus.INACTIVE, world.provisioning.accountStatus(req.personId!!))

        world.clock.date = LocalDate.of(2027, 4, 1)
        world.lifecycle.runDaily()

        assertEquals(AccountStatus.DELETED, world.provisioning.accountStatus(req.personId!!))
        assertEquals(ProvisioningAction.DELETE_ACCOUNT, world.jobsRepo.forPerson(req.personId!!).last().action)
        val person = world.personsRepo.items.getValue(req.personId!!)
        assertTrue(person.isAnonymised)
        assertNull(person.email)
        assertNull(person.nationalIdHash)
        assertEquals("ANONYMISED", world.access.get(req.id).requestedPerson.name.firstName)
    }

    @Test
    fun `directory failures are retried and then dead-lettered`() {
        val agreement = approvedAgreement()
        val req = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        world.directory.failWith = IllegalStateException("LDAP down")
        val job = world.access.approve(req.id, Fixtures.APPROVER).job!!

        world.provisioning.processDueJobs()
        assertEquals(JobStatus.FAILED, world.jobsRepo.items.getValue(job.id).status)

        repeat(3) {
            world.clock.date = world.clock.date.plusDays(1)
            world.provisioning.processDueJobs()
        }
        assertEquals(JobStatus.DEAD_LETTER, world.jobsRepo.items.getValue(job.id).status)

        world.directory.failWith = null
        world.provisioning.retry(job.id, Fixtures.APPROVER)
        world.provisioning.processDueJobs()
        assertEquals(JobStatus.CONFIRMED, world.jobsRepo.items.getValue(job.id).status)
    }

    @Test
    fun `unknown ids are reported as not found`() {
        assertFailsWith<ee.tlu.partnerservice.shared.domain.NotFoundException> { world.access.get(UUID.randomUUID()) }
    }
}
