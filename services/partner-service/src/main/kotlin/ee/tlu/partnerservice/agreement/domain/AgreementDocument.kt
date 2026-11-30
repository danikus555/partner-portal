package ee.tlu.partnerservice.agreement.domain

import ee.tlu.platform.kernel.InvalidInputException
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat
import java.util.UUID

enum class ArchiveStatus { LOCAL, SENT_TO_WEBDESKTOP }

/** The file types accepted for agreement documents, recognised from their first bytes. */
enum class DocumentType(val contentType: String, val extensions: Set<String>) {
    PDF("application/pdf", setOf("pdf")),
    DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document", setOf("docx")),
    PNG("image/png", setOf("png")),
    JPEG("image/jpeg", setOf("jpg", "jpeg")),
    ;

    companion object {
        /** Content sniffing: the declared type or name alone is never trusted. */
        fun detect(bytes: ByteArray): DocumentType? = when {
            bytes.startsWith(0x25, 0x50, 0x44, 0x46, 0x2D) -> PDF // %PDF-
            bytes.startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> PNG
            bytes.startsWith(0xFF, 0xD8, 0xFF) -> JPEG
            bytes.startsWith(0x50, 0x4B, 0x03, 0x04) -> DOCX // a zip container; the extension must say docx
            else -> null
        }

        private fun ByteArray.startsWith(vararg magic: Int) =
            size >= magic.size && magic.indices.all { this[it] == magic[it].toByte() }
    }
}

/** Metadata of a stored agreement document. The content is kept separately and loaded only on download. */
class AgreementDocument private constructor(
    val id: UUID,
    val agreementId: UUID,
    val fileName: String,
    val type: DocumentType,
    val sizeBytes: Long,
    val sha256: String,
    val description: String?,
    val uploadedBy: String,
    val uploadedAt: Instant,
    archiveStatus: ArchiveStatus,
) {
    var archiveStatus = archiveStatus; private set

    fun markArchived() {
        archiveStatus = ArchiveStatus.SENT_TO_WEBDESKTOP
    }

    override fun toString() = "AgreementDocument(id=$id, agreementId=$agreementId, type=$type, size=$sizeBytes)"

    companion object {
        private val UNSAFE = Regex("[^\\p{L}\\p{N} ._()-]")

        fun create(
            id: UUID, agreementId: UUID, originalName: String?, content: ByteArray, description: String?,
            maxBytes: Long, uploadedBy: String, now: Instant,
        ): AgreementDocument {
            if (content.isEmpty()) throw InvalidInputException("file", "The file is empty")
            if (content.size > maxBytes) throw InvalidInputException("file", "The file is larger than ${maxBytes / 1024 / 1024} MB")
            val name = sanitiseFileName(originalName)
            val type = DocumentType.detect(content)
                ?: throw InvalidInputException("file", "Only PDF, DOCX, PNG and JPEG files are accepted")
            val extension = name.substringAfterLast('.', "").lowercase()
            if (extension !in type.extensions) {
                throw InvalidInputException("file", "The file name does not match its content (${type.name})")
            }
            val text = description?.trim()?.takeIf { it.isNotEmpty() }
            if (text != null && text.length > 500) throw InvalidInputException("description", "At most 500 characters")
            val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content))
            return AgreementDocument(id, agreementId, name, type, content.size.toLong(), sha, text, uploadedBy, now, ArchiveStatus.LOCAL)
        }

        /** Keeps the base name only, strips path parts and control or special characters. */
        fun sanitiseFileName(raw: String?): String {
            val base = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\').trim()
            val clean = UNSAFE.replace(base, "_").trimStart('.').take(150)
            if (clean.isBlank() || !clean.contains('.')) throw InvalidInputException("file", "The file needs a name with an extension")
            return clean
        }

        fun restore(
            id: UUID, agreementId: UUID, fileName: String, type: DocumentType, sizeBytes: Long, sha256: String,
            description: String?, uploadedBy: String, uploadedAt: Instant, archiveStatus: ArchiveStatus,
        ) = AgreementDocument(id, agreementId, fileName, type, sizeBytes, sha256, description, uploadedBy, uploadedAt, archiveStatus)
    }
}
