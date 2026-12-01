package ee.tlu.platform.web

import io.swagger.v3.core.util.Yaml
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.security.OAuthFlow
import io.swagger.v3.oas.models.security.OAuthFlows
import io.swagger.v3.oas.models.security.Scopes
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.core.io.ClassPathResource
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.servlet.function.RouterFunction
import org.springframework.web.servlet.function.RouterFunctions
import org.springframework.web.servlet.function.ServerResponse
import java.net.URI

/**
 * Optional Swagger UI over the service's own contract (static/openapi.yaml), with "Authorize"
 * signing in through the identity provider (authorization code + PKCE). Off unless api-docs.enabled=true:
 * meant for development and test environments. The API itself stays protected by bearer tokens.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = ["api-docs.enabled"], havingValue = "true")
class ApiDocsConfig(
    @Value("\${api-docs.authorization-url}") private val authorizationUrl: String,
    @Value("\${api-docs.token-url}") private val tokenUrl: String,
    @Value("\${api-docs.scopes:openid}") private val scopes: List<String>,
) {
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    fun apiDocsSecurityChain(http: HttpSecurity): SecurityFilterChain {
        val idp = origin(authorizationUrl)
        val tokens = origin(tokenUrl)
        http
            .securityMatcher(*PATHS)
            .authorizeHttpRequests { it.anyRequest().permitAll() }
            .csrf { it.disable() }
            .headers { h ->
                // Swagger UI needs its own scripts and styles; the OAuth redirect page uses an inline script.
                h.contentSecurityPolicy {
                    it.policyDirectives(
                        "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; " +
                            "img-src 'self' data:; connect-src 'self' $tokens; form-action 'self' $idp; frame-ancestors 'none'",
                    )
                }
                h.frameOptions { it.deny() }
            }
        return http.build()
    }

    @Bean
    fun apiDocsContract(): RouterFunction<ServerResponse> {
        val yaml = withLogin(contract(), authorizationUrl, tokenUrl, scopes)
        return RouterFunctions.route()
            .GET(CONTRACT_PATH) { ServerResponse.ok().contentType(MediaType.parseMediaType("application/yaml")).body(yaml) }
            .build()
    }

    companion object {
        const val CONTRACT_PATH = "/openapi-ui.yaml"
        val PATHS = arrayOf("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/swagger-config", CONTRACT_PATH)
        const val SCHEME = "login"

        private fun contract() = ClassPathResource("static/openapi.yaml").inputStream.use { String(it.readAllBytes()) }

        private fun origin(url: String) = URI.create(url).let { "${it.scheme}://${it.authority}" }

        /** The contract plus an OAuth2 scheme for the configured identity provider, so Swagger UI can sign in. */
        fun withLogin(contract: String, authorizationUrl: String, tokenUrl: String, scopes: List<String>): String {
            val api = Yaml.mapper().readValue(contract, OpenAPI::class.java)
            val flow = OAuthFlow().authorizationUrl(authorizationUrl).tokenUrl(tokenUrl)
                .scopes(Scopes().apply { scopes.forEach { addString(it, it) } })
            api.components.addSecuritySchemes(
                SCHEME,
                SecurityScheme().type(SecurityScheme.Type.OAUTH2).description("Sign in (development)")
                    .flows(OAuthFlows().authorizationCode(flow)),
            )
            api.addSecurityItem(SecurityRequirement().addList(SCHEME, scopes))
            return Yaml.pretty(api)
        }
    }
}
