package ee.tlu.partnerservice.audit.application

import ee.tlu.partnerservice.audit.domain.AuditEvent
import ee.tlu.partnerservice.shared.application.AuditTrail
import ee.tlu.platform.kernel.IdGenerator
import ee.tlu.platform.logging.AuditLog
import ee.tlu.platform.kernel.Actor
import java.time.Clock
import java.util.UUID

/** Writes audit events in the caller's transaction, so that a decision and its evidence commit together. */
class AuditTrailService(
    private val events: AuditEventRepository,
    private val clock: Clock,
    private val ids: IdGenerator,
) : AuditTrail {
    override fun record(actor: Actor, action: String, aggregateType: String, aggregateId: UUID, details: Map<String, String>) {
        events.append(AuditEvent(ids.newId(), clock.instant(), actor.id, action, aggregateType, aggregateId, details))
        // and to audit-ddMMyyyy.log once the transaction commits
        AuditLog.record(action, actor.id, aggregateType, aggregateId.toString(), details)
    }
}
