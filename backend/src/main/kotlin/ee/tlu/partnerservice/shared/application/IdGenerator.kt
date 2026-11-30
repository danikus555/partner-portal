package ee.tlu.partnerservice.shared.application

import java.util.UUID

/** Random, non-guessable identifiers (avoids enumeration / IDOR by sequential ids). */
fun interface IdGenerator {
    fun newId(): UUID

    companion object {
        val RANDOM = IdGenerator { UUID.randomUUID() }
    }
}
