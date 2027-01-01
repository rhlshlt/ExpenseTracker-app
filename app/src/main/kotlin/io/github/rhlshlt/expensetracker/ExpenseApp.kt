package io.github.rhlshlt.expensetracker

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.rhlshlt.expensetracker.data.StorageStatus
import io.github.rhlshlt.expensetracker.domain.BankMessage
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.GroupPartKind
import io.github.rhlshlt.expensetracker.domain.Payment
import io.github.rhlshlt.expensetracker.groups.GroupEditorScreen
import io.github.rhlshlt.expensetracker.groups.GroupReportScreen
import io.github.rhlshlt.expensetracker.groups.GroupScreen
import io.github.rhlshlt.expensetracker.groups.GroupsScreen
import io.github.rhlshlt.expensetracker.groups.HistoryScreen
import io.github.rhlshlt.expensetracker.groups.InviteScreen
import io.github.rhlshlt.expensetracker.groups.JoinScreen
import io.github.rhlshlt.expensetracker.groups.PeopleScreen
import io.github.rhlshlt.expensetracker.groups.SettleScreen
import io.github.rhlshlt.expensetracker.groups.SettlementScreen
import io.github.rhlshlt.expensetracker.groups.SettlementTarget
import io.github.rhlshlt.expensetracker.groups.SharedExpenseScreen
import io.github.rhlshlt.expensetracker.groups.WhoScreen
import io.github.rhlshlt.expensetracker.personal.AccountEditorScreen
import io.github.rhlshlt.expensetracker.personal.AnalyticsScreen
import io.github.rhlshlt.expensetracker.personal.BackupScreen
import io.github.rhlshlt.expensetracker.personal.BudgetsScreen
import io.github.rhlshlt.expensetracker.personal.CategoriesScreen
import io.github.rhlshlt.expensetracker.personal.CategoryEditorScreen
import io.github.rhlshlt.expensetracker.personal.DestinationsViewModel
import io.github.rhlshlt.expensetracker.personal.EntriesScreen
import io.github.rhlshlt.expensetracker.personal.EntriesTarget
import io.github.rhlshlt.expensetracker.personal.EntryDraft
import io.github.rhlshlt.expensetracker.personal.EntryEditorScreen
import io.github.rhlshlt.expensetracker.personal.EntryMemory
import io.github.rhlshlt.expensetracker.personal.ExportScreen
import io.github.rhlshlt.expensetracker.personal.HomeScreen
import io.github.rhlshlt.expensetracker.personal.LOANS
import io.github.rhlshlt.expensetracker.personal.LoanEditorScreen
import io.github.rhlshlt.expensetracker.personal.LoanReturnScreen
import io.github.rhlshlt.expensetracker.personal.LoanReturnTarget
import io.github.rhlshlt.expensetracker.personal.LoanScreen
import io.github.rhlshlt.expensetracker.personal.LoansScreen
import io.github.rhlshlt.expensetracker.personal.MessagePayment
import io.github.rhlshlt.expensetracker.personal.RecentlyDeletedScreen
import io.github.rhlshlt.expensetracker.personal.RecurringScreen
import io.github.rhlshlt.expensetracker.personal.RuleEditorScreen
import io.github.rhlshlt.expensetracker.personal.SettingsScreen
import io.github.rhlshlt.expensetracker.settings.AccountScreen
import io.github.rhlshlt.expensetracker.settings.AppLock
import io.github.rhlshlt.expensetracker.settings.AskFingerprint
import io.github.rhlshlt.expensetracker.settings.LockScreen
import io.github.rhlshlt.expensetracker.settings.LockSettingsScreen
import io.github.rhlshlt.expensetracker.settings.MessageDetectionScreen
import io.github.rhlshlt.expensetracker.settings.ThemeScreen
import io.github.rhlshlt.expensetracker.ui.EmptyState
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import io.github.rhlshlt.expensetracker.ui.R as UiR

