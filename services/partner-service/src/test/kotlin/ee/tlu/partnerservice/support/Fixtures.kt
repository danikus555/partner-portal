package ee.tlu.partnerservice.support

import ee.tlu.platform.kernel.Actor
import ee.tlu.platform.kernel.Role
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

object Fixtures {
    val ZONE: ZoneId = ZoneId.of("Europe/Tallinn")
    val TODAY: LocalDate = LocalDate.of(2026, 12, 1)
    val NOW: Instant = TODAY.atTime(10, 0).toInstant(ZoneOffset.ofHours(2))

    val MANAGER = Actor("manager1", setOf(Role.PARTNER_MANAGER))
    /** A second partner manager, so that tests show who confirmed what. */
    val APPROVER = Actor("approver1", setOf(Role.PARTNER_MANAGER))

    const val HMAC_SECRET = "0123456789abcdef0123456789abcdef"
    /** base64 of 32 bytes, test only */
    const val AES_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="

    fun clockAt(date: LocalDate): Clock = Clock.fixed(date.atTime(10, 0).atZone(ZONE).toInstant(), ZONE)
}

/** A clock the test can move forward, for lifecycle scenarios. */
class MutableClock(var date: LocalDate) : Clock() {
    override fun getZone(): ZoneId = Fixtures.ZONE
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = date.atTime(10, 0).atZone(Fixtures.ZONE).toInstant()
}
