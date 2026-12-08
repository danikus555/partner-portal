package ee.tlu.accountservice.domain

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AccountNamingTest {
    private val template = AccountNameTemplate("{firstName}.{lastName}@company.ee")

    @Test
    fun `Annika Martinson becomes annika martinson at the configured domain`() {
        assertEquals("annika.martinson@company.ee", template.nameFor("Annika", "Martinson") { false })
    }

    @Test
    fun `Estonian letters and spaces are normalised`() {
        assertEquals("juri.oun@company.ee", template.nameFor("Jüri", "Õun") { false })
        assertEquals("mari-liis.kask-tamm@company.ee", template.nameFor(" Mari Liis ", "Kask-Tamm") { false })
        assertEquals("zanna.sostakovits@company.ee", template.nameFor("Žanna", "Šostakovitš") { false })
        assertEquals("x.oconnor@company.ee", template.nameFor("!!", "O'Connor") { false })
    }

    @Test
    fun `a taken name gets the next free number`() {
        val taken = setOf("annika.martinson@company.ee", "annika.martinson2@company.ee")
        assertEquals("annika.martinson3@company.ee", template.nameFor("Annika", "Martinson", taken::contains))
    }

    @Test
    fun `the template is checked at start-up`() {
        assertFailsWith<IllegalArgumentException> { AccountNameTemplate("{firstName}@company.ee") }
        assertFailsWith<IllegalArgumentException> { AccountNameTemplate("{firstName}.{lastName}") }
    }

    @Test
    fun `a partner organisation is shortened for a service account name`() {
        assertEquals("virosoft", ServiceAccountNameTemplate.partnerSlug("Virosoft OÜ"))
        assertEquals("tallinna-vesi", ServiceAccountNameTemplate.partnerSlug("AS Tallinna Vesi"))
        assertEquals("tartu-ulikool", ServiceAccountNameTemplate.partnerSlug("Tartu Ülikool"))
        assertEquals("mtu", ServiceAccountNameTemplate.partnerSlug("MTÜ"))
        assertEquals("partner", ServiceAccountNameTemplate.partnerSlug(null))
        assertEquals("devops-68909398", ServiceAccountNameTemplate.partnerSlug("DevOps 68909398 Cooperation Partners OÜ"))
        assertEquals("a-very-long-organisation", ServiceAccountNameTemplate.partnerSlug("A Very Long Organisation Name That Goes On OÜ"))
        val names = ServiceAccountNameTemplate(PortalEnvironment.LIVE, "{system}.test.{partner}@tlu.ee", "{system}.{partner}@tlu.ee")
        assertEquals("ois.test.bestelectric@tlu.ee", names.nameFor("ÕIS", { false }, PortalEnvironment.TEST, "BestElectric OÜ"))
    }
}
