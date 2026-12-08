package ee.tlu.partnerservice.agreement.application

import ee.tlu.partnerservice.agreement.domain.AgreementDocument
import ee.tlu.partnerservice.agreement.domain.DocumentDetails
import ee.tlu.partnerservice.agreement.domain.AgreementStatus
import ee.tlu.partnerservice.agreement.domain.ArchiveStatus
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.IdGenerator
import ee.tlu.platform.kernel.NotFoundException
import ee.tlu.platform.kernel.rule
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

interface AgreementDocumentRepository {
    fun save(document: AgreementDocument, content: ByteArray?): AgreementDocument
    fun findById(id: UUID): AgreementDocument?
    fun findByAgreement(agreementId: UUID): List<AgreementDocument>
    fun content(id: UUID): ByteArray?
    fun countByAgreement(agreementId: UUID): Int
    /** Deletes the documents of agreements that ended (expired or terminated) before [cutoff]. */
    fun deleteForAgreementsEndedBefore(cutoff: LocalDate): Int
}

/**
 * Hand-over of documents to the document register (WebDesktop at TLÜ, see portal.document-register.*).
 * Its API is not known yet, so the only adapter today is one that is not connected.
 */
interface DocumentArchive {
    /** Shown to users, e.g. "WebDesktop". */
    val name: String
    /** False until an adapter for the register exists and is enabled. */
    val connected: Boolean
    /** Returns true when the register accepted the document. */
    fun send(document: AgreementDocument, content: ByteArray): Boolean
}

data class DocumentSettings(val maxBytes: Long = 10L * 1024 * 1024, val maxPerAgreement: Int = 20)

class DocumentContent(val document: AgreementDocument, val bytes: ByteArray)

@Transactional
class AgreementDocumentService(
    private val documents: AgreementDocumentRepository,
    private val agreements: AgreementService,
    private val archive: DocumentArchive,
    private val audit: AuditTrail,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val settings: DocumentSettings,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun upload(
        agreementId: UUID, fileName: String?, content: ByteArray, details: DocumentDetails, actor: Actor,
    ): AgreementDocument {
        val agreement = agreements.get(agreementId)
        rule(agreement.status != AgreementStatus.EXPIRED && agreement.status != AgreementStatus.TERMINATED, "AGREEMENT_CLOSED") {
            "Documents cannot be added to an ended agreement"
        }
        rule(documents.countByAgreement(agreementId) < settings.maxPerAgreement, "TOO_MANY_DOCUMENTS") {
            "At most ${settings.maxPerAgreement} documents per agreement"
        }
        val document = AgreementDocument.create(
            ids.newId(), agreementId, fileName, content, details, settings.maxBytes, actor.id, clock.instant(),
        )
        val saved = documents.save(document, content)
        audit.record(actor, "DOCUMENT_UPLOADED", AGGREGATE, saved.id, mapOf("agreementId" to "$agreementId", "sha256" to saved.sha256))
        log.info("Document {} stored for agreement {} ({} bytes)", saved.id, agreementId, saved.sizeBytes)
        return saved
    }

    @Transactional(readOnly = true)
    fun list(agreementId: UUID): List<AgreementDocument> {
        agreements.get(agreementId)
        return documents.findByAgreement(agreementId)
    }

    /** Fills in or corrects the description and the link. */
    fun describe(id: UUID, details: DocumentDetails, actor: Actor): AgreementDocument {
        val document = documents.findById(id) ?: throw NotFoundException("Document")
        document.describe(details)
        val saved = documents.save(document, null)
        audit.record(
            actor, "DOCUMENT_DETAILS_CHANGED", AGGREGATE, id,
            mapOf("linked" to "${details.link != null}"),
        )
        return saved
    }

    fun download(id: UUID, actor: Actor): DocumentContent {
        val document = documents.findById(id) ?: throw NotFoundException("Document")
        val bytes = documents.content(id) ?: throw NotFoundException("Document")
        audit.record(actor, "DOCUMENT_DOWNLOADED", AGGREGATE, id)
        return DocumentContent(document, bytes)
    }

    /** "Send to document register": hands the file to the document register (WebDesktop) once it is connected. */
    fun sendToArchive(id: UUID, actor: Actor): AgreementDocument {
        val document = documents.findById(id) ?: throw NotFoundException("Document")
        rule(archive.connected, "DOCUMENT_REGISTER_NOT_CONNECTED") { "${archive.name} is not connected yet" }
        rule(document.archiveStatus == ArchiveStatus.LOCAL, "ALREADY_SENT") { "The document was already sent to ${archive.name}" }
        val bytes = documents.content(id) ?: throw NotFoundException("Document")
        rule(archive.send(document, bytes), "DOCUMENT_REGISTER_REFUSED") { "${archive.name} did not accept the document; try again later" }
        document.markArchived()
        audit.record(actor, "DOCUMENT_ARCHIVED", AGGREGATE, id)
        return documents.save(document, null)
    }

    /** Retention (portal.retention.documents). */
    fun deleteForAgreementsEndedBefore(cutoff: LocalDate): Int {
        val deleted = documents.deleteForAgreementsEndedBefore(cutoff)
        if (deleted > 0) log.info("Deleted {} agreement documents past retention", deleted)
        return deleted
    }

    companion object {
        const val AGGREGATE = "AgreementDocument"
    }
}
