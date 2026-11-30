package ee.tlu.platform.security

import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.Role
import org.springframework.security.core.context.SecurityContextHolder

/** Builds the domain [Actor] from the authenticated principal. */
class CurrentActor {
    fun get(): Actor {
        val auth = SecurityContextHolder.getContext().authentication ?: error("No authentication")
        val roles = auth.authorities.mapNotNull { a -> Role.entries.firstOrNull { "ROLE_${it.name}" == a.authority } }.toSet()
        return Actor(auth.name.take(64), roles)
    }
}
