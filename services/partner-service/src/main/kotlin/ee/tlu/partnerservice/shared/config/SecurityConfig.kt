package ee.tlu.partnerservice.shared.config

import ee.tlu.platform.web.ProblemWriter
import ee.tlu.platform.web.PublicRateLimitFilter
import ee.tlu.platform.security.TokenRoleConverter
import ee.tlu.platform.security.TokenSettings
import ee.tlu.platform.kernel.Role
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.convert.converter.Converter
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

/**
 * Stateless resource server (OWASP ASVS V3/V4): bearer tokens only, no sessions, deny by default.
 * CSRF protection is not needed because no cookies or browser credentials are accepted.
 */
@Configuration
class SecurityConfig(private val props: PortalProperties) {
    private val manager = Role.PARTNER_MANAGER.name
    private val auditor = Role.AUDITOR.name
    private val staff = arrayOf(manager, auditor)

    @Bean
    fun securityFilterChain(http: HttpSecurity, problems: ProblemWriter): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .cors { }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .headers { h ->
                h.contentSecurityPolicy { it.policyDirectives("default-src 'none'; frame-ancestors 'none'") }
                h.referrerPolicy { it.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER) }
                h.frameOptions { it.deny() }
                h.httpStrictTransportSecurity { it.includeSubDomains(true).maxAgeInSeconds(31_536_000) }
            }
            .addFilterBefore(PublicRateLimitFilter(props.registration.rateLimitPerMinute, problems), BasicAuthenticationFilter::class.java)
            .authorizeHttpRequests { a ->
                a.requestMatchers(HttpMethod.POST, "/api/v1/public/partner-registrations").permitAll()
                a.requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus", "/openapi.yaml", "/error").permitAll()

                a.requestMatchers(HttpMethod.GET, "/api/v1/me", "/api/v1/settings").authenticated()
                a.requestMatchers(HttpMethod.GET, "/api/v1/audit-events").hasAnyRole(auditor, manager)
                a.requestMatchers(HttpMethod.POST, "/api/v1/reports/*/getReport", "/api/v1/reports/*/export").hasAnyRole(auditor, manager)

                // decisions: the partner manager confirms partners, agreements and access
                a.requestMatchers(HttpMethod.POST, "/api/v1/partners/*/approve", "/api/v1/partners/*/reject").hasRole(manager)
                a.requestMatchers(HttpMethod.POST, "/api/v1/agreements/*/approve", "/api/v1/agreements/*/terminate").hasRole(manager)
                a.requestMatchers(HttpMethod.POST, "/api/v1/access-requests/*/approve", "/api/v1/access-requests/*/revoke").hasRole(manager)
                a.requestMatchers(HttpMethod.POST, "/api/v1/access-requests/*/resolve-identity").hasRole(manager)

                // registrations and requests: partner manager
                a.requestMatchers(HttpMethod.POST, "/api/v1/partners", "/api/v1/partners/*/contacts").hasRole(manager)
                a.requestMatchers(HttpMethod.POST, "/api/v1/agreements", "/api/v1/access-requests").hasRole(manager)
                a.requestMatchers(HttpMethod.POST, "/api/v1/agreements/*/documents", "/api/v1/documents/*/send-to-register").hasRole(manager)
                a.requestMatchers(HttpMethod.PATCH, "/api/v1/agreements/*", "/api/v1/documents/*").hasRole(manager)

                // reading: all staff roles
                a.requestMatchers(HttpMethod.GET, "/api/v1/**").hasAnyRole(*staff)

                a.anyRequest().denyAll()
            }
            .oauth2ResourceServer { rs ->
                rs.jwt { it.jwtAuthenticationConverter(jwtAuthenticationConverter()) }
                rs.authenticationEntryPoint { _, response, _ -> problems.write(response, HttpStatus.UNAUTHORIZED, "Authentication required") }
                rs.accessDeniedHandler { _, response, _ -> problems.write(response, HttpStatus.FORBIDDEN, "Not allowed for your role") }
            }
            .exceptionHandling { e ->
                e.authenticationEntryPoint { _, response, _ -> problems.write(response, HttpStatus.UNAUTHORIZED, "Authentication required") }
                e.accessDeniedHandler { _, response, _ -> problems.write(response, HttpStatus.FORBIDDEN, "Not allowed for your role") }
            }
        return http.build()
    }

    @Bean
    fun jwtAuthenticationConverter(): Converter<Jwt, AbstractAuthenticationToken> = TokenRoleConverter(
        TokenSettings(props.security.rolesClaim, props.security.userIdClaim, props.security.displayNameClaim, props.security.roleMapping),
    )

    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val config = CorsConfiguration().apply {
            allowedOrigins = props.cors.allowedOrigins
            allowedMethods = listOf("GET", "POST", "PATCH")
            allowedHeaders = listOf("Authorization", "Content-Type", "X-Request-Id")
            exposedHeaders = listOf("Location", "X-Request-Id")
            maxAge = 3600
        }
        return UrlBasedCorsConfigurationSource().apply { registerCorsConfiguration("/api/**", config) }
    }
}
