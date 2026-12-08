package ee.tlu.partnerservice.access.application

import ee.tlu.partnerservice.access.domain.AccessRequest
import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.accountsync.application.RelationshipItem
import ee.tlu.partnerservice.accountsync.application.RelationshipSnapshot
import ee.tlu.partnerservice.accountsync.application.RelationshipSource
import ee.tlu.partnerservice.identity.application.IdentityService
import java.util.UUID

/**
 * The relationships the account service gets for an account subject.
 * A person: every approved named-account grant (current or future) with its roles and dates.
 * A service-account request: that one grant while it is approved, named after the system.
 * Ended or revoked grants are simply absent.
 */
class AccessRelationshipSource(
    private val requests: AccessRequestRepository,
    private val identity: IdentityService,
    /** Name of a partner organisation by id; a service account name shows whom it is for. */
    private val partnerNames: (UUID) -> String? = { null },
) : RelationshipSource {
    override fun snapshot(personId: UUID): RelationshipSnapshot? {
        val person = identity.find(personId) ?: return serviceSnapshot(personId)
        val relationships = if (person.isAnonymised) emptyList() else requests.findApprovedByPerson(personId)
            .filter { !it.isServiceAccount }
            .sortedBy { it.id }
            .map { it.toItem() }
        return RelationshipSnapshot(person.name.firstName, person.name.lastName, relationships)
    }

    private fun serviceSnapshot(requestId: UUID): RelationshipSnapshot? {
        val request = requests.findById(requestId)?.takeIf { it.isServiceAccount } ?: return null
        val relationships = if (request.status == AccessRequestStatus.APPROVED) listOf(request.toItem()) else emptyList()
        val name = request.requestedPerson.name
        return RelationshipSnapshot(
            name.firstName, name.lastName, relationships, request.serviceSystem, request.serviceEnvironment?.name,
            partnerNames(request.partnerId),
        )
    }

    private fun AccessRequest.toItem() = RelationshipItem(
        relationshipId = id.toString(),
        roles = affiliations.map { a -> a.name }.toSet(),
        entitlements = entitlements,
        validFrom = period.validFrom,
        validUntil = period.validUntil,
    )
}
