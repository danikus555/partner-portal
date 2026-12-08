package ee.tlu.accountservice.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId

/** All account service settings (prefix "account"). Secrets come from environment variables. */
@ConfigurationProperties(prefix = "account")
data class AccountProperties(
    val security: Security = Security(),
    /** Account names, e.g. "{firstName}.{lastName}@tlu.ee" -> annika.martinson@tlu.ee. */
    val nameTemplate: String = "{firstName}.{lastName}@tlu.ee",
    /** TEST or LIVE: chooses the service account name template. */
    val environment: ee.tlu.accountservice.domain.PortalEnvironment = ee.tlu.accountservice.domain.PortalEnvironment.TEST,
    /** Service accounts (an account for a system), e.g. moodle.test.partner@tlu.ee and moodle.partner@tlu.ee. */
    val serviceNameTemplate: ServiceNameTemplate = ServiceNameTemplate(),
    val lifecycle: Lifecycle = Lifecycle(),
    val provisioning: Provisioning = Provisioning(),
    val directory: Directory = Directory(),
    val sources: Sources = Sources(),
) {
    data class Security(
        val rolesClaim: String = "realm_access.roles",
        val userIdClaim: String = "preferred_username",
        val displayNameClaim: String = "name",
        val roleMapping: Map<String, String> = emptyMap(),
    )

    data class ServiceNameTemplate(val test: String = "{system}.test.partner@tlu.ee", val live: String = "{system}.partner@tlu.ee")

    data class Lifecycle(
        val zone: ZoneId = ZoneId.of("Europe/Tallinn"),
        val activationTime: LocalTime = LocalTime.of(5, 0),
        val closingTime: LocalTime = LocalTime.of(23, 59),
        val accountRetention: Duration = Duration.ofDays(90),
    )

    data class Provisioning(val maxAttempts: Int = 8, val retryBaseDelay: Duration = Duration.ofMinutes(1), val batchSize: Int = 20)

    /**
     * LOGGING (logs only) or KEYCLOAK (a Keycloak realm, for development and test logins) until the
     * AD DS / Entra adapters are built. loginCheckUrl is where a person checks a new account's login.
     */
    data class Directory(
        val target: String = "LOGGING",
        val ad: Ad = Ad(),
        val entra: Entra = Entra(),
        val keycloak: Keycloak = Keycloak(),
        val loginCheckUrl: String = "",
    ) {
        data class Keycloak(val baseUrl: String = "", val realm: String = "partners", val clientId: String = "", val clientSecret: String = "") {
            override fun toString() = "Keycloak(baseUrl=$baseUrl, realm=$realm, clientId=$clientId)"
        }

        data class Ad(val url: String = "", val baseDn: String = "", val bindDn: String = "", val bindPassword: String = "") {
            override fun toString() = "Ad(url=$url, baseDn=$baseDn)"
        }

        data class Entra(val tenantId: String = "", val clientId: String = "", val clientSecret: String = "") {
            override fun toString() = "Entra(tenantId=$tenantId, clientId=$clientId)"
        }
    }

    /** Systems the service pulls relationships from. Their APIs are not known yet. */
    data class Sources(val virosoft: Source = Source(), val ois: Source = Source())

    data class Source(val enabled: Boolean = false, val baseUrl: String = "", val username: String = "", val password: String = "") {
        override fun toString() = "Source(enabled=$enabled, baseUrl=$baseUrl)"
    }
}
