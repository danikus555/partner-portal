package ee.tlu.partnerservice.support

import ee.tlu.partnerservice.access.application.AccessRelationshipSource
import ee.tlu.partnerservice.access.application.AccessService
import ee.tlu.partnerservice.access.application.LifecycleService
import ee.tlu.partnerservice.access.application.RetentionSettings
import ee.tlu.partnerservice.accountsync.application.AccountSyncService
import ee.tlu.partnerservice.accountsync.application.AccountSyncSettings
import ee.tlu.partnerservice.agreement.application.AgreementDocumentService
import ee.tlu.partnerservice.agreement.application.AgreementExpired
import ee.tlu.partnerservice.agreement.application.AgreementService
import ee.tlu.partnerservice.agreement.application.AgreementTerminated
import ee.tlu.partnerservice.agreement.application.AgreementValidityChanged
import ee.tlu.partnerservice.agreement.application.DocumentArchive
import ee.tlu.partnerservice.agreement.application.DocumentSettings
import ee.tlu.partnerservice.identity.adapter.AesGcmNationalIdVault
import ee.tlu.partnerservice.identity.application.IdentityService
import ee.tlu.partnerservice.partner.application.PartnerService
import ee.tlu.partnerservice.shared.application.DomainEventPublisher
import ee.tlu.platform.kernel.IdGenerator
import java.time.Duration
import java.time.LocalDate
import java.time.Period

/** All use cases wired with in-memory adapters, like the composition root does with real ones. */
class TestWorld(start: LocalDate = Fixtures.TODAY) {
    val clock = MutableClock(start)
    val partnersRepo = InMemoryPartners()
    val agreementsRepo = InMemoryAgreements()
    val documentsRepo = InMemoryDocuments(agreementsRepo)
    val personsRepo = InMemoryPersons()
    val requestsRepo = InMemoryAccessRequests()
    val syncsRepo = InMemoryAccountSyncs(clock)
    val audit = RecordingAudit()
    val accountService = FakeAccountService().also { it.today = { clock.date } }
    private val ids = IdGenerator.RANDOM
    private var lifecycleRef: LifecycleService? = null

    private val events = DomainEventPublisher { event ->
        when (event) {
            is AgreementValidityChanged -> lifecycleRef!!.onAgreementValidityChanged(event)
            is AgreementTerminated -> lifecycleRef!!.onAgreementTerminated(event)
            is AgreementExpired -> lifecycleRef!!.onAgreementExpired(event)
        }
    }

    val vault = AesGcmNationalIdVault(Fixtures.HMAC_SECRET, Fixtures.AES_KEY)
    val partners = PartnerService(partnersRepo, audit, clock, ids, "2026-11")
    val agreements = AgreementService(agreementsRepo, partners, events, audit, clock, ids)
    val documentRegister = FakeDocumentRegister()
    val documents = AgreementDocumentService(
        documentsRepo, agreements, documentRegister, audit, clock, ids, DocumentSettings(1024 * 1024, 3),
    )
    val identity = IdentityService(personsRepo, audit, clock, ids)
    val accounts = AccountSyncService(
        syncsRepo, AccessRelationshipSource(requestsRepo, identity) { partnersRepo.findById(it)?.name }, accountService, clock, ids,
        AccountSyncSettings(3, Duration.ofMinutes(1), 50),
    )
    val access = AccessService(requestsRepo, agreements, identity, vault, accounts, audit, clock, ids)
    val reports = ee.tlu.partnerservice.report.application.ReportService(partnersRepo, agreementsRepo, requestsRepo, accounts, audit, clock, ids)
    val lifecycle = LifecycleService(
        requestsRepo, access, agreements, documents, partners, identity, audit, clock,
        RetentionSettings(Period.ofMonths(6), Period.ofMonths(6)),
    ).also { lifecycleRef = it }
}
