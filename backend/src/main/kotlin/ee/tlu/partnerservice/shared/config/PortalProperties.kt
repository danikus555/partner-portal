package ee.tlu.partnerservice.shared.config

import ee.tlu.partnerservice.identity.adapter.NationalIdMode
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId

/** All portal settings in one place (prefix "portal"). Secrets come from environment variables. */
@ConfigurationProperties(prefix = "portal")
data class PortalProperties(
    val timeZone: ZoneId = ZoneId.of("Europe/Tallinn"),
    val security: Security = Security(),
    val identity: Identity = Identity(),
    val provisioning: Provisioning = Provisioning(),
    val registration: Registration = Registration(),
    val cors: Cors = Cors(),
) {
    /**
     * Identity provider mapping. Works with any OIDC provider: Keycloak locally,
     * Microsoft Entra ID later (roles-claim "roles", user-id-claim "preferred_username" or "oid").
     * Issuer and JWK set URI are standard Spring properties (spring.security.oauth2.resourceserver.jwt.*).
     */
    data class Security(
        /** Dotted path to the roles array in the access token. */
        val rolesClaim: String = "realm_access.roles",
        /** Claim used as the staff identifier in audit records. */
        val userIdClaim: String = "preferred_username",
        val displayNameClaim: String = "name",
        /** Maps provider role/group names to portal roles, e.g. an Entra group object id to ACCESS_APPROVER. */
        val roleMapping: Map<String, String> = mapOf(
            "partner-manager" to "PARTNER_MANAGER",
            "access-approver" to "ACCESS_APPROVER",
            "auditor" to "AUDITOR",
        ),
    )

    data class Identity(
        val nationalIdMode: NationalIdMode = NationalIdMode.HASH,
        /** HMAC key for national identifiers. Required in HASH mode; inject from a secret store. */
        val nationalIdHmacSecret: String = "",
    )

    data class Provisioning(
        /** LOGGING until AD DS / Entra adapters exist. */
        val target: String = "LOGGING",
        val activationTime: LocalTime = LocalTime.of(5, 0),
        val maxAttempts: Int = 8,
        val retryBaseDelay: Duration = Duration.ofMinutes(1),
        val accountRetention: Duration = Duration.ofDays(90),
        val batchSize: Int = 20,
        val ad: Ad = Ad(),
        val entra: Entra = Entra(),
    ) {
        /** Placeholders for the AD DS adapter (LDAPS). Not used by the LOGGING target. */
        data class Ad(val url: String = "", val baseDn: String = "", val bindDn: String = "", val bindPassword: String = "")

        /** Placeholders for the Microsoft Graph adapter. Not used by the LOGGING target. */
        data class Entra(val tenantId: String = "", val clientId: String = "", val clientSecret: String = "")
    }

    data class Registration(
        val privacyNoticeVersion: String = "2026-11",
        /** Requests per client IP per minute on the public endpoints. */
        val rateLimitPerMinute: Int = 10,
    )

    data class Cors(val allowedOrigins: List<String> = emptyList())
}
