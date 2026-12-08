package ee.tlu.partnerservice.identity.application

import ee.tlu.partnerservice.identity.domain.IdentityClaim
import ee.tlu.partnerservice.identity.domain.IdentityMatcher
import ee.tlu.partnerservice.identity.domain.MatchResult
import ee.tlu.partnerservice.identity.domain.NationalIdHash
import ee.tlu.partnerservice.identity.domain.Person
import ee.tlu.partnerservice.identity.domain.ProtectedNationalId
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.platform.kernel.IdGenerator
import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.NotFoundException
import ee.tlu.platform.kernel.BusinessRuleViolation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.util.UUID

interface PersonRepository {
    fun findById(id: UUID): Person?
    fun findByNationalIdHash(hash: NationalIdHash): Person?
    /** Persons whose e-mail equals [email] or whose first and last name equal the given ones (case-insensitive). */
    fun findOverlapping(email: EmailAddress, firstName: String, lastName: String): List<Person>
    fun save(person: Person): Person
}

/**
 * Protects national identifiers: a keyed hash for matching, encryption for the value itself.
 * [reveal] exists for the later Virosoft registration of partner lecturers; the API never uses it.
 */
interface NationalIdVault {
    fun protect(country: String, value: String): ProtectedNationalId
    fun reveal(id: ProtectedNationalId): String
}

@Transactional
class IdentityService(
    private val persons: PersonRepository,
    private val audit: AuditTrail,
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    @Transactional(readOnly = true)
    fun match(claim: IdentityClaim): MatchResult {
        val candidates = buildList {
            claim.nationalIdHash?.let { persons.findByNationalIdHash(it) }?.let(::add)
            addAll(persons.findOverlapping(claim.email, claim.name.firstName, claim.name.lastName))
        }.distinctBy { it.id }
        return when (val result = IdentityMatcher.match(claim, candidates)) {
            is MatchResult.NationalIdTaken -> throw codeInUse()
            else -> result
        }
    }

    fun create(claim: IdentityClaim, actor: Actor): Person {
        claim.nationalIdHash?.let { hash -> if (persons.findByNationalIdHash(hash) != null) throw codeInUse() }
        val person = persons.save(Person.create(ids.newId(), claim.name, claim.email, claim.nationalId, clock.instant()))
        audit.record(actor, "PERSON_CREATED", AGGREGATE, person.id)
        return person
    }

    fun linkExisting(personId: UUID, nationalId: ProtectedNationalId?): Person {
        val person = load(personId)
        if (person.isAnonymised) throw NotFoundException("Person")
        if (nationalId != null && person.nationalIdHash != null && person.nationalIdHash != nationalId.hash) {
            throw BusinessRuleViolation("NATIONAL_ID_MISMATCH", "This person is registered with another personal code")
        }
        if (nationalId != null && person.nationalId == null) {
            persons.findByNationalIdHash(nationalId.hash)?.let { if (it.id != person.id) throw codeInUse() }
            person.attachNationalId(nationalId)
            return persons.save(person)
        }
        return person
    }

    @Transactional(readOnly = true)
    fun find(personId: UUID): Person? = persons.findById(personId)

    fun anonymise(personId: UUID) {
        val person = persons.findById(personId) ?: return
        if (person.isAnonymised) return
        person.anonymise(clock.instant())
        persons.save(person)
        audit.record(Actor.SYSTEM, "PERSON_ANONYMISED", AGGREGATE, personId)
    }

    @Transactional(readOnly = true)
    fun exists(personId: UUID) = persons.findById(personId) != null

    private fun codeInUse() =
        BusinessRuleViolation("NATIONAL_ID_IN_USE", "This personal code is already registered to another person")

    private fun load(id: UUID) = persons.findById(id) ?: throw NotFoundException("Person")

    companion object {
        const val AGGREGATE = "Person"
    }
}
