package ee.tlu.partnerservice.access.domain

import ee.tlu.partnerservice.provisioning.domain.DesiredAccess
import java.time.LocalDate
import java.util.UUID

/**
 * Effective access of one person on a given day: the sum of the roles and entitlements
 * of all relationships effective that day. Each role ends with its own relationship.
 */
object EffectiveAccessCalculator {
    fun calculate(personId: UUID, grants: Collection<AccessRequest>, today: LocalDate): DesiredAccess {
        val mine = grants.filter { it.personId == personId }
        val active = mine.filter { it.isEffectiveOn(today) }
        val nextStart = mine.filter { it.isUpcomingAfter(today) }.minOfOrNull { it.period.validFrom }
        return DesiredAccess(
            personId = personId,
            roles = active.flatMap { g -> g.affiliations.map { it.name } }.toSortedSet(),
            entitlements = active.flatMap { it.entitlements }.toSortedSet(),
            activeNow = active.isNotEmpty(),
            nextStart = nextStart,
        )
    }
}
