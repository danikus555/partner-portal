package ee.tlu.accountservice.config

import ee.tlu.platform.kernel.Role
import ee.tlu.platform.security.TokenRoleConverter
import ee.tlu.platform.security.TokenSettings
import ee.tlu.platform.web.ProblemWriter
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter

/**
 * Service-to-service API: bearer tokens only. Sources write with the ACCOUNT_WRITER role
 * (client credentials), staff read through the portal, the partner manager may retry failed jobs.
 */
@Configuration
class SecurityConfig(private val props: AccountProperties) {
    @Bean
    fun securityFilterChain(http: HttpSecurity, problems: ProblemWriter): SecurityFilterChain {
        val staff = arrayOf(Role.PARTNER_MANAGER.name, Role.AUDITOR.name)
        http
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .headers { h ->
                h.contentSecurityPolicy { it.policyDirectives("default-src 'none'; frame-ancestors 'none'") }
                h.referrerPolicy { it.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER) }
                h.frameOptions { it.deny() }
            }
            .authorizeHttpRequests { a ->
                a.requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus", "/openapi.yaml", "/error").permitAll()
                a.requestMatchers(HttpMethod.PUT, "/api/v1/accounts/*/*/relationships").hasRole(Role.ACCOUNT_WRITER.name)
                a.requestMatchers(HttpMethod.POST, "/api/v1/provisioning/jobs/*/retry").hasRole(Role.PARTNER_MANAGER.name)
                a.requestMatchers(HttpMethod.POST, "/api/v1/accounts/*/initial-password").hasRole(Role.PARTNER_MANAGER.name)
                a.requestMatchers(HttpMethod.GET, "/api/v1/accounts/**", "/api/v1/provisioning/**").hasAnyRole(*staff)
                a.anyRequest().denyAll()
            }
            .oauth2ResourceServer { rs ->
                rs.jwt {
                    it.jwtAuthenticationConverter(
                        TokenRoleConverter(
                            TokenSettings(props.security.rolesClaim, props.security.userIdClaim, props.security.displayNameClaim, props.security.roleMapping),
                        ),
                    )
                }
                rs.authenticationEntryPoint { _, response, _ -> problems.write(response, HttpStatus.UNAUTHORIZED, "Authentication required") }
                rs.accessDeniedHandler { _, response, _ -> problems.write(response, HttpStatus.FORBIDDEN, "Not allowed for your role") }
            }
            .exceptionHandling { e ->
                e.authenticationEntryPoint { _, response, _ -> problems.write(response, HttpStatus.UNAUTHORIZED, "Authentication required") }
                e.accessDeniedHandler { _, response, _ -> problems.write(response, HttpStatus.FORBIDDEN, "Not allowed for your role") }
            }
        return http.build()
    }
}
