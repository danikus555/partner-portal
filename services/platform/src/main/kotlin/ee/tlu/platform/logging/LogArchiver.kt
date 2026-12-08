package ee.tlu.platform.logging

import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.GZIPOutputStream
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * Moves the daily log files of earlier days (audit-08122026.log, activity-…, error-…) into
 * archive/<month folder>/ as .gz, e.g. archive/dec26/audit-08122026.log.gz, and deletes archived
 * files older than the retention. The file of today is never touched.
 */
class LogArchiver(
    private val dir: Path,
    private val retentionDays: Long,
    monthFolderPattern: String = "MMMyy",
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val monthFolder = DateTimeFormatter.ofPattern(monthFolderPattern, Locale.ENGLISH)

    data class Result(val archived: Int, val deleted: Int)

    fun archive(today: LocalDate): Result {
        if (!dir.isDirectory()) return Result(0, 0)
        var archived = 0
        dir.listDirectoryEntries().forEach { file ->
            val date = dateOf(file.name, DAILY) ?: return@forEach
            if (!date.isBefore(today)) return@forEach
            val target = dir.resolve(ARCHIVE).resolve(monthFolder.format(date).lowercase()).resolve(file.name + ".gz")
            try {
                Files.createDirectories(target.parent)
                val partial = target.resolveSibling(target.name + ".part")
                GZIPOutputStream(Files.newOutputStream(partial)).use { out -> Files.copy(file, out) }
                Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                Files.delete(file)
                archived++
            } catch (e: java.io.IOException) {
                log.warn("Could not archive log file {}: {}", file.name, e.toString())
            }
        }
        return Result(archived, deleteOld(today))
    }

    private fun deleteOld(today: LocalDate): Int {
        val archive = dir.resolve(ARCHIVE)
        if (retentionDays <= 0 || !archive.isDirectory()) return 0
        val cutoff = today.minusDays(retentionDays)
        var deleted = 0
        archive.listDirectoryEntries().filter { it.isDirectory() }.forEach { month ->
            month.listDirectoryEntries().forEach { file ->
                val date = dateOf(file.name, ARCHIVED)
                if (date != null && date.isBefore(cutoff)) {
                    Files.deleteIfExists(file)
                    deleted++
                }
            }
            if (month.exists() && month.listDirectoryEntries().isEmpty()) Files.deleteIfExists(month)
        }
        return deleted
    }

    companion object {
        const val ARCHIVE = "archive"
        private val DAILY = Regex("^(audit|activity|error)-(\\d{8})\\.log$")
        private val ARCHIVED = Regex("^(audit|activity|error)-(\\d{8})\\.log\\.gz$")
        private val FILE_DATE = DateTimeFormatter.ofPattern("ddMMyyyy")

        private fun dateOf(name: String, pattern: Regex): LocalDate? = pattern.matchEntire(name)?.let {
            runCatching { LocalDate.parse(it.groupValues[2], FILE_DATE) }.getOrNull()
        }
    }
}
