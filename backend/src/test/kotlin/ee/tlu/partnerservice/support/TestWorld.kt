package ee.tlu.partnerservice.support

import ee.tlu.partnerservice.access.application.AccessService
import ee.tlu.partnerservice.access.application.LifecycleService
import ee.tlu.partnerservice.agreement.application.AgreementExpired
import ee.tlu.partnerservice.agreement.application.AgreementService
import ee.tlu.partnerservice.agreement.application.AgreementTerminated
import ee.tlu.partnerservice.agreement.application.AgreementValidityChanged
import ee.tlu.partnerservice.identity.adapter.HmacNationalIdProtector
import ee.tlu.partnerservice.identity.adapter.NationalIdMode
import ee.tlu.partnerservice.identity.application.IdentityService
import ee.tlu.partnerservice.partner.application.PartnerService
import ee.tlu.partnerservice.provisioning.application.AccountHolderLookup
import ee.tlu.partnerservice.provisioning.application.ProvisioningService
import ee.tlu.partnerservice.provisioning.application.ProvisioningSettings
import ee.tlu.partnerservice.shared.application.DomainEventPublisher
import ee.tlu.partnerservice.shared.application.IdGenerator
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/** All use cases wired with in-memory adapters, like the composition root does with real ones. */
class TestWorld(start: LocalDate = Fixtures.TODAY) {
    val clock = MutableClock(start)
    val partnersRepo = InMemoryPartners()
    val agreementsRepo = InMemoryAgreements()
    val personsRepo = InMemoryPersons()
    val requestsRepo = InMemoryAccessRequests()
    val jobsRepo = InMemoryJobs()
    val accountsRepo = InMemoryAccounts()
    val audit = RecordingAudit()
    val directory = RecordingDirectory()
    private val ids = IdGenerator.RANDOM
    private var lifecycleRef: LifecycleService? = null

    private val events = DomainEventPublisher { event ->
        when (event) {
            is AgreementValidityChanged -> lifecycleRef!!.onAgreementValidityChanged(event)
            is AgreementTerminated -> lifecycleRef!!.onAgreementTerminated(event)
            is AgreementExpired -> lifecycleRef!!.onAgreementExpired(event)
        }
    }

    val partners = PartnerService(partnersRepo, audit, clock, ids, "2026-11")
    val agreements = AgreementService(agreementsRepo, partners, events, audit, clock, ids)
    val identity = IdentityService(personsRepo, audit, clock, ids)
    val provisioning = ProvisioningService(
        jobsRepo, accountsRepo, directory, AccountHolderLookup(identity::accountHolder), audit, clock, ids,
        ProvisioningSettings(LocalTime.of(5, 0), Fixtures.ZONE, 3, Duration.ofMinutes(1), Duration.ofDays(90), 50),
    )
    val access = AccessService(
        requestsRepo, agreements, identity, HmacNationalIdProtector("0123456789abcdef0123456789abcdef", NationalIdMode.HASH),
        provisioning, audit, clock, ids,
    )
    val lifecycle = LifecycleService(requestsRepo, access, agreements, identity, provisioning, audit, clock).also { lifecycleRef = it }
}