@Serializable
internal data object HomeKey : NavKey

@Serializable
internal data object EntriesKey : NavKey

@Serializable
internal data object GroupsKey : NavKey

@Serializable
internal data object AnalyticsKey : NavKey

@Serializable
internal data class GroupKey(val id: String) : NavKey

/** [id] is null when adding. */
@Serializable
internal data class GroupEditorKey(val id: String? = null) : NavKey

/** What goes along when the user picks another place for a new entry. The date is ISO text. */
@Serializable
internal data class DraftKey(
    val amount: String,
    val title: String,
    val messageId: String? = null,
    val type: EntryType = EntryType.Expense,
    val date: String = "",
    val accountId: String? = null,
) {
    fun draft() = EntryDraft(amount, title, messageId?.let { MessagePayment(it, type, LocalDate.parse(date), accountId) })
}

private fun EntryDraft.key(): DraftKey? = when (val from = payment) {
    null -> DraftKey(amount, title).takeIf { !isEmpty }
    else -> DraftKey(amount, title, from.messageId, from.type, from.date.toString(), from.accountId)
}

/** [id] is null when adding. The draft is what was typed before choosing this group in New Entry. */
@Serializable
internal data class SharedExpenseKey(val groupId: String, val id: String? = null, val draft: DraftKey? = null) : NavKey

/** With [memberId], an invitation for that person only. */
@Serializable
internal data class InviteKey(
    val groupId: String,
    val groupName: String,
    val memberId: String? = null,
    val memberName: String? = null,
) : NavKey

@Serializable
internal data class PeopleKey(val groupId: String, val groupName: String) : NavKey

@Serializable
internal data class JoinKey(val link: String) : NavKey

@Serializable
internal data class WhoKey(val groupId: String) : NavKey

@Serializable
internal data class HistoryKey(val groupId: String) : NavKey

@Serializable
internal data class GroupReportKey(val groupId: String) : NavKey

@Serializable
internal data class SettleKey(val groupId: String) : NavKey

/** [id] is null when adding. The rest fills in a suggested payment. */
@Serializable
internal data class SettlementKey(
    val groupId: String,
    val id: String? = null,
    val fromId: String? = null,
    val toId: String? = null,
    val paise: Long = 0,
) : NavKey

/** [id] is null when adding. The draft is what was typed in a group's form before choosing Personal. */
@Serializable
internal data class EntryEditorKey(val id: String? = null, val draft: DraftKey? = null) : NavKey

@Serializable
internal data object LoansKey : NavKey

@Serializable
internal data class LoanKey(val id: String) : NavKey

/** [id] is null when adding. The draft is what was typed in another form before choosing Borrow / Lend. */
@Serializable
internal data class LoanEditorKey(val id: String? = null, val draft: DraftKey? = null) : NavKey

/** [id] is null when adding. */
@Serializable
internal data class LoanReturnKey(val loanId: String, val id: String? = null) : NavKey

/** A new entry with what was found in a bank message. The date is ISO text. */
@Serializable
internal data class MessageKey(
    val id: String,
    val type: EntryType?,
    val paise: Long?,
    val merchant: String,
    val lastDigits: String?,
    val date: String?,
    val isOneTimePassword: Boolean,
) : NavKey {
    constructor(message: BankMessage) : this(
        message.id,
        message.type,
        message.amountPaise,
        message.merchant,
        message.lastDigits,
        message.date?.toString(),
        message.isOneTimePassword,
    )

    fun message() = BankMessage(id, type, paise, merchant, lastDigits, date?.let(LocalDate::parse), isOneTimePassword)
}

/** [id] is null when adding. */
@Serializable
internal data class AccountEditorKey(val id: String? = null) : NavKey

@Serializable
internal data object SettingsKey : NavKey

@Serializable
internal data object ThemeKey : NavKey

@Serializable
internal data object CategoriesKey : NavKey

