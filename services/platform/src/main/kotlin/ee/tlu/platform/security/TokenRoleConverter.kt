package ee.tlu.platform.security

import ee.tlu.platform.kernel.Role
import org.springframework.core.convert.converter.Converter
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken

/**
 * How the identity provider's tokens map to portal roles. Works with Keycloak (realm_access.roles)
 * and Microsoft Entra ID (roles or groups), only configuration differs.
 */
data class TokenSettings(
    /** Dotted path to the roles array in the access token. */
    val rolesClaim: String = "realm_access.roles",
    /** Claim used as the staff identifier in audit records. */
    val userIdClaim: String = "preferred_username",
    val displayNameClaim: String = "name",
    /** Provider role or group name -> portal role name. */
    val roleMapping: Map<String, String> = emptyMap(),
)

/** Reads provider roles from a configurable claim path and maps them to portal roles. Unknown roles are ignored. */
class TokenRoleConverter(private val settings: TokenSettings) : Converter<Jwt, AbstractAuthenticationToken> {
    override fun convert(jwt: Jwt): AbstractAuthenticationToken {
        val mapped = providerRoles(jwt)
            .mapNotNull { settings.roleMapping[it] ?: it.takeIf { r -> Role.entries.any { e -> e.name == r } } }
            .toSet()
            .map { SimpleGrantedAuthority("ROLE_$it") }
        val name = jwt.getClaimAsString(settings.userIdClaim) ?: jwt.subject ?: "unknown"
        return JwtAuthenticationToken(jwt, mapped, name)
    }

    private fun providerRoles(jwt: Jwt): List<String> {
        var node: Any? = jwt.claims
        for (segment in settings.rolesClaim.split('.')) node = (node as? Map<*, *>)?.get(segment)
        return (node as? Collection<*>)?.mapNotNull { it?.toString() } ?: emptyList()
    }
}
