package ee.tlu.partnerservice.shared.adapter.web

import ee.tlu.partnerservice.shared.domain.Actor
import ee.tlu.partnerservice.shared.domain.Role
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component

/** Builds the domain [Actor] from the authenticated principal. */
@Component
class CurrentActor {
    fun get(): Actor {
        val auth = SecurityContextHolder.getContext().authentication ?: error("No authentication")
        val roles = auth.authorities.mapNotNull { a -> Role.entries.firstOrNull { "ROLE_${it.name}" == a.authority } }.toSet()
        return Actor(auth.name.take(64), roles)
    }
}
