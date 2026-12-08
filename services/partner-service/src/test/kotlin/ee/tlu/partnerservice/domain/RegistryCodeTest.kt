package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.partner.domain.RegistryCode
import ee.tlu.platform.kernel.InvalidInputException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RegistryCodeTest {
    @ParameterizedTest
    @ValueSource(strings = ["12345678", "12345670", "1234567", "80030185", "1", "1234567890"])
    fun `accepts any number of up to 10 digits, without a check digit`(code: String) {
        assertEquals(code, RegistryCode.of(code).value)
    }

    @ParameterizedTest
    @ValueSource(strings = ["12345678901", "1234567a", "12 345", "-123", ""])
    fun `rejects anything that is not a number of up to 10 digits`(code: String) {
        assertFailsWith<InvalidInputException> { RegistryCode.of(code) }
    }

    @Test
    fun `trims surrounding whitespace`() {
        assertEquals("1234567", RegistryCode.of(" 1234567 ").value)
    }
}
