package ee.tlu.partnerservice.shared.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration
import java.time.Period
import java.time.ZoneId

/** All partner service settings in one place (prefix "portal"). Secrets come from environment variables. */
@ConfigurationProperties(prefix = "portal")
data class PortalProperties(
    val timeZone: ZoneId = ZoneId.of("Europe/Tallinn"),
    /** Organisation name printed on reports (branding is configuration, not code). */
    val orgName: String = "Tallinn University",
    val security: Security = Security(),
    val identity: Identity = Identity(),
    val accountService: AccountService = AccountService(),
    val documents: Documents = Documents(),
    val documentRegister: DocumentRegister = DocumentRegister(),
    val retention: Retention = Retention(),
    val registration: Registration = Registration(),
    val cors: Cors = Cors(),
) {
    /**
     * Identity provider mapping. Works with any OIDC provider: Keycloak locally,
     * Microsoft Entra ID later (roles-claim "roles", user-id-claim "preferred_username" or "oid").
     * Issuer and JWK set URI are standard Spring properties (spring.security.oauth2.resourceserver.jwt.*).
     */
    data class Security(
        val rolesClaim: String = "realm_access.roles",
        val userIdClaim: String = "preferred_username",
        val displayNameClaim: String = "name",
        /** Provider role or group -> portal role. The partner manager does all confirmations. */
        val roleMapping: Map<String, String> = mapOf(
            "partner-manager" to "PARTNER_MANAGER",
            "auditor" to "AUDITOR",
        ),
    )

    data class Identity(
        /** HMAC key for matching national identifiers (32+ characters). Inject from a secret store. */
        val nationalIdHmacSecret: String = "",
        /** Base64 encoded 256-bit AES key for the national identifier itself. Inject from a secret store. */
        val nationalIdEncryptionKey: String = "",
    )

    /** The account service (api/account-service.yaml), called with OAuth2 client credentials. */
    data class AccountService(
        val baseUrl: String = "http://localhost:8082",
        /** spring.security.oauth2.client.registration.<id> used for the token. */
        val clientRegistrationId: String = "account-service",
        val connectTimeout: Duration = Duration.ofSeconds(5),
        val readTimeout: Duration = Duration.ofSeconds(15),
        val maxAttempts: Int = 8,
        val retryBaseDelay: Duration = Duration.ofMinutes(1),
        val batchSize: Int = 20,
    )

    data class Documents(val maxSize: org.springframework.util.unit.DataSize = org.springframework.util.unit.DataSize.ofMegabytes(10), val maxPerAgreement: Int = 20)

    /** Which document register the files go to ("Send to document register"). */
    enum class DocumentRegisterType { WEBDESKTOP }

    /** The document register (WebDesktop at TLÜ). Not connected yet: fill in when its API is known. */
    data class DocumentRegister(
        val type: DocumentRegisterType = DocumentRegisterType.WEBDESKTOP,
        /** Shown in the portal, e.g. on the "Send to WebDesktop" button. */
        val name: String = "WebDesktop",
        val enabled: Boolean = false,
        val baseUrl: String = "",
        val username: String = "",
        val password: String = "",
    ) {
        override fun toString() = "DocumentRegister(type=$type, name=$name, enabled=$enabled, baseUrl=$baseUrl)"
    }

    data class Retention(
        /** After the last relationship of a person ended (and after a partner was rejected). */
        val personalData: Period = Period.ofMonths(6),
        /** After the agreement ended. */
        val documents: Period = Period.ofMonths(6),
    )

    data class Registration(
        val privacyNoticeVersion: String = "2026-11",
        /** Requests per client IP per minute on the public endpoints. */
        val rateLimitPerMinute: Int = 10,
    )

    data class Cors(val allowedOrigins: List<String> = emptyList())
}
