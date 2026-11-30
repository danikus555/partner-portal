package ee.tlu.partnerservice.access.application

import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.agreement.application.AgreementExpired
import ee.tlu.partnerservice.agreement.application.AgreementService
import ee.tlu.partnerservice.agreement.application.AgreementTerminated
import ee.tlu.partnerservice.agreement.application.AgreementValidityChanged
import ee.tlu.partnerservice.identity.application.IdentityService
import ee.tlu.partnerservice.provisioning.application.ProvisioningService
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.partnerservice.shared.domain.Actor
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

data class LifecycleReport(
    val agreementsExpired: Int,
    val accessExpired: Int,
    val accessActivated: Int,
    val personsSynchronised: Int,
    val accountsDeleted: Int,
)

/**
 * Scheduled account lifecycle (P1.5, P1.6) and reactions to agreement changes.
 * Runs after midnight: access ending "yesterday" is closed (i.e. at 23:59 of the end date),
 * access starting today is activated at the configured activation time.
 */
@Transactional
class LifecycleService(
    private val requests: AccessRequestRepository,
    private val access: AccessService,
    private val agreements: AgreementService,
    private val identity: IdentityService,
    private val provisioning: ProvisioningService,
    private val audit: AuditTrail,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun runDaily(): LifecycleReport {
        val today = LocalDate.now(clock)
        val touched = linkedSetOf<UUID>()

        val ended = requests.findApprovedEndedBefore(today)
        ended.forEach { grant ->
            if (grant.expireIfEnded(today)) {
                requests.save(grant)
                audit.record(Actor.SYSTEM, "ACCESS_EXPIRED", AccessService.AGGREGATE, grant.id)
                grant.personId?.let(touched::add)
            }
        }

        // after the grants, so that grants that simply ended are EXPIRED rather than revoked
        val agreementsExpired = agreements.expireEnded(today)

        val starting = requests.findApprovedStartedNotActivated(today)
        starting.forEach { grant ->
            grant.markActivated()
            requests.save(grant)
            grant.personId?.let(touched::add)
        }

        touched.forEach { access.synchronise(it, Actor.SYSTEM) }

        val deleted = provisioning.accountsDueForDeletion(today)
        deleted.forEach { personId ->
            provisioning.deleteAccount(personId)
            requests.findByPerson(personId).forEach { it.anonymise(); requests.save(it) }
            identity.anonymise(personId)
        }

        val report = LifecycleReport(agreementsExpired, ended.size, starting.size, touched.size, deleted.size)
        log.info("Daily lifecycle run finished: {}", report)
        return report
    }

    /** P1.6 renewal: access that ended with the agreement follows the new end date; no needless suspension. */
    fun onAgreementValidityChanged(event: AgreementValidityChanged) {
        val touched = linkedSetOf<UUID>()
        requests.findByAgreement(event.agreementId).forEach { grant ->
            if (grant.followAgreementRenewal(event.previousUntil, event.newUntil)) {
                requests.save(grant)
                audit.record(event.actor, "ACCESS_VALIDITY_FOLLOWED_AGREEMENT", AccessService.AGGREGATE, grant.id, mapOf("validUntil" to "${grant.period.validUntil}"))
                if (grant.status == AccessRequestStatus.APPROVED) grant.personId?.let(touched::add)
            }
        }
        touched.forEach { access.synchronise(it, event.actor) }
    }

    fun onAgreementTerminated(event: AgreementTerminated) = endAllUnder(event.agreementId, event.actor, "Agreement terminated")

    fun onAgreementExpired(event: AgreementExpired) = endAllUnder(event.agreementId, Actor.SYSTEM, "Agreement expired")

    private fun endAllUnder(agreementId: UUID, actor: Actor, reason: String) {
        val touched = linkedSetOf<UUID>()
        requests.findByAgreement(agreementId)
            .filter { it.status in OPEN }
            .forEach { grant ->
                val wasApproved = grant.status == AccessRequestStatus.APPROVED
                grant.revoke(actor, reason, clock.instant())
                requests.save(grant)
                audit.record(actor, "ACCESS_REVOKED", AccessService.AGGREGATE, grant.id, mapOf("cause" to reason))
                if (wasApproved) grant.personId?.let(touched::add)
            }
        touched.forEach { access.synchronise(it, actor) }
    }

    companion object {
        private val OPEN = setOf(AccessRequestStatus.MANUAL_REVIEW, AccessRequestStatus.PENDING_APPROVAL, AccessRequestStatus.APPROVED)
    }
}
