package ee.tlu.partnerservice.application

import ee.tlu.partnerservice.access.application.CreateAccessRequestCommand
import ee.tlu.partnerservice.access.domain.AffiliationType
import ee.tlu.partnerservice.access.domain.SystemEnvironment
import ee.tlu.partnerservice.access.domain.ExternalSystem
import ee.tlu.partnerservice.access.domain.AdditionalAccess
import ee.tlu.partnerservice.agreement.application.CreateAgreementCommand
import ee.tlu.partnerservice.agreement.application.UpdateAgreementCommand
import ee.tlu.partnerservice.agreement.domain.AgreementType
import ee.tlu.partnerservice.agreement.domain.ArchiveStatus
import ee.tlu.partnerservice.agreement.domain.DocumentDetails
import ee.tlu.partnerservice.agreement.domain.SourceSystem
import ee.tlu.partnerservice.partner.application.RegisterPartnerCommand
import ee.tlu.partnerservice.support.Fixtures
import ee.tlu.partnerservice.support.TestWorld
import ee.tlu.platform.kernel.BusinessRuleViolation
import ee.tlu.platform.kernel.InvalidInputException
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The simpler manager flow: agreement without number, documents to the register, roles by agreement type. */
class SimplerFlowTest {
    private val world = TestWorld(start = LocalDate.of(2026, 12, 8))
    private val from = LocalDate.of(2026, 12, 8)
    private val until = LocalDate.of(2027, 6, 30)

    private fun partner() =
        world.partners.register(RegisterPartnerCommand("1234567", "Seitse OÜ", "TLU-1001", emptyList()), Fixtures.MANAGER).partner

    private fun agreement(type: AgreementType, number: String? = null) = world.agreements.create(
        CreateAgreementCommand(partner().id, number, SourceSystem.PARTNER_PORTAL, null, type, from, until, null), Fixtures.MANAGER,
    )

    @Test
    fun `an agreement needs no number or sponsor up front, both get defaults and the number can be changed later`() {
        val first = agreement(AgreementType.SERVICE)
        assertEquals("AG-2026-001", first.agreementNumber)
        assertEquals(Fixtures.MANAGER.id, first.responsiblePersonId)
        val second = world.agreements.create(
            CreateAgreementCommand(first.partnerId, " ", SourceSystem.PARTNER_PORTAL, null, AgreementType.SERVICE, from, until, null), Fixtures.MANAGER,
        )
        assertEquals("AG-2026-002", second.agreementNumber)

        val renamed = world.agreements.update(first.id, UpdateAgreementCommand(null, null, null, null, "WD-2026-145"), Fixtures.MANAGER)
        assertEquals("WD-2026-145", renamed.agreementNumber)
        assertFailsWith<BusinessRuleViolation> {
            world.agreements.update(second.id, UpdateAgreementCommand(null, null, null, null, "WD-2026-145"), Fixtures.MANAGER)
        }
        assertFailsWith<InvalidInputException> {
            world.agreements.update(second.id, UpdateAgreementCommand(null, null, null, null, "no spaces"), Fixtures.MANAGER)
        }
    }

    @Test
    fun `send to document register is refused until the register is connected`() {
        val a = agreement(AgreementType.SERVICE)
        val doc = world.documents.upload(a.id, "leping.pdf", "%PDF-1.7\n".toByteArray(), DocumentDetails.NONE, Fixtures.MANAGER)
        val refused = assertFailsWith<BusinessRuleViolation> { world.documents.sendToArchive(doc.id, Fixtures.MANAGER) }
        assertTrue(refused.message!!.contains("WebDesktop"))

        world.documentRegister.connected = true
        val sent = world.documents.sendToArchive(doc.id, Fixtures.MANAGER)
        assertEquals(ArchiveStatus.SENT_TO_WEBDESKTOP, sent.archiveStatus)
        assertEquals(listOf(doc.id), world.documentRegister.sent)
        assertFailsWith<BusinessRuleViolation> { world.documents.sendToArchive(doc.id, Fixtures.MANAGER) }
    }

    @Test
    fun `service and other agreements give no role or systems, cooperation gives lecturer or developer`() {
        fun person(
            agreementId: java.util.UUID, roles: Set<AffiliationType>, id: String,
            access: AdditionalAccess = AdditionalAccess.NONE, system: String? = null, env: SystemEnvironment? = null,
        ) = world.access.create(
            CreateAccessRequestCommand(
                agreementId, "Jaan", "Tamm", "jaan$id@firma.ee", "EE", id, roles, emptySet(), from, until, access, system, env,
            ),
            Fixtures.MANAGER,
        )
        val service = world.agreements.approve(agreement(AgreementType.SERVICE).id, Fixtures.MANAGER)
        assertEquals(setOf(AffiliationType.PARTNER), person(service.id, emptySet(), "38001085718").affiliations)
        assertFailsWith<InvalidInputException> { person(service.id, setOf(AffiliationType.DEVELOPER), "38001085719") }
        assertFailsWith<InvalidInputException> { person(service.id, emptySet(), "38001085720", AdditionalAccess(setOf(ExternalSystem.MOODLE))) }

        val cooperation = world.agreements.approve(agreement(AgreementType.COOPERATION).id, Fixtures.MANAGER)
        assertEquals(setOf(AffiliationType.PARTNER, AffiliationType.LECTURER), person(cooperation.id, setOf(AffiliationType.LECTURER), "38001085721").affiliations)
        // a developer names the environments of the systems
        assertFailsWith<InvalidInputException> {
            person(cooperation.id, setOf(AffiliationType.DEVELOPER), "38001085722", AdditionalAccess(setOf(ExternalSystem.MOODLE)))
        }
        val dev = person(
            cooperation.id, setOf(AffiliationType.DEVELOPER), "38001085723",
            AdditionalAccess(setOf(ExternalSystem.MOODLE), environments = setOf(SystemEnvironment.TEST, SystemEnvironment.LIVE)),
        )
        assertEquals(setOf(SystemEnvironment.TEST, SystemEnvironment.LIVE), dev.additionalAccess.environments)
        // a machine-to-machine account needs a developer and one environment
        assertFailsWith<InvalidInputException> { person(cooperation.id, setOf(AffiliationType.LECTURER), "38001085724", system = "moodle", env = SystemEnvironment.TEST) }
        assertFailsWith<InvalidInputException> { person(cooperation.id, setOf(AffiliationType.DEVELOPER), "38001085725", system = "moodle") }
        assertEquals(SystemEnvironment.LIVE, person(cooperation.id, setOf(AffiliationType.DEVELOPER), "38001085726", system = "moodle", env = SystemEnvironment.LIVE).serviceEnvironment)

        val other = world.agreements.approve(agreement(AgreementType.OTHER).id, Fixtures.MANAGER)
        assertEquals(setOf(AffiliationType.PARTNER), person(other.id, emptySet(), "38001085727").affiliations)
        assertFailsWith<InvalidInputException> { person(other.id, setOf(AffiliationType.LECTURER), "38001085728") }
    }
}
