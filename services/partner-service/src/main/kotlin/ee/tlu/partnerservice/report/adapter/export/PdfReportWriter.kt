package ee.tlu.partnerservice.report.adapter.export

import ee.tlu.partnerservice.report.domain.Chart
import ee.tlu.partnerservice.report.domain.ChartType
import ee.tlu.partnerservice.report.domain.Report
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.awt.Color
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * PDF report: title, period, key figures, pie and bar charts and the table, on A4 landscape pages.
 * Only standard PDF fonts are used (WinAnsi covers Estonian letters); other characters become '?'.
 * The document and every content stream are closed with `use`, also when rendering fails.
 */
class PdfReportWriter(private val organisation: String, private val zone: ZoneId) {
    private val regular = PDType1Font(Standard14Fonts.FontName.HELVETICA)
    private val bold = PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD)
    private val page = PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width)
    private val margin = 36f

    fun write(report: Report): ByteArray = PDDocument().use { doc ->
        val pages = Pages(doc)
        pages.text(bold, 16f, "$organisation – ${report.title}")
        pages.text(regular, 10f, "Period ${report.range.from} – ${report.range.until} · generated ${STAMP.format(report.generatedAt.atZone(zone))} by ${report.generatedBy}")
        pages.text(regular, 9f, if (report.detail.name == "DETAILED") "Contains personal data: for audit use only." else "Without names: people are shown by user name only.", MUTED)
        pages.gap(8f)
        pages.metrics(report)
        if (report.charts.isNotEmpty()) pages.charts(report.charts)
        pages.table(report)
        pages.close()
        ByteArrayOutputStream().also { doc.save(it) }.toByteArray()
    }

    /** Writes top to bottom and starts a new page when the space runs out. */
    private inner class Pages(private val doc: PDDocument) {
        private var stream: PDPageContentStream? = null
        private var y = 0f
        private val width get() = page.width - 2 * margin

        init { newPage() }

        private fun newPage() {
            stream?.close()
            val p = PDPage(page)
            doc.addPage(p)
            stream = PDPageContentStream(doc, p)
            y = page.height - margin
        }

        private fun ensure(height: Float) { if (y - height < margin) newPage() }

        private val s get() = stream!!

        fun close() { stream?.close(); stream = null }

        fun gap(h: Float) { y -= h }

        fun text(font: PDType1Font, size: Float, value: String, color: Color = Color.BLACK) {
            ensure(size + 6)
            y -= size + 4
            write(font, size, margin, y, value, color)
        }

        private fun write(font: PDType1Font, size: Float, x: Float, y: Float, value: String, color: Color = Color.BLACK) {
            s.beginText()
            s.setNonStrokingColor(color)
            s.setFont(font, size)
            s.newLineAtOffset(x, y)
            s.showText(safe(font, value))
            s.endText()
        }

        fun metrics(report: Report) {
            val perRow = 4
            val boxW = (width - (perRow - 1) * 8f) / perRow
            report.metrics.chunked(perRow).forEach { row ->
                ensure(44f)
                y -= 44f
                row.forEachIndexed { i, m ->
                    val x = margin + i * (boxW + 8f)
                    s.setStrokingColor(BORDER)
                    s.addRect(x, y, boxW, 40f)
                    s.stroke()
                    write(bold, 16f, x + 8, y + 18, "${m.value}")
                    write(regular, 8f, x + 8, y + 6, clip(regular, 8f, m.label, boxW - 16))
                }
                y -= 6f
            }
        }

        fun charts(charts: List<Chart>) {
            val h = 170f
            val w = (width - (charts.size - 1) * 12f) / charts.size
            ensure(h + 10)
            y -= h + 10
            charts.forEachIndexed { i, chart ->
                val x = margin + i * (w + 12f)
                write(bold, 10f, x, y + h - 10, clip(bold, 10f, chart.title, w))
                if (chart.type == ChartType.PIE) pie(chart, x, y, w, h - 20) else bars(chart, x, y, w, h - 20)
            }
        }

        private fun pie(chart: Chart, x: Float, y0: Float, w: Float, h: Float) {
            val r = minOf(h / 2 - 4, w / 4)
            val cx = x + r + 4
            val cy = y0 + h / 2
            var angle = Math.PI / 2
            val total = max(chart.total, 1L).toDouble()
            chart.slices.forEachIndexed { i, slice ->
                val sweep = 2 * Math.PI * slice.value / total
                s.setNonStrokingColor(SERIES[i % SERIES.size])
                s.moveTo(cx, cy)
                val steps = max(2, (sweep / 0.05).toInt())
                for (k in 0..steps) {
                    val a = angle - sweep * k / steps
                    s.lineTo(cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat())
                }
                s.closePath()
                s.fill()
                // 2 pt white gap between slices
                if (chart.slices.size > 1) {
                    s.setStrokingColor(Color.WHITE)
                    s.setLineWidth(2f)
                    s.moveTo(cx, cy)
                    s.lineTo(cx + r * cos(angle).toFloat(), cy + r * sin(angle).toFloat())
                    s.stroke()
                }
                angle -= sweep
            }
            // legend with values, so the colour is never the only cue
            var ly = y0 + h - 14
            chart.slices.forEachIndexed { i, slice ->
                s.setNonStrokingColor(SERIES[i % SERIES.size])
                s.addRect(cx + r + 12, ly, 8f, 8f)
                s.fill()
                val pct = Math.round(100.0 * slice.value / total)
                write(regular, 8f, cx + r + 24, ly, clip(regular, 8f, "${slice.label}: ${slice.value} ($pct %)", w - 2 * r - 32))
                ly -= 12
            }
        }

        private fun bars(chart: Chart, x: Float, y0: Float, w: Float, h: Float) {
            val maxValue = max(chart.slices.maxOf { it.value }, 1L)
            val plotH = h - 24
            val base = y0 + 14
            val slot = w / chart.slices.size
            val barW = max(1f, slot - 2f)
            s.setStrokingColor(BORDER)
            s.setLineWidth(0.5f)
            s.moveTo(x, base)
            s.lineTo(x + w, base)
            s.stroke()
            chart.slices.forEachIndexed { i, slice ->
                val bh = plotH * slice.value / maxValue
                val bx = x + i * slot + 1
                if (bh > 0) {
                    s.setNonStrokingColor(SERIES[0])
                    s.addRect(bx, base, barW, bh)
                    s.fill()
                }
                val every = max(1, chart.slices.size / 8)
                if (i % every == 0) write(regular, 6f, bx, y0 + 4, slice.label, MUTED)
            }
            write(regular, 7f, x, base + plotH + 2, "max $maxValue", MUTED)
        }

        fun table(report: Report) {
            val cols = report.columns.size
            val size = if (cols > 9) 6.5f else 8f
            val colW = width / cols
            val rowH = size + 6
            fun header() {
                ensure(rowH * 2)
                y -= rowH
                s.setNonStrokingColor(HEADER)
                s.addRect(margin, y - 3, width, rowH)
                s.fill()
                report.columns.forEachIndexed { i, c -> write(bold, size, margin + i * colW + 2, y, clip(bold, size, c.label, colW - 4)) }
            }
            gap(8f)
            header()
            if (report.rows.isEmpty()) text(regular, 9f, "No rows for this period.", MUTED)
            report.rows.forEach { row ->
                if (y - rowH < margin) { newPage(); header() }
                y -= rowH
                row.forEachIndexed { i, v -> write(regular, size, margin + i * colW + 2, y, clip(regular, size, v, colW - 4)) }
                s.setStrokingColor(BORDER)
                s.setLineWidth(0.25f)
                s.moveTo(margin, y - 3)
                s.lineTo(margin + width, y - 3)
                s.stroke()
            }
        }
    }

    private fun safe(font: PDType1Font, value: String) = buildString {
        value.forEach { ch -> append(if (runCatching { font.encode(ch.toString()) }.isSuccess) ch else '?') }
    }

    private fun clip(font: PDType1Font, size: Float, value: String, maxWidth: Float): String {
        var v = safe(font, value)
        while (v.length > 1 && font.getStringWidth(v) / 1000 * size > maxWidth) v = v.dropLast(2) + "…".takeIf { runCatching { font.encode("…") }.isSuccess }.orEmpty()
        return v
    }

    companion object {
        private val STAMP = DateTimeFormatter.ofPattern("d.M.yyyy HH:mm")
        private val MUTED = Color(0x3c, 0x44, 0x45)
        private val BORDER = Color(0x76, 0x7b, 0x80)
        private val HEADER = Color(0xe4, 0xea, 0xf0)

        /** Categorical slots in fixed order (validated palette), never cycled by rank. */
        val SERIES = listOf(
            Color(0x25, 0x7d, 0xe0), Color(0xf4, 0x72, 0x30), Color(0x00, 0xb8, 0x94),
            Color(0xf2, 0xa6, 0x00), Color(0xee, 0x7f, 0xac), Color(0x00, 0x8a, 0x17),
        )
    }
}
