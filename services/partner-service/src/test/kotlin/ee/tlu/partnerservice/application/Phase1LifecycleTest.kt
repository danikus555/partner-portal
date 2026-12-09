package ee.tlu.partnerservice.application

import ee.tlu.partnerservice.access.application.CreateAccessRequestCommand
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.access.domain.AffiliationType
import ee.tlu.partnerservice.access.domain.SystemEnvironment
import ee.tlu.partnerservice.access.domain.IdentityMatchStatus
import ee.tlu.partnerservice.accountsync.domain.AccountSyncStatus
import ee.tlu.partnerservice.accountsync.domain.ReportedAccountStatus
import ee.tlu.partnerservice.agreement.application.CreateAgreementCommand
import ee.tlu.partnerservice.agreement.application.UpdateAgreementCommand
import ee.tlu.partnerservice.agreement.domain.Agreement
import ee.tlu.partnerservice.agreement.domain.AgreementStatus
import ee.tlu.partnerservice.agreement.domain.AgreementType
import ee.tlu.partnerservice.agreement.domain.SourceSystem
import ee.tlu.partnerservice.partner.application.RegisterPartnerCommand
import ee.tlu.partnerservice.support.Fixtures
import ee.tlu.partnerservice.support.TestWorld
import ee.tlu.platform.kernel.BusinessRuleViolation
import ee.tlu.platform.kernel.InvalidInputException
import ee.tlu.platform.kernel.NotFoundException
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
        nationalId: String = MARI,
        affiliations: Set<AffiliationType> = setOf(AffiliationType.PARTNER),
        serviceSystem: String? = null,
        serviceEnvironment: SystemEnvironment? = null,
    ) = world.access.create(
        CreateAccessRequestCommand(
            agreement.id, first, "Kask", email, "EE", nationalId, affiliations, setOf("APP-WIFI"), from, until,
            serviceSystem = serviceSystem, serviceEnvironment = serviceEnvironment,
        ),
        Fixtures.MANAGER,
    )

    private fun send() = world.accounts.processDue()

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
    fun `P1_4 an invalid Estonian personal code is rejected and nothing is created`() {
        val agreement = approvedAgreement()
        assertFailsWith<InvalidInputException> { request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31), nationalId = "4940313652") }
        assertTrue(world.personsRepo.items.isEmpty())
    }

    @Test
    fun `one personal code is one person - another name with the same code is refused`() {
        val agreement = approvedAgreement()
        request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        val refused = assertFailsWith<BusinessRuleViolation> {
            request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31), first = "Yoda", email = "yoda@firma.ee")
        }
        assertEquals("NATIONAL_ID_IN_USE", refused.code)
        assertEquals(1, world.personsRepo.items.size)
        // the same person again (another e-mail) is matched to the existing record
        val again = request(approvedAgreement("87654321"), LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31), email = "mari@other.ee")
        assertEquals(IdentityMatchStatus.MATCHED, again.identityMatch)
    }

    @Test
    fun `P1_4 the national id is kept encrypted, hashed and masked, never in clear text`() {
        val agreement = approvedAgreement()
        val req = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        val stored = assertNotNull(world.personsRepo.items.getValue(req.personId!!).nationalId)
        assertEquals("EE", stored.country)
        assertEquals("EE *******6526", stored.masked)
        assertFalse(stored.encrypted.contains(MARI))
        assertEquals(MARI, world.vault.reveal(stored))
    }

    @Test
    fun `P1_5 approval sends the relationship with its dates to the account service`() {
        val agreement = approvedAgreement()
        val req = request(agreement, LocalDate.of(2026, 12, 14), LocalDate.of(2027, 2, 28))
        assertEquals(IdentityMatchStatus.NEW_PERSON, req.identityMatch)

        val outcome = world.access.approve(req.id, Fixtures.APPROVER)
        val sync = assertNotNull(outcome.sync)
        assertEquals(AccountSyncStatus.PENDING, sync.status)
        assertTrue(world.accountService.calls.isEmpty(), "nothing is sent inside the business transaction")

        send()
        val call = world.accountService.calls.single()
        assertEquals(sync.id, call.requestId)
        assertEquals("Mari", call.snapshot.firstName)
        val relationship = call.snapshot.relationships.single()
        assertEquals(req.id.toString(), relationship.relationshipId)
        assertEquals(setOf("PARTNER"), relationship.roles)
        assertEquals(LocalDate.of(2026, 12, 14), relationship.validFrom)
        assertEquals(LocalDate.of(2027, 2, 28), relationship.validUntil)

        val view = world.access.effectiveAccess(req.personId!!)
        assertEquals(ReportedAccountStatus.PLANNED, view.account.status)
        assertEquals("mari.kask@tlu.ee", view.account.accountName)
        assertFalse(view.account.syncPending)
    }

    @Test
    fun `a service account request is synced as its own account, apart from the person's named account`() {
        val agreement = approvedAgreement(type = AgreementType.COOPERATION)
        val named = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        val service = request(
            agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31),
            affiliations = setOf(AffiliationType.DEVELOPER), serviceSystem = "Moodle", serviceEnvironment = SystemEnvironment.TEST,
        )
        assertEquals("moodle", service.serviceSystem)
        assertEquals(named.personId, service.personId, "the person stays the responsible user")

        world.access.approve(named.id, Fixtures.APPROVER)
        world.access.approve(service.id, Fixtures.APPROVER)
        send()

        val personal = world.accountService.lastFor(named.personId!!)
        assertEquals(null, personal.serviceSystem)
        assertEquals(listOf(named.id.toString()), personal.relationships.map { it.relationshipId })
        val serviceCall = world.accountService.lastFor(service.id)
        assertEquals("moodle", serviceCall.serviceSystem)
        assertEquals("TEST", serviceCall.serviceEnvironment)
        assertNotNull(serviceCall.partnerName)
        assertEquals(world.partnersRepo.findById(service.partnerId)?.name, serviceCall.partnerName)
        assertEquals(listOf(service.id.toString()), serviceCall.relationships.map { it.relationshipId })
        assertNotNull(world.access.serviceAccount(world.access.get(service.id)))

        world.access.revoke(service.id, "System retired", Fixtures.APPROVER)
        send()
        assertTrue(world.accountService.lastFor(service.id).relationships.isEmpty())
        assertEquals(1, world.accountService.lastFor(named.personId!!).relationships.size)
    }

    @Test
    fun `a service system must be a short slug`() {
        val agreement = approvedAgreement(type = AgreementType.COOPERATION)
        assertFailsWith<InvalidInputException> {
            request(
                agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31),
                affiliations = setOf(AffiliationType.DEVELOPER), serviceSystem = "moodle@tlu.ee", serviceEnvironment = SystemEnvironment.TEST,
            )
        }
    }

    @Test
    fun `several changes before a send collapse into one message with the latest state`() {
        val service = approvedAgreement("12345678")
        val teaching = approvedAgreement("10137319", AgreementType.COOPERATION, until = LocalDate.of(2027, 8, 31))
        val a = request(service, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        val b = request(teaching, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 8, 31), affiliations = setOf(AffiliationType.LECTURER))
        assertEquals(a.personId, b.personId)

        world.access.approve(a.id, Fixtures.APPROVER)
        world.access.approve(b.id, Fixtures.APPROVER)
        assertEquals(1, world.syncsRepo.items.size)

        send()
        val snapshot = world.accountService.calls.single().snapshot
        assertEquals(setOf(setOf("PARTNER"), setOf("LECTURER", "PARTNER")), snapshot.relationships.map { it.roles }.toSet())
    }

    @Test
    fun `P1_6 expiry is sent as a smaller relationship set and the other relationship stays`() {
        val service = approvedAgreement("12345678")
        val teaching = approvedAgreement("10137319", AgreementType.COOPERATION, until = LocalDate.of(2027, 8, 31))
        val electrician = request(service, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        world.access.approve(electrician.id, Fixtures.APPROVER)
        val lecturer = request(teaching, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 8, 31), affiliations = setOf(AffiliationType.LECTURER))
        world.access.approve(lecturer.id, Fixtures.APPROVER)
        send()

        world.clock.date = LocalDate.of(2027, 2, 1)
        world.lifecycle.runDaily()
        send()

        assertEquals(AccessRequestStatus.EXPIRED, world.access.get(electrician.id).status)
        val last = world.accountService.lastFor(lecturer.personId!!)
        assertEquals(listOf(lecturer.id.toString()), last.relationships.map { it.relationshipId })
        assertEquals(ReportedAccountStatus.ACTIVE, world.access.effectiveAccess(lecturer.personId!!).account.status)
    }

    @Test
    fun `P1_6 renewal extends access that ended with the agreement, without suspension`() {
        val agreement = approvedAgreement(until = LocalDate.of(2027, 1, 31))
        val req = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        world.access.approve(req.id, Fixtures.APPROVER)
        send()

        world.agreements.update(agreement.id, UpdateAgreementCommand(LocalDate.of(2027, 6, 30), null, null, null), Fixtures.APPROVER)
        send()

        assertEquals(LocalDate.of(2027, 6, 30), world.access.get(req.id).period.validUntil)
        assertEquals(LocalDate.of(2027, 6, 30), world.accountService.lastFor(req.personId!!).relationships.single().validUntil)
        world.clock.date = LocalDate.of(2027, 2, 1)
        world.lifecycle.runDaily()
        assertEquals(AccessRequestStatus.APPROVED, world.access.get(req.id).status)
    }

    @Test
    fun `P1_7 the same e-mail with another national id goes to manual review and is resolved by an approver`() {
        val agreement = approvedAgreement()
        val first = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        val second = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31), first = "Maria", nationalId = OTHER)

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
    fun `terminating an agreement revokes its access and tells the account service`() {
        val agreement = approvedAgreement()
        val req = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        world.access.approve(req.id, Fixtures.APPROVER)
        send()

        world.agreements.terminate(agreement.id, "Contract cancelled", Fixtures.APPROVER)
        send()

        assertEquals(AccessRequestStatus.REVOKED, world.access.get(req.id).status)
        assertTrue(world.accountService.lastFor(req.personId!!).relationships.isEmpty())
        assertEquals(ReportedAccountStatus.INACTIVE, world.access.effectiveAccess(req.personId!!).account.status)
    }

    @Test
    fun `GDPR retention anonymises the person 6 months after the last relationship ended`() {
        val agreement = approvedAgreement()
        val req = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))
        world.access.approve(req.id, Fixtures.APPROVER)

        world.clock.date = LocalDate.of(2027, 1, 1)
        world.lifecycle.runDaily()
        assertFalse(world.personsRepo.items.getValue(req.personId!!).isAnonymised)

        world.clock.date = LocalDate.of(2027, 6, 30)
        world.lifecycle.runDaily()
        assertFalse(world.personsRepo.items.getValue(req.personId!!).isAnonymised, "6 months have not passed yet")

        world.clock.date = LocalDate.of(2027, 7, 1)
        world.lifecycle.runDaily()
        val person = world.personsRepo.items.getValue(req.personId!!)
        assertTrue(person.isAnonymised)
        assertNull(person.email)
        assertNull(person.nationalId)
        val snapshot = world.access.get(req.id).requestedPerson
        assertEquals("ANONYMISED", snapshot.name.firstName)
        assertNull(snapshot.nationalId)
        assertTrue(world.partnersRepo.anonymisedCutoffs.isNotEmpty())
    }

    @Test
    fun `account service failures are retried with back-off and then dead-lettered`() {
        val agreement = approvedAgreement()
        val req = request(agreement, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        world.accountService.failWith = IllegalStateException("connection refused")
        val sync = world.access.approve(req.id, Fixtures.APPROVER).sync!!

        send()
        val failed = world.syncsRepo.items.getValue(sync.id)
        assertEquals(AccountSyncStatus.PENDING, failed.status)
        assertEquals(1, failed.attempts)
        assertEquals(0, send(), "not due before the back-off delay")

        repeat(2) {
            world.clock.date = world.clock.date.plusDays(1)
            send()
        }
        assertEquals(AccountSyncStatus.DEAD_LETTER, world.syncsRepo.items.getValue(sync.id).status)

        world.accountService.failWith = null
        world.access.synchronise(req.personId!!)
        send()
        assertEquals(ReportedAccountStatus.ACTIVE, world.access.effectiveAccess(req.personId!!).account.status)
    }

    @Test
    fun `unknown ids are reported as not found`() {
        assertFailsWith<NotFoundException> { world.access.get(UUID.randomUUID()) }
    }

    companion object {
        const val MARI = "49403136526"
        const val OTHER = "38001085718"
    }
}
