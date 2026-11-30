package ee.tlu.partnerservice.audit.adapter.persistence

import ee.tlu.partnerservice.audit.application.AuditEventRepository
import ee.tlu.partnerservice.audit.domain.AuditEvent
import ee.tlu.partnerservice.shared.adapter.persistence.toPage
import ee.tlu.partnerservice.shared.adapter.persistence.toSpring
import ee.tlu.partnerservice.shared.application.Page
import ee.tlu.partnerservice.shared.application.PageRequest
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "audit_event")
class AuditEventEntity(
    @Id var id: UUID,
    var occurredAt: Instant,
    var actor: String,
    var action: String,
    var aggregateType: String,
    var aggregateId: UUID,
    var details: String,
)

interface AuditEventJpaRepository : JpaRepository<AuditEventEntity, UUID> {
    fun findByAggregateId(aggregateId: UUID, pageable: org.springframework.data.domain.Pageable): org.springframework.data.domain.Page<AuditEventEntity>
}

@Component
class AuditPersistenceAdapter(private val jpa: AuditEventJpaRepository, private val json: JsonMapper) : AuditEventRepository {
    override fun append(event: AuditEvent) {
        jpa.save(
            AuditEventEntity(
                event.id, event.occurredAt, event.actor, event.action, event.aggregateType, event.aggregateId,
                json.writeValueAsString(event.details),
            ),
        )
    }

    override fun list(aggregateId: UUID?, page: PageRequest): Page<AuditEvent> {
        val pageable = page.toSpring(Sort.by("occurredAt").descending())
        val result = if (aggregateId == null) jpa.findAll(pageable) else jpa.findByAggregateId(aggregateId, pageable)
        return result.toPage().map {
            AuditEvent(it.id, it.occurredAt, it.actor, it.action, it.aggregateType, it.aggregateId, json.readValue<Map<String, String>>(it.details))
        }
    }
}
