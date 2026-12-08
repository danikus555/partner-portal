package ee.tlu.partnerservice.application

import ee.tlu.partnerservice.access.application.CreateAccessRequestCommand
import ee.tlu.partnerservice.access.domain.AffiliationType
import ee.tlu.partnerservice.agreement.application.CreateAgreementCommand
import ee.tlu.partnerservice.agreement.domain.AgreementType
import ee.tlu.partnerservice.agreement.domain.SourceSystem
import ee.tlu.partnerservice.partner.application.RegisterPartnerCommand
import ee.tlu.partnerservice.report.adapter.export.CsvReportWriter
import ee.tlu.partnerservice.report.adapter.export.PdfReportWriter
import ee.tlu.partnerservice.report.application.ReportQuery
import ee.tlu.partnerservice.report.domain.DetailLevel
import ee.tlu.partnerservice.report.domain.ReportKind
import ee.tlu.partnerservice.report.domain.ReportPeriod
import ee.tlu.partnerservice.report.domain.ReportRange
import ee.tlu.partnerservice.support.Fixtures
import ee.tlu.partnerservice.support.TestWorld
import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.ForbiddenActionException
import ee.tlu.platform.kernel.InvalidInputException
import ee.tlu.platform.kernel.Role
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportServiceTest {
    private val world = TestWorld()
    private val auditor = Actor("auditor1", setOf(Role.AUDITOR))
    private val december = ReportRange.of(ReportPeriod.MONTH, LocalDate.of(2026, 12, 15))

    private fun setUp() {
        val partner = world.partners.register(RegisterPartnerCommand("12345678", "Coca-Cola OÜ", "TLU-1001", emptyList()), Fixtures.MANAGER).partner
        val agreement = world.agreements.create(
            CreateAgreementCommand(partner.id, "TLU-1", SourceSystem.PARTNER_PORTAL, null, AgreementType.COOPERATION,
                LocalDate.of(2026, 12, 1), LocalDate.of(2027, 6, 30), "TLU-1001"),
            Fixtures.MANAGER,
        )
        world.agreements.approve(agreement.id, Fixtures.APPROVER)
        val active = world.access.create(
            CreateAccessRequestCommand(agreement.id, "Luke", "Skywalker", "luke@cola.ee", "EE", "11111111111",
                setOf(AffiliationType.PARTNER, AffiliationType.LECTURER), emptySet(), LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31)),
            Fixtures.MANAGER,
        )
        world.access.approve(active.id, Fixtures.APPROVER)
        val later = world.access.create(
            CreateAccessRequestCommand(agreement.id, "Leia", "Organa", "leia@cola.ee", "EE", "22222222222",
                setOf(AffiliationType.PARTNER), emptySet(), LocalDate.of(2026, 12, 20), LocalDate.of(2027, 1, 31)),
            Fixtures.MANAGER,
        )
        world.access.approve(later.id, Fixtures.APPROVER)
        world.access.create(
            CreateAccessRequestCommand(agreement.id, "Han", "Solo", "han@cola.ee", "EE", "33333333333",
                setOf(AffiliationType.PARTNER), emptySet(), LocalDate.of(2026, 12, 5), LocalDate.of(2027, 1, 31)),
            Fixtures.MANAGER,
        )
    }

    @Test
    fun `the summary counts active, waiting and all accounts and agreements`() {
        setUp()
        val report = world.reports.generate(ReportQuery(ReportKind.SUMMARY, december), Fixtures.MANAGER)
        val m = report.metrics.associate { it.key to it.value }
        assertEquals(1, m["activeAccounts"])
        assertEquals(1, m["waitingActivation"])
        assertEquals(1, m["waitingConfirmation"])
        assertEquals(3, m["allAccounts"])
        assertEquals(1, m["activeAgreements"])
        assertEquals(1, m["companies"])
        assertEquals(listOf("accessByState", "peopleByRole", "agreementsByType", "peopleStarting"), report.charts.map { it.key })
        assertEquals(listOf("Partner" to 3L, "Lecturer" to 1L), report.charts[1].slices.map { it.label to it.value })
        assertEquals(31, report.charts.last().slices.size, "one bar per day of December")
        assertTrue(world.audit.entries.any { it.action == "REPORT_GENERATED" && it.actor == "manager1" })
    }

    @Test
    fun `the manager sees user names but no names, e-mails or personal codes`() {
        setUp()
        val report = world.reports.generate(ReportQuery(ReportKind.ACCOUNTS, december), Fixtures.MANAGER)
        assertEquals(DetailLevel.PSEUDONYMISED, report.detail)
        val text = report.rows.flatten().joinToString(" ")
        assertFalse("Skywalker" in text || "luke@cola.ee" in text || "1111" in text, text)
        assertTrue("Coca-Cola OÜ" in text && "TLU-1" in text && "Partner, Lecturer" in text, text)
        assertFalse(report.columns.any { it.key == "name" || it.key == "nationalId" })
    }

    @Test
    fun `the auditor also sees names, e-mails and masked personal codes`() {
        setUp()
        val report = world.reports.generate(ReportQuery(ReportKind.ACCOUNTS, december), auditor)
        assertEquals(DetailLevel.DETAILED, report.detail)
        val text = report.rows.flatten().joinToString(" ")
        assertTrue("Luke Skywalker" in text && "luke@cola.ee" in text && "EE *******1111" in text, text)
        assertFalse("11111111111" in text, "the personal code is only shown masked")
    }

    @Test
    fun `a report for one company and the other kinds`() {
        setUp()
        val other = world.partners.register(RegisterPartnerCommand("87654321", "Other OÜ", "TLU-1001", emptyList()), Fixtures.MANAGER).partner
        val one = world.reports.generate(ReportQuery(ReportKind.COMPANIES, december, other.id), Fixtures.MANAGER)
        assertEquals("Companies – Other OÜ", one.title)
        assertEquals(1, one.rows.size)
        assertEquals(1, world.reports.generate(ReportQuery(ReportKind.AGREEMENTS, december), Fixtures.MANAGER).rows.size)
        assertEquals(2, world.reports.generate(ReportQuery(ReportKind.COMPANIES, december), Fixtures.MANAGER).rows.size)
    }

    @Test
    fun `periods are calendar weeks, months and years, or custom dates`() {
        val day = LocalDate.of(2026, 12, 9)
        assertEquals(LocalDate.of(2026, 12, 7) to LocalDate.of(2026, 12, 13), ReportRange.of(ReportPeriod.WEEK, day).let { it.from to it.until })
        assertEquals(LocalDate.of(2026, 1, 1) to LocalDate.of(2026, 12, 31), ReportRange.of(ReportPeriod.YEAR, day).let { it.from to it.until })
        assertEquals(12, ReportRange.of(ReportPeriod.YEAR, day).buckets().size)
        assertEquals(7, ReportRange.of(ReportPeriod.WEEK, day).buckets().size)
        assertFailsWith<InvalidInputException> { ReportRange.of(ReportPeriod.CUSTOM, day) }
        assertFailsWith<InvalidInputException> { ReportRange.of(ReportPeriod.CUSTOM, day, day, day.minusDays(1)) }
    }

    @Test
    fun `only the manager and the auditor get reports`() {
        assertFailsWith<ForbiddenActionException> { world.reports.generate(ReportQuery(ReportKind.SUMMARY, december), Actor("someone")) }
    }

    @Test
    fun `CSV cells cannot start a spreadsheet formula`() {
        assertEquals("'=HYPERLINK(\"x\")".let { "\"" + it.replace("\"", "\"\"") + "\"" }, CsvReportWriter.cell("=HYPERLINK(\"x\")"))
        assertEquals("'+1", CsvReportWriter.cell("+1"))
        assertEquals("\"a,b\"", CsvReportWriter.cell("a,b"))
        assertEquals("Õpe OÜ", CsvReportWriter.cell("Õpe OÜ"))
    }

    @Test
    fun `the PDF has the title, figures and the table, with Estonian letters`() {
        setUp()
        val report = world.reports.generate(ReportQuery(ReportKind.ACCOUNTS, december), Fixtures.MANAGER)
        val bytes = PdfReportWriter("Tallinn University", Fixtures.ZONE).write(report)
        val text = Loader.loadPDF(bytes).use { PDFTextStripper().getText(it) }
        assertTrue("People and accounts" in text && "Coca-Cola OÜ" in text && "Active accounts" in text, text)
    }
}
