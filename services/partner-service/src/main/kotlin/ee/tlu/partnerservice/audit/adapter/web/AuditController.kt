package ee.tlu.partnerservice.audit.adapter.web

import ee.tlu.partnerservice.agreement.application.DocumentArchive
import ee.tlu.partnerservice.api.model.PortalSettingsDocumentRegisterDto
import ee.tlu.partnerservice.api.model.PortalSettingsDto
import ee.tlu.partnerservice.api.AuditApi
import ee.tlu.partnerservice.api.SessionApi
import ee.tlu.partnerservice.api.model.AuditEventDto
import ee.tlu.partnerservice.api.model.AuditEventPageDto
import ee.tlu.partnerservice.api.model.CurrentUserDto
import ee.tlu.partnerservice.audit.application.AuditQueries
import ee.tlu.platform.security.CurrentActor
import ee.tlu.partnerservice.shared.adapter.web.toOffset
import ee.tlu.platform.kernel.PageRequest
import ee.tlu.partnerservice.shared.config.PortalProperties
import org.springframework.http.ResponseEntity
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
class AuditController(private val audit: AuditQueries) : AuditApi {
    override fun listAuditEvents(aggregateId: UUID?, page: Int, size: Int): ResponseEntity<AuditEventPageDto> {
        val result = audit.list(aggregateId, PageRequest(page, size))
        return ResponseEntity.ok(
            AuditEventPageDto(
                result.items.map { AuditEventDto(it.id, it.occurredAt.toOffset(), it.actor, it.action, it.aggregateType, it.aggregateId, it.details) },
                result.page, result.size, result.totalElements,
            ),
        )
    }
}

@RestController
class SessionController(
    private val actor: CurrentActor,
    private val props: PortalProperties,
    private val documentRegister: DocumentArchive,
) : SessionApi {
    override fun getPortalSettings() = ResponseEntity.ok(
        PortalSettingsDto(
            PortalSettingsDocumentRegisterDto(
                type = PortalSettingsDocumentRegisterDto.Type.forValue(props.documentRegister.type.name),
                name = documentRegister.name,
                connected = documentRegister.connected,
            ),
        ),
    )

    override fun getCurrentUser(): ResponseEntity<CurrentUserDto> {
        val current = actor.get()
        val token = SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken
        return ResponseEntity.ok(
            CurrentUserDto(
                userId = current.id,
                roles = current.roles.map { CurrentUserDto.Roles.forValue(it.name) }.sortedBy { it.name },
                displayName = token?.token?.getClaimAsString(props.security.displayNameClaim),
            ),
        )
    }
}
