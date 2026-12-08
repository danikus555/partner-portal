package ee.tlu.accountservice.config

import ee.tlu.accountservice.adapter.directory.KeycloakDirectoryGateway
import ee.tlu.accountservice.adapter.directory.LoggingDirectoryGateway
import ee.tlu.accountservice.adapter.sources.DisabledSourcePoller
import ee.tlu.accountservice.application.AccountClock
import ee.tlu.accountservice.application.AccountRepository
import ee.tlu.accountservice.application.AccountService
import ee.tlu.accountservice.application.DirectoryGateway
import ee.tlu.accountservice.application.LifecycleSettings
import ee.tlu.accountservice.application.ProvisioningJobRepository
import ee.tlu.accountservice.application.ProvisioningService
import ee.tlu.accountservice.application.SourcePoller
import ee.tlu.accountservice.application.WorkerSettings
import ee.tlu.accountservice.domain.AccountNameTemplate
import ee.tlu.accountservice.domain.SourceSystem
import ee.tlu.platform.kernel.IdGenerator
import ee.tlu.platform.web.ApiDocsConfig
import ee.tlu.platform.logging.LoggingConfig
import ee.tlu.platform.web.PlatformWebConfig
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import java.time.Clock

/** Composition root: plain application classes wired with their adapters. */
@Configuration
@Import(PlatformWebConfig::class, ApiDocsConfig::class, LoggingConfig::class)
class ApplicationConfig(private val props: AccountProperties) {
    @Bean fun clock(): Clock = Clock.system(props.lifecycle.zone)

    @Bean fun idGenerator(): IdGenerator = IdGenerator.RANDOM

    @Bean
    fun lifecycleSettings() = LifecycleSettings(
        props.lifecycle.zone, props.lifecycle.activationTime, props.lifecycle.closingTime, props.lifecycle.accountRetention,
        props.directory.target.uppercase(),
    )

    @Bean fun accountClock(clock: Clock, settings: LifecycleSettings) = AccountClock(clock, settings)

    @Bean fun accountNameTemplate() = AccountNameTemplate(props.nameTemplate)

    @Bean
    fun serviceAccountNameTemplate() = ee.tlu.accountservice.domain.ServiceAccountNameTemplate(
        props.environment, props.serviceNameTemplate.test, props.serviceNameTemplate.live,
    )

    @Bean
    @ConditionalOnMissingBean
    fun directoryGateway(): DirectoryGateway = when (props.directory.target.uppercase()) {
        "LOGGING" -> LoggingDirectoryGateway()
        "KEYCLOAK" -> props.directory.keycloak.let {
            check(it.baseUrl.isNotBlank() && it.clientId.isNotBlank() && it.clientSecret.isNotBlank()) {
                "account.directory.keycloak.base-url, client-id and client-secret are needed for DIRECTORY_TARGET=KEYCLOAK"
            }
            KeycloakDirectoryGateway(it.baseUrl.trimEnd('/'), it.realm, it.clientId, it.clientSecret)
        }
        else -> throw IllegalStateException(
            "account.directory.target=${props.directory.target} has no adapter yet. Use LOGGING or KEYCLOAK until the AD DS / Entra adapter is built.",
        )
    }

    @Bean
    fun credentialService(accounts: AccountRepository, directory: DirectoryGateway) =
        ee.tlu.accountservice.application.CredentialService(accounts, directory, props.directory.loginCheckUrl)

    @Bean
    fun sourcePollers(): List<SourcePoller> {
        check(!props.sources.virosoft.enabled && !props.sources.ois.enabled) {
            "account.sources.*.enabled=true but the Virosoft / ÕIS adapters are not built yet"
        }
        return listOf(DisabledSourcePoller(SourceSystem.VIROSOFT), DisabledSourcePoller(SourceSystem.OIS))
    }

    @Bean
    fun accountService(
        accounts: AccountRepository, jobs: ProvisioningJobRepository, names: AccountNameTemplate,
        serviceNames: ee.tlu.accountservice.domain.ServiceAccountNameTemplate, time: AccountClock,
        clock: Clock, ids: IdGenerator, settings: LifecycleSettings,
    ) = AccountService(accounts, jobs, names, serviceNames, time, clock, ids, settings)

    @Bean
    fun provisioningService(jobs: ProvisioningJobRepository, accounts: AccountRepository, directory: DirectoryGateway, clock: Clock) =
        ProvisioningService(
            jobs, accounts, directory, clock,
            WorkerSettings(props.provisioning.maxAttempts, props.provisioning.retryBaseDelay, props.provisioning.batchSize),
        )
}
