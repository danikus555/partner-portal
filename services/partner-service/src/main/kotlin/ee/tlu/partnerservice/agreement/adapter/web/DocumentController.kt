package ee.tlu.partnerservice.agreement.adapter.web

import ee.tlu.partnerservice.agreement.domain.DocumentDetails
import ee.tlu.partnerservice.api.model.DocumentDetailsUpdateDto
import ee.tlu.partnerservice.agreement.application.AgreementDocumentService
import ee.tlu.partnerservice.agreement.domain.AgreementDocument
import ee.tlu.partnerservice.api.DocumentsApi
import ee.tlu.partnerservice.api.model.AgreementDocumentDto
import ee.tlu.partnerservice.shared.adapter.web.toOffset
import ee.tlu.platform.security.CurrentActor
import org.springframework.core.io.ByteArrayResource
import org.springframework.core.io.Resource
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.UUID

@RestController
class DocumentController(private val documents: AgreementDocumentService, private val actor: CurrentActor) : DocumentsApi {
    override fun listAgreementDocuments(agreementId: UUID) = ResponseEntity.ok(documents.list(agreementId).map { it.toDto() })

    override fun uploadAgreementDocument(
        agreementId: UUID, file: MultipartFile, description: String?, webDesktopName: String?, webDesktopUrl: String?,
    ): ResponseEntity<AgreementDocumentDto> {
        val details = DocumentDetails.of(description, webDesktopName, webDesktopUrl)
        val saved = documents.upload(agreementId, file.originalFilename, file.bytes, details, actor.get())
        return ResponseEntity.created(URI.create("/api/v1/documents/${saved.id}/content")).body(saved.toDto())
    }

    override fun updateDocumentDetails(documentId: UUID, documentDetailsUpdateDto: DocumentDetailsUpdateDto): ResponseEntity<AgreementDocumentDto> {
        val d = documentDetailsUpdateDto
        return ResponseEntity.ok(documents.describe(documentId, DocumentDetails.of(d.description, d.webDesktopName, d.webDesktopUrl), actor.get()).toDto())
    }

    override fun downloadDocument(documentId: UUID): ResponseEntity<Resource> {
        val content = documents.download(documentId, actor.get())
        val disposition = ContentDisposition.attachment().filename(content.document.fileName, StandardCharsets.UTF_8).build()
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(content.document.type.contentType))
            .contentLength(content.bytes.size.toLong())
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .header("X-Content-Type-Options", "nosniff")
            .body(ByteArrayResource(content.bytes))
    }
}

internal fun AgreementDocument.toDto() = AgreementDocumentDto(
    id = id,
    agreementId = agreementId,
    fileName = fileName,
    contentType = type.contentType,
    sizeBytes = sizeBytes,
    sha256 = sha256,
    uploadedBy = uploadedBy,
    uploadedAt = uploadedAt.toOffset(),
    archiveStatus = AgreementDocumentDto.ArchiveStatus.forValue(archiveStatus.name),
    description = description,
    webDesktopName = details.webDesktopName,
    webDesktopUrl = details.webDesktopUrl,
)
