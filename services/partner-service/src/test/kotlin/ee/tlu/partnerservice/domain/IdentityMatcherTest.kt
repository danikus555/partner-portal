package ee.tlu.partnerservice.domain

import ee.tlu.partnerservice.identity.domain.IdentityClaim
import ee.tlu.partnerservice.identity.domain.IdentityMatcher
import ee.tlu.partnerservice.identity.domain.MatchResult
import ee.tlu.partnerservice.identity.domain.NationalIdHash
import ee.tlu.partnerservice.identity.domain.Person
import ee.tlu.partnerservice.identity.domain.ProtectedNationalId
import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.PersonName
import ee.tlu.partnerservice.support.Fixtures
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals

/** P1.4 (match or create) and P1.7 (ambiguous match goes to manual review). */
class IdentityMatcherTest {
    private fun nid(hash: String) = ProtectedNationalId("EE", NationalIdHash(hash), "v1:x", "EE ***")

    private fun person(first: String, last: String, email: String, hash: String? = null) =
        Person.create(UUID.randomUUID(), PersonName(first, last), EmailAddress.of(email), hash?.let(::nid), Fixtures.NOW)

    private fun claim(first: String, last: String, email: String, hash: String? = null) =
        IdentityClaim(PersonName(first, last), EmailAddress.of(email), hash?.let(::nid))

    @Test
    fun `no overlap means a new person`() {
        val result = IdentityMatcher.match(claim("Mari", "Kask", "mari@firma.ee"), listOf(person("Jaan", "Tamm", "jaan@x.ee")))
        assertEquals(MatchResult.NoMatch, result)
    }

    @Test
    fun `same national id hash is the same person even with another e-mail`() {
        val existing = person("Mari", "Kask", "old@firma.ee", hash = "h1")
        val result = IdentityMatcher.match(claim("Mari", "Kask-Tamm", "new@firma.ee", hash = "h1"), listOf(existing))
        assertEquals(MatchResult.Matched(existing.id), result)
    }

    @Test
    fun `a national id already used by someone with another name is refused`() {
        val luke = person("Luke", "Skywalker", "luke@rebels.ee", hash = "h1")
        val result = IdentityMatcher.match(claim("Master", "Yoda", "yoda@rebels.ee", hash = "h1"), listOf(luke))
        assertEquals(MatchResult.NationalIdTaken(luke.id), result)
    }

    @Test
    fun `exactly one person with the same e-mail and name is matched`() {
        val existing = person("Mari", "Kask", "mari@firma.ee")
        assertEquals(MatchResult.Matched(existing.id), IdentityMatcher.match(claim("MARI", "kask", "Mari@Firma.ee"), listOf(existing)))
    }

    @Test
    fun `same e-mail but a different name is ambiguous`() {
        val existing = person("Maria", "Kask", "mari@firma.ee")
        assertEquals(MatchResult.Ambiguous(listOf(existing.id)), IdentityMatcher.match(claim("Mari", "Kask", "mari@firma.ee"), listOf(existing)))
    }

    @Test
    fun `same name in several records is ambiguous and nothing is auto-created`() {
        val a = person("Mari", "Kask", "a@x.ee")
        val b = person("Mari", "Kask", "b@y.ee")
        val result = IdentityMatcher.match(claim("Mari", "Kask", "c@z.ee"), listOf(a, b))
        assertEquals(MatchResult.Ambiguous(listOf(a.id, b.id).sorted()), result)
    }

    @Test
    fun `a namesake with a different national id is certainly someone else`() {
        val namesake = person("Mari", "Kask", "other@x.ee", hash = "h2")
        assertEquals(MatchResult.NoMatch, IdentityMatcher.match(claim("Mari", "Kask", "mari@firma.ee", hash = "h1"), listOf(namesake)))
    }

    @Test
    fun `the same e-mail with a different national id goes to manual review`() {
        val existing = person("Mari", "Kask", "mari@firma.ee", hash = "h2")
        assertEquals(
            MatchResult.Ambiguous(listOf(existing.id)),
            IdentityMatcher.match(claim("Mari", "Kask", "mari@firma.ee", hash = "h1"), listOf(existing)),
        )
    }

    @Test
    fun `anonymised persons are never matched`() {
        val gone = person("Mari", "Kask", "mari@firma.ee").also { it.anonymise(Fixtures.NOW) }
        assertEquals(MatchResult.NoMatch, IdentityMatcher.match(claim("Mari", "Kask", "mari@firma.ee"), listOf(gone)))
    }
}
