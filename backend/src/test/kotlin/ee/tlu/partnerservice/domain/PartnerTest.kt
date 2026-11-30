package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.partner.domain.ContactPerson
import ee.tlu.partnerservice.partner.domain.Partner
import ee.tlu.partnerservice.partner.domain.PartnerStatus
import ee.tlu.partnerservice.partner.domain.RegistryCode
import ee.tlu.partnerservice.shared.domain.BusinessRuleViolation
import ee.tlu.partnerservice.shared.domain.EmailAddress
import ee.tlu.partnerservice.shared.domain.PersonName
import ee.tlu.partnerservice.support.Fixtures
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class PartnerTest {
    private val contact = ContactPerson(UUID.randomUUID(), PersonName("Mari", "Kask"), EmailAddress.of("mari@firma.ee"), null)

    private fun selfRegistered() = Partner.selfRegister(
        UUID.randomUUID(), RegistryCode.of("12345678"), "Matemaatika OÜ", contact, null, emptyList(), "2026-11", Fixtures.NOW,
    )

    @Test
    fun `staff registration is active at once`() {
        val partner = Partner.registerByStaff(UUID.randomUUID(), RegistryCode.of("12345678"), "Matemaatika OÜ", "TLU-1001", emptyList(), Fixtures.MANAGER, Fixtures.NOW)
        assertEquals(PartnerStatus.ACTIVE, partner.status)
    }

    @Test
    fun `self registration waits for approval and can be approved once`() {
        val partner = selfRegistered()
        assertEquals(PartnerStatus.PENDING_APPROVAL, partner.status)
        assertFalse(partner.isActive)

        partner.approve(Fixtures.APPROVER, Fixtures.NOW)

        assertEquals(PartnerStatus.ACTIVE, partner.status)
        assertEquals("approver1", partner.decidedBy)
        assertFailsWith<BusinessRuleViolation> { partner.approve(Fixtures.APPROVER, Fixtures.NOW) }
    }

    @Test
    fun `rejected partner cannot get contacts`() {
        val partner = selfRegistered()
        partner.reject(Fixtures.APPROVER, "Unknown company", Fixtures.NOW)
        val other = ContactPerson(UUID.randomUUID(), PersonName("Jaan", "Tamm"), EmailAddress.of("jaan@firma.ee"), null)
        assertFailsWith<BusinessRuleViolation> { partner.addContact(other) }
    }

    @Test
    fun `contact e-mails are unique per partner`() {
        val partner = selfRegistered()
        val duplicate = ContactPerson(UUID.randomUUID(), PersonName("M", "K"), EmailAddress.of("MARI@firma.ee"), null)
        assertFailsWith<BusinessRuleViolation> { partner.addContact(duplicate) }
    }

    @Test
    fun `personal data is masked in toString`() {
        assertEquals("ContactPerson(id=${contact.id}, name=M*** K***, email=m***@firma.ee)", contact.toString())
    }
}
