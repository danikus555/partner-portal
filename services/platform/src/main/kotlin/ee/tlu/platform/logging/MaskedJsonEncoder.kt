package ee.tlu.platform.logging

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.encoder.EncoderBase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * One JSON object per line, for log servers (Loki, Elastic, Graylog, Splunk) and for analysis with jq.
 * Personal data is masked in the message, the stack trace and every key-value field (see [MaskingConverter]),
 * so the files can be kept and shared for analysis (GDPR). Ids such as requestId, actor ids and aggregate ids
 * are pseudonymous and kept, so a case can be reproduced and followed across services.
 *
 * Fields: @timestamp, level, service, logger, thread, requestId, message, error (stack trace), plus
 * the event's key-value pairs (SLF4J `addKeyValue`) and MDC entries.
 */
class MaskedJsonEncoder : EncoderBase<ILoggingEvent>() {
    /** Name of the service, written to every line. */
    var service: String = ""
    var zone: String = ZoneId.systemDefault().id
    /** json (default) or text: one readable line, the same fields. */
    var format: String = "json"

    private val timeFormat by lazy { DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.of(zone)) }

    override fun headerBytes(): ByteArray? = null
    override fun footerBytes(): ByteArray? = null

    override fun encode(event: ILoggingEvent): ByteArray =
        ((if (format.equals("text", ignoreCase = true)) toText(event) else toJson(event)) + "\n").toByteArray(Charsets.UTF_8)

    fun toText(event: ILoggingEvent): String {
        val out = StringBuilder(256)
            .append(timeFormat.format(Instant.ofEpochMilli(event.timeStamp))).append(' ')
            .append(event.level.toString().padEnd(5)).append(" [").append(event.threadName).append("] ")
            .append("[req=").append(event.mdcPropertyMap?.get("requestId") ?: "").append("] ")
            .append(event.loggerName).append(" - ").append(MaskingConverter.mask(event.formattedMessage ?: ""))
        event.keyValuePairs?.forEach { kv -> if (kv.key != null && kv.value != null) out.append(' ').append(kv.key).append('=').append(MaskingConverter.mask(kv.value.toString())) }
        event.throwableProxy?.let { out.append('\n').append(MaskingConverter.mask(ThrowableProxyUtil.asString(it))) }
        return out.toString()
    }

    fun toJson(event: ILoggingEvent): String {
        val out = StringBuilder(256).append('{')
        field(out, "@timestamp", timeFormat.format(Instant.ofEpochMilli(event.timeStamp)), first = true)
        field(out, "level", event.level.toString())
        if (service.isNotEmpty()) field(out, "service", service)
        field(out, "logger", event.loggerName)
        field(out, "thread", event.threadName)
        event.mdcPropertyMap?.toSortedMap()?.forEach { (k, v) -> if (v != null) field(out, k, MaskingConverter.mask(v)) }
        field(out, "message", MaskingConverter.mask(event.formattedMessage ?: ""))
        event.keyValuePairs?.forEach { kv ->
            if (kv.key != null && kv.value != null) field(out, kv.key, MaskingConverter.mask(kv.value.toString()))
        }
        event.throwableProxy?.let { field(out, "error", MaskingConverter.mask(ThrowableProxyUtil.asString(it))) }
        return out.append('}').toString()
    }

    private fun field(out: StringBuilder, name: String, value: String, first: Boolean = false) {
        if (!first) out.append(',')
        quote(out, name).append(':')
        quote(out, value)
    }

    companion object {
        fun quote(out: StringBuilder, s: String): StringBuilder {
            out.append('"')
            for (c in s) {
                when {
                    c == '"' -> out.append("\\\"")
                    c == '\\' -> out.append("\\\\")
                    c == '\n' -> out.append("\\n")
                    c == '\r' -> out.append("\\r")
                    c == '\t' -> out.append("\\t")
                    c < ' ' -> out.append(String.format("\\u%04x", c.code))
                    else -> out.append(c)
                }
            }
            return out.append('"')
        }
    }
}
