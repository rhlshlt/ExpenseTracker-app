package io.github.rhlshlt.expensetracker.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// An upgrade must never delete the user's data. Once released, a migration is never edited:
// add a new one instead. Each has a test in EncryptedDatabaseTest.

internal val addAccountsAndTransactions = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE accounts (
                id TEXT NOT NULL PRIMARY KEY,
                name TEXT NOT NULL,
                type TEXT NOT NULL,
                currency TEXT NOT NULL,
                opening_balance_minor INTEGER NOT NULL,
                credit_limit_minor INTEGER,
                last_digits TEXT,
                sort_order INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                archived_at INTEGER,
                deleted_at INTEGER
            )
            """,
        )
        db.execSQL(
            """
            CREATE TABLE transactions (
                id TEXT NOT NULL PRIMARY KEY,
                type TEXT NOT NULL,
                account_id TEXT NOT NULL,
                to_account_id TEXT,
                amount_minor INTEGER NOT NULL,
                currency TEXT NOT NULL,
                category_id TEXT,
                merchant TEXT,
                note TEXT,
                occurred_on TEXT NOT NULL,
                source TEXT NOT NULL,
                source_hash TEXT,
                recurring_rule_id TEXT,
                expense_id TEXT,
                settlement_id TEXT,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
            """,
        )
        db.execSQL("CREATE INDEX idx_transactions_date ON transactions (occurred_on)")
        db.execSQL("CREATE INDEX idx_transactions_account ON transactions (account_id, occurred_on)")
        db.execSQL("CREATE INDEX idx_transactions_to_account ON transactions (to_account_id)")
        db.execSQL("CREATE INDEX idx_transactions_category ON transactions (category_id, occurred_on)")
        db.execSQL("CREATE INDEX idx_transactions_expense ON transactions (expense_id)")
        db.execSQL("CREATE INDEX idx_transactions_source_hash ON transactions (source_hash)")
    }
}

internal val addTags = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE tags (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)")
        db.execSQL(
            """
            CREATE TABLE transaction_tags (
                transaction_id TEXT NOT NULL,
                tag_id TEXT NOT NULL,
                PRIMARY KEY (transaction_id, tag_id),
                FOREIGN KEY (transaction_id) REFERENCES transactions (id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """,
        )
        db.execSQL("CREATE INDEX idx_transaction_tags_tag ON transaction_tags (tag_id)")
    }
}

internal val addPlanning = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE recurring_rules (
                id TEXT NOT NULL PRIMARY KEY,
                type TEXT NOT NULL,
                account_id TEXT NOT NULL,
                to_account_id TEXT,
                category_id TEXT,
                title TEXT NOT NULL,
                amount_minor INTEGER NOT NULL,
                frequency TEXT NOT NULL,
                interval_count INTEGER NOT NULL,
                anchor_on TEXT NOT NULL,
                next_due_on TEXT NOT NULL,
                ends_on TEXT,
                add_automatically INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
            """,
        )
        db.execSQL("CREATE INDEX idx_recurring_due ON recurring_rules (next_due_on)")
        db.execSQL(
            """
            CREATE TABLE budgets (
                id TEXT NOT NULL PRIMARY KEY,
                month TEXT NOT NULL,
                category_id TEXT,
                amount_minor INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """,
        )
        db.execSQL("CREATE INDEX idx_budgets_month ON budgets (month)")
    }
}

