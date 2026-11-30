package ee.tlu.partnerservice.provisioning.application

import ee.tlu.partnerservice.provisioning.domain.DirectoryAccount
import ee.tlu.partnerservice.provisioning.domain.JobStatus
import ee.tlu.partnerservice.provisioning.domain.ProvisioningAction
import ee.tlu.partnerservice.provisioning.domain.ProvisioningJob
import ee.tlu.partnerservice.shared.application.Page
import ee.tlu.partnerservice.shared.application.PageRequest
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

interface ProvisioningJobRepository {
    fun findById(id: UUID): ProvisioningJob?
    fun list(status: JobStatus?, page: PageRequest): Page<ProvisioningJob>
    /** Locks and returns due jobs (SELECT ... FOR UPDATE SKIP LOCKED) so that several workers never clash. */
    fun lockDue(now: Instant, limit: Int): List<ProvisioningJob>
    fun save(job: ProvisioningJob): ProvisioningJob
}

interface DirectoryAccountRepository {
    fun find(personId: UUID): DirectoryAccount?
    fun findInactiveSince(onOrBefore: LocalDate): List<DirectoryAccount>
    fun save(account: DirectoryAccount): DirectoryAccount
}

/** The data a directory needs for one command. Built at processing time; never stored in the outbox. */
data class DirectoryCommand(
    val jobId: UUID,
    val personId: UUID,
    val action: ProvisioningAction,
    val enabled: Boolean,
    val activationAt: Instant?,
    val roles: Set<String>,
    val entitlements: Set<String>,
    val firstName: String?,
    val lastName: String?,
    val email: String?,
) {
    override fun toString() = "DirectoryCommand(jobId=$jobId, personId=$personId, action=$action, enabled=$enabled)"
}

/**
 * Outbound port to AD DS / Entra ID. The only writer to the directory.
 * Implementations must be idempotent: the same job may be delivered more than once.
 */
interface DirectoryGateway {
    val target: String
    fun apply(command: DirectoryCommand)
}

/** Looks up the minimum person data for an account (implemented by the identity module). */
fun interface AccountHolderLookup {
    fun find(personId: UUID): ee.tlu.partnerservice.identity.application.AccountHolder?
}
