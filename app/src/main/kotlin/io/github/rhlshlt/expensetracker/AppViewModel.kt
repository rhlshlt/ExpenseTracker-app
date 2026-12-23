package io.github.rhlshlt.expensetracker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.LoansRepository
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.data.StorageStatus
import io.github.rhlshlt.expensetracker.data.SyncRepository
import io.github.rhlshlt.expensetracker.domain.BankMessage
import io.github.rhlshlt.expensetracker.domain.readBankMessage
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Opens the encrypted database before any screen needs it. */
class AppViewModel(
    private val repository: PersonalRepository,
    private val planning: PlanningRepository,
    private val groups: GroupsRepository,
    private val sync: SyncRepository,
    private val updates: AppUpdates,
    private val loans: LoansRepository,
    private val onEntriesChanged: suspend () -> Unit,
) : ViewModel() {

    private val mutableStorage = MutableStateFlow<StorageStatus?>(null)

    /** Null while the database is still opening. */
    val storage: StateFlow<StorageStatus?> = mutableStorage.asStateFlow()

    init {
        viewModelScope.launch {
            val status = repository.checkStorage()
            mutableStorage.value = status
            if (status == StorageStatus.Ready) {
                repository.purgeDeletedEntries()
                planning.addAutomaticEntries(LocalDate.now())
                launch { sync.keepSynced() }
                launch { updates.check() }
                repository.entries.collect { onEntriesChanged() }
            }
        }
    }

    private val mutableShouldAddEntry = MutableStateFlow(false)

    /** True when the user tapped the widget's add button. */
    val shouldAddEntry: StateFlow<Boolean> = mutableShouldAddEntry.asStateFlow()

    private val mutableInvite = MutableStateFlow<String?>(null)

    /** An invitation link the app was opened with. */
    val invite: StateFlow<String?> = mutableInvite.asStateFlow()

    fun openInvite(link: String) {
        mutableInvite.value = link.take(MAX_LINK)
    }

    fun onInviteOpened() {
        mutableInvite.value = null
    }

    private val mutableMessage = MutableStateFlow<BankMessage?>(null)

    /** What was found in a bank message the user shared with the app. The text itself is dropped here. */
    val message: StateFlow<BankMessage?> = mutableMessage.asStateFlow()

    fun openMessage(text: String) {
        mutableMessage.value = readBankMessage(text, LocalDate.now())
    }

    /** One the app noticed by itself, opened from its notification. */
    fun openMessage(message: BankMessage) {
        mutableMessage.value = message
    }

    fun onMessageOpened() {
        mutableMessage.value = null
    }

    fun addEntry() {
        mutableShouldAddEntry.value = true
    }

    fun onAddEntryOpened() {
        mutableShouldAddEntry.value = false
    }

    /** Fetches what other phones changed while this one was away. */
    fun onShown() {
        if (storage.value != StorageStatus.Ready) return
        viewModelScope.launch { sync.syncNow() }
        viewModelScope.launch { updates.check() }
    }

    /** A newer version of the app that the user could install. */
    val newVersion: StateFlow<String?> = updates.newVersion

    fun updateLater() = updates.later()

    fun restoreEntry(id: String) {
        viewModelScope.launch { repository.restoreEntry(id) }
    }

    /** An expense or settlement of a group. */
    fun restoreGroupRecord(id: String) {
        viewModelScope.launch { groups.restoreRecord(id) }
    }

    /** Money borrowed or lent, or some of it coming back. */
    fun restoreLoan(id: String) {
        viewModelScope.launch { loans.restore(id) }
    }

    private companion object {
        const val MAX_LINK = 300
    }
}