/** [id] is null when adding, and then [newKind] says what kind to add. */
@Serializable
internal data class CategoryEditorKey(val id: String?, val newKind: CategoryKind) : NavKey

@Serializable
internal data object RecurringKey : NavKey

/** [id] is null when adding. */
@Serializable
internal data class RuleEditorKey(val id: String? = null) : NavKey

@Serializable
internal data object BudgetsKey : NavKey

@Serializable
internal data object RecentlyDeletedKey : NavKey

@Serializable
internal data object BackupKey : NavKey

@Serializable
internal data object ExportKey : NavKey

@Serializable
internal data object LockKey : NavKey

@Serializable
internal data object AccountKey : NavKey

@Serializable
internal data object DetectionKey : NavKey

/** The entries behind something on the analytics screen. Dates are ISO text. */
@Serializable
internal data class MatchingEntriesKey(
    val from: String,
    val to: String,
    val categoryId: String?,
    val text: String,
    val scope: String = "",
) : NavKey

private fun SettlementKey.payment(): Payment? =
    if (fromId != null && toId != null && paise > 0) Payment(fromId, toId, paise) else null

private const val MAX_LABEL_FONT_SCALE = 1.15f

private enum class Tab(val key: NavKey, @param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    Home(HomeKey, R.string.tab_home, UiR.drawable.ic_home),
    Entries(EntriesKey, R.string.tab_entries, UiR.drawable.ic_list),
    Groups(GroupsKey, R.string.tab_groups, UiR.drawable.ic_groups),
    Analytics(AnalyticsKey, R.string.tab_analytics, UiR.drawable.ic_chart),
}

@Composable
fun ExpenseApp(
    lock: AppLock,
    askFingerprint: AskFingerprint?,
    askPhoneLock: AskFingerprint? = null,
    viewModel: AppViewModel = koinViewModel(),
) {
    val isLocked by lock.isLocked.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    Surface {
        when (storage) {
            null -> Unit // the splash screen is still showing
            StorageStatus.Ready -> MainScreens(viewModel, lock, isLocked, askFingerprint, askPhoneLock)
            StorageStatus.KeyLost -> EmptyState(
                icon = UiR.drawable.ic_warning,
                title = stringResource(R.string.storage_lost_title),
                message = stringResource(R.string.storage_lost_message),
                modifier = Modifier.safeDrawingPadding().padding(20.dp),
            )
        }
    }
}

