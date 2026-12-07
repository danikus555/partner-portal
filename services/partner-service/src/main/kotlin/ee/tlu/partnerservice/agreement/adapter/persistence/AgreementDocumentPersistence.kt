package ee.tlu.partnerservice.agreement.adapter.persistence

import ee.tlu.partnerservice.agreement.application.AgreementDocumentRepository
import ee.tlu.partnerservice.agreement.domain.AgreementDocument
import ee.tlu.partnerservice.agreement.domain.ArchiveStatus
import ee.tlu.partnerservice.agreement.domain.DocumentDetails
import ee.tlu.partnerservice.agreement.domain.DocumentType
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Metadata only; the bytes live in the same row but are read and written with plain JDBC. */
@Entity
@Table(name = "agreement_document")
class AgreementDocumentEntity(
    @Id var id: UUID,
    var agreementId: UUID,
    var fileName: String,
    @Enumerated(EnumType.STRING) var documentType: DocumentType,
    var contentType: String,
    var sizeBytes: Long,
    var sha256: String,
    var description: String?,
    var uploadedBy: String,
    var uploadedAt: Instant,
    @Enumerated(EnumType.STRING) var archiveStatus: ArchiveStatus,
    var webDesktopName: String? = null,
    var webDesktopUrl: String? = null,
)

interface AgreementDocumentJpaRepository : JpaRepository<AgreementDocumentEntity, UUID> {
    fun findByAgreementIdOrderByUploadedAt(agreementId: UUID): List<AgreementDocumentEntity>
    fun countByAgreementId(agreementId: UUID): Int

    @Modifying
    @Query(
        nativeQuery = true,
        value = """delete from agreement_document d using agreement a
                   where d.agreement_id = a.id and a.status in ('EXPIRED', 'TERMINATED') and a.valid_until < :cutoff""",
    )
    fun deleteForAgreementsEndedBefore(@Param("cutoff") cutoff: LocalDate): Int
}

@Component
class AgreementDocumentPersistenceAdapter(
    private val jpa: AgreementDocumentJpaRepository,
    private val jdbc: JdbcClient,
) : AgreementDocumentRepository {
    override fun save(document: AgreementDocument, content: ByteArray?): AgreementDocument {
        val entity = jpa.findById(document.id).orElseGet {
            AgreementDocumentEntity(
                document.id, document.agreementId, document.fileName, document.type, document.type.contentType,
                document.sizeBytes, document.sha256, document.description, document.uploadedBy, document.uploadedAt,
                document.archiveStatus,
            )
        }
        entity.archiveStatus = document.archiveStatus
        entity.description = document.details.description
        entity.webDesktopName = document.details.webDesktopName
        entity.webDesktopUrl = document.details.webDesktopUrl
        val saved = jpa.saveAndFlush(entity)
        if (content != null) {
            jdbc.sql("update agreement_document set content = :content where id = :id")
                .param("content", content)
                .param("id", document.id)
                .update()
        }
        return saved.toDomain()
    }

    override fun findById(id: UUID) = jpa.findById(id).orElse(null)?.toDomain()

    override fun findByAgreement(agreementId: UUID) = jpa.findByAgreementIdOrderByUploadedAt(agreementId).map { it.toDomain() }

    override fun content(id: UUID): ByteArray? =
        jdbc.sql("select content from agreement_document where id = :id").param("id", id).query(ByteArray::class.java).optional().orElse(null)

    override fun countByAgreement(agreementId: UUID) = jpa.countByAgreementId(agreementId)

    override fun deleteForAgreementsEndedBefore(cutoff: LocalDate) = jpa.deleteForAgreementsEndedBefore(cutoff)

    private fun AgreementDocumentEntity.toDomain() = AgreementDocument.restore(
        id, agreementId, fileName, documentType, sizeBytes, sha256, DocumentDetails(description, webDesktopName, webDesktopUrl),
        uploadedBy, uploadedAt, archiveStatus,
    )
}
