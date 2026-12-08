package ee.tlu.partnerservice.agreement.adapter.persistence

import ee.tlu.partnerservice.agreement.application.AgreementRepository
import ee.tlu.partnerservice.agreement.domain.Agreement
import ee.tlu.partnerservice.agreement.domain.AgreementStatus
import ee.tlu.partnerservice.agreement.domain.AgreementType
import ee.tlu.partnerservice.agreement.domain.SourceSystem
import ee.tlu.platform.kernel.ValidityPeriod
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Entity
@Table(name = "agreement")
class AgreementEntity(
    @Id var id: UUID,
    var partnerId: UUID,
    var agreementNumber: String,
    @Enumerated(EnumType.STRING) var sourceSystem: SourceSystem,
    var documentReference: String?,
    @Enumerated(EnumType.STRING) @Column(name = "agreement_type") var type: AgreementType,
    var validFrom: LocalDate,
    var validUntil: LocalDate,
    var responsiblePersonId: String,
    @Enumerated(EnumType.STRING) var status: AgreementStatus,
    var createdBy: String,
    var createdAt: Instant,
    var approvedBy: String?,
    var approvedAt: Instant?,
    var approvedVersion: Long?,
    var terminationReason: String?,
    var description: String? = null,
    @Version var version: Long? = null,
)

interface AgreementJpaRepository : JpaRepository<AgreementEntity, UUID> {
    fun findByPartnerIdOrderByValidFromDesc(partnerId: UUID): List<AgreementEntity>
    fun existsByPartnerIdAndAgreementNumber(partnerId: UUID, agreementNumber: String): Boolean
    fun findByStatusAndValidUntilBefore(status: AgreementStatus, date: LocalDate): List<AgreementEntity>
}

@Component
class AgreementPersistenceAdapter(private val jpa: AgreementJpaRepository) : AgreementRepository {
    override fun findById(id: UUID) = jpa.findById(id).orElse(null)?.toDomain()

    override fun findByPartner(partnerId: UUID) = jpa.findByPartnerIdOrderByValidFromDesc(partnerId).map { it.toDomain() }

    override fun existsByPartnerAndNumber(partnerId: UUID, agreementNumber: String) =
        jpa.existsByPartnerIdAndAgreementNumber(partnerId, agreementNumber)

    override fun findApprovedEndedBefore(date: LocalDate) =
        jpa.findByStatusAndValidUntilBefore(AgreementStatus.APPROVED, date).map { it.toDomain() }

    override fun save(agreement: Agreement): Agreement {
        val entity = jpa.findById(agreement.id).orElse(null)
        val target = entity ?: AgreementEntity(
            agreement.id, agreement.partnerId, agreement.agreementNumber, agreement.sourceSystem, null, agreement.type,
            agreement.period.validFrom, agreement.period.validUntil, agreement.responsiblePersonId, agreement.status,
            agreement.createdBy, agreement.createdAt, null, null, null, null,
        )
        target.apply {
            agreementNumber = agreement.agreementNumber
            documentReference = agreement.documentReference
            description = agreement.description
            validFrom = agreement.period.validFrom
            validUntil = agreement.period.validUntil
            responsiblePersonId = agreement.responsiblePersonId
            status = agreement.status
            approvedBy = agreement.approvedBy
            approvedAt = agreement.approvedAt
            approvedVersion = agreement.approvedVersion
            terminationReason = agreement.terminationReason
        }
        return jpa.saveAndFlush(target).toDomain()
    }

    private fun AgreementEntity.toDomain() = Agreement.restore(
        id, partnerId, agreementNumber, sourceSystem, documentReference, type, ValidityPeriod(validFrom, validUntil),
        responsiblePersonId, status, createdBy, createdAt, approvedBy, approvedAt, approvedVersion, terminationReason, version ?: 0, description,
    )
}
