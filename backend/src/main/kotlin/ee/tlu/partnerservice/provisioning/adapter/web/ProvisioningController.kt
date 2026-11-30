package ee.tlu.partnerservice.provisioning.adapter.web

import ee.tlu.partnerservice.api.ProvisioningApi
import ee.tlu.partnerservice.api.model.ProvisioningActionDto
import ee.tlu.partnerservice.api.model.ProvisioningJobDto
import ee.tlu.partnerservice.api.model.ProvisioningJobPageDto
import ee.tlu.partnerservice.api.model.ProvisioningJobStatusDto
import ee.tlu.partnerservice.provisioning.application.ProvisioningService
import ee.tlu.partnerservice.provisioning.domain.JobStatus
import ee.tlu.partnerservice.provisioning.domain.ProvisioningJob
import ee.tlu.partnerservice.shared.adapter.web.CurrentActor
import ee.tlu.partnerservice.shared.adapter.web.toOffset
import ee.tlu.partnerservice.shared.application.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
class ProvisioningController(private val provisioning: ProvisioningService, private val actor: CurrentActor) : ProvisioningApi {
    override fun getProvisioningJob(jobId: UUID) = ResponseEntity.ok(provisioning.get(jobId).toDto())

    override fun listProvisioningJobs(status: ProvisioningJobStatusDto?, page: Int, size: Int): ResponseEntity<ProvisioningJobPageDto> {
        val result = provisioning.list(status?.let { JobStatus.valueOf(it.value) }, PageRequest(page, size))
        return ResponseEntity.ok(ProvisioningJobPageDto(result.items.map { it.toDto() }, result.page, result.size, result.totalElements))
    }

    override fun retryProvisioningJob(jobId: UUID) =
        ResponseEntity.status(HttpStatus.ACCEPTED).body(provisioning.retry(jobId, actor.get()).toDto())
}

internal fun ProvisioningJob.toDto() = ProvisioningJobDto(
    jobId = id,
    action = ProvisioningActionDto.forValue(action.name),
    target = target,
    status = ProvisioningJobStatusDto.forValue(status.name),
    personId = personId,
    attempts = attempts,
    requestedAt = requestedAt.toOffset(),
    desiredAccountEnabled = desiredEnabled,
    activationAt = activationAt?.toOffset(),
    roles = roles.sorted(),
    entitlements = entitlements.sorted(),
    lastError = lastError,
    confirmedAt = confirmedAt?.toOffset(),
)
