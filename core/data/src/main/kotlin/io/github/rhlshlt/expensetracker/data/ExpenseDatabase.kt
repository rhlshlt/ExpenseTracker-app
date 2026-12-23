package io.github.rhlshlt.expensetracker.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        AccountEntity::class,
        ActivityEntity::class,
        BudgetEntity::class,
        CategoryEntity::class,
        ExpenseEntity::class,
        GroupEntity::class,
        LoanMoveEntity::class,
        MemberEntity::class,
        RecurringRuleEntity::class,
        SettlementEntity::class,
        SyncRecordEntity::class,
        SyncSpaceEntity::class,
        TagEntity::class,
        TransactionEntity::class,
        TransactionTagEntity::class,
    ],
    version = ExpenseDatabase.VERSION,
)
internal abstract class ExpenseDatabase : RoomDatabase() {

    abstract fun accounts(): AccountDao
    abstract fun activities(): ActivityDao
    abstract fun categories(): CategoryDao
    abstract fun groups(): GroupDao
    abstract fun loans(): LoanDao
    abstract fun planning(): PlanningDao
    abstract fun sync(): SyncDao
    abstract fun tags(): TagDao
    abstract fun transactions(): TransactionDao

    companion object {
        const val NAME = "expenses.db"
        const val VERSION = 10

        /** Opens the encrypted database. Reads the key from disk, so never call it on the main thread. */
        fun open(context: Context, key: ByteArray, name: String = NAME): ExpenseDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, ExpenseDatabase::class.java, name)
                .openHelperFactory(SupportOpenHelperFactory(key.toRawSqlCipherKey()))
                .addMigrations(
                    addAccountsAndTransactions, addTags, addPlanning, addSync, addGroups, addHistory, addMemberKeys, addOwners,
                    addLoans,
                )
                .build()
        }
    }
}

/**
 * Writes the key in SQLCipher's raw form, x'6A3F...'.
 *
 * Otherwise SQLCipher treats it as a password and stretches it hundreds of thousands of times,
 * which slows every app start and adds nothing to a key that is already random.
 */
internal fun ByteArray.toRawSqlCipherKey(): ByteArray =
    joinToString(separator = "", prefix = "x'", postfix = "'") { "%02X".format(it) }.toByteArray(Charsets.US_ASCII)
