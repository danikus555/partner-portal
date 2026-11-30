package ee.tlu.accountservice.adapter.sources

import ee.tlu.accountservice.application.SourcePoller
import ee.tlu.accountservice.domain.SourceSystem
import org.slf4j.LoggerFactory

/**
 * Placeholder for the Virosoft and ÕIS adapters. Their APIs are not available yet; the base URL,
 * user and password are already read from account.sources.<name>.* so only this class changes.
 * The adapter will GET the changed persons (or POST a query), map them to relationships and call
 * AccountService.putRelationships with source VIROSOFT or OIS.
 */
class DisabledSourcePoller(override val source: SourceSystem) : SourcePoller {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun poll(): Int {
        log.info("Source {} is not connected yet (account.sources.*.enabled=false)", source)
        return 0
    }
}
