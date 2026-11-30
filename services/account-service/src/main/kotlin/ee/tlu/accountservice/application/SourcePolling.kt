package ee.tlu.accountservice.application

import ee.tlu.accountservice.domain.SourceSystem

/**
 * A source system that the account service pulls from (Virosoft for employees and lecturers,
 * ÕIS for students). They cannot call us, so a scheduled job fetches the changes and feeds them
 * into [AccountService.putRelationships]. Their APIs are not known yet: only the connection
 * settings exist (account.sources.*) and the adapters are disabled.
 */
interface SourcePoller {
    val source: SourceSystem
    /** Fetches changed persons since the last run and returns how many were updated. */
    fun poll(): Int
}
