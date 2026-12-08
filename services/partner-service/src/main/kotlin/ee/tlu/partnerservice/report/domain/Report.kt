package ee.tlu.partnerservice.report.domain

import ee.tlu.platform.kernel.InvalidInputException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/** What a report is about. SUMMARY combines the counts and charts of the others. */
enum class ReportKind(val title: String) {
    SUMMARY("Summary"),
    ACCOUNTS("People and accounts"),
    AGREEMENTS("Agreements"),
    COMPANIES("Companies"),
}

/** The time window: a calendar week, month or year around a date, or any dates (CUSTOM). */
enum class ReportPeriod { WEEK, MONTH, YEAR, CUSTOM }

enum class ReportFormat(val contentType: String, val extension: String) {
    JSON("application/json", "json"),
    CSV("text/csv", "csv"),
    PDF("application/pdf", "pdf"),
}

/**
 * GDPR: the partner manager sees accounts by user name only (pseudonymised); the auditor also sees
 * names, e-mails and masked personal codes.
 */
enum class DetailLevel { PSEUDONYMISED, DETAILED }

/** A person's access as of today, for the report. */
enum class AccessState(val label: String) {
    ACTIVE("Active"),
    WAITING_ACTIVATION("Waiting for activation"),
    WAITING_CONFIRMATION("Waiting for confirmation"),
    ENDED("Ended"),
    REVOKED("Revoked"),
}

/** Inclusive date range of a report, with the buckets its timeline chart uses. */
data class ReportRange(val period: ReportPeriod, val from: LocalDate, val until: LocalDate) {
    init {
        if (until.isBefore(from)) throw InvalidInputException("until", "The end date must not be before the start date")
        if (ChronoUnit.DAYS.between(from, until) > MAX_DAYS) throw InvalidInputException("until", "A report covers at most 10 years")
    }

    fun overlaps(start: LocalDate, end: LocalDate) = !start.isAfter(until) && !end.isBefore(from)

    fun contains(date: LocalDate) = !date.isBefore(from) && !date.isAfter(until)

    /** Days for up to a month, weeks for up to a quarter, months beyond. */
    fun buckets(): List<Bucket> {
        val days = ChronoUnit.DAYS.between(from, until) + 1
        val result = mutableListOf<Bucket>()
        var start = from
        while (!start.isAfter(until)) {
            val (end, label) = when {
                days <= 31 -> start to "${start.dayOfMonth}.${start.monthValue}"
                days <= 92 -> minOf(start.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)), until) to "${start.dayOfMonth}.${start.monthValue}"
                else -> minOf(start.with(TemporalAdjusters.lastDayOfMonth()), until) to "${start.monthValue}/${start.year % 100}"
            }
            result += Bucket(label, start, end)
            start = end.plusDays(1)
        }
        return result
    }

    data class Bucket(val label: String, val from: LocalDate, val until: LocalDate) {
        fun contains(date: LocalDate) = !date.isBefore(from) && !date.isAfter(until)
    }

    companion object {
        const val MAX_DAYS = 3660L

        /** WEEK, MONTH or YEAR: the calendar period that contains [date]. CUSTOM: [from] to [until]. */
        fun of(period: ReportPeriod, date: LocalDate, from: LocalDate? = null, until: LocalDate? = null): ReportRange = when (period) {
            ReportPeriod.WEEK -> date.with(DayOfWeek.MONDAY).let { ReportRange(period, it, it.plusDays(6)) }
            ReportPeriod.MONTH -> ReportRange(period, date.withDayOfMonth(1), date.with(TemporalAdjusters.lastDayOfMonth()))
            ReportPeriod.YEAR -> ReportRange(period, date.withDayOfYear(1), date.with(TemporalAdjusters.lastDayOfYear()))
            ReportPeriod.CUSTOM -> ReportRange(
                period,
                from ?: throw InvalidInputException("from", "Give the start date of a custom period"),
                until ?: throw InvalidInputException("until", "Give the end date of a custom period"),
            )
        }
    }
}

data class Metric(val key: String, val label: String, val value: Long)

data class Slice(val label: String, val value: Long)

enum class ChartType { PIE, BAR }

data class Chart(val key: String, val title: String, val type: ChartType, val slices: List<Slice>) {
    val total get() = slices.sumOf { it.value }
}

data class Column(val key: String, val label: String)

/** A generated report: counts, charts and one table. The same object is rendered as JSON, CSV or PDF. */
data class Report(
    val id: UUID,
    val kind: ReportKind,
    val range: ReportRange,
    val partnerName: String?,
    val detail: DetailLevel,
    val generatedAt: Instant,
    val generatedBy: String,
    val metrics: List<Metric>,
    val charts: List<Chart>,
    val columns: List<Column>,
    val rows: List<List<String>>,
) {
    val title get() = kind.title + (partnerName?.let { " – $it" } ?: "")
}
