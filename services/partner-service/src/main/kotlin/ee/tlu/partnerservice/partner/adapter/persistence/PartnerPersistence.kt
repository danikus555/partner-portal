package ee.tlu.partnerservice.partner.adapter.persistence

import ee.tlu.partnerservice.partner.application.PartnerRepository
import ee.tlu.partnerservice.partner.domain.ContactPerson
import ee.tlu.partnerservice.partner.domain.IntendedWork
import ee.tlu.partnerservice.partner.domain.WorkType
import ee.tlu.partnerservice.partner.domain.Partner
import ee.tlu.partnerservice.partner.domain.PartnerSource
import ee.tlu.partnerservice.partner.domain.PartnerStatus
import ee.tlu.partnerservice.partner.domain.ProposedWorker
import ee.tlu.partnerservice.partner.domain.RegistryCode
import ee.tlu.partnerservice.partner.domain.SuggestedRole
import ee.tlu.partnerservice.shared.adapter.persistence.toPage
import ee.tlu.partnerservice.shared.adapter.persistence.toSpring
import ee.tlu.platform.kernel.Page
import ee.tlu.platform.kernel.PageRequest
import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.PersonName
import ee.tlu.platform.kernel.ValidityPeriod
import jakarta.persistence.CascadeType
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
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
@Table(name = "partner")
class PartnerEntity(
    @Id var id: UUID,
    var registryCode: String,
    var name: String,
    @Enumerated(EnumType.STRING) var status: PartnerStatus,
    @Enumerated(EnumType.STRING) var source: PartnerSource,
    var tluOwnerId: String?,
    var tluContactEmail: String?,
    var privacyNoticeVersion: String?,
    var createdBy: String,
    var createdAt: Instant,
    var decidedBy: String?,
    var decidedAt: Instant?,
    var decisionReason: String?,
    @Version var version: Long? = null,
    var workType: String? = null,
    var workDescription: String? = null,
) {
    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "partner_id", nullable = false)
    @OrderBy("position")
    var contacts: MutableList<PartnerContactEntity> = mutableListOf()

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "partner_id", nullable = false)
    @OrderBy("position")
    var proposedWorkers: MutableList<ProposedWorkerEntity> = mutableListOf()
}

@Entity
@Table(name = "partner_contact")
class PartnerContactEntity(
    @Id var id: UUID,
    var position: Int,
    var firstName: String,
    var lastName: String,
    var email: String,
    var phone: String?,
)

@Entity
@Table(name = "partner_proposed_worker")
class ProposedWorkerEntity(
    @Id var id: UUID,
    var position: Int,
    var firstName: String,
    var lastName: String,
    var email: String,
    var workDescription: String?,
    var validFrom: LocalDate,
    var validUntil: LocalDate,
    var suggestedRole: String? = null,
)

interface PartnerJpaRepository : JpaRepository<PartnerEntity, UUID> {
    fun findByRegistryCode(registryCode: String): PartnerEntity?

    @Query(
        """select p from PartnerEntity p
           where (:status is null or p.status = :status)
             and (:q is null or lower(p.name) like lower(concat('%', cast(:q as string), '%')) or p.registryCode like concat(cast(:q as string), '%'))""",
    )
    fun search(@Param("q") q: String?, @Param("status") status: PartnerStatus?, pageable: org.springframework.data.domain.Pageable):
        org.springframework.data.domain.Page<PartnerEntity>

    @org.springframework.data.jpa.repository.Modifying
    @Query(
        nativeQuery = true,
        value = """update partner_contact set first_name = 'ANONYMISED', last_name = 'ANONYMISED',
                   email = 'anonymised@example.invalid', phone = null
                   where first_name <> 'ANONYMISED' and partner_id in
                   (select id from partner where status = 'REJECTED' and decided_at < :cutoff)""",
    )
    fun anonymiseRejectedContacts(@Param("cutoff") cutoff: java.time.Instant): Int

