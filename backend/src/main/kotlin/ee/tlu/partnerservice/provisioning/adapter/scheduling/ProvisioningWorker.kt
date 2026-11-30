package ee.tlu.partnerservice.provisioning.adapter.scheduling

import ee.tlu.partnerservice.provisioning.application.ProvisioningService
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** Polls the provisioning outbox. Several instances may run: rows are locked with SKIP LOCKED. */
@Component
@ConditionalOnProperty(name = ["portal.provisioning.worker-enabled"], havingValue = "true", matchIfMissing = true)
class ProvisioningWorker(private val provisioning: ProvisioningService) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "\${portal.provisioning.poll-interval:PT10S}")
    fun poll() {
        try {
            var processed: Int
            do {
                processed = provisioning.processDueJobs()
            } while (processed > 0)
        } catch (e: Exception) {
            log.error("Provisioning worker run failed: {}", e.javaClass.simpleName)
        }
    }
}

