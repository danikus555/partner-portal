package ee.tlu.partnerservice.access.adapter.persistence

import ee.tlu.partnerservice.access.application.AccessRequestRepository
import ee.tlu.partnerservice.access.domain.AccessRequest
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.access.domain.AdditionalAccess
import ee.tlu.partnerservice.access.domain.SystemEnvironment
import ee.tlu.partnerservice.access.domain.ExternalSystem
import ee.tlu.partnerservice.access.domain.AffiliationType
import ee.tlu.partnerservice.access.domain.IdentityMatchStatus
import ee.tlu.partnerservice.access.domain.RequestedPerson
import ee.tlu.partnerservice.identity.adapter.persistence.NationalIdColumns
import ee.tlu.partnerservice.shared.adapter.persistence.StringSetConverter
import ee.tlu.partnerservice.shared.adapter.persistence.toPage
import ee.tlu.partnerservice.shared.adapter.persistence.toSpring
import ee.tlu.platform.kernel.Page
import ee.tlu.platform.kernel.PageRequest
import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.PersonName
import ee.tlu.platform.kernel.ValidityPeriod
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
    @jakarta.persistence.Embedded
    @jakarta.persistence.AttributeOverrides(
        jakarta.persistence.AttributeOverride(name = "country", column = Column(name = "req_national_id_country")),
        jakarta.persistence.AttributeOverride(name = "hash", column = Column(name = "req_national_id_hash")),
        jakarta.persistence.AttributeOverride(name = "encrypted", column = Column(name = "req_national_id_encrypted")),
        jakarta.persistence.AttributeOverride(name = "masked", column = Column(name = "req_national_id_masked")),
    )
    var reqNationalId: NationalIdColumns?,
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
    @Version var version: Long? = null,
    @Convert(converter = StringSetConverter::class) var extraSystems: Set<String> = emptySet(),
    var extraSystemsOther: String? = null,
    var extraAccessComment: String? = null,
    var serviceSystem: String? = null,
    @Enumerated(EnumType.STRING) var serviceEnvironment: SystemEnvironment? = null,
    @Convert(converter = StringSetConverter::class) var extraEnvironments: Set<String> = emptySet(),
)

interface AccessRequestJpaRepository : JpaRepository<AccessRequestEntity, UUID> {
    fun findByAgreementIdOrderByCreatedAt(agreementId: UUID): List<AccessRequestEntity>
    fun findByPersonId(personId: UUID): List<AccessRequestEntity>
    fun findByStatus(status: AccessRequestStatus, pageable: org.springframework.data.domain.Pageable): org.springframework.data.domain.Page<AccessRequestEntity>
    fun findByStatusAndValidUntilBefore(status: AccessRequestStatus, date: LocalDate): List<AccessRequestEntity>

    @Query("select a from AccessRequestEntity a where a.personId = :personId and a.status = :status")
    fun findByPersonAndStatus(@Param("personId") personId: UUID, @Param("status") status: AccessRequestStatus): List<AccessRequestEntity>

    /**
     * Persons whose relationships have all ended before [cutoff] and whose data is not anonymised yet.
     * A revoked relationship ends on the revocation day if that came first.
     */
    @Query(
        nativeQuery = true,
        value = """select person_id from access_request where person_id is not null group by person_id
                   having bool_and(status in ('EXPIRED', 'REVOKED'))
                      and max(case when status = 'REVOKED' and decided_at is not null
                               then least(valid_until, cast(decided_at at time zone :zone as date)) else valid_until end) < :cutoff
                      and bool_or(req_first_name <> 'ANONYMISED')""",
    )
    fun findPersonsEndedBefore(@Param("cutoff") cutoff: LocalDate, @Param("zone") zone: String): List<UUID>

    /** Closed requests that never got a person (rejected manual reviews) and whose snapshot is still kept. */
    @Query(
        "select a from AccessRequestEntity a where a.personId is null and a.status = :status and a.decidedAt < :cutoff and a.reqFirstName <> 'ANONYMISED'",
    )
    fun findUnlinkedClosedBefore(@Param("status") status: AccessRequestStatus, @Param("cutoff") cutoff: Instant): List<AccessRequestEntity>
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

    override fun findApprovedByPerson(personId: UUID) =
        jpa.findByPersonAndStatus(personId, AccessRequestStatus.APPROVED).map { it.toDomain() }

    override fun findPersonsEndedBefore(cutoff: LocalDate, zone: java.time.ZoneId) = jpa.findPersonsEndedBefore(cutoff, zone.id)

    override fun findUnlinkedRevokedBefore(cutoff: Instant) =
        jpa.findUnlinkedClosedBefore(AccessRequestStatus.REVOKED, cutoff).map { it.toDomain() }

    override fun save(request: AccessRequest): AccessRequest {
        val entity = jpa.findById(request.id).orElseGet {
            AccessRequestEntity(
                request.id, request.agreementId, request.partnerId, null, "", "", null, null,
                request.affiliations.map { it.name }.toSet(), request.entitlements, emptySet(),
                request.period.validFrom, request.period.validUntil, request.status, request.identityMatch,
                request.requestedBy, request.createdAt, null, null, null,
            )
        }
        entity.apply {
            personId = request.personId
            reqFirstName = request.requestedPerson.name.firstName
            reqLastName = request.requestedPerson.name.lastName
            reqEmail = request.requestedPerson.email?.value
            reqNationalId = NationalIdColumns.of(request.requestedPerson.nationalId)
            candidates = request.candidatePersonIds.map { it.toString() }.toSet()
            validFrom = request.period.validFrom
            validUntil = request.period.validUntil
            status = request.status
            identityMatch = request.identityMatch
            decidedBy = request.decidedBy
            decidedAt = request.decidedAt
            decisionReason = request.decisionReason
            extraSystems = request.additionalAccess.systems.map { it.name }.toSet()
            extraSystemsOther = request.additionalAccess.otherSystems
            extraAccessComment = request.additionalAccess.comment
            serviceSystem = request.serviceSystem
            serviceEnvironment = request.serviceEnvironment
            extraEnvironments = request.additionalAccess.environments.map { it.name }.toSet()
        }
        return jpa.saveAndFlush(entity).toDomain()
    }

    private fun AccessRequestEntity.toDomain() = AccessRequest.restore(
        id = id,
        agreementId = agreementId,
        partnerId = partnerId,
        personId = personId,
        requestedPerson = RequestedPerson(
            PersonName(reqFirstName, reqLastName), reqEmail?.let { EmailAddress.of(it) }, reqNationalId?.toDomain(),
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
        version = version ?: 0,
        additionalAccess = AdditionalAccess(
            extraSystems.map { ExternalSystem.valueOf(it) }.toSet(), extraSystemsOther, extraAccessComment,
            extraEnvironments.map { SystemEnvironment.valueOf(it) }.toSet(),
        ),
        serviceSystem = serviceSystem,
        serviceEnvironment = serviceEnvironment,
    )
}
