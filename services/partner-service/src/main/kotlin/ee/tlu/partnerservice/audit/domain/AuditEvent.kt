package ee.tlu.partnerservice.audit.domain

import java.time.Instant
import java.util.UUID

/** Evidence of a decision or technical change. Append-only. */
data class AuditEvent(
    val id: UUID,
    val occurredAt: Instant,
    val actor: String,
    val action: String,
    val aggregateType: String,
    val aggregateId: UUID,
    val details: Map<String, String>,
)
