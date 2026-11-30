package ee.tlu.partnerservice.identity.domain

import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.PersonName
import java.util.UUID

/** The identity data that arrives with an access request. */
class IdentityClaim(val name: PersonName, val email: EmailAddress, val nationalId: ProtectedNationalId?) {
    val nationalIdHash get() = nationalId?.hash

    override fun toString() = "IdentityClaim(***)"
}

sealed interface MatchResult {
    data object NoMatch : MatchResult
    data class Matched(val personId: UUID) : MatchResult
    data class Ambiguous(val candidateIds: List<UUID>) : MatchResult
}

/**
 * Deterministic identity matching (P1.4, P1.7). Pure domain logic, no I/O:
 *
 * 1. Same national id hash -> the same person.
 * 2. Otherwise exactly one person with the same e-mail AND the same name -> the same person.
 * 3. Any other partial overlap (same e-mail or same name) -> ambiguous, never auto-created.
 *    A namesake with a different national id is certainly someone else and is ignored; the same
 *    e-mail with a different national id still goes to manual review (a mistyped code, a shared mailbox).
 * 4. No overlap -> a new person.
 */
object IdentityMatcher {
    fun match(claim: IdentityClaim, candidates: Collection<Person>): MatchResult {
        val live = candidates.filterNot { it.isAnonymised }
        claim.nationalIdHash?.let { hash ->
            live.firstOrNull { it.nationalIdHash == hash }?.let { return MatchResult.Matched(it.id) }
        }
        val overlapping = live
            .filter { it.email == claim.email || it.name.sameAs(claim.name) }
            .filterNot {
                claim.nationalIdHash != null && it.nationalIdHash != null && it.nationalIdHash != claim.nationalIdHash && it.email != claim.email
            }
        if (overlapping.isEmpty()) return MatchResult.NoMatch
        val exact = overlapping.filter {
            it.email == claim.email && it.name.sameAs(claim.name) && (claim.nationalIdHash == null || it.nationalIdHash == null)
        }
        if (exact.size == 1 && overlapping.size == 1) return MatchResult.Matched(exact.single().id)
        return MatchResult.Ambiguous(overlapping.map { it.id }.sorted())
    }
}
