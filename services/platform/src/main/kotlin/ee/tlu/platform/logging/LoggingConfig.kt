package ee.tlu.platform.logging

import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.net.SyslogAppender
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.Layout
import ch.qos.logback.core.LayoutBase
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDate

/**
 * Log files and where else logs go. Settings (application.yml, all from .env):
 *  - portal.logging.dir: the folder for audit-/activity-/error-ddMMyyyy.log (LOG_DIR)
 *  - portal.logging.retention-days: how long archived files are kept (LOG_RETENTION_DAYS)
 *  - portal.logging.archive-month-folder: month folder name pattern, e.g. MMMyy -> dec26 (LOG_ARCHIVE_MONTH_FOLDER)
 *  - portal.logging.archive-cron: when the files of earlier days are archived (LOG_ARCHIVE_CRON)
 *  - portal.logging.syslog-host / -port: also send every line (JSON, masked) to a syslog server, e.g.
 *    rsyslog, Graylog, Grafana Alloy or Splunk (LOG_SYSLOG_HOST, LOG_SYSLOG_PORT). Empty: off.
 */
@Configuration(proxyBeanMethods = false)
class LoggingConfig(
    @Value("\${portal.logging.dir:logs}") private val dir: String,
    @Value("\${portal.logging.retention-days:400}") private val retentionDays: Long,
    @Value("\${portal.logging.archive-month-folder:MMMyy}") private val monthFolder: String,
    @Value("\${portal.logging.syslog-host:}") private val syslogHost: String,
    @Value("\${portal.logging.syslog-port:514}") private val syslogPort: Int,
    @Value("\${spring.application.name:app}") private val service: String,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun logArchiver() = LogArchiver(Path.of(dir), retentionDays, monthFolder)

    @EventListener(ApplicationReadyEvent::class)
    fun onStart() {
        if (syslogHost.isNotBlank()) addSyslog()
        archive()
    }

    @Scheduled(cron = "\${portal.logging.archive-cron:0 1 0 * * *}", zone = "\${portal.logging.zone:Europe/Tallinn}")
    fun archive() {
        val result = logArchiver().archive(LocalDate.now(clock))
        if (result.archived + result.deleted > 0) log.info("Log files archived: {}, old archives deleted: {}", result.archived, result.deleted)
    }

    private fun addSyslog() {
        val context = LoggerFactory.getILoggerFactory() as? LoggerContext ?: return
        val json = MaskedJsonEncoder().apply { this.service = this@LoggingConfig.service }
        val appender = SyslogAppender().apply {
            this.context = context
            name = "SYSLOG"
            syslogHost = this@LoggingConfig.syslogHost
            port = syslogPort
            facility = "LOCAL0"
            suffixPattern = service
            setLayout(jsonLayout(json))
            start()
        }
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(appender)
        log.info("Logs are also sent to syslog at {}:{}", syslogHost, syslogPort)
    }

    private fun jsonLayout(json: MaskedJsonEncoder): Layout<ILoggingEvent> = object : LayoutBase<ILoggingEvent>() {
        override fun doLayout(event: ILoggingEvent) = json.toJson(event)
    }
}
