package ee.tlu.partnerservice.application

import ee.tlu.partnerservice.partner.application.ContactInput
import ee.tlu.partnerservice.partner.application.RegisterPartnerCommand
import ee.tlu.partnerservice.partner.application.SelfRegistrationCommand
import ee.tlu.partnerservice.partner.domain.PartnerStatus
import ee.tlu.partnerservice.shared.domain.InvalidInputException
import ee.tlu.partnerservice.support.Fixtures
import ee.tlu.partnerservice.support.TestWorld
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PartnerServiceTest {
    private val world = TestWorld()
    private val contact = ContactInput("Mari", "Kask", "mari@matemaatika.ee", "+372 5123 4567")

    @Test
    fun `P1_1 registers a new partner with a unique id and an audit record`() {
        val outcome = world.partners.register(RegisterPartnerCommand("12345678", "Matemaatika OÜ", "TLU-1001", listOf(contact)), Fixtures.MANAGER)

        assertTrue(outcome.created)
        assertEquals(PartnerStatus.ACTIVE, outcome.partner.status)
        assertEquals(1, outcome.partner.contacts.size)
        assertEquals(listOf("PARTNER_REGISTERED"), world.audit.actions())
    }

    @Test
    fun `P1_2 the same registry code returns the existing partner and creates nothing`() {
        val first = world.partners.register(RegisterPartnerCommand("12345678", "Matemaatika OÜ", "TLU-1001", emptyList()), Fixtures.MANAGER)
        val second = world.partners.register(RegisterPartnerCommand("12345678", "Matemaatika", "TLU-2002", emptyList()), Fixtures.MANAGER)

        assertFalse(second.created)
        assertEquals(first.partner.id, second.partner.id)
        assertEquals(1, world.partnersRepo.items.size)
    }

    @Test
    fun `self registration needs the privacy notice and creates a pending partner`() {
        assertFailsWith<InvalidInputException> {
            world.partners.selfRegister(SelfRegistrationCommand("12345678", "BestElectric OÜ", contact, null, emptyList(), false))
        }
        val reference = world.partners.selfRegister(SelfRegistrationCommand("12345678", "BestElectric OÜ", contact, null, emptyList(), true))

        val partner = world.partnersRepo.items.getValue(reference)
        assertEquals(PartnerStatus.PENDING_APPROVAL, partner.status)
        assertEquals("2026-11", partner.privacyNoticeVersion)
    }

    @Test
    fun `self registration of a known company does not reveal that it exists`() {
        val existing = world.partners.register(RegisterPartnerCommand("12345678", "Matemaatika OÜ", "TLU-1001", emptyList()), Fixtures.MANAGER)
        val reference = world.partners.selfRegister(SelfRegistrationCommand("12345678", "Matemaatika OÜ", contact, null, emptyList(), true))

        assertNotEquals(existing.partner.id, reference)
        assertEquals(1, world.partnersRepo.items.size)
        assertTrue("PARTNER_SELF_REGISTRATION_DUPLICATE" in world.audit.actions())
    }

    @Test
    fun `audit records never contain personal data`() {
        world.partners.selfRegister(SelfRegistrationCommand("12345678", "BestElectric OÜ", contact, null, emptyList(), true))
        val text = world.audit.entries.joinToString { it.toString() }
        assertFalse(text.contains("mari", ignoreCase = true))
        assertFalse(text.contains("5123"))
    }
}