internal val addSync = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE sync_records (
                record_id TEXT NOT NULL PRIMARY KEY,
                type TEXT NOT NULL,
                rev INTEGER NOT NULL,
                synced_at INTEGER NOT NULL,
                gone INTEGER NOT NULL
            )
            """,
        )
        db.execSQL(
            """
            CREATE TABLE sync_space (
                id INTEGER NOT NULL PRIMARY KEY,
                user_id TEXT NOT NULL,
                space_id TEXT NOT NULL,
                key_bytes BLOB NOT NULL,
                pulled_seq INTEGER NOT NULL,
                last_synced_at INTEGER
            )
            """,
        )
    }
}

internal val addGroups = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE shared_groups (
                id TEXT NOT NULL PRIMARY KEY,
                name TEXT NOT NULL,
                icon TEXT NOT NULL,
                currency TEXT NOT NULL,
                has_fewest_payments INTEGER NOT NULL,
                my_member_id TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
            """,
        )
        db.execSQL(
            """
            CREATE TABLE group_members (
                id TEXT NOT NULL PRIMARY KEY,
                group_id TEXT NOT NULL,
                name TEXT NOT NULL,
                status TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
            """,
        )
        db.execSQL("CREATE INDEX idx_group_members_group ON group_members (group_id)")
        db.execSQL(
            """
            CREATE TABLE expenses (
                id TEXT NOT NULL PRIMARY KEY,
                group_id TEXT NOT NULL,
                title TEXT NOT NULL,
                category_id TEXT NOT NULL,
                total_minor INTEGER NOT NULL,
                currency TEXT NOT NULL,
                split_type TEXT NOT NULL,
                parts TEXT NOT NULL,
                spent_on TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
            """,
        )
        db.execSQL("CREATE INDEX idx_expenses_group ON expenses (group_id, spent_on)")
        db.execSQL(
            """
            CREATE TABLE settlements (
                id TEXT NOT NULL PRIMARY KEY,
                group_id TEXT NOT NULL,
                from_member_id TEXT NOT NULL,
                to_member_id TEXT NOT NULL,
                amount_minor INTEGER NOT NULL,
                currency TEXT NOT NULL,
                settled_on TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
            """,
        )
        db.execSQL("CREATE INDEX idx_settlements_group ON settlements (group_id, settled_on)")
    }
}

internal val addHistory = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE activities (
                id TEXT NOT NULL PRIMARY KEY,
                group_id TEXT NOT NULL,
                record_id TEXT NOT NULL,
                action TEXT NOT NULL,
                member_id TEXT NOT NULL,
                version TEXT NOT NULL,
                at INTEGER NOT NULL
            )
            """,
        )
        db.execSQL("CREATE INDEX idx_activities_group ON activities (group_id, at)")
        db.execSQL("CREATE INDEX idx_activities_record ON activities (record_id)")
        db.execSQL("ALTER TABLE group_members ADD COLUMN user_id TEXT")
        // From one space to any number of them. The position is kept, so nothing is fetched again.
        db.execSQL(
            """
            CREATE TABLE sync_spaces (
                space_id TEXT NOT NULL PRIMARY KEY,
                kind TEXT NOT NULL,
                user_id TEXT NOT NULL,
                key_bytes BLOB NOT NULL,
                pulled_seq INTEGER NOT NULL,
                last_synced_at INTEGER
            )
            """,
        )
        db.execSQL(
            """
            INSERT INTO sync_spaces (space_id, kind, user_id, key_bytes, pulled_seq, last_synced_at)
            SELECT space_id, 'personal', user_id, key_bytes, pulled_seq, last_synced_at FROM sync_space
            """,
        )
        db.execSQL("DROP TABLE sync_space")
    }
}

internal val addMemberKeys = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE group_members ADD COLUMN public_key TEXT")
    }
}

/**
 * Version 2: what a group is for, who added each expense and settlement, and the user's role in each
 * group. Everything that exists keeps working as before: groups split, and records without a creator
 * stay open to everyone.
 */
internal val addOwners = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE shared_groups ADD COLUMN mode TEXT NOT NULL DEFAULT 'split'")
        db.execSQL("ALTER TABLE expenses ADD COLUMN created_by TEXT")
        db.execSQL("ALTER TABLE settlements ADD COLUMN created_by TEXT")
        db.execSQL("ALTER TABLE sync_spaces ADD COLUMN role TEXT NOT NULL DEFAULT 'member'")
        db.execSQL("ALTER TABLE sync_spaces ADD COLUMN owners_filled INTEGER NOT NULL DEFAULT 0")
    }
}

/** Money borrowed and lent. A new table only: nothing that exists is touched. */
internal val addLoans = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE loan_moves (
                id TEXT NOT NULL PRIMARY KEY,
                loan_id TEXT,
                type TEXT NOT NULL,
                person TEXT NOT NULL,
                amount_minor INTEGER NOT NULL,
                currency TEXT NOT NULL,
                account_id TEXT,
                occurred_on TEXT NOT NULL,
                due_on TEXT,
                note TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
            """,
        )
        db.execSQL("CREATE INDEX idx_loan_moves_loan ON loan_moves (loan_id)")
        db.execSQL("CREATE INDEX idx_loan_moves_account ON loan_moves (account_id)")
    }
}
