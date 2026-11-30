package ee.tlu.partnerservice.access.application

import ee.tlu.partnerservice.accountsync.application.RelationshipItem
import ee.tlu.partnerservice.accountsync.application.RelationshipSnapshot
import ee.tlu.partnerservice.accountsync.application.RelationshipSource
import ee.tlu.partnerservice.identity.application.IdentityService
import java.util.UUID

/**
 * The relationships the account service gets for a person: every approved access grant
 * (current or future) with its roles and dates. Ended or revoked grants are simply absent.
 */
class AccessRelationshipSource(
    private val requests: AccessRequestRepository,
    private val identity: IdentityService,
) : RelationshipSource {
    override fun snapshot(personId: UUID): RelationshipSnapshot? {
        val person = identity.find(personId) ?: return null
        val relationships = if (person.isAnonymised) emptyList() else requests.findApprovedByPerson(personId).sortedBy { it.id }.map {
            RelationshipItem(
                relationshipId = it.id.toString(),
                roles = it.affiliations.map { a -> a.name }.toSet(),
                entitlements = it.entitlements,
                validFrom = it.period.validFrom,
                validUntil = it.period.validUntil,
            )
        }
        return RelationshipSnapshot(person.name.firstName, person.name.lastName, relationships)
    }
}
