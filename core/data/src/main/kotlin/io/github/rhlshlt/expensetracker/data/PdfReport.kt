package io.github.rhlshlt.expensetracker.data

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.ExportRow
import io.github.rhlshlt.expensetracker.domain.formatRupees
import java.io.OutputStream
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The words of a report, in the user's language. */
data class ReportLabels(
    val title: String,
    val period: String,
    val spent: String,
    val income: String,
    val date: String,
    val details: String,
    val account: String,
    val amount: String,
)

/** A printable list of entries on A4 pages, oldest first, with the totals at the top. */
class PdfReport(rows: List<ExportRow>, private val labels: ReportLabels) {

    private val rows = rows.sortedBy { it.entry.date }
    private val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

    /** Real dates, because "this month" means something else when the page is read later. */
    private val period = this.rows.map { it.entry.date.format(dates) }
        .let { if (it.isEmpty()) labels.period else "${labels.period}: ${it.first()} – ${it.last()}" }

    /** The first page has room for fewer rows because of the totals. */
    private val pages: List<List<ExportRow>> =
        listOf(this.rows.take(FIRST_PAGE_ROWS)) + this.rows.drop(FIRST_PAGE_ROWS).chunked(OTHER_PAGE_ROWS)

    val pageCount: Int get() = pages.size

    fun write(output: OutputStream) {
        val document = PdfDocument()
        try {
            for (index in pages.indices) {
                val page = document.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, index + 1).create())
                draw(index, page.canvas)
                document.finishPage(page)
            }
            document.writeTo(output)
        } finally {
            document.close()
        }
    }

    /** Draws one page, counted from 0, [WIDTH] by [HEIGHT] points in size. */
    fun draw(page: Int, canvas: Canvas) {
        var y = MARGIN
        if (page == 0) {
            canvas.drawText(labels.title, MARGIN, y + 20, text(20f, isBold = true))
            canvas.drawText(period, MARGIN, y + 40, text(11f, GREY))
            val spent = rows.sumOf { it.entry.spendingPaise }
            val income = rows.sumOf { it.entry.incomePaise }
            total(canvas, labels.spent, spent, MARGIN, y + 66)
            total(canvas, labels.income, income, WIDTH / 2f, y + 66)
            y += HEADING_HEIGHT
        }
        val heading = text(9f, GREY, isBold = true)
        canvas.drawText(labels.date, MARGIN, y + 12, heading)
        canvas.drawText(labels.details, DETAILS, y + 12, heading)
        canvas.drawText(labels.account, ACCOUNT, y + 12, heading)
        canvas.drawText(labels.amount, RIGHT, y + 12, heading.apply { textAlign = Paint.Align.RIGHT })
        y += TABLE_HEADING_HEIGHT
        for (row in pages[page]) {
            canvas.drawLine(MARGIN, y, RIGHT, y, line)
            row(canvas, row, y)
            y += ROW_HEIGHT
        }
        canvas.drawText(
            "${page + 1} / $pageCount",
            RIGHT,
            HEIGHT - MARGIN + 14,
            text(9f, GREY).apply { textAlign = Paint.Align.RIGHT },
        )
    }

    private fun total(canvas: Canvas, label: String, paise: Long, x: Float, y: Float) {
        canvas.drawText(label, x, y, text(10f, GREY))
        canvas.drawText(formatRupees(paise), x, y + 20, text(17f, isBold = true))
    }

    private fun row(canvas: Canvas, row: ExportRow, y: Float) {
        val entry = row.entry
        val isTransfer = entry.type == EntryType.Transfer
        val main = text(10f)
        val small = text(8f, GREY)
        canvas.drawText(entry.date.format(dates), MARGIN, y + 13, main)

        val kind = if (entry.type == EntryType.Expense || row.category.isEmpty()) row.category.ifEmpty { row.type } else "${row.type}: ${row.category}"
        val extra = (listOf(kind).filter { entry.description.isNotEmpty() } + entry.tags.map { "#$it" }).joinToString("  ")
        fitted(canvas, entry.description.ifEmpty { kind }, DETAILS, y + 13, ACCOUNT - DETAILS - GAP, main)
        fitted(canvas, extra, DETAILS, y + 24, ACCOUNT - DETAILS - GAP, small)

        fitted(canvas, row.account, ACCOUNT, y + 13, ACCOUNT_WIDTH, main)
        if (isTransfer) fitted(canvas, "→ ${row.toAccount}", ACCOUNT, y + 24, ACCOUNT_WIDTH, small)

        val isIncoming = entry.type == EntryType.Income || entry.type == EntryType.Refund
        val amount = (if (isIncoming) "+" else "") + formatRupees(entry.amountPaise, alwaysShowPaise = true)
        canvas.drawText(amount, RIGHT, y + 13, text(10f, if (isIncoming) GREEN else Color.BLACK).apply { textAlign = Paint.Align.RIGHT })
    }

    /** Long text ends in "…" instead of running into the next column. */
    private fun fitted(canvas: Canvas, text: String, x: Float, y: Float, width: Float, paint: TextPaint) {
        val line = text.replace('\n', ' ')
        canvas.drawText(TextUtils.ellipsize(line, paint, width, TextUtils.TruncateAt.END).toString(), x, y, paint)
    }

    private fun text(size: Float, color: Int = Color.BLACK, isBold: Boolean = false) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

    private val line = Paint().apply {
        color = Color.rgb(0xDD, 0xDD, 0xDD)
        strokeWidth = 0.5f
    }

    companion object {
        /** A4 in points. */
        const val WIDTH = 595
        const val HEIGHT = 842
        private const val MARGIN = 40f
        private const val RIGHT = WIDTH - MARGIN
        private const val DETAILS = 125f
        private const val ACCOUNT = 355f
        private const val ACCOUNT_WIDTH = 105f
        private const val GAP = 10f
        private const val HEADING_HEIGHT = 110f
        private const val TABLE_HEADING_HEIGHT = 20f
        private const val ROW_HEIGHT = 30f
        private const val ROWS_SPACE = HEIGHT - 2 * MARGIN - TABLE_HEADING_HEIGHT
        private const val OTHER_PAGE_ROWS = (ROWS_SPACE / ROW_HEIGHT).toInt()
        private const val FIRST_PAGE_ROWS = ((ROWS_SPACE - HEADING_HEIGHT) / ROW_HEIGHT).toInt()
        private val GREY = Color.rgb(0x5F, 0x6B, 0x6D)
        private val GREEN = Color.rgb(0x2F, 0x7D, 0x4F)
    }
}
