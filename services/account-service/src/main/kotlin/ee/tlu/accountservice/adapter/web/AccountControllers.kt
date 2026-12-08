package ee.tlu.accountservice.adapter.web

import ee.tlu.accountservice.api.AccountsApi
import ee.tlu.accountservice.api.ProvisioningApi
import ee.tlu.accountservice.api.model.AccountDto
import ee.tlu.accountservice.api.model.AccountPageDto
import ee.tlu.accountservice.api.model.AccountStatusDto
import ee.tlu.accountservice.api.model.AccountUpdateAcceptedDto
import ee.tlu.accountservice.api.model.ProvisioningActionDto
import ee.tlu.accountservice.api.model.ProvisioningJobDto
import ee.tlu.accountservice.api.model.ProvisioningJobPageDto
import ee.tlu.accountservice.api.model.ProvisioningJobStatusDto
import ee.tlu.accountservice.api.model.RelationshipDto
import ee.tlu.accountservice.api.model.RelationshipSetDto
import ee.tlu.accountservice.api.model.SourceSystemDto
import ee.tlu.accountservice.application.AccountService
import ee.tlu.accountservice.application.CredentialService
import ee.tlu.accountservice.api.model.InitialPasswordDto
import ee.tlu.platform.security.CurrentActor
import org.springframework.http.CacheControl
import ee.tlu.accountservice.application.ProvisioningService
import ee.tlu.accountservice.application.RelationshipSetCommand
import ee.tlu.accountservice.domain.PortalEnvironment
import ee.tlu.accountservice.domain.Account
import ee.tlu.accountservice.domain.AccountRole
import ee.tlu.accountservice.domain.AccountStatus
import ee.tlu.accountservice.domain.JobStatus
import ee.tlu.accountservice.domain.ProvisioningJob
import ee.tlu.accountservice.domain.Relationship
import ee.tlu.accountservice.domain.SourceSystem
import ee.tlu.platform.kernel.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

private fun Instant.toOffset() = atOffset(ZoneOffset.UTC)

@RestController
class AccountController(
    private val accounts: AccountService,
    private val credentials: CredentialService,
    private val actor: CurrentActor,
) : AccountsApi {
    override fun issueInitialPassword(accountId: UUID): ResponseEntity<InitialPasswordDto> {
        val issued = credentials.issueInitialPassword(accountId, actor.get())
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .header("Pragma", "no-cache")
            .body(InitialPasswordDto(issued.accountName, issued.password, true, issued.loginCheckUrl))
    }

    override fun putRelationships(source: SourceSystemDto, sourcePersonId: String, relationshipSetDto: RelationshipSetDto): ResponseEntity<AccountUpdateAcceptedDto> {
        val r = relationshipSetDto
        val result = accounts.putRelationships(
            SourceSystem.valueOf(source.value), sourcePersonId,
            RelationshipSetCommand(
                r.requestId, r.stateVersion, r.firstName, r.lastName,
                r.relationships.map {
                    Relationship(
                        it.relationshipId, it.roles.map { role -> AccountRole.valueOf(role.value) }.toSet(),
                        it.entitlements.orEmpty().toSet(), it.validFrom, it.validUntil,
                    )
                },
                r.serviceSystem,
                r.serviceEnvironment?.let { PortalEnvironment.valueOf(it.value) },
                r.partnerName,
            ),
        )
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(
            AccountUpdateAcceptedDto(
                status = if (result.accepted) AccountUpdateAcceptedDto.Status.ACCEPTED else AccountUpdateAcceptedDto.Status.IGNORED_STALE,
                accountStatus = AccountStatusDto.forValue(result.account.status.name),
                accountName = result.account.accountName,
                email = result.account.accountName,
                provisioningJobId = result.job?.id,
            ),
        )
    }

    override fun getAccount(source: SourceSystemDto, sourcePersonId: String) =
        ResponseEntity.ok(accounts.get(SourceSystem.valueOf(source.value), sourcePersonId).toDto())

    override fun listAccounts(status: AccountStatusDto?, page: Int, size: Int): ResponseEntity<AccountPageDto> {
        val result = accounts.list(status?.let { AccountStatus.valueOf(it.value) }, PageRequest(page, size))
        return ResponseEntity.ok(AccountPageDto(result.items.map { it.toDto() }, result.page, result.size, result.totalElements))
    }

    private fun Account.toDto() = AccountDto(
        id = id,
        source = SourceSystemDto.forValue(source.name),
        sourcePersonId = sourcePersonId,
        status = AccountStatusDto.forValue(status.name),
        statusSince = statusSince,
        roles = appliedRoles.sorted(),
        entitlements = appliedEntitlements.sorted(),
        relationships = relationships.map {
            RelationshipDto(
                it.relationshipId, it.roles.map { r -> RelationshipDto.Roles.forValue(r.name) }, it.validFrom, it.validUntil, it.entitlements.sorted(),
            )
        },
        accountName = accountName,
        serviceSystem = serviceSystem,
        serviceEnvironment = serviceEnvironment?.name,
        servicePartner = servicePartner,
        email = accountName,
        displayName = displayName.takeIf { status != AccountStatus.DELETED },
        nextActivation = accounts.nextActivation(this)?.toOffset(),
    )
}

@RestController
class ProvisioningController(private val provisioning: ProvisioningService) : ProvisioningApi {
    override fun listProvisioningJobs(status: ProvisioningJobStatusDto?, page: Int, size: Int): ResponseEntity<ProvisioningJobPageDto> {
        val result = provisioning.list(status?.let { JobStatus.valueOf(it.value) }, PageRequest(page, size))
        return ResponseEntity.ok(ProvisioningJobPageDto(result.items.map { it.toDto() }, result.page, result.size, result.totalElements))
    }

    override fun getProvisioningJob(jobId: UUID) = ResponseEntity.ok(provisioning.get(jobId).toDto())

    override fun retryProvisioningJob(jobId: UUID) = ResponseEntity.status(HttpStatus.ACCEPTED).body(provisioning.retry(jobId).toDto())

    private fun ProvisioningJob.toDto() = ProvisioningJobDto(
        jobId = id,
        action = ProvisioningActionDto.forValue(action.name),
        target = target,
        status = ProvisioningJobStatusDto.forValue(status.name),
        attempts = attempts,
        requestedAt = requestedAt.toOffset(),
        accountName = provisioning.accountName(this),
        desiredAccountEnabled = desiredEnabled,
        activationAt = activationAt?.toOffset(),
        roles = roles.sorted(),
        entitlements = entitlements.sorted(),
        lastError = lastError,
        confirmedAt = confirmedAt?.toOffset(),
    )
}
