package ee.tlu.accountservice.application

import ee.tlu.platform.logging.AuditLog
import ee.tlu.accountservice.domain.AccountStatus
import ee.tlu.accountservice.domain.ProvisioningAction
import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.NotFoundException
import ee.tlu.platform.kernel.rule
import org.slf4j.LoggerFactory
import java.security.SecureRandom
import java.util.UUID

/** Shown once to the partner manager; nothing of it is stored. */
class InitialPassword(val accountName: String, val password: String, val loginCheckUrl: String?) {
    override fun toString() = "InitialPassword(accountName=$accountName, password=***)"
}

/**
 * Hands over the first credentials of an account: a random one-time password is set in the directory,
 * marked "must change at first sign-in", and returned once to the manager, who gives it to the person
 * over a second channel (phone, SMS). The account name can go by e-mail; the password must not.
 * The password is never stored, logged or sent anywhere else; issuing a new one replaces the old one.
 */
class CredentialService(
    private val accounts: AccountRepository,
    private val directory: DirectoryGateway,
    private val loginCheckUrl: String?,
    private val random: SecureRandom = SecureRandom(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun issueInitialPassword(accountId: UUID, actor: Actor): InitialPassword {
        val account = accounts.findById(accountId) ?: throw NotFoundException("Account")
        rule(directory.setsPasswords, "DIRECTORY_CANNOT_SET_PASSWORDS") {
            "The ${directory.target} directory cannot set passwords. Use the organisation's password reset."
        }
        rule(account.status == AccountStatus.ACTIVE, "ACCOUNT_NOT_ACTIVE") { "A password can be issued once the account is active" }
        val name = account.accountName ?: throw IllegalStateException("Active account without a name")
        val password = generate()
        try {
            try {
                directory.setInitialPassword(name, password)
            } catch (_: DirectoryAccountMissing) {
                // The portal says ACTIVE but the directory has no such user, e.g. the development Keycloak was
                // reset. Create it again from what was last applied, then set the password.
                log.warn("Account {} was missing in the {} directory; creating it again", account.id, directory.target)
                directory.apply(
                    DirectoryCommand(
                        UUID.randomUUID(), ProvisioningAction.ACTIVATE_ACCOUNT, name, account.firstName, account.lastName,
                        true, null, account.appliedRoles, account.appliedEntitlements,
                    ),
                )
                AuditLog.record("ACCOUNT_RESTORED_IN_DIRECTORY", actor.id, "Account", account.id.toString(), mapOf("target" to directory.target))
                directory.setInitialPassword(name, password)
            }
            log.info("Initial password issued for account {} by {}", account.id, actor.id)
            AuditLog.record("INITIAL_PASSWORD_ISSUED", actor.id, "Account", account.id.toString())
            return InitialPassword(name, String(password), loginCheckUrl?.takeIf { it.isNotBlank() })
        } finally {
            password.fill('\u0000')
        }
    }

    /** 16 characters from upper, lower, digits and symbols, without look-alikes (0/O, 1/l/I). */
    internal fun generate(): CharArray {
        val groups = listOf("ABCDEFGHJKLMNPQRSTUVWXYZ", "abcdefghijkmnopqrstuvwxyz", "23456789", "!#%+-=?@_")
        val all = groups.joinToString("")
        val chars = CharArray(LENGTH) { i -> if (i < groups.size) groups[i][random.nextInt(groups[i].length)] else all[random.nextInt(all.length)] }
        for (i in chars.indices.reversed()) {
            val j = random.nextInt(i + 1)
            val t = chars[i]; chars[i] = chars[j]; chars[j] = t
        }
        return chars
    }

    companion object {
        const val LENGTH = 16
    }
}
