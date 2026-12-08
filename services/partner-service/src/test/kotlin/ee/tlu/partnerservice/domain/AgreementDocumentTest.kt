package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.agreement.domain.AgreementDocument
import ee.tlu.partnerservice.agreement.domain.DocumentDetails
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
        AgreementDocument.create(UUID.randomUUID(), UUID.randomUUID(), name, content, DocumentDetails.of(" signed ", null, null), max, "manager1", Fixtures.NOW)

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

    @Test
    fun `only the file is required, description and WebDesktop name and link can be added later`() {
        val doc = AgreementDocument.create(UUID.randomUUID(), UUID.randomUUID(), "leping.pdf", pdf, DocumentDetails.NONE, 1024, "manager1", Fixtures.NOW)
        assertEquals(null, doc.description)
        doc.describe(DocumentDetails.of(" Signed copy ", " WD-2026-145 ", "https://webdesktop.example.ee/doc/145"))
        assertEquals("Signed copy", doc.details.description)
        assertEquals("WD-2026-145", doc.details.webDesktopName)
        assertEquals("https://webdesktop.example.ee/doc/145", doc.details.webDesktopUrl)
        doc.describe(DocumentDetails.of("", "", ""))
        assertEquals(DocumentDetails.NONE, doc.details)
    }

    @Test
    fun `the WebDesktop link must be a full http or https link`() {
        listOf("javascript:alert(1)", "webdesktop/doc/1", "ftp://host/doc", "https://", "https://host/a b").forEach {
            assertFailsWith<InvalidInputException>(it) { DocumentDetails.of(null, null, it) }
        }
        assertFailsWith<InvalidInputException> { DocumentDetails.of(null, "x".repeat(201), null) }
    }
}
