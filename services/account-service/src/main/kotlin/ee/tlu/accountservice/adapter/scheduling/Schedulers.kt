package ee.tlu.accountservice.adapter.scheduling

import ee.tlu.accountservice.application.AccountService
import ee.tlu.accountservice.application.ProvisioningService
import ee.tlu.accountservice.application.SourcePoller
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 05:00 activation and 23:59 closing runs (account.lifecycle.*). Same logic: the time decides. */
@Component
@ConditionalOnProperty(name = ["account.lifecycle.enabled"], havingValue = "true", matchIfMissing = true)
class LifecycleScheduler(private val accounts: AccountService) {
    @Scheduled(cron = "\${account.lifecycle.activation-cron:0 0 5 * * *}", zone = "\${account.lifecycle.zone:Europe/Tallinn}")
    fun activation() {
        accounts.reconcileAll()
    }

    @Scheduled(cron = "\${account.lifecycle.closing-cron:0 59 23 * * *}", zone = "\${account.lifecycle.zone:Europe/Tallinn}")
    fun closing() {
        accounts.reconcileAll()
    }
}

/** Applies queued directory changes. */
@Component
@ConditionalOnProperty(name = ["account.provisioning.worker-enabled"], havingValue = "true", matchIfMissing = true)
class ProvisioningWorker(private val provisioning: ProvisioningService) {
    @Scheduled(fixedDelayString = "\${account.provisioning.poll-interval:PT10S}")
    fun run() {
        provisioning.processDue()
    }
}

/** Pulls changes from Virosoft and ÕIS (they cannot push to us). */
@Component
class SourcePollingScheduler(private val pollers: List<SourcePoller>) {
    @Scheduled(cron = "\${account.sources.poll-cron:0 0 * * * *}", zone = "\${account.lifecycle.zone:Europe/Tallinn}")
    fun run() {
        pollers.forEach { it.poll() }
    }
}
