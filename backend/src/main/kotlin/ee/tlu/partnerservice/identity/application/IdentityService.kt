package ee.tlu.partnerservice.identity.application

import ee.tlu.partnerservice.identity.domain.IdentityClaim
import ee.tlu.partnerservice.identity.domain.IdentityMatcher
import ee.tlu.partnerservice.identity.domain.MatchResult
import ee.tlu.partnerservice.identity.domain.NationalIdHash
import ee.tlu.partnerservice.identity.domain.Person
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.partnerservice.shared.application.IdGenerator
import ee.tlu.partnerservice.shared.domain.Actor
import ee.tlu.partnerservice.shared.domain.EmailAddress
import ee.tlu.partnerservice.shared.domain.NotFoundException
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
 * Turns a raw national identifier into a keyed hash, or drops it when the deployment
 * decides not to keep national identifiers at all (portal.identity.national-id-mode=DISCARD).
 */
fun interface NationalIdProtector {
    fun protect(country: String, value: String): NationalIdHash?
}

/** The person data a directory adapter needs to create an account: the minimum, nothing more. */
data class AccountHolder(val personId: UUID, val firstName: String, val lastName: String, val email: String?) {
    override fun toString() = "AccountHolder(personId=$personId)"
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
        return IdentityMatcher.match(claim, candidates)
    }

    fun create(claim: IdentityClaim, actor: Actor): Person {
        val person = persons.save(Person.create(ids.newId(), claim.name, claim.email, claim.nationalIdHash, clock.instant()))
        audit.record(actor, "PERSON_CREATED", AGGREGATE, person.id)
        return person
    }

    fun linkExisting(personId: UUID, nationalIdHash: NationalIdHash?): Person {
        val person = load(personId)
        if (person.isAnonymised) throw NotFoundException("Person")
        if (nationalIdHash != null && person.nationalIdHash == null) {
            person.attachNationalIdHash(nationalIdHash)
            return persons.save(person)
        }
        return person
    }

    fun anonymise(personId: UUID) {
        val person = persons.findById(personId) ?: return
        if (person.isAnonymised) return
        person.anonymise(clock.instant())
        persons.save(person)
        audit.record(Actor.SYSTEM, "PERSON_ANONYMISED", AGGREGATE, personId)
    }

    @Transactional(readOnly = true)
    fun exists(personId: UUID) = persons.findById(personId) != null

    @Transactional(readOnly = true)
    fun accountHolder(personId: UUID): AccountHolder? = persons.findById(personId)?.let {
        AccountHolder(it.id, it.name.firstName, it.name.lastName, it.email?.value)
    }

    private fun load(id: UUID) = persons.findById(id) ?: throw NotFoundException("Person")

    companion object {
        const val AGGREGATE = "Person"
    }
}
