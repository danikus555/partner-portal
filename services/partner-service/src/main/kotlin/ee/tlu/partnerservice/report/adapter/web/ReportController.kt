package ee.tlu.partnerservice.report.adapter.web

import ee.tlu.partnerservice.api.ReportsApi
import ee.tlu.partnerservice.api.model.ReportChartDto
import ee.tlu.partnerservice.api.model.ReportColumnDto
import ee.tlu.partnerservice.api.model.ReportDetailDto
import ee.tlu.partnerservice.api.model.ReportDto
import ee.tlu.partnerservice.api.model.ReportFormatDto
import ee.tlu.partnerservice.api.model.ReportMetricDto
import ee.tlu.partnerservice.api.model.ReportNameDto
import ee.tlu.partnerservice.api.model.ReportPeriodDto
import ee.tlu.partnerservice.api.model.ReportSliceDto
import ee.tlu.partnerservice.report.adapter.export.CsvReportWriter
import ee.tlu.partnerservice.report.adapter.export.PdfReportWriter
import ee.tlu.partnerservice.report.application.ReportQuery
import ee.tlu.partnerservice.report.application.ReportService
import ee.tlu.partnerservice.report.domain.Report
import ee.tlu.partnerservice.report.domain.ReportFormat
import ee.tlu.partnerservice.report.domain.ReportKind
import ee.tlu.partnerservice.report.domain.ReportPeriod
import ee.tlu.partnerservice.report.domain.ReportRange
import ee.tlu.partnerservice.shared.adapter.web.toOffset
import ee.tlu.platform.security.CurrentActor
import org.springframework.core.io.ByteArrayResource
import org.springframework.core.io.Resource
import org.springframework.http.CacheControl
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

@RestController
class ReportController(
    private val reports: ReportService,
    private val pdf: PdfReportWriter,
    private val json: JsonMapper,
    private val actor: CurrentActor,
    private val clock: Clock,
) : ReportsApi {
    override fun getReport(
        reportName: ReportNameDto, period: ReportPeriodDto?, date: LocalDate?, from: LocalDate?, until: LocalDate?, partnerId: UUID?,
    ): ResponseEntity<ReportDto> =
        ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(generate(reportName, period, date, from, until, partnerId).toDto())

    override fun exportReport(
        reportName: ReportNameDto, format: ReportFormatDto, period: ReportPeriodDto?, date: LocalDate?, from: LocalDate?, until: LocalDate?,
        partnerId: UUID?,
    ): ResponseEntity<Resource> {
        val report = generate(reportName, period, date, from, until, partnerId)
        val type = ReportFormat.valueOf(format.value)
        val bytes = when (type) {
            ReportFormat.JSON -> json.writeValueAsBytes(report.toDto())
            ReportFormat.CSV -> CsvReportWriter.write(report)
            ReportFormat.PDF -> pdf.write(report)
        }
        val fileName = "report-${report.kind.name.lowercase()}-${report.range.from}-${report.range.until}.${type.extension}"
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(type.contentType))
            .contentLength(bytes.size.toLong())
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
            .header("X-Content-Type-Options", "nosniff")
            // may contain personal data: never cached by the browser or a proxy
            .cacheControl(CacheControl.noStore())
            .body(ByteArrayResource(bytes))
    }

    private fun generate(
        name: ReportNameDto, period: ReportPeriodDto?, date: LocalDate?, from: LocalDate?, until: LocalDate?, partnerId: UUID?,
    ): Report {
        val chosen = period?.let { ReportPeriod.valueOf(it.value) } ?: if (from != null || until != null) ReportPeriod.CUSTOM else ReportPeriod.MONTH
        val range = ReportRange.of(chosen, date ?: LocalDate.now(clock), from, until)
        return reports.generate(ReportQuery(ReportKind.valueOf(name.value), range, partnerId), actor.get())
    }
}

internal fun Report.toDto() = ReportDto(
    id = id,
    reportName = ReportNameDto.forValue(kind.name),
    title = title,
    period = ReportPeriodDto.forValue(range.period.name),
    from = range.from,
    until = range.until,
    detail = ReportDetailDto.forValue(detail.name),
    generatedAt = generatedAt.toOffset(),
    generatedBy = generatedBy,
    metrics = metrics.map { ReportMetricDto(it.key, it.label, it.value) },
    charts = charts.map { c -> ReportChartDto(c.key, c.title, ReportChartDto.Type.forValue(c.type.name), c.slices.map { ReportSliceDto(it.label, it.value) }) },
    columns = columns.map { ReportColumnDto(it.key, it.label) },
    rows = rows,
    partnerName = partnerName,
)
