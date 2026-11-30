package ee.tlu.partnerservice.access.adapter

import ee.tlu.partnerservice.access.application.LifecycleService
import ee.tlu.partnerservice.agreement.application.AgreementExpired
import ee.tlu.partnerservice.agreement.application.AgreementTerminated
import ee.tlu.partnerservice.agreement.application.AgreementValidityChanged
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/** Inbound adapter: agreement module events, handled synchronously in the publisher's transaction. */
@Component
class AgreementEventHandlers(private val lifecycle: LifecycleService) {
    @EventListener
    fun on(event: AgreementValidityChanged) = lifecycle.onAgreementValidityChanged(event)

    @EventListener
    fun on(event: AgreementTerminated) = lifecycle.onAgreementTerminated(event)

    @EventListener
    fun on(event: AgreementExpired) = lifecycle.onAgreementExpired(event)
}