@Composable
private fun MainScreens(
    viewModel: AppViewModel,
    lock: AppLock,
    isLocked: Boolean,
    askFingerprint: AskFingerprint?,
    askPhoneLock: AskFingerprint?,
) {
    val backStack = rememberNavBackStack(HomeKey)
    // So that the form for a new entry opens without reading every earlier entry first.
    val memory = koinInject<EntryMemory>()
    LaunchedEffect(memory) { memory.keepReady() }
    val destinations = koinViewModel<DestinationsViewModel>()

    /** Starts where the user asked for: Personal, Borrow / Lend, or one of their groups. */
    suspend fun openNewEntry() = backStack.open(newEntryKey(destinations.startPlace()))

    val shouldAddEntry by viewModel.shouldAddEntry.collectAsStateWithLifecycle()
    LaunchedEffect(shouldAddEntry) {
        if (shouldAddEntry) {
            openNewEntry()
            viewModel.onAddEntryOpened()
        }
    }
    val invite by viewModel.invite.collectAsStateWithLifecycle()
    LaunchedEffect(invite) {
        invite?.let {
            backStack.open(JoinKey(it))
            viewModel.onInviteOpened()
        }
    }
    val message by viewModel.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        message?.let {
            backStack.open(MessageKey(it))
            viewModel.onMessageOpened()
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val deleted = stringResource(R.string.entry_deleted)
    val undo = stringResource(R.string.undo)

    fun offerUndo(restore: () -> Unit) {
        scope.launch {
            val result = snackbar.showSnackbar(deleted, actionLabel = undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) restore()
        }
    }

    /** Something from a group is changed in its group, and borrowed money in its loan. */
    fun openEntry(entry: Entry) {
        entry.loan?.let {
            backStack.open(LoanKey(it.loanId))
            return
        }
        val group = entry.group
        backStack.open(
            when (group?.kind) {
                null -> EntryEditorKey(entry.id)
                GroupPartKind.Expense -> SharedExpenseKey(group.groupId, entry.id)
                GroupPartKind.Paid, GroupPartKind.Received -> SettlementKey(group.groupId, entry.id)
            },
        )
    }

    // Remembered even while locked, so what the user was typing is still there after unlocking.
    val entries = rememberDecoratedNavEntries(
        backStack = backStack,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<HomeKey> {
                HomeScreen(
                    onAddExpense = { scope.launch { openNewEntry() } },
                    onOpenAnalytics = { backStack.showTab(AnalyticsKey) },
                    onOpenGroups = { backStack.showTab(GroupsKey) },
                    onOpenGroup = {
                        backStack.showTab(GroupsKey)
                        backStack.open(GroupKey(it))
                    },
                    onAddGroup = { backStack.open(GroupEditorKey()) },
                    onOpenAccount = { backStack.open(AccountEditorKey(it)) },
                    onAddAccount = { backStack.open(AccountEditorKey()) },
                    onOpenSettings = { backStack.open(SettingsKey) },
                    onSignIn = { backStack.open(AccountKey) },
                    onOpenRule = { backStack.open(RuleEditorKey(it)) },
                    onOpenBudgets = { backStack.open(BudgetsKey) },
                    onOpenLoans = { backStack.open(LoansKey) },
                    notice = {
                        val newVersion by viewModel.newVersion.collectAsStateWithLifecycle()
                        newVersion?.let { UpdateNotice(it, onLater = viewModel::updateLater) }
                    },
                )
            }
            entry<EntriesKey> { EntriesScreen(onOpenEntry = ::openEntry, onOpenGroupReport = { backStack.open(GroupReportKey(it)) }) }
            entry<GroupsKey> {
                GroupsScreen(
                    onOpen = { backStack.open(GroupKey(it)) },
                    onAdd = { backStack.open(GroupEditorKey()) },
                    onJoin = { backStack.open(JoinKey(it)) },
                )
            }
            entry<GroupKey> { key ->
                GroupScreen(
                    groupId = key.id,
                    onClose = backStack::close,
                    onEdit = { backStack.open(GroupEditorKey(key.id)) },
                    onOpenHistory = { backStack.open(HistoryKey(key.id)) },
                    onInvite = { name -> backStack.open(PeopleKey(key.id, name)) },
                    onChooseMe = { backStack.open(WhoKey(key.id)) },
                    onAddExpense = { backStack.open(SharedExpenseKey(key.id)) },
                    onOpenExpense = { backStack.open(SharedExpenseKey(key.id, it)) },
                    onOpenSettlement = { backStack.open(SettlementKey(key.id, it)) },
                    onOpenReport = { backStack.open(GroupReportKey(key.id)) },
                    onSettle = { backStack.open(SettleKey(key.id)) },
                )
            }
            entry<GroupEditorKey> { key ->
                GroupEditorScreen(
                    groupId = key.id,
                    onClose = backStack::close,
                    onSaved = {
                        backStack.close()
                        backStack.open(GroupKey(it)) // does nothing if it was open already
                    },
                    onDeleted = { backStack.showTab(GroupsKey) },
                )
            }
            entry<SharedExpenseKey> { key ->
                SharedExpenseScreen(
                    groupId = key.groupId,
                    expenseId = key.id,
                    onClose = backStack::close,
                    onDeleted = { id -> offerUndo { viewModel.restoreGroupRecord(id) } },
                    onAddAccount = { backStack.open(AccountEditorKey()) },
                    draft = key.draft?.draft(),
                    onMoveTo = { groupId, draft -> backStack.switchEntry(groupId, draft) },
                )
            }
            entry<GroupReportKey> { key -> GroupReportScreen(key.groupId, onClose = backStack::close) }
            entry<InviteKey> { key -> InviteScreen(key.groupId, key.groupName, backStack::close, key.memberId, key.memberName) }
            entry<PeopleKey> { key ->
                PeopleScreen(
                    groupId = key.groupId,
                    onClose = backStack::close,
                    onInvite = { memberId, name -> backStack.open(InviteKey(key.groupId, key.groupName, memberId, name)) },
                )
            }
            entry<JoinKey> { key ->
                JoinScreen(
                    link = key.link,
                    onClose = backStack::close,
                    onSignIn = { backStack.open(AccountKey) },
                    onJoined = { groupId ->
                        backStack.showTab(GroupsKey)
                        backStack.open(GroupKey(groupId))
                        backStack.open(WhoKey(groupId))
                    },
                    onOpenGroup = { groupId ->
                        backStack.showTab(GroupsKey)
                        backStack.open(GroupKey(groupId))
                    },
                )
            }
            entry<WhoKey> { key -> WhoScreen(key.groupId, onClose = backStack::close, onDone = backStack::close) }
            entry<HistoryKey> { key -> HistoryScreen(key.groupId, onClose = backStack::close) }
            entry<SettleKey> { key ->
                SettleScreen(
                    groupId = key.groupId,
                    onClose = backStack::close,
                    onRecord = { payment ->
                        backStack.open(
                            SettlementKey(key.groupId, fromId = payment?.fromId, toId = payment?.toId, paise = payment?.paise ?: 0),
                        )
                    },
                )
            }
            entry<SettlementKey> { key ->
                SettlementScreen(
                    target = SettlementTarget(key.groupId, key.id, key.payment()),
                    onClose = backStack::close,
                    onDeleted = { id -> offerUndo { viewModel.restoreGroupRecord(id) } },
                    onAddAccount = { backStack.open(AccountEditorKey()) },
                )
            }
            entry<AnalyticsKey> {
                AnalyticsScreen(
                    onShowEntries = { backStack.open(MatchingEntriesKey(it.from, it.to, it.categoryId, it.text, it.scope)) },
                )
            }
            entry<MatchingEntriesKey> { key ->
                EntriesScreen(
                    onOpenEntry = ::openEntry,
                    target = EntriesTarget(key.from, key.to, key.categoryId, key.text, key.scope),
                    onClose = backStack::close,
                )
            }
            entry<EntryEditorKey> { key ->
                EntryEditorScreen(
                    entryId = key.id,
                    onClose = backStack::close,
                    onDeleted = { id -> offerUndo { viewModel.restoreEntry(id) } },
                    onAddAccount = { backStack.open(AccountEditorKey()) },
                    onAddCategory = { backStack.open(CategoryEditorKey(null, it)) },
                    draft = key.draft?.draft(),
                    onMoveTo = { groupId, draft -> backStack.switchEntry(groupId, draft) },
                )
            }
            entry<MessageKey> { key ->
                EntryEditorScreen(
                    entryId = null,
                    onClose = backStack::close,
                    onDeleted = {},
                    onAddAccount = { backStack.open(AccountEditorKey()) },
                    onAddCategory = { backStack.open(CategoryEditorKey(null, it)) },
                    message = key.message(),
                    onMoveTo = { place, draft -> backStack.switchEntry(place, draft) },
                )
            }
            entry<AccountEditorKey> { key -> AccountEditorScreen(key.id, onClose = backStack::close) }
            entry<SettingsKey> {
                val context = LocalContext.current
                val canNoticeMessages = remember(context) { MessageAccess.isOffered(context) }
                val installPage = stringResource(R.string.update_page)
                SettingsScreen(
                    onClose = backStack::close,
                    onOpenCategories = { backStack.open(CategoriesKey) },
                    onOpenRecurring = { backStack.open(RecurringKey) },
                    onOpenBudgets = { backStack.open(BudgetsKey) },
                    onOpenLoans = { backStack.open(LoansKey) },
                    onOpenDeleted = { backStack.open(RecentlyDeletedKey) },
                    onOpenBackup = { backStack.open(BackupKey) },
                    onOpenExport = { backStack.open(ExportKey) },
                    onOpenLock = { backStack.open(LockKey) },
                    onOpenTheme = { backStack.open(ThemeKey) },
                    onOpenAccount = { backStack.open(AccountKey) },
                    onOpenDetection = { if (canNoticeMessages) backStack.open(DetectionKey) else openPage(context, installPage) },
                    canNoticeMessages = canNoticeMessages,
                    version = appVersion(),
                )
            }
            entry<RecurringKey> {
                RecurringScreen(
                    onClose = backStack::close,
                    onOpen = { backStack.open(RuleEditorKey(it)) },
                    onAdd = { backStack.open(RuleEditorKey()) },
                )
            }
            entry<RuleEditorKey> { key ->
                RuleEditorScreen(
                    ruleId = key.id,
                    onClose = backStack::close,
                    onAddAccount = { backStack.open(AccountEditorKey()) },
                    onAddCategory = { backStack.open(CategoryEditorKey(null, it)) },
                )
            }
            entry<LoansKey> {
                LoansScreen(
                    onClose = backStack::close,
                    onOpen = { backStack.open(LoanKey(it)) },
                    onAdd = { backStack.open(LoanEditorKey()) },
                )
            }
            entry<LoanKey> { key ->
                LoanScreen(
                    loanId = key.id,
                    onClose = backStack::close,
                    onEdit = { backStack.open(LoanEditorKey(key.id)) },
                    onOpenReturn = { backStack.open(LoanReturnKey(key.id, it)) },
                )
            }
            entry<LoanEditorKey> { key ->
                LoanEditorScreen(
                    loanId = key.id,
                    onClose = backStack::close,
                    onDeleted = { id ->
                        // Its own page has nothing left to show.
                        if (backStack.last() == LoanKey(id)) backStack.close()
                        offerUndo { viewModel.restoreLoan(id) }
                    },
                    draft = key.draft?.draft(),
                    onMoveTo = { place, draft -> backStack.switchEntry(place, draft) },
                )
            }
            entry<LoanReturnKey> { key ->
                LoanReturnScreen(
                    target = LoanReturnTarget(key.loanId, key.id),
                    onClose = backStack::close,
                    onDeleted = { id -> offerUndo { viewModel.restoreLoan(id) } },
                )
            }
            entry<BudgetsKey> { BudgetsScreen(onClose = backStack::close) }
            entry<DetectionKey> {
                val context = LocalContext.current
                MessageDetectionScreen(
                    isAllowed = { MessageAccess.isAllowed(context) },
                    onOpenAccess = { MessageAccess.openSettings(context) },
                    onClose = backStack::close,
                )
            }
            entry<AccountKey> { AccountScreen(onClose = backStack::close) }
            entry<LockKey> { LockSettingsScreen(lock, askFingerprint, onClose = backStack::close, askPhoneLock = askPhoneLock) }
            entry<ThemeKey> { ThemeScreen(koinInject(), onClose = backStack::close) }
            entry<ExportKey> { ExportScreen(onClose = backStack::close) }
            entry<BackupKey> {
                val context = LocalContext.current
                BackupScreen(onClose = backStack::close, onRestart = { restartApp(context) })
            }
            entry<RecentlyDeletedKey> { RecentlyDeletedScreen(onClose = backStack::close) }
            entry<CategoriesKey> {
                CategoriesScreen(
                    onClose = backStack::close,
                    // The kind is only used when adding.
                    onOpen = { backStack.open(CategoryEditorKey(it, CategoryKind.Expense)) },
                    onAdd = { backStack.open(CategoryEditorKey(null, it)) },
                )
            }
            entry<CategoryEditorKey> { key ->
                CategoryEditorScreen(key.id, key.newKind, onClose = backStack::close)
            }
        },
    )

    // The screens are removed and not just covered: menus and dialogs would float above a cover.
    if (isLocked) {
        LockScreen(lock, askFingerprint, askPhoneLock)
        return
    }
    Scaffold(
        bottomBar = {
            val current = backStack.last()
            if (Tab.entries.any { it.key == current }) {
                BottomBar(current, onSelect = backStack::showTab, onAdd = { scope.launch { openNewEntry() } })
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        NavDisplay(
            entries = entries,
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
            onBack = backStack::close,
            // Tabs sit beside each other, so they fade instead of sliding.
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            popTransitionSpec = { fadeIn() togetherWith fadeOut() },
        )
    }
}

/** A restored backup is put in place while the database is closed, which means starting again. */
private fun restartApp(context: Context) {
    context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)))
    Runtime.getRuntime().exit(0)
}

