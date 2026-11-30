package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.partner.domain.RegistryCode
import ee.tlu.partnerservice.shared.domain.InvalidInputException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RegistryCodeTest {
    @ParameterizedTest
    @ValueSource(strings = ["12345678", "10137319", "80030185"])
    fun `accepts registry codes with a valid check digit`(code: String) {
        assertEquals(code, RegistryCode.of(code).value)
    }

    @ParameterizedTest
    @ValueSource(strings = ["12345670", "1234567", "123456789", "1234567a", ""])
    fun `rejects codes with the wrong format or check digit`(code: String) {
        assertFailsWith<InvalidInputException> { RegistryCode.of(code) }
    }

    @Test
    fun `trims surrounding whitespace`() {
        assertEquals("12345678", RegistryCode.of(" 12345678 ").value)
    }
}
