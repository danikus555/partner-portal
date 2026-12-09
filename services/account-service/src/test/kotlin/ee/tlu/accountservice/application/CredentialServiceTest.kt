package ee.tlu.accountservice.application

import ee.tlu.accountservice.domain.Account
import ee.tlu.accountservice.domain.AccountRole
import ee.tlu.accountservice.domain.AccountStatus
import ee.tlu.accountservice.domain.Relationship
import ee.tlu.accountservice.domain.SourceSystem
import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.BusinessRuleViolation
import ee.tlu.platform.kernel.NotFoundException
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CredentialServiceTest {
    private class PasswordDirectory(override val setsPasswords: Boolean = true, users: Set<String>? = null) : DirectoryGateway {
        override val target = "TEST"
        val set = mutableListOf<Pair<String, String>>()
        val applied = mutableListOf<DirectoryCommand>()
        /** Users in the directory; null: every account is there. */
        private val users = users?.toMutableSet()
        override fun apply(command: DirectoryCommand) {
            applied += command
            users?.add(command.accountName)
        }
        override fun setInitialPassword(accountName: String, password: CharArray) {
            if (users != null && accountName !in users) throw DirectoryAccountMissing(accountName)
            set += accountName to String(password)
        }
    }

    private val accounts = InMemoryAccounts()
    private val manager = Actor("manager1")
    private val today = LocalDate.of(2026, 12, 14)

    private fun account(status: AccountStatus): Account {
        val a = Account.open(UUID.randomUUID(), SourceSystem.PARTNER_PORTAL, "p-${UUID.randomUUID()}", today, Instant.EPOCH)
        a.replaceRelationships(1, "Neo", "Andersen", listOf(Relationship("r1", setOf(AccountRole.PARTNER), emptySet(), today, today.plusDays(30))))
        a.assignName("neo.andersen@tlu.ee")
        val restored = Account.restore(
            a.id, a.source, a.sourcePersonId, a.firstName, a.lastName, a.accountName, null, status, today, 1, a.relationships,
            emptySet(), emptySet(), Instant.EPOCH, 0,
        )
        return accounts.save(restored)
    }

    @Test
    fun `an active account gets a one-time password that is set in the directory and returned once`() {
        val directory = PasswordDirectory()
        val service = CredentialService(accounts, directory, "http://localhost:8081/realms/partners/account")
        val issued = service.issueInitialPassword(account(AccountStatus.ACTIVE).id, manager)

        assertEquals("neo.andersen@tlu.ee", issued.accountName)
        assertEquals(listOf("neo.andersen@tlu.ee" to issued.password), directory.set)
        assertEquals("http://localhost:8081/realms/partners/account", issued.loginCheckUrl)
        assertFalse(issued.toString().contains(issued.password), "never printed")
        val again = service.issueInitialPassword(accounts.items.keys.first(), manager)
        assertNotEquals(issued.password, again.password)
    }

    @Test
    fun `passwords are 16 characters with upper, lower, digit and symbol, without look-alikes`() {
        val service = CredentialService(accounts, PasswordDirectory(), null)
        repeat(200) {
            val p = String(service.generate())
            assertEquals(16, p.length)
            assertTrue(p.any(Char::isUpperCase) && p.any(Char::isLowerCase) && p.any(Char::isDigit) && p.any { !it.isLetterOrDigit() }, p)
            assertTrue(p.none { it in "0O1lI" }, p)
        }
    }

    @Test
    fun `no password before the account is active, for unknown accounts, or when the directory cannot set one`() {
        val service = CredentialService(accounts, PasswordDirectory(), null)
        assertFailsWith<BusinessRuleViolation> { service.issueInitialPassword(account(AccountStatus.PLANNED).id, manager) }
        assertFailsWith<NotFoundException> { service.issueInitialPassword(UUID.randomUUID(), manager) }
        val logging = CredentialService(accounts, PasswordDirectory(setsPasswords = false), null)
        assertFailsWith<BusinessRuleViolation> { logging.issueInitialPassword(account(AccountStatus.ACTIVE).id, manager) }
    }

    @Test
    fun `an active account missing in the directory (e g a reset Keycloak) is created again and gets the password`() {
        val directory = PasswordDirectory(users = emptySet())
        val issued = CredentialService(accounts, directory, null).issueInitialPassword(account(AccountStatus.ACTIVE).id, manager)
        assertEquals(1, directory.applied.size)
        assertEquals("neo.andersen@tlu.ee", directory.applied.single().accountName)
        kotlin.test.assertTrue(directory.applied.single().enabled)
        assertEquals(listOf("neo.andersen@tlu.ee" to issued.password), directory.set)
    }
}
