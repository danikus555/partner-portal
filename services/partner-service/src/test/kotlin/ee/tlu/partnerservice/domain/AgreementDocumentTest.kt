package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.agreement.domain.AgreementDocument
import ee.tlu.partnerservice.agreement.domain.DocumentType
import ee.tlu.partnerservice.support.Fixtures
import ee.tlu.platform.kernel.InvalidInputException
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AgreementDocumentTest {
    private val pdf = "%PDF-1.7\n1 0 obj\n".toByteArray()

    private fun create(name: String?, content: ByteArray, max: Long = 1024) =
        AgreementDocument.create(UUID.randomUUID(), UUID.randomUUID(), name, content, " signed ", max, "manager1", Fixtures.NOW)

    @Test
    fun `a pdf is stored with its checksum and a trimmed description`() {
        val doc = create("Leping 2026.pdf", pdf)
        assertEquals(DocumentType.PDF, doc.type)
        assertEquals(pdf.size.toLong(), doc.sizeBytes)
        assertEquals(64, doc.sha256.length)
        assertEquals("signed", doc.description)
    }

    @Test
    fun `the type comes from the content, not from the name`() {
        assertFailsWith<InvalidInputException> { create("script.pdf", "<script>alert(1)</script>".toByteArray()) }
        assertFailsWith<InvalidInputException> { create("leping.png", pdf) }
    }

    @Test
    fun `file names are reduced to a safe base name`() {
        assertEquals("passwd_.pdf", AgreementDocument.sanitiseFileName("../../etc/passwd>.pdf"))
        assertEquals("leping.pdf", AgreementDocument.sanitiseFileName("C:\\Users\\x\\leping.pdf"))
        assertFailsWith<InvalidInputException> { AgreementDocument.sanitiseFileName("noextension") }
    }

    @Test
    fun `empty and oversized files are refused`() {
        assertFailsWith<InvalidInputException> { create("a.pdf", ByteArray(0)) }
        assertFailsWith<InvalidInputException> { create("a.pdf", pdf + ByteArray(2000), max = 1024) }
    }
}
