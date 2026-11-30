package ee.tlu.partnerservice.integration

import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import ee.tlu.partnerservice.support.FakeAccountService
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.testcontainers.postgresql.PostgreSQLContainer

@TestConfiguration(proxyBeanMethods = false)
class PostgresContainerConfig {
    @Bean
    @ServiceConnection
    fun postgres(): PostgreSQLContainer = PostgreSQLContainer("postgres:16-alpine")
}

/** The account service is replaced by the in-memory fake; its own tests cover the real API. */
@TestConfiguration(proxyBeanMethods = false)
class FakeAccountServiceConfig {
    @Bean
    @Primary
    fun fakeAccountService() = FakeAccountService().also { it.today = { java.time.LocalDate.now() } }
}

/** Full application against a real PostgreSQL (Testcontainers). Tokens are mocked with spring-security-test. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig::class, FakeAccountServiceConfig::class)
@ActiveProfiles("test")
@TestPropertySource(
    properties = [
        "portal.identity.national-id-hmac-secret=test-secret-test-secret-test-secret-123",
        "portal.identity.national-id-encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "portal.account-service.worker-enabled=false",
        "portal.lifecycle.enabled=false",
        "portal.registration.rate-limit-per-minute=1000",
    ],
)
abstract class IntegrationTestBase
