package io.github.rhlshlt.expensetracker.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class StorageStatus {
    Ready,

    /** The data on this phone cannot be opened. Nothing has been deleted. */
    KeyLost,
}

/** Opens the database once, on first use, and adds what every user starts with: Cash and UPI. */
internal class DatabaseProvider(
    private val starterAccountName: String,
    private val open: () -> ExpenseDatabase,
) {
    private val mutex = Mutex()
    private var database: ExpenseDatabase? = null

    /** @throws DatabaseKeyLostException if the data cannot be decrypted. */
    suspend fun get(): ExpenseDatabase = mutex.withLock {
        database ?: withContext(Dispatchers.IO) { open().also { addStarterData(it) } }.also { database = it }
    }

    suspend fun check(): StorageStatus = try {
        get()
        StorageStatus.Ready
    } catch (_: DatabaseKeyLostException) {
        StorageStatus.KeyLost
    }

    private suspend fun addStarterData(database: ExpenseDatabase) {
        database.categories().addMissing(builtInCategories)
        if (database.accounts().countIncludingDeleted() == 0) {
            database.accounts().save(
                AccountEntity(
                    id = STARTER_ACCOUNT_ID,
                    name = starterAccountName,
                    type = "cash",
                    currency = "INR",
                    openingBalanceMinor = 0,
                    sortOrder = 0,
                    updatedAt = 0,
                ),
            )
        }
        // Added once, to new and existing users alike (0.10.1). Removing it keeps the row, so it
        // does not come back. Time 0, so a version from another phone always wins.
        if (database.accounts().find(UPI_ACCOUNT_ID) == null) {
            database.accounts().save(
                AccountEntity(
                    id = UPI_ACCOUNT_ID,
                    name = "UPI",
                    type = "upi",
                    currency = "INR",
                    openingBalanceMinor = 0,
                    sortOrder = 1,
                    updatedAt = 0,
                ),
            )
        }
    }

    private companion object {
        /** The same on every phone, so a user's second phone does not end up with two Cash accounts. */
        const val STARTER_ACCOUNT_ID = "00000000-0000-4000-8000-000000000001"
        const val UPI_ACCOUNT_ID = "00000000-0000-4000-8000-000000000002"
    }
}
