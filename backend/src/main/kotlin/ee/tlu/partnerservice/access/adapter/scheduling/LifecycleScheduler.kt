package ee.tlu.partnerservice.access.adapter.scheduling

import ee.tlu.partnerservice.access.application.LifecycleService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** Daily lifecycle run: activation, expiry, renewal effects and GDPR retention. */
@Component
@ConditionalOnProperty(name = ["portal.lifecycle.enabled"], havingValue = "true", matchIfMissing = true)
class LifecycleScheduler(private val lifecycle: LifecycleService) {
    @Scheduled(cron = "\${portal.lifecycle.cron:0 5 0 * * *}", zone = "\${portal.time-zone:Europe/Tallinn}")
    fun run() {
        lifecycle.runDaily()
    }
}