@Composable
private fun appVersion(): String {
    val context = LocalContext.current
    return remember(context) {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${PackageInfoCompat.getLongVersionCode(info)})"
    }
}

/** Home always stays at the bottom, so Back returns there from any tab and then leaves the app. */
internal fun MutableList<NavKey>.showTab(key: NavKey) {
    while (size > 1) removeAt(lastIndex)
    if (key != HomeKey) add(key)
}

/** Ignores a second tap on something that is already opening. */
internal fun MutableList<NavKey>.open(key: NavKey) {
    if (last() != key) add(key)
}

/** Replaces the open entry form with the one for [place], keeping what was typed. */
internal fun MutableList<NavKey>.switchEntry(place: String?, draft: EntryDraft) {
    close()
    open(newEntryKey(place, draft))
}

/** The form for something new. [place] is null for Personal, [LOANS] for Borrow / Lend, or a group's ID. */
private fun newEntryKey(place: String?, draft: EntryDraft = EntryDraft()): NavKey = when (place) {
    null -> EntryEditorKey(draft = draft.key())
    LOANS -> LoanEditorKey(draft = draft.key())
    else -> SharedExpenseKey(place, draft = draft.key())
}

/** Never removes the last screen, even if a screen asks to close twice. */
internal fun MutableList<NavKey>.close() {
    if (size > 1) removeAt(lastIndex)
}

