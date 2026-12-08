package ee.tlu.platform.logging

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.LoggingEvent
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.slf4j.event.KeyValuePair
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LogFilesTest {
    @TempDir lateinit var dir: Path

    @Test
    fun `earlier days are archived per month and today's files stay`() {
        dir.resolve("audit-30112026.log").writeText("nov\n")
        dir.resolve("activity-07122026.log").writeText("dec\n")
        dir.resolve("error-08122026.log").writeText("today\n")
        dir.resolve("notes.txt").writeText("not a log")

        val result = LogArchiver(dir, retentionDays = 400).archive(LocalDate.of(2026, 12, 8))

        assertEquals(2, result.archived)
        val nov = dir.resolve("archive/nov26/audit-30112026.log.gz")
        assertTrue(nov.exists())
        assertEquals("nov\n", GZIPInputStream(Files.newInputStream(nov)).use { String(it.readAllBytes()) })
        assertTrue(dir.resolve("archive/dec26/activity-07122026.log.gz").exists())
        assertTrue(dir.resolve("error-08122026.log").exists())
        assertTrue(dir.resolve("notes.txt").exists())
        assertFalse(dir.resolve("audit-30112026.log").exists())
    }

    @Test
    fun `archives older than the retention are deleted`() {
        dir.resolve("audit-01012026.log").writeText("old\n")
        dir.resolve("audit-01122026.log").writeText("new\n")
        val archiver = LogArchiver(dir, retentionDays = 90)
        val result = archiver.archive(LocalDate.of(2026, 12, 8))
        assertEquals(2, result.archived)
        assertEquals(1, result.deleted)
        assertFalse(dir.resolve("archive/jan26").exists())
        assertTrue(dir.resolve("archive/dec26/audit-01122026.log.gz").exists())
    }

    @Test
    fun `a JSON line masks personal data and keeps ids`() {
        val logger = (org.slf4j.LoggerFactory.getILoggerFactory() as LoggerContext).getLogger("AUDIT")
        val event = LoggingEvent("x", logger, Level.INFO, "Request for mari.kask@partner.ee, code 38001085718", null, null)
        event.addKeyValuePair(KeyValuePair("aggregateId", "6c0e2f1a-1111-4222-8333-944445555666"))
        event.addKeyValuePair(KeyValuePair("detail.email", "jaan@firma.ee"))
        val json = MaskedJsonEncoder().apply { service = "partner-service"; zone = "Europe/Tallinn" }.toJson(event)
        assertTrue(json.startsWith("{\"@timestamp\":\""), json)
        assertTrue("\"service\":\"partner-service\"" in json, json)
        assertTrue("m***@partner.ee" in json && "***********" in json, json)
        assertFalse("38001085718" in json || "mari.kask" in json || "jaan@" in json, json)
        assertTrue("\"aggregateId\":\"6c0e2f1a-1111-4222-8333-944445555666\"" in json, json)
        assertTrue("\"detail.email\":\"j***@firma.ee\"" in json, json)
    }
}
