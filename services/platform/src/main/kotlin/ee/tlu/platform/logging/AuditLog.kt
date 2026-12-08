package ee.tlu.platform.logging

import org.slf4j.LoggerFactory
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * Writes audit events to the AUDIT logger, which goes to audit-ddMMyyyy.log (see logback-portal.xml).
 * Inside a transaction the line is written after commit, so the file only shows what really happened.
 * Give ids and codes, never names, e-mails or personal codes; values are masked anyway.
 */
object AuditLog {
    const val LOGGER = "AUDIT"
    private val log = LoggerFactory.getLogger(LOGGER)

    fun record(action: String, actor: String, aggregateType: String, aggregateId: String, details: Map<String, String> = emptyMap()) {
        val write = {
            var line = log.atInfo()
                .addKeyValue("action", action)
                .addKeyValue("actor", actor)
                .addKeyValue("aggregateType", aggregateType)
                .addKeyValue("aggregateId", aggregateId)
            details.toSortedMap().forEach { (k, v) -> line = line.addKeyValue("detail.$k", v) }
            line.log("{} {} {}", action, aggregateType, aggregateId)
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() = write()
            })
        } else {
            write()
        }
    }
}
