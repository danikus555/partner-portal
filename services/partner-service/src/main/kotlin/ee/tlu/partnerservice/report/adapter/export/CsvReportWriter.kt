package ee.tlu.partnerservice.report.adapter.export

import ee.tlu.partnerservice.report.domain.Report

/**
 * RFC 4180 CSV with a UTF-8 byte order mark (so Excel shows Õ, Ä, Ö, Ü), ';'-free comma separation and
 * CSV-injection protection (OWASP): a cell that starts with = + - @ or a tab is prefixed with '.
 */
object CsvReportWriter {
    fun write(report: Report): ByteArray {
        val out = StringBuilder("﻿")
        out.appendLine("# ${report.title}, ${report.range.from} to ${report.range.until}, generated ${report.generatedAt} by ${report.generatedBy}")
        out.append(report.columns.joinToString(",") { cell(it.label) }).append("\r\n")
        report.rows.forEach { row -> out.append(row.joinToString(",") { cell(it) }).append("\r\n") }
        return out.toString().toByteArray(Charsets.UTF_8)
    }

    internal fun cell(value: String): String {
        val safe = if (value.isNotEmpty() && value[0] in DANGEROUS) "'$value" else value
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    private val DANGEROUS = setOf('=', '+', '-', '@', '\t', '\r')
}
