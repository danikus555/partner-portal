package ee.tlu.partnerservice.shared.config

import ee.tlu.partnerservice.access.application.AccessRelationshipSource
import ee.tlu.partnerservice.access.application.AccessRequestRepository
import ee.tlu.partnerservice.access.application.AccessService
import ee.tlu.partnerservice.access.application.LifecycleService
import ee.tlu.partnerservice.access.application.RetentionSettings
import ee.tlu.partnerservice.accountsync.adapter.client.RestAccountServiceGateway
import ee.tlu.partnerservice.accountsync.application.AccountServiceGateway
import ee.tlu.partnerservice.accountsync.application.AccountSyncRepository
import ee.tlu.partnerservice.accountsync.application.AccountSyncService
import ee.tlu.partnerservice.accountsync.application.AccountSyncSettings
import ee.tlu.partnerservice.agreement.adapter.archive.NotConnectedDocumentRegister
import ee.tlu.partnerservice.agreement.application.AgreementDocumentRepository
import ee.tlu.partnerservice.agreement.application.AgreementDocumentService
import ee.tlu.partnerservice.agreement.application.AgreementRepository
import ee.tlu.partnerservice.agreement.application.AgreementService
import ee.tlu.partnerservice.agreement.application.DocumentArchive
import ee.tlu.partnerservice.agreement.application.DocumentSettings
import ee.tlu.partnerservice.audit.application.AuditEventRepository
import ee.tlu.partnerservice.audit.application.AuditQueries
import ee.tlu.partnerservice.audit.application.AuditTrailService
import ee.tlu.partnerservice.identity.adapter.AesGcmNationalIdVault
import ee.tlu.partnerservice.identity.application.IdentityService
import ee.tlu.partnerservice.identity.application.NationalIdVault
import ee.tlu.partnerservice.identity.application.PersonRepository
import ee.tlu.partnerservice.partner.application.PartnerRepository
import ee.tlu.partnerservice.partner.application.PartnerService
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.partnerservice.shared.application.DomainEventPublisher
import ee.tlu.platform.kernel.IdGenerator
import ee.tlu.platform.web.ApiDocsConfig
import ee.tlu.platform.logging.LoggingConfig
import ee.tlu.platform.web.PlatformWebConfig
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.http.client.JdkClientHttpRequestFactory
import java.net.http.HttpClient
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor
import org.springframework.web.client.RestClient
import java.time.Clock

/**
 * Composition root. Application services are plain classes (no framework stereotypes),
 * wired here so that the inner layers stay independent of Spring.
 */
@Configuration
@Import(PlatformWebConfig::class, ApiDocsConfig::class, LoggingConfig::class)
class ApplicationConfig(private val props: PortalProperties) {
    @Bean fun clock(): Clock = Clock.system(props.timeZone)

    @Bean fun idGenerator(): IdGenerator = IdGenerator.RANDOM

    @Bean fun domainEventPublisher(publisher: ApplicationEventPublisher) = DomainEventPublisher { publisher.publishEvent(it) }

    @Bean fun auditTrail(events: AuditEventRepository, clock: Clock, ids: IdGenerator): AuditTrail = AuditTrailService(events, clock, ids)

    @Bean fun auditQueries(events: AuditEventRepository) = AuditQueries(events)

    @Bean
    fun partnerService(partners: PartnerRepository, audit: AuditTrail, clock: Clock, ids: IdGenerator) =
        PartnerService(partners, audit, clock, ids, props.registration.privacyNoticeVersion)

    @Bean
    fun agreementService(
        agreements: AgreementRepository, partners: PartnerService, events: DomainEventPublisher, audit: AuditTrail, clock: Clock, ids: IdGenerator,
    ) = AgreementService(agreements, partners, events, audit, clock, ids)

    @Bean
    @ConditionalOnMissingBean
    fun documentArchive(): DocumentArchive {
        val register = props.documentRegister
        check(!register.enabled) { "portal.document-register.enabled=true but the ${register.type} adapter is not built yet" }
        return NotConnectedDocumentRegister(register.name)
    }

    @Bean
    fun agreementDocumentService(
        documents: AgreementDocumentRepository, agreements: AgreementService, archive: DocumentArchive,
        audit: AuditTrail, clock: Clock, ids: IdGenerator,
    ) = AgreementDocumentService(
        documents, agreements, archive, audit, clock, ids, DocumentSettings(props.documents.maxSize.toBytes(), props.documents.maxPerAgreement),
    )

    @Bean
    fun nationalIdVault(): NationalIdVault =
        AesGcmNationalIdVault(props.identity.nationalIdHmacSecret, props.identity.nationalIdEncryptionKey)

    @Bean
    fun identityService(persons: PersonRepository, audit: AuditTrail, clock: Clock, ids: IdGenerator) = IdentityService(persons, audit, clock, ids)

    @Bean
    @ConditionalOnMissingBean
    fun accountServiceGateway(registrations: ClientRegistrationRepository, authorized: OAuth2AuthorizedClientService): AccountServiceGateway {
        val settings = props.accountService
        val clients = AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, authorized).apply {
            setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build())
        }
        val interceptor = OAuth2ClientHttpRequestInterceptor(clients).apply {
            setClientRegistrationIdResolver { settings.clientRegistrationId }
        }
        val factory = JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(settings.connectTimeout).build()).apply {
            setReadTimeout(settings.readTimeout)
        }
        val client = RestClient.builder()
            .baseUrl(settings.baseUrl)
            .requestFactory(factory)
            .requestInterceptor(interceptor)
            .build()
        return RestAccountServiceGateway(client)
    }

    @Bean
    fun accountSyncService(
        syncs: AccountSyncRepository, requests: AccessRequestRepository, identity: IdentityService,
        gateway: AccountServiceGateway, clock: Clock, ids: IdGenerator, partners: PartnerRepository,
    ) = AccountSyncService(
        syncs, AccessRelationshipSource(requests, identity) { partners.findById(it)?.name }, gateway, clock, ids,
        AccountSyncSettings(props.accountService.maxAttempts, props.accountService.retryBaseDelay, props.accountService.batchSize),
    )

    @Bean
    fun reportService(
        partners: PartnerRepository, agreements: AgreementRepository, requests: AccessRequestRepository,
        accounts: AccountSyncService, audit: AuditTrail, clock: Clock, ids: IdGenerator,
    ) = ee.tlu.partnerservice.report.application.ReportService(partners, agreements, requests, accounts, audit, clock, ids)

    @Bean
    fun pdfReportWriter() = ee.tlu.partnerservice.report.adapter.export.PdfReportWriter(props.orgName, props.timeZone)

    @Bean
    fun accessService(
        requests: AccessRequestRepository, agreements: AgreementService, identity: IdentityService, nationalIds: NationalIdVault,
        accounts: AccountSyncService, audit: AuditTrail, clock: Clock, ids: IdGenerator,
    ) = AccessService(requests, agreements, identity, nationalIds, accounts, audit, clock, ids)

    @Bean
    fun lifecycleService(
        requests: AccessRequestRepository, access: AccessService, agreements: AgreementService, documents: AgreementDocumentService,
        partners: PartnerService, identity: IdentityService, audit: AuditTrail, clock: Clock,
    ) = LifecycleService(
        requests, access, agreements, documents, partners, identity, audit, clock,
        RetentionSettings(props.retention.personalData, props.retention.documents),
    )
}
