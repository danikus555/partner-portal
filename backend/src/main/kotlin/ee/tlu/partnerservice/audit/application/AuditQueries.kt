package ee.tlu.partnerservice.audit.application

import ee.tlu.partnerservice.audit.domain.AuditEvent
import ee.tlu.partnerservice.shared.application.Page
import ee.tlu.partnerservice.shared.application.PageRequest
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

interface AuditEventRepository {
    fun append(event: AuditEvent)
    fun list(aggregateId: UUID?, page: PageRequest): Page<AuditEvent>
}

@Transactional(readOnly = true)
class AuditQueries(private val events: AuditEventRepository) {
    fun list(aggregateId: UUID?, page: PageRequest) = events.list(aggregateId, page)
}
