package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.identity.adapter.AesGcmNationalIdVault
import ee.tlu.partnerservice.identity.domain.NationalIdentifier
import ee.tlu.partnerservice.support.Fixtures
import ee.tlu.platform.kernel.InvalidInputException
import ee.tlu.platform.logging.MaskingConverter
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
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

    private val vault = AesGcmNationalIdVault(Fixtures.HMAC_SECRET, Fixtures.AES_KEY)

    @Test
    fun `national ids are hashed with a key, deterministically and case-insensitively`() {
        val a = vault.protect("EE", "49403136526")
        val b = vault.protect("ee", " 49403136526 ")
        assertEquals(a.hash, b.hash)
        assertEquals(64, a.hash.value.length)
        assertFalse(a.hash.value.contains("49403136526"))
        val otherKey = AesGcmNationalIdVault(Fixtures.HMAC_SECRET.reversed(), Fixtures.AES_KEY)
        assertNotEquals(a.hash, otherKey.protect("EE", "49403136526").hash)
    }

    @Test
    fun `national ids are encrypted with a fresh IV and can be revealed with the key only`() {
        val a = vault.protect("EE", "49403136526")
        val b = vault.protect("EE", "49403136526")
        assertNotEquals(a.encrypted, b.encrypted)
        assertTrue(a.encrypted.startsWith("v1:"))
        assertEquals("49403136526", vault.reveal(a))
        assertEquals("EE *******6526", a.masked)
        assertFalse(a.toString().contains("49403136526"))
    }

    @Test
    fun `foreign identifiers need a country and a plausible value`() {
        assertEquals("FI *******123A", vault.protect("fi", "010190-123a").masked)
        assertFailsWith<InvalidInputException> { vault.protect("FIN", "010190-123A") }
        assertFailsWith<InvalidInputException> { vault.protect("LV", "a b") }
    }

    @Test
    fun `Estonian personal codes need 11 digits, without a check digit so test codes work`() {
        val ok = { v: String -> runCatching { NationalIdentifier.normalise("EE", v) }.isSuccess }
        assertTrue(ok("49403136526"))
        assertTrue(ok("11111111111"))
        assertTrue(ok("49403136527"))
        assertFalse(ok("4940313652"))
        assertFalse(ok("494031365261"))
        assertFalse(ok("4940313652A"))
        assertTrue(runCatching { NationalIdentifier.normalise("FI", "010190-123A") }.isSuccess)
        assertFalse(runCatching { NationalIdentifier.normalise("FIN", "010190-123A") }.isSuccess)
    }

    @Test
    fun `weak keys are refused at start-up`() {
        assertTrue(runCatching { AesGcmNationalIdVault("short", Fixtures.AES_KEY) }.isFailure)
        assertTrue(runCatching { AesGcmNationalIdVault(Fixtures.HMAC_SECRET, "c2hvcnQ=") }.isFailure)
    }
}
