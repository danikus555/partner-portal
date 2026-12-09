package ee.tlu.accountservice.adapter.directory

import ee.tlu.accountservice.application.DirectoryCommand
import ee.tlu.accountservice.application.DirectoryAccountMissing
import ee.tlu.accountservice.application.DirectoryGateway
import ee.tlu.platform.kernel.BusinessRuleViolation
import ee.tlu.accountservice.domain.ProvisioningAction
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import java.time.Clock
import java.time.Instant

/**
 * A Keycloak realm as the directory: for development and test, so that an ordered account can really
 * sign in (the realm's account console checks the login and forces the password change). Production uses
 * the AD DS or Entra adapter behind the same port.
 *
 * Calls the Keycloak admin REST API as a confidential client of the realm whose service account has
 * realm-management manage-users. Users are keyed by the account name (username = e-mail = account name).
 */
class KeycloakDirectoryGateway(
    private val baseUrl: String,
    private val realm: String,
    private val clientId: String,
    private val clientSecret: String,
    private val clock: Clock = Clock.systemUTC(),
    private val http: RestClient = RestClient.create(),
) : DirectoryGateway {
    private val log = LoggerFactory.getLogger(javaClass)
    override val target = "KEYCLOAK"
    override val setsPasswords = true

    @Volatile private var token: String? = null
    @Volatile private var tokenExpires: Instant = Instant.MIN

    override fun apply(command: DirectoryCommand) {
        val existing = findUserId(command.accountName)
        when (command.action) {
            ProvisioningAction.DELETE_ACCOUNT -> existing?.let { admin().delete().uri("/users/{id}", it).retrieve().toBodilessEntity() }
            else -> {
                val body = mapOf(
                    "username" to command.accountName,
                    "email" to command.accountName,
                    "emailVerified" to true,
                    "firstName" to command.firstName,
                    "lastName" to command.lastName,
                    "enabled" to command.enabled,
                    "attributes" to mapOf("roles" to command.roles.sorted(), "entitlements" to command.entitlements.sorted()),
                )
                if (existing == null) {
                    admin().post().uri("/users").contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity()
                } else {
                    admin().put().uri("/users/{id}", existing).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity()
                }
            }
        }
        log.info("Keycloak directory: {} done for job {}", command.action, command.jobId)
    }

    override fun setInitialPassword(accountName: String, password: CharArray) {
        val id = findUserId(accountName) ?: throw DirectoryAccountMissing(accountName)
        admin().put().uri("/users/{id}/reset-password", id).contentType(MediaType.APPLICATION_JSON)
            .body(mapOf("type" to "password", "value" to String(password), "temporary" to true))
            .retrieve()
            .onStatus(HttpStatusCode::is4xxClientError) { _, response ->
                // e.g. the realm's password policy; the body never echoes the password
                throw BusinessRuleViolation(
                    "DIRECTORY_REFUSED_PASSWORD", "The directory refused the password (${response.statusCode.value()}). Check its password policy.",
                )
            }
            .toBodilessEntity()
    }

    private fun findUserId(accountName: String): String? {
        @Suppress("UNCHECKED_CAST")
        val users = admin().get().uri { it.path("/users").queryParam("username", "{u}").queryParam("exact", true).build(accountName) }
            .retrieve().body(List::class.java) as List<Map<String, Any?>>?
        return users.orEmpty().firstOrNull { (it["username"] as String?).equals(accountName, ignoreCase = true) }?.get("id") as String?
    }

    private fun admin(): RestClient = http.mutate()
        .baseUrl("$baseUrl/admin/realms/$realm")
        .defaultHeader("Authorization", "Bearer ${accessToken()}")
        .build()

    @Synchronized
    private fun accessToken(): String {
        val now = clock.instant()
        token?.let { if (now.isBefore(tokenExpires)) return it }
        val form = LinkedMultiValueMap<String, String>().apply {
            add("grant_type", "client_credentials"); add("client_id", clientId); add("client_secret", clientSecret)
        }
        @Suppress("UNCHECKED_CAST")
        val reply = http.post().uri("$baseUrl/realms/$realm/protocol/openid-connect/token")
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
            .retrieve().body(Map::class.java) as Map<String, Any?>? ?: error("Empty token reply from Keycloak")
        val value = reply["access_token"] as String? ?: error("No access token from Keycloak")
        val seconds = (reply["expires_in"] as Number?)?.toLong() ?: 60
        token = value
        tokenExpires = now.plusSeconds((seconds - 10).coerceAtLeast(5))
        return value
    }

    override fun toString() = "KeycloakDirectoryGateway(baseUrl=$baseUrl, realm=$realm, clientId=$clientId)"
}
