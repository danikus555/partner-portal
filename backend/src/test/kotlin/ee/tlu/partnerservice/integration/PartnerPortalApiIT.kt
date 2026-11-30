package ee.tlu.partnerservice.integration

import ee.tlu.partnerservice.provisioning.application.ProvisioningService
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate

class PartnerPortalApiIT : IntegrationTestBase() {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: JsonMapper
    @Autowired lateinit var provisioning: ProvisioningService

    private fun staff(user: String, vararg roles: String) =
        jwt().jwt { it.subject(user).claim("preferred_username", user) }.authorities(roles.map { SimpleGrantedAuthority("ROLE_$it") })

    private val manager = staff("manager1", "PARTNER_MANAGER")
    private val approver = staff("approver1", "ACCESS_APPROVER")
    private val auditor = staff("auditor1", "AUDITOR")

    private fun ResultActionsDsl.body(): JsonNode = json.readTree(andReturn().response.contentAsString)

    private fun registerPartner(code: String): String = mvc.post("/api/v1/partners") {
        with(manager)
        contentType = MediaType.APPLICATION_JSON
        content = """{"organization":{"registryCode":"$code","name":"Matemaatika OÜ"},"tluOwnerId":"TLU-1001",
            "contactPersons":[{"firstName":"Mari","lastName":"Kask","email":"mari@matemaatika.ee"}]}"""
    }.andExpect { status { isCreated() } }.body()["id"].asString()

