package ee.tlu.accountservice.adapter.directory

import ee.tlu.accountservice.application.DirectoryCommand
import ee.tlu.accountservice.application.DirectoryGateway
import org.slf4j.LoggerFactory

/**
 * Stand-in until the AD DS (LDAPS) or Microsoft Graph adapter is built: logs the change without
 * personal data and confirms it. Connection settings for the real adapters are in account.directory.*.
 */
class LoggingDirectoryGateway : DirectoryGateway {
    private val log = LoggerFactory.getLogger(javaClass)
    override val target = "LOGGING"

    override fun apply(command: DirectoryCommand) {
        log.info(
            "Directory change {}: {} enabled={} roles={} entitlements={} activationAt={}",
            command.jobId, command.action, command.enabled, command.roles, command.entitlements, command.activationAt,
        )
    }
}
