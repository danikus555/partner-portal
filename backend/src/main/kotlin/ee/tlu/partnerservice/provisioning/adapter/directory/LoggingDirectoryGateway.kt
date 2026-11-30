package ee.tlu.partnerservice.provisioning.adapter.directory

import ee.tlu.partnerservice.provisioning.application.DirectoryCommand
import ee.tlu.partnerservice.provisioning.application.DirectoryGateway
import org.slf4j.LoggerFactory

/**
 * Stand-in for AD DS / Entra ID until a directory connection exists
 * (portal.provisioning.target=LOGGING). Confirms every command and logs it without personal data.
 * A real adapter (LDAPS to AD DS, Microsoft Graph for Entra) implements the same port.
 */
class LoggingDirectoryGateway : DirectoryGateway {
    private val log = LoggerFactory.getLogger(javaClass)

    override val target = "LOGGING"

    override fun apply(command: DirectoryCommand) {
        log.info(
            "[directory-stub] {} person={} enabled={} activationAt={} roles={} entitlements={}",
            command.action, command.personId, command.enabled, command.activationAt, command.roles, command.entitlements,
        )
    }
}
