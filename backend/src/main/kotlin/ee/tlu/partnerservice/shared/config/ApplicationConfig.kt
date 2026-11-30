package ee.tlu.partnerservice.shared.config

import ee.tlu.partnerservice.access.application.AccessRequestRepository
import ee.tlu.partnerservice.access.application.AccessService
import ee.tlu.partnerservice.access.application.LifecycleService
import ee.tlu.partnerservice.agreement.application.AgreementRepository
import ee.tlu.partnerservice.agreement.application.AgreementService
import ee.tlu.partnerservice.audit.application.AuditEventRepository
import ee.tlu.partnerservice.audit.application.AuditQueries
import ee.tlu.partnerservice.audit.application.AuditTrailService
import ee.tlu.partnerservice.identity.adapter.HmacNationalIdProtector
import ee.tlu.partnerservice.identity.application.IdentityService
import ee.tlu.partnerservice.identity.application.NationalIdProtector
import ee.tlu.partnerservice.identity.application.PersonRepository
import ee.tlu.partnerservice.partner.application.PartnerRepository
import ee.tlu.partnerservice.partner.application.PartnerService
import ee.tlu.partnerservice.provisioning.adapter.directory.LoggingDirectoryGateway
import ee.tlu.partnerservice.provisioning.application.AccountHolderLookup
import ee.tlu.partnerservice.provisioning.application.DirectoryAccountRepository
import ee.tlu.partnerservice.provisioning.application.DirectoryGateway
import ee.tlu.partnerservice.provisioning.application.ProvisioningJobRepository
import ee.tlu.partnerservice.provisioning.application.ProvisioningService
import ee.tlu.partnerservice.provisioning.application.ProvisioningSettings
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.partnerservice.shared.application.DomainEventPublisher
import ee.tlu.partnerservice.shared.application.IdGenerator
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/**
 * Composition root. Application services are plain classes (no framework stereotypes),
 * wired here so that the inner layers stay independent of Spring.
 */
@Configuration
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
    fun nationalIdProtector(): NationalIdProtector =
        HmacNationalIdProtector(props.identity.nationalIdHmacSecret, props.identity.nationalIdMode)

    @Bean
    fun identityService(persons: PersonRepository, audit: AuditTrail, clock: Clock, ids: IdGenerator) = IdentityService(persons, audit, clock, ids)

    @Bean
    fun directoryGateway(): DirectoryGateway = when (props.provisioning.target.uppercase()) {
        "LOGGING" -> LoggingDirectoryGateway()
        else -> throw IllegalStateException(
            "portal.provisioning.target=${props.provisioning.target} has no adapter yet. Use LOGGING until the AD DS / Entra adapter is built.",
        )
    }

    @Bean
    fun provisioningService(
        jobs: ProvisioningJobRepository, accounts: DirectoryAccountRepository, directory: DirectoryGateway,
        identity: IdentityService, audit: AuditTrail, clock: Clock, ids: IdGenerator,
    ) = ProvisioningService(
        jobs, accounts, directory, AccountHolderLookup(identity::accountHolder), audit, clock, ids,
        ProvisioningSettings(
            props.provisioning.activationTime, props.timeZone, props.provisioning.maxAttempts,
            props.provisioning.retryBaseDelay, props.provisioning.accountRetention, props.provisioning.batchSize,
        ),
    )

    @Bean
    fun accessService(
        requests: AccessRequestRepository, agreements: AgreementService, identity: IdentityService, nationalIds: NationalIdProtector,
        provisioning: ProvisioningService, audit: AuditTrail, clock: Clock, ids: IdGenerator,
    ) = AccessService(requests, agreements, identity, nationalIds, provisioning, audit, clock, ids)

    @Bean
    fun lifecycleService(
        requests: AccessRequestRepository, access: AccessService, agreements: AgreementService, identity: IdentityService,
        provisioning: ProvisioningService, audit: AuditTrail, clock: Clock,
    ) = LifecycleService(requests, access, agreements, identity, provisioning, audit, clock)
}
