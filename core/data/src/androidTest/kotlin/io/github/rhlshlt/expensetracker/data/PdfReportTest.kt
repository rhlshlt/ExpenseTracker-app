package io.github.rhlshlt.expensetracker.data

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.ExportRow
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfReportTest {

    @Test
    fun theFileOpensWithAllPages() {
        val rows = List(100) {
            ExportRow(
                Entry("$it", EntryType.Expense, "cash", amountPaise = 100, description = "चाय", date = LocalDate.of(2026, 12, 14)),
                "Expense",
                "Food",
                "Cash",
            )
        }
        val report = PdfReport(rows, ReportLabels("Report", "Period", "Spent", "Income", "Date", "Details", "Account", "Amount"))
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "report.pdf")
        file.outputStream().use(report::write)

        PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use {
            assertEquals(report.pageCount, it.pageCount)
            it.openPage(0).use { page -> assertEquals(PdfReport.WIDTH, page.width) }
        }
        file.delete()
    }
}
