package ee.tlu.partnerservice.accountsync.adapter.scheduling

import ee.tlu.partnerservice.accountsync.application.AccountSyncService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** Sends queued account syncs to the account service. */
@Component
@ConditionalOnProperty(name = ["portal.account-service.worker-enabled"], havingValue = "true", matchIfMissing = true)
class AccountSyncWorker(private val syncs: AccountSyncService) {
    @Scheduled(fixedDelayString = "\${portal.account-service.poll-interval:PT10S}")
    fun run() {
        syncs.processDue()
    }
}
