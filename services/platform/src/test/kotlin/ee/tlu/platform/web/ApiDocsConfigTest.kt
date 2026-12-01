package ee.tlu.platform.web

import io.swagger.v3.core.util.Yaml
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.security.SecurityScheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ApiDocsConfigTest {
    private val contract = """
        openapi: 3.0.3
        info: { title: Accounts, version: "1" }
        security:
          - bearerAuth: []
        paths:
          /api/v1/accounts:
            get:
              operationId: listAccounts
              responses: { "200": { description: ok } }
        components:
          securitySchemes:
            bearerAuth: { type: http, scheme: bearer }
    """.trimIndent()

    @Test
    fun `adds a sign-in scheme for the identity provider and keeps the contract`() {
        val yaml = ApiDocsConfig.withLogin(contract, "https://idp.example/auth", "https://idp.example/token", listOf("openid"))
        val api = Yaml.mapper().readValue(yaml, OpenAPI::class.java)

        val login = api.components.securitySchemes.getValue(ApiDocsConfig.SCHEME)
        assertEquals(SecurityScheme.Type.OAUTH2, login.type)
        assertEquals("https://idp.example/auth", login.flows.authorizationCode.authorizationUrl)
        assertEquals("https://idp.example/token", login.flows.authorizationCode.tokenUrl)
        assertNotNull(api.components.securitySchemes["bearerAuth"])
        assertNotNull(api.paths["/api/v1/accounts"]?.get)
        assertEquals(listOf("bearerAuth", ApiDocsConfig.SCHEME), api.security.flatMap { it.keys })
    }
}
