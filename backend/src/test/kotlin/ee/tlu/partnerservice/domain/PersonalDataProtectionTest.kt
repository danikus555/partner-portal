package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.identity.adapter.HmacNationalIdProtector
import ee.tlu.partnerservice.identity.adapter.NationalIdMode
import ee.tlu.partnerservice.shared.adapter.logging.MaskingConverter
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PersonalDataProtectionTest {
    @Test
    fun `log masking hides e-mails, personal codes and phone numbers`() {
        val masked = MaskingConverter.mask("user mari.kask@firma.ee code 49403136526 phone +372 5123 4567 mobile 51234567")
        assertEquals("user m***@firma.ee code *********** phone ***PHONE*** mobile ***PHONE***", masked)
    }

    @Test
    fun `log masking leaves ids, dates and times alone`() {
        val line = "Agreement 3f2a6c1e-8b1d-4e7a-9c55-0a1b2c3d4e5f valid 2026-12-01 to 2027-06-30 at 05:00 attempt 3"
        assertEquals(line, MaskingConverter.mask(line))
    }

    private val secret = "0123456789abcdef0123456789abcdef"

    @Test
    fun `national ids are hashed with a key, deterministically and case-insensitively`() {
        val protector = HmacNationalIdProtector(secret, NationalIdMode.HASH)
        val a = protector.protect("EE", "49403136526")!!
        assertEquals(a, protector.protect("ee", " 49403136526 "))
        assertEquals(64, a.value.length)
        assertFalse(a.value.contains("49403136526"))
        assertNotEquals(a, HmacNationalIdProtector(secret.reversed(), NationalIdMode.HASH).protect("EE", "49403136526"))
    }

    @Test
    fun `discard mode keeps no national id at all`() {
        assertNull(HmacNationalIdProtector("", NationalIdMode.DISCARD).protect("EE", "49403136526"))
    }

    @Test
    fun `hash mode refuses a short key`() {
        assertTrue(runCatching { HmacNationalIdProtector("short", NationalIdMode.HASH) }.isFailure)
    }
}