    @org.springframework.data.jpa.repository.Modifying
    @Query(
        nativeQuery = true,
        value = """update partner_proposed_worker set first_name = 'ANONYMISED', last_name = 'ANONYMISED',
                   email = 'anonymised@example.invalid', work_description = null
                   where first_name <> 'ANONYMISED' and partner_id in
                   (select id from partner where status = 'REJECTED' and decided_at < :cutoff)""",
    )
    fun anonymiseRejectedWorkers(@Param("cutoff") cutoff: java.time.Instant): Int

    @org.springframework.data.jpa.repository.Modifying
    @Query(
        nativeQuery = true,
        value = """update partner set tlu_contact_email = null where tlu_contact_email is not null
                   and status = 'REJECTED' and decided_at < :cutoff""",
    )
    fun clearRejectedContactEmail(@Param("cutoff") cutoff: java.time.Instant): Int
}

@Component
class PartnerPersistenceAdapter(private val jpa: PartnerJpaRepository) : PartnerRepository {
    override fun findById(id: UUID) = jpa.findById(id).orElse(null)?.toDomain()

    override fun findByRegistryCode(code: RegistryCode) = jpa.findByRegistryCode(code.value)?.toDomain()

    override fun search(query: String?, status: PartnerStatus?, page: PageRequest): Page<Partner> =
        jpa.search(query, status, page.toSpring(Sort.by("createdAt").descending())).toPage().map { it.toDomain() }

    override fun anonymiseRejectedBefore(cutoff: java.time.Instant): Int {
        val contacts = jpa.anonymiseRejectedContacts(cutoff)
        val workers = jpa.anonymiseRejectedWorkers(cutoff)
        jpa.clearRejectedContactEmail(cutoff)
        return contacts + workers
    }

    override fun save(partner: Partner): Partner {
        val entity = jpa.findById(partner.id).orElseGet {
            PartnerEntity(
                partner.id, partner.registryCode.value, partner.name, partner.status, partner.source, partner.tluOwnerId,
                partner.tluContactEmail?.value, partner.privacyNoticeVersion, partner.createdBy, partner.createdAt,
                null, null, null,
            ).also { e ->
                partner.proposedWorkers.forEachIndexed { i, w ->
                    e.proposedWorkers += ProposedWorkerEntity(
                        w.id, i, w.name.firstName, w.name.lastName, w.email.value, w.workDescription, w.period.validFrom, w.period.validUntil,
                        w.suggestedRole?.name,
                    )
                }
            }
        }
        entity.status = partner.status
        entity.decidedBy = partner.decidedBy
        entity.decidedAt = partner.decidedAt
        entity.decisionReason = partner.decisionReason
        entity.workType = partner.intendedWork?.type?.name
        entity.workDescription = partner.intendedWork?.description
        val known = entity.contacts.map { it.id }.toSet()
        partner.contacts.forEachIndexed { i, c ->
            if (c.id !in known) entity.contacts += PartnerContactEntity(c.id, i, c.name.firstName, c.name.lastName, c.email.value, c.phone)
        }
        return jpa.saveAndFlush(entity).toDomain()
    }

    private fun PartnerEntity.toDomain() = Partner.restore(
        id = id,
        registryCode = RegistryCode.of(registryCode),
        name = name,
        status = status,
        source = source,
        tluOwnerId = tluOwnerId,
        tluContactEmail = tluContactEmail?.let { EmailAddress.of(it) },
        contacts = contacts.map { ContactPerson(it.id, PersonName(it.firstName, it.lastName), EmailAddress.of(it.email), it.phone) },
        proposedWorkers = proposedWorkers.map {
            ProposedWorker(
                it.id, PersonName(it.firstName, it.lastName), EmailAddress.of(it.email), it.workDescription,
                ValidityPeriod(it.validFrom, it.validUntil), it.suggestedRole?.let { r -> SuggestedRole.valueOf(r) },
            )
        },
        privacyNoticeVersion = privacyNoticeVersion,
        createdBy = createdBy,
        createdAt = createdAt,
        decidedBy = decidedBy,
        decidedAt = decidedAt,
        decisionReason = decisionReason,
        version = version ?: 0,
        intendedWork = workType?.let { IntendedWork(WorkType.valueOf(it), workDescription) },
    )
}
