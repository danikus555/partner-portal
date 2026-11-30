package ee.tlu.partnerservice.identity.domain

import ee.tlu.partnerservice.shared.domain.EmailAddress
import ee.tlu.partnerservice.shared.domain.PersonName
import java.time.Instant
import java.util.UUID

/**
 * Keyed hash (HMAC) of a national identifier. The raw identifier is never stored,
 * returned or logged; the hash only allows deterministic matching.
 */
@JvmInline
value class NationalIdHash(val value: String) {
    override fun toString() = "NationalIdHash(***)"
}

/** One natural person. One person, one account, whatever the number of relationships. */
class Person private constructor(
    val id: UUID,
    name: PersonName,
    email: EmailAddress?,
    nationalIdHash: NationalIdHash?,
    val createdAt: Instant,
    anonymisedAt: Instant?,
    val version: Long,
) {
    var name = name; private set
    var email = email; private set
    var nationalIdHash = nationalIdHash; private set
    var anonymisedAt = anonymisedAt; private set

    val isAnonymised get() = anonymisedAt != null

    /** GDPR: after the retention period the person is kept only as an anonymous id for the audit trail. */
    fun anonymise(now: Instant) {
        if (isAnonymised) return
        name = PersonName(ANONYMISED, ANONYMISED)
        email = null
        nationalIdHash = null
        anonymisedAt = now
    }

    /** Fills in a national id hash learnt later (first time only). */
    fun attachNationalIdHash(hash: NationalIdHash?) {
        if (hash != null && nationalIdHash == null) nationalIdHash = hash
    }

    override fun toString() = "Person(id=$id)"

    companion object {
        const val ANONYMISED = "ANONYMISED"

        fun create(id: UUID, name: PersonName, email: EmailAddress, hash: NationalIdHash?, now: Instant) =
            Person(id, name, email, hash, now, null, 0)

        fun restore(
            id: UUID, name: PersonName, email: EmailAddress?, hash: NationalIdHash?, createdAt: Instant,
            anonymisedAt: Instant?, version: Long,
        ) = Person(id, name, email, hash, createdAt, anonymisedAt, version)
    }
}
