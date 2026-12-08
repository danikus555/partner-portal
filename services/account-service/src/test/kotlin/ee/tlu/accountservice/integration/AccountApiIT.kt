package ee.tlu.accountservice.integration

import ee.tlu.accountservice.application.ProvisioningService
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import org.testcontainers.postgresql.PostgreSQLContainer
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate
import java.util.UUID

@TestConfiguration(proxyBeanMethods = false)
class PostgresConfig {
    @Bean
    @ServiceConnection
    fun postgres(): PostgreSQLContainer = PostgreSQLContainer("postgres:16-alpine")
}

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(PostgresConfig::class)
@TestPropertySource(
    properties = [
        "account.provisioning.worker-enabled=false",
        "account.lifecycle.enabled=false",
        "account.name-template={firstName}.{lastName}@company.ee",
    ],
)
class AccountApiIT {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: JsonMapper
    @Autowired lateinit var provisioning: ProvisioningService

    private fun token(user: String, vararg roles: String) =
        jwt().jwt { it.subject(user).claim("preferred_username", user) }.authorities(roles.map { SimpleGrantedAuthority("ROLE_$it") })

    private val writer = token("partner-service", "ACCOUNT_WRITER")
    private val auditor = token("auditor1", "AUDITOR")
    private val approver = token("approver1", "PARTNER_MANAGER")

    private fun body(version: Long, from: LocalDate, until: LocalDate) = """
        {"requestId":"${UUID.randomUUID()}","stateVersion":$version,"firstName":"Annika","lastName":"Martinson",
         "relationships":[{"relationshipId":"r-1","roles":["PARTNER","LECTURER"],"entitlements":["APP-WIFI"],
                           "validFrom":"$from","validUntil":"$until"}]}"""

    @Test
    fun `a source puts relationships, the account is named and provisioned`() {
        val today = LocalDate.now(java.time.ZoneId.of("Europe/Tallinn"))
        val reply = mvc.put("/api/v1/accounts/PARTNER_PORTAL/${UUID.randomUUID()}/relationships") {
            with(writer)
            contentType = MediaType.APPLICATION_JSON
            content = body(1, today.plusDays(7), today.plusDays(60))
        }.andExpect {
            status { isAccepted() }
            jsonPath("$.status") { value("ACCEPTED") }
            jsonPath("$.accountStatus") { value("PLANNED") }
            jsonPath("$.accountName") { value(containsString("annika.martinson")) }
        }.andReturn().response.contentAsString
        val jobId = json.readTree(reply)["provisioningJobId"].asString()

        mvc.get("/api/v1/provisioning/jobs/$jobId") { with(auditor) }
            .andExpect { jsonPath("$.action") { value("PREPARE_ACCOUNT") }; jsonPath("$.status") { value("PENDING") } }
        provisioning.processDue()
        mvc.get("/api/v1/provisioning/jobs/$jobId") { with(auditor) }
            .andExpect { jsonPath("$.status") { value("CONFIRMED") }; jsonPath("$.accountName") { value(containsString("@company.ee")) } }
        mvc.get("/api/v1/accounts?status=PLANNED") { with(auditor) }.andExpect { status { isOk() } }
    }

    @Test
    fun `stale versions are ignored`() {
        val id = UUID.randomUUID()
        val today = LocalDate.now()
        mvc.put("/api/v1/accounts/PARTNER_PORTAL/$id/relationships") {
            with(writer); contentType = MediaType.APPLICATION_JSON; content = body(5, today.plusDays(1), today.plusDays(2))
        }.andExpect { status { isAccepted() } }
        mvc.put("/api/v1/accounts/PARTNER_PORTAL/$id/relationships") {
            with(writer); contentType = MediaType.APPLICATION_JSON; content = body(4, today.plusDays(1), today.plusDays(2))
        }.andExpect { jsonPath("$.status") { value("IGNORED_STALE") } }
        mvc.get("/api/v1/accounts/PARTNER_PORTAL/$id") { with(auditor) }
            .andExpect { jsonPath("$.relationships.length()") { value(1) }; jsonPath("$.nextActivation") { exists() } }
    }

    @Test
    fun `only the writer role may write, staff may read, the manager may retry`() {
        mvc.put("/api/v1/accounts/PARTNER_PORTAL/x/relationships") {
            with(approver); contentType = MediaType.APPLICATION_JSON; content = body(1, LocalDate.now(), LocalDate.now())
        }.andExpect { status { isForbidden() } }
        mvc.get("/api/v1/accounts").andExpect { status { isUnauthorized() } }
        mvc.get("/api/v1/accounts") { with(writer) }.andExpect { status { isForbidden() } }
        mvc.post("/api/v1/provisioning/jobs/${UUID.randomUUID()}/retry") { with(auditor) }.andExpect { status { isForbidden() } }
        mvc.post("/api/v1/provisioning/jobs/${UUID.randomUUID()}/retry") { with(approver) }.andExpect { status { isNotFound() } }
    }

    @Test
    fun `invalid input is a problem detail`() {
        mvc.put("/api/v1/accounts/PARTNER_PORTAL/x/relationships") {
            with(writer); contentType = MediaType.APPLICATION_JSON; content = body(1, LocalDate.now().plusDays(5), LocalDate.now())
        }.andExpect { status { isBadRequest() }; content { contentTypeCompatibleWith("application/problem+json") } }
        mvc.put("/api/v1/accounts/NOPE/x/relationships") {
            with(writer); contentType = MediaType.APPLICATION_JSON; content = body(1, LocalDate.now(), LocalDate.now())
        }.andExpect { status { isBadRequest() } }
    }
}
