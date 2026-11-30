package ee.tlu.platform.kernel

import java.util.UUID

/** Random, non-guessable identifiers (avoids enumeration / IDOR by sequential ids). */
fun interface IdGenerator {
    fun newId(): UUID

    companion object {
        val RANDOM = IdGenerator { UUID.randomUUID() }
    }
}