    private fun approvedAgreement(partnerId: String, number: String): String {
        val id = mvc.post("/api/v1/agreements") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"partnerId":"$partnerId","agreementNumber":"$number","agreementType":"TEACHING",
                "validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(6)}","responsiblePersonId":"TLU-1001"}"""
        }.andExpect { status { isCreated() }; jsonPath("$.status") { value("PENDING_APPROVAL") } }.body()["id"].asString()

        mvc.post("/api/v1/agreements/$id/approve") { with(manager) }.andExpect { status { isForbidden() } }
        mvc.post("/api/v1/agreements/$id/approve") { with(approver) }
            .andExpect { status { isOk() }; jsonPath("$.status") { value("APPROVED") }; jsonPath("$.approvedBy") { value("approver1") } }
        return id
    }

    @Test
    fun `phase 1 happy path from partner registration to a confirmed directory change`() {
        val partnerId = registerPartner("10765436")

        // P1.2 duplicate registry code returns the existing partner with 200
        mvc.post("/api/v1/partners") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"organization":{"registryCode":"10765436","name":"Other name"},"tluOwnerId":"TLU-1001"}"""
        }.andExpect { status { isOk() }; jsonPath("$.id") { value(partnerId) } }

        val agreementId = approvedAgreement(partnerId, "WD-2026-145")

        val request = mvc.post("/api/v1/access-requests") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"agreementId":"$agreementId","person":{"firstName":"Mari","lastName":"Kask","email":"mari.kask@example.ee",
                "nationalIdentifier":{"country":"EE","value":"49403136526"}},"affiliations":["LECTURER"],
                "requestedEntitlements":["APP-TEACHING-PORTAL"],"validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(3)}"}"""
        }.andExpect {
            status { isCreated() }
            jsonPath("$.status") { value("PENDING_APPROVAL") }
            jsonPath("$.identityMatch") { value("NEW_PERSON") }
            jsonPath("$.person.nationalIdentifierProvided") { value(true) }
            content { string(not(containsString("49403136526"))) }
        }.body()
        val requestId = request["id"].asString()
        val personId = request["person"]["id"].asString()

        val accepted = mvc.post("/api/v1/access-requests/$requestId/approve") { with(approver) }
            .andExpect { status { isAccepted() }; jsonPath("$.status") { value("ACCEPTED") } }.body()
        val jobId = accepted["provisioningJobId"].asString()

        mvc.get("/api/v1/provisioning/jobs/$jobId") { with(auditor) }
            .andExpect { jsonPath("$.status") { value("PENDING") }; jsonPath("$.action") { value("ACTIVATE_ACCOUNT") } }

        provisioning.processDueJobs()

        mvc.get("/api/v1/provisioning/jobs/$jobId") { with(auditor) }.andExpect { jsonPath("$.status") { value("CONFIRMED") } }
        mvc.get("/api/v1/persons/$personId/entitlements") { with(auditor) }.andExpect {
            jsonPath("$.roles.length()") { value(2) }
            jsonPath("$.entitlements[0]") { value("APP-TEACHING-PORTAL") }
            jsonPath("$.accountStatus") { value("ACTIVE") }
        }
        mvc.get("/api/v1/audit-events?aggregateId=$agreementId") { with(auditor) }
            .andExpect { status { isOk() }; jsonPath("$.totalElements") { value(2) } }
    }

    @Test
    fun `renewal by a manager of an approved agreement is refused`() {
        val agreementId = approvedAgreement(registerPartner("14000009"), "WD-2026-200")
        mvc.patch("/api/v1/agreements/$agreementId") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"validUntil":"${LocalDate.now().plusYears(1)}"}"""
        }.andExpect { status { isForbidden() }; content { contentTypeCompatibleWith("application/problem+json") } }
    }

    @Test
    fun `public self-registration is accepted without a token and never echoes data`() {
        mvc.post("/api/v1/public/partner-registrations") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"organization":{"registryCode":"10111114","name":"BestElectric OÜ"},
                "contactPerson":{"firstName":"Jaan","lastName":"Tamm","email":"jaan@bestelectric.ee"},
                "proposedWorkers":[{"firstName":"Peeter","lastName":"Puu","email":"peeter@bestelectric.ee","validFrom":"2027-01-01","validUntil":"2027-03-31"}],
                "privacyNoticeAccepted":true}"""
        }.andExpect {
            status { isAccepted() }
            jsonPath("$.referenceId") { exists() }
            content { string(not(containsString("jaan"))) }
        }
        mvc.get("/api/v1/partners?status=PENDING_APPROVAL") { with(manager) }
            .andExpect { jsonPath("$.items[?(@.organization.registryCode == '10111114')].proposedWorkers.length()") { value(1) } }
    }

    @Test
    fun `security - no token gives 401, wrong role gives 403, unknown paths are denied`() {
        mvc.get("/api/v1/partners").andExpect { status { isUnauthorized() }; content { contentTypeCompatibleWith("application/problem+json") } }
        mvc.post("/api/v1/partners") {
            with(auditor)
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isForbidden() } }
        mvc.get("/api/v1/audit-events") { with(manager) }.andExpect { status { isForbidden() } }
        mvc.get("/internal/anything") { with(approver) }.andExpect { status { isForbidden() } }
        mvc.get("/actuator/health").andExpect { status { isOk() } }
    }

    @Test
    fun `validation errors are problem details with field names and no internals`() {
        mvc.post("/api/v1/partners") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"organization":{"registryCode":"12345670","name":"X OÜ"},"tluOwnerId":"TLU-1001"}"""
        }.andExpect {
            status { isBadRequest() }
            content { contentTypeCompatibleWith("application/problem+json") }
            jsonPath("$.errors[0].field") { value("organization.registryCode") }
        }
        mvc.post("/api/v1/partners") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"organization":{"registryCode":"abc","name":""},"tluOwnerId":"<script>"}"""
        }.andExpect { status { isBadRequest() }; content { string(not(containsString("Exception"))) } }
        mvc.get("/api/v1/partners/not-a-uuid") { with(manager) }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `security headers are set`() {
        mvc.get("/api/v1/me") { with(manager) }.andExpect {
            status { isOk() }
            jsonPath("$.roles[0]") { value("PARTNER_MANAGER") }
            header { string("X-Content-Type-Options", "nosniff") }
            header { string("X-Frame-Options", "DENY") }
            header { exists("Content-Security-Policy") }
            header { exists("X-Request-Id") }
        }
    }
}
