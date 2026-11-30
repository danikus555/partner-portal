package ee.tlu.partnerservice.identity.adapter.persistence

import ee.tlu.partnerservice.identity.application.PersonRepository
import ee.tlu.partnerservice.identity.domain.NationalIdHash
import ee.tlu.partnerservice.identity.domain.Person
import ee.tlu.partnerservice.identity.domain.ProtectedNationalId
import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.PersonName
import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.UUID

/** The four columns a protected national identifier is stored in (all null when there is none). */
@Embeddable
class NationalIdColumns(
    @Column(name = "national_id_country") var country: String?,
    @Column(name = "national_id_hash") var hash: String?,
    @Column(name = "national_id_encrypted") var encrypted: String?,
    @Column(name = "national_id_masked") var masked: String?,
) {
    fun toDomain(): ProtectedNationalId? =
        if (country == null || hash == null || encrypted == null || masked == null) null
        else ProtectedNationalId(country!!, NationalIdHash(hash!!), encrypted!!, masked!!)

    companion object {
        fun of(id: ProtectedNationalId?) = id?.let { NationalIdColumns(it.country, it.hash.value, it.encrypted, it.masked) }
    }
}

@Entity
@Table(name = "person")
class PersonEntity(
    @Id var id: UUID,
    var firstName: String,
    var lastName: String,
    var email: String?,
    @Embedded var nationalId: NationalIdColumns?,
    var createdAt: Instant,
    var anonymisedAt: Instant?,
    @Version var version: Long? = null,
)

interface PersonJpaRepository : JpaRepository<PersonEntity, UUID> {
    @Query("select p from PersonEntity p where p.nationalId.hash = :hash")
    fun findByNationalIdHash(@Param("hash") hash: String): PersonEntity?

    @Query(
        """select p from PersonEntity p where p.anonymisedAt is null and
           (p.email = :email or (lower(p.firstName) = lower(:firstName) and lower(p.lastName) = lower(:lastName)))""",
    )
    fun findOverlapping(@Param("email") email: String, @Param("firstName") firstName: String, @Param("lastName") lastName: String): List<PersonEntity>
}

@Component
class PersonPersistenceAdapter(private val jpa: PersonJpaRepository) : PersonRepository {
    override fun findById(id: UUID) = jpa.findById(id).orElse(null)?.toDomain()

    override fun findByNationalIdHash(hash: NationalIdHash) = jpa.findByNationalIdHash(hash.value)?.toDomain()

    override fun findOverlapping(email: EmailAddress, firstName: String, lastName: String) =
        jpa.findOverlapping(email.value, firstName, lastName).map { it.toDomain() }

    override fun save(person: Person): Person {
        val entity = jpa.findById(person.id).orElseGet {
            PersonEntity(person.id, "", "", null, null, person.createdAt, null)
        }
        entity.firstName = person.name.firstName
        entity.lastName = person.name.lastName
        entity.email = person.email?.value
        entity.nationalId = NationalIdColumns.of(person.nationalId)
        entity.anonymisedAt = person.anonymisedAt
        return jpa.saveAndFlush(entity).toDomain()
    }

    private fun PersonEntity.toDomain() = Person.restore(
        id, PersonName(firstName, lastName), email?.let { EmailAddress.of(it) }, nationalId?.toDomain(),
        createdAt, anonymisedAt, version ?: 0,
    )
}