@Composable
private fun BottomBar(current: NavKey, onSelect: (NavKey) -> Unit, onAdd: () -> Unit) {
    NavigationBar {
        TabItem(Tab.Home, current, onSelect)
        TabItem(Tab.Entries, current, onSelect)
        Box(Modifier.weight(1f).align(Alignment.CenterVertically), contentAlignment = Alignment.Center) {
            FilledIconButton(onClick = onAdd) {
                Icon(painterResource(UiR.drawable.ic_add), stringResource(R.string.add_expense))
            }
        }
        TabItem(Tab.Groups, current, onSelect)
        TabItem(Tab.Analytics, current, onSelect)
    }
}

@Composable
private fun RowScope.TabItem(tab: Tab, current: NavKey, onSelect: (NavKey) -> Unit) {
    val label = stringResource(tab.label)
    // Five items share the width, so names would be cut off at large text sizes. Show only
    // the icon then, and let screen readers read the name from it.
    val showLabel = LocalDensity.current.fontScale <= MAX_LABEL_FONT_SCALE
    NavigationBarItem(
        selected = current == tab.key,
        onClick = { onSelect(tab.key) },
        icon = { Icon(painterResource(tab.icon), contentDescription = label.takeUnless { showLabel }) },
        label = if (showLabel) {
            { Text(label, maxLines = 1) }
        } else {
            null
        },
    )
}
