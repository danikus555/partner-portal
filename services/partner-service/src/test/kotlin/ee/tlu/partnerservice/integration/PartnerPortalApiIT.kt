package ee.tlu.partnerservice.integration

import ee.tlu.partnerservice.accountsync.application.AccountSyncService
import ee.tlu.partnerservice.support.FakeAccountService
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.multipart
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
    @Autowired lateinit var accountSync: AccountSyncService
    @Autowired lateinit var accountService: FakeAccountService

    private fun staff(user: String, vararg roles: String) =
        jwt().jwt { it.subject(user).claim("preferred_username", user) }.authorities(roles.map { SimpleGrantedAuthority("ROLE_$it") })

    private val manager = staff("manager1", "PARTNER_MANAGER")
    private val approver = staff("approver1", "PARTNER_MANAGER")
    private val auditor = staff("auditor1", "AUDITOR")

    private fun ResultActionsDsl.body(): JsonNode = json.readTree(andReturn().response.contentAsString)

    private fun registerPartner(code: String): String = mvc.post("/api/v1/partners") {
        with(manager)
        contentType = MediaType.APPLICATION_JSON
        content = """{"organization":{"registryCode":"$code","name":"Matemaatika OÜ"},"tluOwnerId":"TLU-1001",
            "contactPersons":[{"firstName":"Mari","lastName":"Kask","email":"mari@matemaatika.ee"}]}"""
    }.andExpect { status { isCreated() } }.body()["id"].asString()

    private fun approvedAgreement(partnerId: String, number: String, type: String = "COOPERATION"): String {
        val id = mvc.post("/api/v1/agreements") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"partnerId":"$partnerId","agreementNumber":"$number","agreementType":"$type",
                "validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(6)}","responsiblePersonId":"TLU-1001"}"""
        }.andExpect { status { isCreated() }; jsonPath("$.status") { value("PENDING_APPROVAL") } }.body()["id"].asString()

        mvc.post("/api/v1/agreements/$id/approve") { with(auditor) }.andExpect { status { isForbidden() } }
        mvc.post("/api/v1/agreements/$id/approve") { with(manager) }
            .andExpect { status { isOk() }; jsonPath("$.status") { value("APPROVED") }; jsonPath("$.approvedBy") { value("manager1") } }
        return id
    }

    @Test
    fun `phase 1 happy path from partner registration to the account service`() {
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
                "requestedEntitlements":["APP-TEACHING-PORTAL"],"validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(3)}",
                "additionalAccess":{"systems":["OIS","MOODLE"],"comment":"Teacher role for course IFI6001"}}"""
        }.andExpect {
            status { isCreated() }
            jsonPath("$.additionalAccess.systems.length()") { value(2) }
            jsonPath("$.additionalAccess.comment") { value("Teacher role for course IFI6001") }
            jsonPath("$.status") { value("PENDING_APPROVAL") }
            jsonPath("$.identityMatch") { value("NEW_PERSON") }
            jsonPath("$.person.nationalIdentifierProvided") { value(true) }
            jsonPath("$.person.nationalIdentifierMasked") { value("EE *******6526") }
            content { string(not(containsString("49403136526"))) }
        }.body()
        val requestId = request["id"].asString()
        val personId = request["person"]["id"].asString()

        // the same manager who requested it confirms it
        val accepted = mvc.post("/api/v1/access-requests/$requestId/approve") { with(manager) }
            .andExpect { status { isAccepted() }; jsonPath("$.status") { value("ACCEPTED") } }.body()
        val syncId = accepted["accountSyncId"].asString()
        mvc.get("/api/v1/persons/$personId/entitlements") { with(auditor) }
            .andExpect { jsonPath("$.accountStatus") { value("NONE") }; jsonPath("$.accountSyncPending") { value(true) } }

        accountSync.processDue()

        val sent = accountService.calls.last { it.personId.toString() == personId }
        kotlin.test.assertEquals(syncId, sent.requestId.toString())
        kotlin.test.assertEquals(setOf("LECTURER", "PARTNER"), sent.snapshot.relationships.single().roles)
        mvc.get("/api/v1/persons/$personId/entitlements") { with(auditor) }.andExpect {
            jsonPath("$.roles.length()") { value(2) }
            jsonPath("$.entitlements[0]") { value("APP-TEACHING-PORTAL") }
            jsonPath("$.accountStatus") { value("ACTIVE") }
            jsonPath("$.accountName") { value("mari.kask@tlu.ee") }
            jsonPath("$.accountSyncPending") { value(false) }
        }
        mvc.get("/api/v1/audit-events?aggregateId=$agreementId") { with(auditor) }
            .andExpect { status { isOk() }; jsonPath("$.totalElements") { value(2) } }
    }

    @Test
    fun `agreement documents are stored with metadata and downloaded as attachments`() {
        val agreementId = approvedAgreement(registerPartner("10137319"), "WD-2026-300")
        val pdf = "%PDF-1.7\n%test\n".toByteArray()
        val doc = mvc.multipart("/api/v1/agreements/$agreementId/documents") {
            with(manager)
            file(MockMultipartFile("file", "Leping WD-2026-300.pdf", "application/pdf", pdf))
            param("description", "Signed contract")
        }.andExpect {
            status { isCreated() }
            jsonPath("$.fileName") { value("Leping WD-2026-300.pdf") }
            jsonPath("$.contentType") { value("application/pdf") }
            jsonPath("$.sizeBytes") { value(pdf.size) }
            jsonPath("$.archiveStatus") { value("LOCAL") }
        }.body()

        mvc.get("/api/v1/agreements/$agreementId/documents") { with(auditor) }
            .andExpect { status { isOk() }; jsonPath("$.length()") { value(1) }; jsonPath("$[0].sha256") { value(doc["sha256"].asString()) } }

        mvc.get("/api/v1/documents/${doc["id"].asString()}/content") { with(auditor) }.andExpect {
            status { isOk() }
            content { bytes(pdf) }
            header { string("Content-Disposition", containsString("attachment")) }
        }

        // description and link are added later, by the manager only
        val docId = doc["id"].asString()
        mvc.patch("/api/v1/documents/$docId") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"description":"Signed contract","link":"https://wd.example.ee/doc/300"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.description") { value("Signed contract") }
            jsonPath("$.link") { value("https://wd.example.ee/doc/300") }
        }
        mvc.patch("/api/v1/documents/$docId") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"link":"javascript:alert(1)"}"""
        }.andExpect { status { isBadRequest() }; jsonPath("$.errors[0].field") { value("link") } }

        // the document register (WebDesktop) is named in properties and not connected yet
        mvc.get("/api/v1/settings") { with(auditor) }.andExpect {
            status { isOk() }
            jsonPath("$.documentRegister.type") { value("WEBDESKTOP") }
            jsonPath("$.documentRegister.name") { value("WebDesktop") }
            jsonPath("$.documentRegister.connected") { value(false) }
        }
        mvc.post("/api/v1/documents/$docId/send-to-register") { with(auditor) }.andExpect { status { isForbidden() } }
        mvc.post("/api/v1/documents/$docId/send-to-register") { with(manager) }.andExpect { status { isConflict() } }
        mvc.patch("/api/v1/documents/$docId") {
            with(auditor)
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isForbidden() } }

        mvc.multipart("/api/v1/agreements/$agreementId/documents") {
            with(manager)
            file(MockMultipartFile("file", "evil.pdf", "application/pdf", "<html>".toByteArray()))
        }.andExpect { status { isBadRequest() }; content { contentTypeCompatibleWith("application/problem+json") } }

        mvc.multipart("/api/v1/agreements/$agreementId/documents") {
            with(auditor)
            file(MockMultipartFile("file", "a.pdf", "application/pdf", pdf))
        }.andExpect { status { isForbidden() } }
    }

    @Test
    fun `an agreement needs no number up front and gets one to replace later`() {
        val partnerId = registerPartner("12345679")
        val created = mvc.post("/api/v1/agreements") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"partnerId":"$partnerId","agreementType":"COOPERATION",
                "validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(6)}"}"""
        }.andExpect {
            status { isCreated() }
            jsonPath("$.agreementNumber") { value(org.hamcrest.Matchers.matchesPattern("AG-\\d{4}-001")) }
            jsonPath("$.responsiblePersonId") { value("manager1") }
        }.body()
        mvc.patch("/api/v1/agreements/${created["id"].asString()}") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"agreementNumber":"TLÜ-2026/15","documentReference":"WD 1-2/15"}"""
        }.andExpect { status { isBadRequest() } }
        mvc.patch("/api/v1/agreements/${created["id"].asString()}") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"agreementNumber":"TLU-2026/15","documentReference":"WD 1-2/15"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.agreementNumber") { value("TLU-2026/15") }
            jsonPath("$.documentReference") { value("WD 1-2/15") }
        }
    }

    @Test
    fun `an invalid Estonian personal code is a field error`() {
        val agreementId = approvedAgreement(registerPartner("12345678"), "WD-2026-400")
        mvc.post("/api/v1/access-requests") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"agreementId":"$agreementId","person":{"firstName":"Jaan","lastName":"Tamm","email":"jaan@example.ee",
                "nationalIdentifier":{"country":"EE","value":"4940313652A"}},"affiliations":["PARTNER"],
                "validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(1)}"}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.errors[0].field") { value("person.nationalIdentifier.value") }
            content { string(not(containsString("4940313652A"))) }
        }
    }

    @Test
    fun `a service account for a system is requested, synced and shown on the request`() {
        val agreementId = approvedAgreement(registerPartner("1234563399"), "WD-2026-430", "COOPERATION")
        val request = mvc.post("/api/v1/access-requests") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"agreementId":"$agreementId","person":{"firstName":"Kalle","lastName":"Kaalikas","email":"kalle@partner.ee",
                "nationalIdentifier":{"country":"EE","value":"38001085718"}},"affiliations":["DEVELOPER"],"serviceSystem":"moodle","serviceEnvironment":"LIVE",
                "validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(1)}"}"""
        }.andExpect { status { isCreated() }; jsonPath("$.serviceSystem") { value("moodle") } }.body()
        val requestId = request["id"].asString()

        mvc.post("/api/v1/access-requests/$requestId/approve") { with(manager) }.andExpect { status { isAccepted() } }
        accountSync.processDue()

        val sent = accountService.calls.last { it.personId.toString() == requestId }
        kotlin.test.assertEquals("moodle", sent.snapshot.serviceSystem)
        kotlin.test.assertEquals("LIVE", sent.snapshot.serviceEnvironment)
        kotlin.test.assertEquals("Matemaatika OÜ", sent.snapshot.partnerName)
        mvc.get("/api/v1/access-requests/$requestId") { with(auditor) }.andExpect {
            jsonPath("$.serviceAccount.accountStatus") { value("ACTIVE") }
            jsonPath("$.serviceAccount.syncPending") { value(false) }
        }
        mvc.post("/api/v1/access-requests") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"agreementId":"$agreementId","person":{"firstName":"Kalle","lastName":"Kaalikas","email":"kalle@partner.ee",
                "nationalIdentifier":{"country":"EE","value":"38001085718"}},"affiliations":["DEVELOPER"],"serviceSystem":"Moodle@tlu","serviceEnvironment":"LIVE",
                "validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(1)}"}"""
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `one personal code belongs to one person, test codes need only 11 digits`() {
        val agreementId = approvedAgreement(registerPartner("12345611"), "WD-2026-410")
        fun add(first: String, last: String, email: String) = mvc.post("/api/v1/access-requests") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"agreementId":"$agreementId","person":{"firstName":"$first","lastName":"$last","email":"$email",
                "nationalIdentifier":{"country":"EE","value":"11111111111"}},"affiliations":["PARTNER"],
                "validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(1)}"}"""
        }
        add("Luke", "Skywalker", "luke@rebels.ee").andExpect { status { isCreated() } }
        add("Master", "Yoda", "yoda@rebels.ee").andExpect {
            status { isConflict() }
            jsonPath("$.type") { value("urn:tlu:national-id-in-use") }
            content { string(not(containsString("Skywalker"))) }
        }
    }

    @Test
    fun `reports as JSON, CSV and PDF - names only for the auditor`() {
        val agreementId = approvedAgreement(registerPartner("12345622"), "WD-2026-420")
        mvc.post("/api/v1/access-requests") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"agreementId":"$agreementId","person":{"firstName":"Report","lastName":"Person","email":"report.person@example.ee",
                "nationalIdentifier":{"country":"EE","value":"44444444444"}},"affiliations":["PARTNER"],
                "validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(1)}"}"""
        }.andExpect { status { isCreated() } }

        fun report(path: String, body: String, who: org.springframework.test.web.servlet.request.RequestPostProcessor?) = mvc.post(path) {
            who?.let { with(it) }
            contentType = MediaType.APPLICATION_JSON
            content = body
        }
        report("/api/v1/reports/ACCOUNTS/getReport", """{"period":"YEAR"}""", manager).andExpect {
            status { isOk() }
            header { string("Cache-Control", containsString("no-store")) }
            jsonPath("$.detail") { value("PSEUDONYMISED") }
            jsonPath("$.metrics[0].key") { value("activeAccounts") }
            jsonPath("$.columns[*].key") { value(org.hamcrest.Matchers.hasItems("roles", "systems")) }
            content { string(not(containsString("report.person@example.ee"))) }
        }
        report("/api/v1/reports/ACCOUNTS/getReport", """{"period":"YEAR"}""", auditor).andExpect {
            status { isOk() }
            jsonPath("$.detail") { value("DETAILED") }
            content { string(containsString("report.person@example.ee")) }
            content { string(not(containsString("44444444444"))) }
        }
        report("/api/v1/reports/SUMMARY/export", """{"format":"CSV","period":"MONTH"}""", manager).andExpect {
            status { isOk() }
            header { string("Content-Type", containsString("text/csv")) }
            header { string("Content-Disposition", containsString("attachment")) }
        }
        val pdf = report(
            "/api/v1/reports/AGREEMENTS/export",
            """{"format":"PDF","period":"CUSTOM","from":"${LocalDate.now().minusDays(7)}","until":"${LocalDate.now()}"}""", manager,
        ).andExpect { status { isOk() }; header { string("Content-Type", "application/pdf") } }.andReturn().response.contentAsByteArray
        kotlin.test.assertEquals("%PDF", String(pdf.copyOfRange(0, 4)))
        report("/api/v1/reports/SUMMARY/getReport", """{"period":"CUSTOM","from":"2026-02-01","until":"2026-01-01"}""", manager)
            .andExpect { status { isBadRequest() } }
        report("/api/v1/reports/SUMMARY/export", """{"period":"MONTH"}""", manager).andExpect { status { isBadRequest() } }
        report("/api/v1/reports/SUMMARY/getReport", "{}", null).andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `the manager renews an approved agreement`() {
        val agreementId = approvedAgreement(registerPartner("14000009"), "WD-2026-200")
        mvc.patch("/api/v1/agreements/$agreementId") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"validUntil":"${LocalDate.now().plusYears(1)}"}"""
        }.andExpect { status { isOk() }; jsonPath("$.validUntil") { value("${LocalDate.now().plusYears(1)}") } }
        mvc.patch("/api/v1/agreements/$agreementId") {
            with(auditor)
            contentType = MediaType.APPLICATION_JSON
            content = """{"validUntil":"${LocalDate.now().plusYears(2)}"}"""
        }.andExpect { status { isForbidden() }; content { contentTypeCompatibleWith("application/problem+json") } }
    }

    @Test
    fun `public self-registration is accepted without a token and never echoes data`() {
        mvc.post("/api/v1/public/partner-registrations") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"organization":{"registryCode":"10111114","name":"BestElectric OÜ"},
                "contactPerson":{"firstName":"Jaan","lastName":"Tamm","email":"jaan@bestelectric.ee"},
                "agreementType":"SERVICE","workDescription":"Electrical work in the Mare building",
                "proposedWorkers":[{"firstName":"Peeter","lastName":"Puu","email":"peeter@bestelectric.ee","validFrom":"2027-01-01","validUntil":"2027-03-31"}],
                "privacyNoticeAccepted":true}"""
        }.andExpect {
            status { isAccepted() }
            jsonPath("$.referenceId") { exists() }
            content { string(not(containsString("jaan"))) }
        }
        mvc.get("/api/v1/partners?status=PENDING_APPROVAL") { with(manager) }
            .andExpect {
                jsonPath("$.items[?(@.organization.registryCode == '10111114')].proposedWorkers.length()") { value(1) }
                jsonPath("$.items[?(@.organization.registryCode == '10111114')].agreementType") { value("SERVICE") }
                jsonPath("$.items[?(@.organization.registryCode == '10111114')].workDescription") { value("Electrical work in the Mare building") }
            }
    }

    @Test
    fun `an agreement says what the work is, and TEACHING is no longer a type`() {
        val partnerId = registerPartner("10000007")
        val id = mvc.post("/api/v1/agreements") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"partnerId":"$partnerId","agreementType":"COOPERATION","description":"Lectures of mathematics",
                "validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(6)}"}"""
        }.andExpect { status { isCreated() }; jsonPath("$.description") { value("Lectures of mathematics") } }.body()["id"].asString()
        mvc.patch("/api/v1/agreements/$id") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"description":"Lectures of mathematics and physics"}"""
        }.andExpect { status { isOk() }; jsonPath("$.description") { value("Lectures of mathematics and physics") } }
        mvc.post("/api/v1/agreements") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"partnerId":"$partnerId","agreementType":"TEACHING","validFrom":"${LocalDate.now()}","validUntil":"${LocalDate.now().plusMonths(6)}"}"""
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `security - no token gives 401, wrong role gives 403, unknown paths are denied`() {
        mvc.get("/api/v1/partners").andExpect { status { isUnauthorized() }; content { contentTypeCompatibleWith("application/problem+json") } }
        mvc.post("/api/v1/partners") {
            with(auditor)
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isForbidden() } }
        mvc.get("/api/v1/audit-events") { with(manager) }.andExpect { status { isOk() } }
        mvc.get("/internal/anything") { with(approver) }.andExpect { status { isForbidden() } }
        mvc.get("/actuator/health").andExpect { status { isOk() } }
    }

    @Test
    fun `validation errors are problem details with field names and no internals`() {
        mvc.post("/api/v1/partners") {
            with(manager)
            contentType = MediaType.APPLICATION_JSON
            content = """{"organization":{"registryCode":"12345678901","name":"X OÜ"},"tluOwnerId":"TLU-1001"}"""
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
