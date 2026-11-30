package ee.tlu.partnerservice.shared.adapter.logging

import ch.qos.logback.classic.pattern.ClassicConverter
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil

/**
 * Logback converter that masks personal data in every log line (GDPR, OWASP logging cheat sheet):
 * e-mail addresses, Estonian personal codes (isikukood) and phone numbers.
 * Domain objects already mask themselves in toString(); this is the safety net.
 * Use as %maskedMsg in the pattern (see logback-spring.xml).
 */
class MaskingConverter : ClassicConverter() {
    override fun convert(event: ILoggingEvent): String {
        val throwable = event.throwableProxy?.let { "\n" + ThrowableProxyUtil.asString(it) } ?: ""
        return mask(event.formattedMessage + throwable)
    }

    companion object {
        private val EMAIL = Regex("([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})")
        private val PERSONAL_CODE = Regex("(?<![0-9a-fA-F-])[1-6][0-9]{2}(0[1-9]|1[0-2])(0[1-9]|[12][0-9]|3[01])[0-9]{4}(?![0-9a-fA-F-])")
        // international format (+372 5123 4567) or a bare Estonian mobile number (5xxxxxx[x])
        private val PHONE = Regex("(?<![0-9A-Za-z-])(\\+[0-9][0-9 ()-]{6,}[0-9]|5[0-9]{6,7})(?![0-9A-Za-z-])")

        fun mask(text: String): String = text
            .replace(EMAIL) { "${it.groupValues[1]}***@${it.groupValues[2]}" }
            .replace(PERSONAL_CODE, "***********")
            .replace(PHONE, "***PHONE***")
    }
}
