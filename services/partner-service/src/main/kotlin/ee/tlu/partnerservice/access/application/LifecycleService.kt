package ee.tlu.partnerservice.access.application

import ee.tlu.partnerservice.access.domain.AccessRequestStatus
import ee.tlu.partnerservice.agreement.application.AgreementDocumentService
import ee.tlu.partnerservice.agreement.application.AgreementExpired
import ee.tlu.partnerservice.agreement.application.AgreementService
import ee.tlu.partnerservice.agreement.application.AgreementTerminated
import ee.tlu.partnerservice.agreement.application.AgreementValidityChanged
import ee.tlu.partnerservice.identity.application.IdentityService
import ee.tlu.partnerservice.partner.application.PartnerService
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.platform.kernel.Actor
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.time.Period
import java.util.UUID

/** GDPR retention periods (portal.retention.*). */
data class RetentionSettings(
    /** Personal data of a person is anonymised this long after their last relationship ended. */
    val personalData: Period = Period.ofMonths(6),
    /** Agreement documents are deleted this long after the agreement ended. */
    val documents: Period = Period.ofMonths(6),
)

data class LifecycleReport(
    val agreementsExpired: Int,
    val accessExpired: Int,
    val personsSynchronised: Int,
    val personsAnonymised: Int,
    val documentsDeleted: Int,
    val rejectedPartnersAnonymised: Int,
)

/**
 * Daily housekeeping (P1.6) and reactions to agreement changes. Runs after midnight:
 * access that ended "yesterday" becomes EXPIRED. Activation at 05:00 and closing at 23:59 are done
 * by the account service from the dates it was sent; this service only keeps its statuses right
 * and applies the retention periods.
 */
@Transactional
class LifecycleService(
    private val requests: AccessRequestRepository,
    private val access: AccessService,
    private val agreements: AgreementService,
    private val documents: AgreementDocumentService,
    private val partners: PartnerService,
    private val identity: IdentityService,
    private val audit: AuditTrail,
    private val clock: Clock,
    private val retention: RetentionSettings,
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
                grant.accountSubjectId?.let(touched::add)
            }
        }

        // after the grants, so that grants that simply ended are EXPIRED rather than revoked
        val agreementsExpired = agreements.expireEnded(today)

        touched.forEach { access.synchronise(it) }

        val personalCutoff = today.minus(retention.personalData)
        val toAnonymise = requests.findPersonsEndedBefore(personalCutoff, clock.zone)
        toAnonymise.forEach { personId ->
            requests.findByPerson(personId).forEach { it.anonymise(); requests.save(it) }
            identity.anonymise(personId)
        }
        val cutoffInstant = personalCutoff.atStartOfDay(clock.zone).toInstant()
        requests.findUnlinkedRevokedBefore(cutoffInstant).forEach { it.anonymise(); requests.save(it) }
        val partnersAnonymised = partners.anonymiseRejectedBefore(cutoffInstant)

        val documentsDeleted = documents.deleteForAgreementsEndedBefore(today.minus(retention.documents))

        val report = LifecycleReport(
            agreementsExpired, ended.size, touched.size, toAnonymise.size, documentsDeleted, partnersAnonymised,
        )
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
                if (grant.status == AccessRequestStatus.APPROVED) grant.accountSubjectId?.let(touched::add)
            }
        }
        touched.forEach { access.synchronise(it) }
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
                if (wasApproved) grant.accountSubjectId?.let(touched::add)
            }
        touched.forEach { access.synchronise(it) }
    }

    companion object {
        private val OPEN = setOf(AccessRequestStatus.MANUAL_REVIEW, AccessRequestStatus.PENDING_APPROVAL, AccessRequestStatus.APPROVED)
    }
}
