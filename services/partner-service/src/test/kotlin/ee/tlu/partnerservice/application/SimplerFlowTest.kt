package ee.tlu.partnerservice.application

import ee.tlu.partnerservice.access.application.CreateAccessRequestCommand
import ee.tlu.partnerservice.access.domain.AffiliationType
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
    fun `developer goes with a cooperation agreement, lecturer with a teaching agreement`() {
        fun person(agreementId: java.util.UUID, role: AffiliationType, id: String) = world.access.create(
            CreateAccessRequestCommand(agreementId, "Jaan", "Tamm", "jaan$id@firma.ee", "EE", id, setOf(role), emptySet(), from, until),
            Fixtures.MANAGER,
        )
        val cooperation = world.agreements.approve(agreement(AgreementType.COOPERATION).id, Fixtures.MANAGER)
        assertEquals(setOf(AffiliationType.PARTNER, AffiliationType.DEVELOPER), person(cooperation.id, AffiliationType.DEVELOPER, "38001085718").affiliations)
        assertFailsWith<InvalidInputException> { person(cooperation.id, AffiliationType.LECTURER, "49403136526") }

        val teaching = world.agreements.approve(agreement(AgreementType.TEACHING).id, Fixtures.MANAGER)
        assertFailsWith<InvalidInputException> { person(teaching.id, AffiliationType.DEVELOPER, "49403136526") }
    }
}
