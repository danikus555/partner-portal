package ee.tlu.partnerservice.shared.application

import ee.tlu.partnerservice.shared.domain.Actor
import java.util.UUID

/**
 * Append-only audit trail. Details must hold identifiers, statuses and dates only,
 * never names, e-mails or national identifiers (GDPR data minimisation).
 */
interface AuditTrail {
    fun record(actor: Actor, action: String, aggregateType: String, aggregateId: UUID, details: Map<String, String> = emptyMap())
}
