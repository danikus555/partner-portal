package ee.tlu.partnerservice.identity.domain

import ee.tlu.platform.kernel.EmailAddress
import ee.tlu.platform.kernel.PersonName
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

/**
 * A national identifier as the service keeps it: the country, a keyed hash for matching,
 * the encrypted value (needed later for the Virosoft registration) and a masked form for display.
 */
class ProtectedNationalId(val country: String, val hash: NationalIdHash, val encrypted: String, val masked: String) {
    override fun toString() = "ProtectedNationalId($masked)"
}

/** One natural person. One person, one account, whatever the number of relationships. */
class Person private constructor(
    val id: UUID,
    name: PersonName,
    email: EmailAddress?,
    nationalId: ProtectedNationalId?,
    val createdAt: Instant,
    anonymisedAt: Instant?,
    val version: Long,
) {
    var name = name; private set
    var email = email; private set
    var nationalId = nationalId; private set
    val nationalIdHash get() = nationalId?.hash
    var anonymisedAt = anonymisedAt; private set

    val isAnonymised get() = anonymisedAt != null

    /** GDPR: after the retention period the person is kept only as an anonymous id for the audit trail. */
    fun anonymise(now: Instant) {
        if (isAnonymised) return
        name = PersonName(ANONYMISED, ANONYMISED)
        email = null
        nationalId = null
        anonymisedAt = now
    }

    /** Fills in a national id learnt later (first time only). */
    fun attachNationalId(id: ProtectedNationalId?) {
        if (id != null && nationalId == null) nationalId = id
    }

    override fun toString() = "Person(id=$id)"

    companion object {
        const val ANONYMISED = "ANONYMISED"

        fun create(id: UUID, name: PersonName, email: EmailAddress, nationalId: ProtectedNationalId?, now: Instant) =
            Person(id, name, email, nationalId, now, null, 0)

        fun restore(
            id: UUID, name: PersonName, email: EmailAddress?, nationalId: ProtectedNationalId?, createdAt: Instant,
            anonymisedAt: Instant?, version: Long,
        ) = Person(id, name, email, nationalId, createdAt, anonymisedAt, version)
    }
}
