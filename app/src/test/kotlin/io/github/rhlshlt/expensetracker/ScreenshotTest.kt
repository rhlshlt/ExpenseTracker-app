package io.github.rhlshlt.expensetracker

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.rhlshlt.expensetracker.data.AccountStatus
import io.github.rhlshlt.expensetracker.data.KeyStatus
import io.github.rhlshlt.expensetracker.data.PdfReport
import io.github.rhlshlt.expensetracker.data.ReportLabels
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.ExportRow
import io.github.rhlshlt.expensetracker.domain.GroupPart
import io.github.rhlshlt.expensetracker.domain.GroupPartKind
import io.github.rhlshlt.expensetracker.groups.GroupEditorScreen
import io.github.rhlshlt.expensetracker.groups.GroupScreen
import io.github.rhlshlt.expensetracker.groups.GroupsScreen
import io.github.rhlshlt.expensetracker.groups.HistoryScreen
import io.github.rhlshlt.expensetracker.groups.InviteScreen
import io.github.rhlshlt.expensetracker.groups.JoinScreen
import io.github.rhlshlt.expensetracker.groups.SettleScreen
import io.github.rhlshlt.expensetracker.groups.SettlementScreen
import io.github.rhlshlt.expensetracker.groups.SettlementTarget
import io.github.rhlshlt.expensetracker.groups.SharedExpenseScreen
import io.github.rhlshlt.expensetracker.groups.SharedExpenseViewModel
import io.github.rhlshlt.expensetracker.groups.WhoScreen
import io.github.rhlshlt.expensetracker.personal.AccountEditorScreen
import io.github.rhlshlt.expensetracker.personal.AnalyticsScreen
import io.github.rhlshlt.expensetracker.personal.BackupScreen
import io.github.rhlshlt.expensetracker.personal.BudgetsScreen
import io.github.rhlshlt.expensetracker.personal.CategoriesScreen
import io.github.rhlshlt.expensetracker.personal.CategoryEditorScreen
import io.github.rhlshlt.expensetracker.personal.EntriesScreen
import io.github.rhlshlt.expensetracker.personal.EntryEditorScreen
import io.github.rhlshlt.expensetracker.personal.ExportScreen
import io.github.rhlshlt.expensetracker.personal.LoanEditorScreen
import io.github.rhlshlt.expensetracker.personal.LoanReturnScreen
import io.github.rhlshlt.expensetracker.personal.LoanReturnTarget
import io.github.rhlshlt.expensetracker.personal.LoanScreen
import io.github.rhlshlt.expensetracker.personal.LoansScreen
import io.github.rhlshlt.expensetracker.personal.RecurringScreen
import io.github.rhlshlt.expensetracker.personal.RuleEditorScreen
import io.github.rhlshlt.expensetracker.personal.SettingsScreen
import io.github.rhlshlt.expensetracker.settings.LockScreen
import io.github.rhlshlt.expensetracker.settings.LockSettingsScreen
import io.github.rhlshlt.expensetracker.settings.ThemeScreen
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import io.github.rhlshlt.expensetracker.ui.ThemeChoice
import io.github.rhlshlt.expensetracker.ui.ThemeColor
import io.github.rhlshlt.expensetracker.ui.ThemeMode
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * Takes pictures of screens on the build server, because there is no emulator or preview panel
 * on the development PC. Each build publishes them as screenshots.zip.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {

    @get:Rule
    val storage = FakeRepositoryRule()

    @Before
    fun addExamples() = runBlocking {
        storage.repository.addExamples()
        storage.planning.addExamples()
        storage.groups.addExamples()
        storage.repository.loans.addExamples()
        storage.accounts.status.value = AccountStatus.SignedIn("asha@example.com", KeyStatus.Ready, name = "Asha Rao")
    }

    /** All of Home, with something for every card. */
    @Test
    fun homeWhole() {
        addAnalyticsExamples()
        capture("home-whole", qualifiers = "+w411dp-h1500dp") { ExpenseApp(openLock(), null) }
    }

    @Test
    fun homeWholeHindiDark() {
        addAnalyticsExamples()
        capture("home-whole-hindi-dark", qualifiers = "+hi-w411dp-h1500dp-night", theme = ThemeChoice(color = ThemeColor.Purple)) {
            ExpenseApp(openLock(), null)
        }
    }

    @Test
    fun homeWholeLargeText() {
        addAnalyticsExamples()
        capture("home-whole-large-text", qualifiers = "+w411dp-h2500dp", fontScale = 2f) { ExpenseApp(openLock(), null) }
    }

    @Test
    fun homeLight() = capture("home-light") { ExpenseApp(openLock(), null) }

    @Test
    fun homeDark() = capture("home-dark", qualifiers = "+night") { ExpenseApp(openLock(), null) }

    @Test
    fun homeHindi() = capture("home-hindi", qualifiers = "+hi") { ExpenseApp(openLock(), null) }

    @Test
    fun homeLargeText() = capture("home-large-text", fontScale = 2f) { ExpenseApp(openLock(), null) }

    @Test
    fun homeNarrowPhone() = capture("home-narrow", qualifiers = "+w360dp-h640dp") { ExpenseApp(openLock(), null) }

    @Test
    fun entries() = capture("entries") { EntriesScreen(onOpenEntry = {}) }

    @Test
    fun addEntry() = capture("entry-add") { EntryEditorScreen(null, {}, {}, {}, {}) }

    /** With the button that says where the entry goes. */
    @Test
    fun addEntryFor() = capture("entry-add-for") { EntryEditorScreen(null, {}, {}, {}, {}, onMoveTo = { _, _ -> }) }

    /** The same page after choosing a group. */
    @Test
    fun addGroupExpense() = capture("entry-add-group") { SharedExpenseScreen("goa", null, {}, {}, {}, onMoveTo = { _, _ -> }) }

    @Test
    fun addEntryHindi() = capture("entry-add-hindi", qualifiers = "+hi") { EntryEditorScreen(null, {}, {}, {}, {}) }

    @Test
    fun addEntryLargeText() = capture("entry-add-large-text", fontScale = 2f) {
        EntryEditorScreen(null, {}, {}, {}, {})
    }

    @Test
    fun editEntryDark() = capture("entry-edit-dark", qualifiers = "+night") { EntryEditorScreen("4", {}, {}, {}, {}) }

    @Test
    fun editAccount() = capture("account-edit") { AccountEditorScreen("card", {}) }

    @Test
    fun editCategory() = capture("category-add") { CategoryEditorScreen(null, CategoryKind.Expense, {}) }

    @Test
    fun editCategoryDark() = capture("category-add-dark", qualifiers = "+night") {
        CategoryEditorScreen(null, CategoryKind.Income, {})
    }

    @Test
    fun categories() = capture("categories") { CategoriesScreen({}, {}, {}) }

    @Test
    fun recurring() = capture("recurring") { RecurringScreen({}, {}, {}) }

    @Test
    fun ruleEditor() = capture("rule-add") { RuleEditorScreen(null, {}, {}, {}) }

    @Test
    fun ruleEditorHindiDark() = capture("rule-edit-hindi-dark", qualifiers = "+hi-night") {
        RuleEditorScreen("rent", {}, {}, {})
    }

    @Test
    fun loans() = capture("loans", qualifiers = "+w411dp-h1100dp") { LoansScreen({}, {}, {}) }

    @Test
    fun loansHindiDark() = capture("loans-hindi-dark", qualifiers = "+hi-w411dp-h1100dp-night") { LoansScreen({}, {}, {}) }

    @Test
    fun loansLargeText() = capture("loans-large-text", qualifiers = "+w411dp-h1900dp", fontScale = 2f) { LoansScreen({}, {}, {}) }

    @Test
    fun loan() = capture("loan") { LoanScreen("sam", {}, {}, {}) }

    @Test
    fun loanHindiDark() = capture("loan-hindi-dark", qualifiers = "+hi-night") { LoanScreen("sam", {}, {}, {}) }

    @Test
    fun addLoan() = capture("loan-add", qualifiers = "+w411dp-h1100dp") { LoanEditorScreen(null, {}, {}) }

    @Test
    fun editLoanHindiDark() = capture("loan-edit-hindi-dark", qualifiers = "+hi-w411dp-h1100dp-night") { LoanEditorScreen("sam", {}, {}) }

    @Test
    fun recordReturn() = capture("loan-return") { LoanReturnScreen(LoanReturnTarget("sam"), {}, {}) }

    @Test
    fun budgets() = capture("budgets") { BudgetsScreen({}) }

    @Test
    fun analytics() {
        addAnalyticsExamples()
        capture("analytics", qualifiers = "+w411dp-h2500dp") { AnalyticsScreen({}) }
    }

    @Test
    fun analyticsHindiDark() {
        addAnalyticsExamples()
        capture("analytics-hindi-dark", qualifiers = "+hi-w411dp-h2500dp-night") { AnalyticsScreen({}) }
    }

    @Test
    fun analyticsLargeText() {
        addAnalyticsExamples()
        capture("analytics-large-text", qualifiers = "+w411dp-h3500dp", fontScale = 2f) { AnalyticsScreen({}) }
    }

    /** Two months with several categories and two groups, so that every card has something to show. */
    private fun addAnalyticsExamples() = runBlocking {
        val today = LocalDate.now()
        val before = today.minusMonths(1)
        suspend fun add(id: String, date: LocalDate, category: String, rupees: Long, group: String? = null) = storage.repository.saveEntry(
            Entry(
                id = id,
                type = EntryType.Expense,
                accountId = if (group == null) "bank" else "",
                amountPaise = rupees * 100,
                categoryId = "system:$category",
                description = "",
                date = date,
                group = group?.let { GroupPart(it, it, GroupPartKind.Expense, sharePaise = rupees * 100) },
            ),
        )
        for ((index, category) in listOf("food", "groceries", "transport", "bills", "health", "travel", "education").withIndex()) {
            // Spread over the month so far, whatever day the pictures are taken on.
            add("now-$category", today.withDayOfMonth(1 + (today.dayOfMonth - 1) * index / 7), category, 900L - index * 110)
            add("before-$category", before.withDayOfMonth(1 + (before.dayOfMonth - 1) * index / 7), category, 500L + index * 60)
        }
        add("goa", today, "food", 450, group = "Goa trip")
        add("flat", today, "groceries", 210, group = "Flat")
    }

    @Test
    fun backup() = capture("backup", qualifiers = "+w411dp-h1500dp") { BackupScreen({}, {}) }

    @Test
    fun backupHindiDark() = capture("backup-hindi-dark", qualifiers = "+hi-w411dp-h1500dp-night") { BackupScreen({}, {}) }

    @Test
    fun export() = capture("export") { ExportScreen({}) }

    @Test
    fun exportHindiDark() = capture("export-hindi-dark", qualifiers = "+hi-night") { ExportScreen({}) }

    @Test
    fun groups() = capture("groups") { GroupsScreen({}, {}, {}) }

    @Test
    fun group() = capture("group") { GroupScreen("goa", {}, {}, {}, {}, {}, {}, {}, {}, {}) }

    @Test
    fun groupHindiDark() = capture("group-hindi-dark", qualifiers = "+hi-night") { GroupScreen("goa", {}, {}, {}, {}, {}, {}, {}, {}, {}) }

    @Test
    fun groupEditor() = capture("group-edit") { GroupEditorScreen("goa", {}, {}, {}) }

    @Test
    fun sharedExpense() = capture("shared-expense", qualifiers = "+w411dp-h1300dp") { SharedExpenseScreen("goa", "dinner", {}, {}, {}) }

    @Test
    fun sharedExpenseLargeText() = capture("shared-expense-large-text", qualifiers = "+w411dp-h1300dp", fontScale = 1.6f) {
        SharedExpenseScreen("goa", "dinner", {}, {}, {})
    }

    @Test
    fun bill() = capture("bill", qualifiers = "+w411dp-h1500dp") { OpenBill() }

    @Test
    fun billHindiDark() = capture("bill-hindi-dark", qualifiers = "+hi-w411dp-h1500dp-night") { OpenBill() }

    @Test
    fun billLargeText() = capture("bill-large-text", qualifiers = "+w411dp-h1500dp", fontScale = 1.6f) { OpenBill() }

    @Composable
    private fun OpenBill() {
        val viewModel = koinViewModel<SharedExpenseViewModel> { parametersOf("goa", "bill") }
        val state by viewModel.state.collectAsStateWithLifecycle()
        LaunchedEffect(state.isLoaded) { if (state.isLoaded) viewModel.openBill() }
        SharedExpenseScreen("goa", "bill", {}, {}, {})
    }

    @Test
    fun history() = capture("history") { HistoryScreen("goa", {}) }

    @Test
    fun historyHindiDark() = capture("history-hindi-dark", qualifiers = "+hi-night") { HistoryScreen("goa", {}) }

    @Test
    fun invite() = capture("invite") { InviteScreen("goa", "Goa trip", {}) }

    @Test
    fun join() = capture("join") { JoinScreen("https://rhlshlt.github.io/join/#good", {}, {}, {}, {}) }

    @Test
    fun joinHindiDark() = capture("join-hindi-dark", qualifiers = "+hi-night") { JoinScreen("https://rhlshlt.github.io/join/#good", {}, {}, {}, {}) }

    @Test
    fun who() = capture("who") { WhoScreen("goa", {}, {}) }

    @Test
    fun settleUp() = capture("settle") { SettleScreen("goa", {}, {}) }

    @Test
    fun recordPayment() = capture("settlement") { SettlementScreen(SettlementTarget("goa", "paid"), {}, {}, {}) }

    /** Drawn the same way as into the file. */
    @Test
    fun pdfReport() {
        val rows = List(30) { index ->
            val isIncome = index % 7 == 0
            ExportRow(
                Entry(
                    "$index",
                    if (isIncome) EntryType.Income else EntryType.Expense,
                    "bank",
                    amountPaise = 1_234_50L * (index * index + 1),
                    description = if (index % 3 == 0) "दोपहर का खाना और एक बहुत लंबा विवरण with a long English part too" else "",
                    date = LocalDate.of(2026, 12, 1).plusDays(index.toLong()),
                    tags = if (index % 4 == 0) listOf("Goa", "Office") else emptyList(),
                ),
                type = if (isIncome) "Income" else "Expense",
                category = if (isIncome) "Salary" else "Food",
                account = "Beta Bank savings account",
            )
        }
        val labels = ReportLabels("Expense report", "This month", "Spent", "Income", "Date", "Description", "Account", "Amount")
        val report = PdfReport(rows, labels)
        assertEquals(2, report.pageCount)
        File("build/outputs/roborazzi").mkdirs()
        repeat(report.pageCount) { page ->
            val bitmap = createBitmap(PdfReport.WIDTH * 2, PdfReport.HEIGHT * 2)
            bitmap.applyCanvas {
                drawColor(Color.WHITE)
                scale(2f, 2f)
                report.draw(page, this)
            }
            File("build/outputs/roborazzi/pdf-${page + 1}.png").outputStream()
                .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun lockScreen() = capture("lock") { LockScreen(openLock(), askFingerprint = {}) }

    @Test
    fun theme() = capture("theme") { ThemeScreen(koinInject(), {}) }

    @Test
    fun themeHindiDark() = capture("theme-hindi-dark", qualifiers = "+hi-night", theme = ThemeChoice(color = ThemeColor.Purple)) {
        ThemeScreen(koinInject(), {})
    }

    /** Dark on a phone that is light. */
    @Test
    fun homeBlueDark() = capture("home-blue-dark", theme = ThemeChoice(ThemeMode.Dark, ThemeColor.Blue)) { ExpenseApp(openLock(), null) }

    @Test
    fun analyticsPurple() {
        addAnalyticsExamples()
        capture("analytics-purple", theme = ThemeChoice(color = ThemeColor.Purple)) { AnalyticsScreen({}) }
    }

    @Test
    fun analyticsRoseDark() {
        addAnalyticsExamples()
        capture("analytics-rose-dark", theme = ThemeChoice(ThemeMode.Dark, ThemeColor.Rose)) { AnalyticsScreen({}) }
    }

    @Test
    fun lockSettingsOff() = capture("lock-off", qualifiers = "+w411dp-h1100dp") { LockSettingsScreen(openLock(), {}, {}, {}) }

    @Test
    fun settingsDownloaded() = capture("settings-downloaded", qualifiers = "+w411dp-h1100dp") {
        SettingsScreen({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, canNoticeMessages = false, version = "0.13.3")
    }

    @Test
    fun settingsDownloadedHindi() = capture("settings-downloaded-hindi", qualifiers = "+hi-w411dp-h1100dp") {
        SettingsScreen({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, canNoticeMessages = false, version = "0.13.3")
    }

    @Test
    fun lockScreenPhone() {
        val lock = openLock().apply { usePhoneLock() }
        capture("lock-phone") { LockScreen(lock, {}, {}) }
    }

    @Test
    fun lockSettingsPhoneHindi() {
        val lock = openLock().apply { usePhoneLock() }
        capture("lock-on-phone-hindi", qualifiers = "+hi") { LockSettingsScreen(lock, {}, {}, {}) }
    }

    @Test
    fun lockSettingsOnHindiDark() {
        val lock = openLock()
        runBlocking { lock.setPin("402817") }
        capture("lock-on-hindi-dark", qualifiers = "+hi-night") { LockSettingsScreen(lock, {}, {}, {}) }
    }

    private fun capture(
        name: String,
        qualifiers: String? = null,
        fontScale: Float = 1f,
        theme: ThemeChoice = ThemeChoice(),
        screen: @Composable () -> Unit,
    ) {
        qualifiers?.let(RuntimeEnvironment::setQualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        captureRoboImage("build/outputs/roborazzi/$name.png") { ExpenseTheme(theme) { Surface { screen() } } }
    }
}
