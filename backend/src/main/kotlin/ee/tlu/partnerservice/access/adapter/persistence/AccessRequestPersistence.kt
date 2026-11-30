package ee.tlu.partnerservice.access.adapter.persistence

import ee.tlu.partnerservice.access.application.AccessRequestRepository
import ee.tlu.partnerservice.access.domain.AccessRequest
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.access.domain.AffiliationType
import ee.tlu.partnerservice.access.domain.IdentityMatchStatus
import ee.tlu.partnerservice.access.domain.RequestedPerson
import ee.tlu.partnerservice.identity.domain.NationalIdHash
import ee.tlu.partnerservice.shared.adapter.persistence.StringSetConverter
import ee.tlu.partnerservice.shared.adapter.persistence.toPage
import ee.tlu.partnerservice.shared.adapter.persistence.toSpring
import ee.tlu.partnerservice.shared.application.Page
import ee.tlu.partnerservice.shared.application.PageRequest
import ee.tlu.partnerservice.shared.domain.EmailAddress
import ee.tlu.partnerservice.shared.domain.PersonName
import ee.tlu.partnerservice.shared.domain.ValidityPeriod
import jakarta.persistence.Column
import jakarta.persistence.Convert
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Entity
@Table(name = "access_request")
class AccessRequestEntity(
    @Id var id: UUID,
    var agreementId: UUID,
    var partnerId: UUID,
    var personId: UUID?,
    var reqFirstName: String,
    var reqLastName: String,
    var reqEmail: String?,
    var reqNationalIdHash: String?,
    @Convert(converter = StringSetConverter::class) var affiliations: Set<String>,
    @Convert(converter = StringSetConverter::class) var entitlements: Set<String>,
    @Convert(converter = StringSetConverter::class) @Column(name = "candidate_person_ids") var candidates: Set<String>,
    var validFrom: LocalDate,
    var validUntil: LocalDate,
    @Enumerated(EnumType.STRING) var status: AccessRequestStatus,
    @Enumerated(EnumType.STRING) var identityMatch: IdentityMatchStatus,
    var requestedBy: String,
    var createdAt: Instant,
    var decidedBy: String?,
    var decidedAt: Instant?,
    var decisionReason: String?,
    var activated: Boolean,
    @Version var version: Long? = null,
)

interface AccessRequestJpaRepository : JpaRepository<AccessRequestEntity, UUID> {
    fun findByAgreementIdOrderByCreatedAt(agreementId: UUID): List<AccessRequestEntity>
    fun findByPersonId(personId: UUID): List<AccessRequestEntity>
    fun findByStatus(status: AccessRequestStatus, pageable: org.springframework.data.domain.Pageable): org.springframework.data.domain.Page<AccessRequestEntity>
    fun findByStatusAndValidUntilBefore(status: AccessRequestStatus, date: LocalDate): List<AccessRequestEntity>

    @Query("select a from AccessRequestEntity a where a.status = :status and a.activated = false and a.validFrom <= :date")
    fun findStartedNotActivated(@Param("status") status: AccessRequestStatus, @Param("date") date: LocalDate): List<AccessRequestEntity>
}

@Component
class AccessRequestPersistenceAdapter(private val jpa: AccessRequestJpaRepository) : AccessRequestRepository {
    override fun findById(id: UUID) = jpa.findById(id).orElse(null)?.toDomain()

    override fun findByAgreement(agreementId: UUID) = jpa.findByAgreementIdOrderByCreatedAt(agreementId).map { it.toDomain() }

    override fun findByPerson(personId: UUID) = jpa.findByPersonId(personId).map { it.toDomain() }

    override fun list(status: AccessRequestStatus?, page: PageRequest): Page<AccessRequest> {
        val pageable = page.toSpring(Sort.by("createdAt").descending())
        val result = if (status == null) jpa.findAll(pageable) else jpa.findByStatus(status, pageable)
        return result.toPage().map { it.toDomain() }
    }

    override fun findApprovedEndedBefore(date: LocalDate) =
        jpa.findByStatusAndValidUntilBefore(AccessRequestStatus.APPROVED, date).map { it.toDomain() }

    override fun findApprovedStartedNotActivated(onOrBefore: LocalDate) =
        jpa.findStartedNotActivated(AccessRequestStatus.APPROVED, onOrBefore).map { it.toDomain() }

    override fun save(request: AccessRequest): AccessRequest {
        val entity = jpa.findById(request.id).orElseGet {
            AccessRequestEntity(
                request.id, request.agreementId, request.partnerId, null, "", "", null, null,
                request.affiliations.map { it.name }.toSet(), request.entitlements, emptySet(),
                request.period.validFrom, request.period.validUntil, request.status, request.identityMatch,
                request.requestedBy, request.createdAt, null, null, null, false,
            )
        }
        entity.apply {
            personId = request.personId
            reqFirstName = request.requestedPerson.name.firstName
            reqLastName = request.requestedPerson.name.lastName
            reqEmail = request.requestedPerson.email?.value
            reqNationalIdHash = request.requestedPerson.nationalIdHash?.value
            candidates = request.candidatePersonIds.map { it.toString() }.toSet()
            validFrom = request.period.validFrom
            validUntil = request.period.validUntil
            status = request.status
            identityMatch = request.identityMatch
            decidedBy = request.decidedBy
            decidedAt = request.decidedAt
            decisionReason = request.decisionReason
            activated = request.activated
        }
        return jpa.saveAndFlush(entity).toDomain()
    }

    private fun AccessRequestEntity.toDomain() = AccessRequest.restore(
        id = id,
        agreementId = agreementId,
        partnerId = partnerId,
        personId = personId,
        requestedPerson = RequestedPerson(
            PersonName(reqFirstName, reqLastName), reqEmail?.let { EmailAddress.of(it) }, reqNationalIdHash?.let(::NationalIdHash),
        ),
        affiliations = affiliations.map { AffiliationType.valueOf(it) }.toSet(),
        entitlements = entitlements,
        period = ValidityPeriod(validFrom, validUntil),
        status = status,
        identityMatch = identityMatch,
        candidatePersonIds = candidates.map(UUID::fromString).sorted(),
        requestedBy = requestedBy,
        createdAt = createdAt,
        decidedBy = decidedBy,
        decidedAt = decidedAt,
        decisionReason = decisionReason,
        activated = activated,
        version = version ?: 0,
    )
}
