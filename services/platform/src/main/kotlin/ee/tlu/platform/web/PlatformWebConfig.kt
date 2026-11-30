package ee.tlu.platform.web

import ee.tlu.platform.security.CurrentActor
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.core.Ordered

/** Shared web plumbing for every service: request ids, problem details, current actor. Import it explicitly. */
@Configuration(proxyBeanMethods = false)
@Import(GlobalExceptionHandler::class)
class PlatformWebConfig {
    @Bean
    fun correlationIdFilter() = FilterRegistrationBean(CorrelationIdFilter()).apply { order = Ordered.HIGHEST_PRECEDENCE }

    @Bean
    fun problemWriter() = ProblemWriter()

    @Bean
    fun currentActor() = CurrentActor()
}
