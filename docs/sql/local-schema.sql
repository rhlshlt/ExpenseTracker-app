-- Phone database (SQLite, encrypted with SQLCipher, accessed through Room).
--
-- Conventions
--   * IDs are UUID text created on the phone, so records can be made offline.
--   * Money is a whole number of minor units (paise). Never a decimal.
--   * *_at columns are UTC epoch milliseconds. *_on columns are local dates, 'YYYY-MM-DD'.
--   * deleted_at marks a deleted entry that can still be restored.
--   * Foreign keys are enforced only INSIDE one synced document (an expense and its
--     items, payers and shares). References BETWEEN documents are indexed but not
--     enforced, because documents can arrive from sync in any order.
--   * Synced tables have no UNIQUE rules beyond their ID. Two offline phones could both
--     create the same tag or budget, and sync must never fail because of it. Tags and
--     budgets instead get an ID calculated from their content, so duplicates merge.

PRAGMA foreign_keys = ON;

---------------------------------------------------------------- people and groups

CREATE TABLE users (                       -- the person who owns this phone
    id              TEXT PRIMARY KEY,
    display_name    TEXT NOT NULL,
    email           TEXT,                  -- null until signed in
    base_currency   TEXT NOT NULL DEFAULT 'INR',
    created_at      INTEGER NOT NULL
);

CREATE TABLE groups (
    id              TEXT PRIMARY KEY,      -- same value as the server space ID
    name            TEXT NOT NULL,
    icon            TEXT,
    currency        TEXT NOT NULL DEFAULT 'INR',
    simplify_debts  INTEGER NOT NULL DEFAULT 1 CHECK (simplify_debts IN (0, 1)),
    created_at      INTEGER NOT NULL,
    updated_at      INTEGER NOT NULL,
    archived_at     INTEGER,
    deleted_at      INTEGER
);

CREATE TABLE group_members (               -- shares point here, so guests work like members
    id              TEXT PRIMARY KEY,
    group_id        TEXT NOT NULL,
    user_id         TEXT,                  -- null for a guest; filled in when a guest joins
    display_name    TEXT NOT NULL,
    role            TEXT NOT NULL DEFAULT 'member' CHECK (role IN ('admin', 'member', 'guest')),
    status          TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'left', 'removed')),
    public_key      BLOB,                  -- used to send this member new group keys
    joined_at       INTEGER NOT NULL,
    updated_at      INTEGER NOT NULL
);
CREATE INDEX idx_group_members_group ON group_members (group_id, status);
CREATE INDEX idx_group_members_user ON group_members (user_id);

------------------------------------------------------------------- personal money

CREATE TABLE accounts (
    id                     TEXT PRIMARY KEY,
    name                   TEXT NOT NULL,
    type                   TEXT NOT NULL CHECK (type IN ('cash', 'bank', 'wallet', 'credit')),
    currency               TEXT NOT NULL DEFAULT 'INR',
    opening_balance_minor  INTEGER NOT NULL DEFAULT 0,
    credit_limit_minor     INTEGER,
    last_digits            TEXT,           -- last 4 only, to match bank messages
    sort_order             INTEGER NOT NULL DEFAULT 0,
    updated_at             INTEGER NOT NULL,
    archived_at            INTEGER,
    deleted_at             INTEGER
);

CREATE TABLE categories (
    id              TEXT PRIMARY KEY,      -- built-in ones use fixed IDs on every phone
    name            TEXT NOT NULL,
    kind            TEXT NOT NULL CHECK (kind IN ('expense', 'income')),
    icon            TEXT NOT NULL,
    color           TEXT NOT NULL,
    is_system       INTEGER NOT NULL DEFAULT 0 CHECK (is_system IN (0, 1)),
    sort_order      INTEGER NOT NULL DEFAULT 0,
    updated_at      INTEGER NOT NULL,
    archived_at     INTEGER
);

CREATE TABLE tags (
    id              TEXT PRIMARY KEY,      -- calculated from the lower-case name
    name            TEXT NOT NULL
);

CREATE TABLE transactions (                -- money entering or leaving the user's own accounts
    id                 TEXT PRIMARY KEY,
    type               TEXT NOT NULL CHECK (type IN
                         ('expense', 'income', 'refund', 'transfer',
                          'group_payment', 'settlement_out', 'settlement_in')),
    account_id         TEXT NOT NULL,
    to_account_id      TEXT,
    amount_minor       INTEGER NOT NULL CHECK (amount_minor > 0),
    currency           TEXT NOT NULL DEFAULT 'INR',
    category_id        TEXT,
    merchant           TEXT,
    note               TEXT,
    occurred_on        TEXT NOT NULL,
    source             TEXT NOT NULL DEFAULT 'manual' CHECK (source IN
                         ('manual', 'bank_message', 'receipt', 'recurring', 'barcode', 'import')),
    source_hash        TEXT,               -- fingerprint of a bank message, to catch duplicates
    recurring_rule_id  TEXT,
    expense_id         TEXT,               -- set for group_payment
    settlement_id      TEXT,               -- set for settlement_out and settlement_in
    created_at         INTEGER NOT NULL,
    updated_at         INTEGER NOT NULL,
    deleted_at         INTEGER,
    CHECK ((type = 'transfer') = (to_account_id IS NOT NULL)),
    CHECK (to_account_id IS NULL OR to_account_id <> account_id),
    CHECK (type <> 'group_payment' OR expense_id IS NOT NULL)
);
CREATE INDEX idx_transactions_date ON transactions (occurred_on DESC) WHERE deleted_at IS NULL;
CREATE INDEX idx_transactions_account ON transactions (account_id, occurred_on);
CREATE INDEX idx_transactions_to_account ON transactions (to_account_id) WHERE to_account_id IS NOT NULL;
CREATE INDEX idx_transactions_category ON transactions (category_id, occurred_on);
CREATE INDEX idx_transactions_expense ON transactions (expense_id) WHERE expense_id IS NOT NULL;
CREATE INDEX idx_transactions_source_hash ON transactions (source_hash) WHERE source_hash IS NOT NULL;

CREATE TABLE transaction_tags (
    transaction_id  TEXT NOT NULL REFERENCES transactions (id) ON DELETE CASCADE,
    tag_id          TEXT NOT NULL,
    PRIMARY KEY (transaction_id, tag_id)
);
CREATE INDEX idx_transaction_tags_tag ON transaction_tags (tag_id);

CREATE TABLE recurring_rules (
    id                  TEXT PRIMARY KEY,
    type                TEXT NOT NULL CHECK (type IN ('expense', 'income', 'transfer')),
    account_id          TEXT NOT NULL,
    to_account_id       TEXT,
    category_id         TEXT,
    title               TEXT NOT NULL,
    amount_minor        INTEGER NOT NULL CHECK (amount_minor > 0),
    frequency           TEXT NOT NULL CHECK (frequency IN ('daily', 'weekly', 'monthly', 'yearly')),
    interval_count      INTEGER NOT NULL DEFAULT 1 CHECK (interval_count > 0),
    anchor_on           TEXT NOT NULL,     -- keeps "31st of the month" correct after February
    next_due_on         TEXT NOT NULL,
    ends_on             TEXT,
    add_automatically   INTEGER NOT NULL DEFAULT 0 CHECK (add_automatically IN (0, 1)),
    updated_at          INTEGER NOT NULL,
    deleted_at          INTEGER
);
CREATE INDEX idx_recurring_due ON recurring_rules (next_due_on) WHERE deleted_at IS NULL;

CREATE TABLE budgets (
    id              TEXT PRIMARY KEY,      -- calculated from month + category
    month           TEXT NOT NULL,         -- 'YYYY-MM'; stays in force until a later month has its own
    category_id     TEXT,                  -- null = whole month
    amount_minor    INTEGER NOT NULL CHECK (amount_minor >= 0),  -- 0 = removed from this month on
    updated_at      INTEGER NOT NULL
);
CREATE INDEX idx_budgets_month ON budgets (month);

------------------------------------------------------------------ shared expenses

CREATE TABLE expenses (
    id              TEXT PRIMARY KEY,
    group_id        TEXT NOT NULL,
    title           TEXT NOT NULL,
    category_id     TEXT,                  -- built-in categories only, so everyone has them
    total_minor     INTEGER NOT NULL CHECK (total_minor > 0),
    currency        TEXT NOT NULL,
    split_type      TEXT NOT NULL CHECK (split_type IN ('equal', 'exact', 'percent', 'shares', 'items')),
    spent_on        TEXT NOT NULL,
    note            TEXT,
    created_by      TEXT NOT NULL,         -- group_members.id
    updated_by      TEXT NOT NULL,
    created_at      INTEGER NOT NULL,
    updated_at      INTEGER NOT NULL,
    deleted_at      INTEGER
);
CREATE INDEX idx_expenses_group ON expenses (group_id, spent_on DESC) WHERE deleted_at IS NULL;

CREATE TABLE expense_payers (
    expense_id      TEXT NOT NULL REFERENCES expenses (id) ON DELETE CASCADE,
    member_id       TEXT NOT NULL,
    paid_minor      INTEGER NOT NULL CHECK (paid_minor > 0),
    PRIMARY KEY (expense_id, member_id)
);
CREATE INDEX idx_expense_payers_member ON expense_payers (member_id);

CREATE TABLE expense_items (
    id              TEXT PRIMARY KEY,
    expense_id      TEXT NOT NULL REFERENCES expenses (id) ON DELETE CASCADE,
    kind            TEXT NOT NULL DEFAULT 'item' CHECK (kind IN ('item', 'tax', 'service', 'tip', 'discount')),
    name            TEXT NOT NULL,
    quantity        TEXT NOT NULL DEFAULT '1',  -- shown to the user only; never used in sums
    amount_minor    INTEGER NOT NULL,      -- line total
    position        INTEGER NOT NULL DEFAULT 0,
    CHECK ((kind = 'discount' AND amount_minor < 0) OR (kind <> 'discount' AND amount_minor >= 0))
);
CREATE INDEX idx_expense_items_expense ON expense_items (expense_id, position);

CREATE TABLE expense_item_people (         -- who had each item, and how many portions
    item_id         TEXT NOT NULL REFERENCES expense_items (id) ON DELETE CASCADE,
    member_id       TEXT NOT NULL,
    portions        INTEGER NOT NULL DEFAULT 1 CHECK (portions > 0),
    PRIMARY KEY (item_id, member_id)
);

CREATE TABLE expense_shares (              -- final result; always adds up to total_minor
    expense_id      TEXT NOT NULL REFERENCES expenses (id) ON DELETE CASCADE,
    member_id       TEXT NOT NULL,
    share_minor     INTEGER NOT NULL CHECK (share_minor >= 0),
    input_value     INTEGER,               -- what was typed: percent x 100, or number of shares
    PRIMARY KEY (expense_id, member_id)
);
CREATE INDEX idx_expense_shares_member ON expense_shares (member_id);

CREATE TABLE settlement_records (
    id              TEXT PRIMARY KEY,
    group_id        TEXT NOT NULL,
    from_member_id  TEXT NOT NULL,
    to_member_id    TEXT NOT NULL,
    amount_minor    INTEGER NOT NULL CHECK (amount_minor > 0),
    currency        TEXT NOT NULL,
    method          TEXT CHECK (method IN ('cash', 'upi', 'bank', 'other')),
    note            TEXT,
    settled_on      TEXT NOT NULL,
    created_by      TEXT NOT NULL,
    created_at      INTEGER NOT NULL,
    updated_at      INTEGER NOT NULL,
    deleted_at      INTEGER,
    CHECK (from_member_id <> to_member_id)
);
CREATE INDEX idx_settlements_group ON settlement_records (group_id, settled_on DESC) WHERE deleted_at IS NULL;

CREATE TABLE expense_comments (
    id              TEXT PRIMARY KEY,
    expense_id      TEXT NOT NULL,
    author_id       TEXT NOT NULL,
    body            TEXT NOT NULL,
    created_at      INTEGER NOT NULL,
    deleted_at      INTEGER
);
CREATE INDEX idx_comments_expense ON expense_comments (expense_id, created_at);

------------------------------------------------------------------------- receipts

CREATE TABLE receipts (
    id                TEXT PRIMARY KEY,
    expense_id        TEXT,
    transaction_id    TEXT,
    local_file        TEXT,                -- encrypted file; null if not on this phone
    file_key          BLOB NOT NULL,       -- each photo has its own key
    sha256            BLOB NOT NULL,
    size_bytes        INTEGER NOT NULL,
    cloud_state       TEXT NOT NULL DEFAULT 'waiting' CHECK (cloud_state IN
                        ('waiting', 'available', 'expired', 'requested')),
    cloud_expires_at  INTEGER,
    backed_up_at      INTEGER,             -- last copy to the user's Google Drive
    created_at        INTEGER NOT NULL,
    deleted_at        INTEGER,
    CHECK ((expense_id IS NULL) <> (transaction_id IS NULL))
);
CREATE INDEX idx_receipts_expense ON receipts (expense_id) WHERE expense_id IS NOT NULL;
CREATE INDEX idx_receipts_transaction ON receipts (transaction_id) WHERE transaction_id IS NOT NULL;

--------------------------------------------------------------- on this phone only

CREATE TABLE drafts (                      -- scanned or shared entries waiting for confirmation
    id              TEXT PRIMARY KEY,
    source          TEXT NOT NULL CHECK (source IN ('bank_message', 'receipt', 'recurring')),
    payload_json    TEXT NOT NULL,         -- detected fields; a message's full text is not kept
    source_hash     TEXT,
    created_at      INTEGER NOT NULL
);

CREATE TABLE merchant_rules (              -- learned category suggestions
    merchant_key    TEXT PRIMARY KEY,
    category_id     TEXT NOT NULL,
    use_count       INTEGER NOT NULL DEFAULT 1,
    updated_at      INTEGER NOT NULL
);

CREATE TABLE notifications (
    id              TEXT PRIMARY KEY,
    type            TEXT NOT NULL CHECK (type IN
                      ('expense', 'comment', 'settlement', 'member', 'conflict',
                       'recurring', 'budget', 'receipt_request', 'system')),
    title           TEXT NOT NULL,
    body            TEXT,
    target_type     TEXT,
    target_id       TEXT,
    created_at      INTEGER NOT NULL,
    read_at         INTEGER
);
CREATE INDEX idx_notifications_created ON notifications (created_at DESC);

CREATE TABLE devices (                     -- this user's signed-in phones
    id              TEXT PRIMARY KEY,
    name            TEXT NOT NULL,
    is_this_device  INTEGER NOT NULL DEFAULT 0 CHECK (is_this_device IN (0, 1)),
    last_seen_at    INTEGER
);

CREATE TABLE space_keys (                  -- encryption keys for the personal space and each group
    space_id        TEXT NOT NULL,
    key_version     INTEGER NOT NULL,
    key_bytes       BLOB NOT NULL,
    PRIMARY KEY (space_id, key_version)
);

CREATE TABLE sync_state (
    space_id        TEXT PRIMARY KEY,
    pulled_seq      INTEGER NOT NULL DEFAULT 0,
    last_synced_at  INTEGER
);

CREATE TABLE record_revisions (            -- last revision seen from the server for each document
    record_id       TEXT PRIMARY KEY,
    space_id        TEXT NOT NULL,
    record_type     TEXT NOT NULL,
    rev             INTEGER NOT NULL
);

CREATE TABLE edit_history (                -- powers the activity list and "restore this version"
    id              TEXT PRIMARY KEY,
    space_id        TEXT NOT NULL,
    record_id       TEXT NOT NULL,
    rev             INTEGER,               -- null for a local edit that lost a conflict
    snapshot_json   TEXT NOT NULL,
    edited_by       TEXT,
    edited_at       INTEGER NOT NULL
);
CREATE INDEX idx_history_record ON edit_history (record_id, edited_at DESC);

CREATE TABLE sync_queue (                  -- local changes waiting to upload
    op_id             TEXT PRIMARY KEY,    -- makes a repeated upload harmless
    space_id          TEXT NOT NULL,
    record_id         TEXT NOT NULL,
    record_type       TEXT NOT NULL,
    base_rev          INTEGER NOT NULL DEFAULT 0,
    state             TEXT NOT NULL DEFAULT 'waiting' CHECK (state IN ('waiting', 'sending', 'failed')),
    attempts          INTEGER NOT NULL DEFAULT 0,
    next_attempt_at   INTEGER NOT NULL DEFAULT 0,
    last_error        TEXT,
    created_at        INTEGER NOT NULL
);
CREATE INDEX idx_sync_queue_next ON sync_queue (state, next_attempt_at);
CREATE UNIQUE INDEX idx_sync_queue_pending ON sync_queue (record_id) WHERE state = 'waiting';

--------------------------------------------------------------- calculated balances

-- What is in each of the user's accounts.
CREATE VIEW account_balances AS
SELECT a.id AS account_id,
       a.currency,
       a.opening_balance_minor
       + COALESCE((SELECT SUM(CASE WHEN t.type IN ('income', 'refund', 'settlement_in')
                                   THEN t.amount_minor ELSE -t.amount_minor END)
                   FROM transactions t
                   WHERE t.account_id = a.id AND t.deleted_at IS NULL), 0)
       + COALESCE((SELECT SUM(t.amount_minor)
                   FROM transactions t
                   WHERE t.to_account_id = a.id AND t.deleted_at IS NULL), 0) AS balance_minor
FROM accounts a
WHERE a.deleted_at IS NULL;

-- Each member's position in a group. Positive = the group owes them. Always sums to zero.
CREATE VIEW group_balances AS
SELECT group_id, member_id, SUM(amount_minor) AS net_minor
FROM (
    SELECT e.group_id, p.member_id, p.paid_minor AS amount_minor
    FROM expense_payers p JOIN expenses e ON e.id = p.expense_id WHERE e.deleted_at IS NULL
    UNION ALL
    SELECT e.group_id, s.member_id, -s.share_minor
    FROM expense_shares s JOIN expenses e ON e.id = s.expense_id WHERE e.deleted_at IS NULL
    UNION ALL
    SELECT group_id, from_member_id, amount_minor FROM settlement_records WHERE deleted_at IS NULL
    UNION ALL
    SELECT group_id, to_member_id, -amount_minor FROM settlement_records WHERE deleted_at IS NULL
)
GROUP BY group_id, member_id;

-- What the user really spent: own expenses, less refunds, plus their share of group bills.
CREATE VIEW my_spending AS
SELECT t.occurred_on AS spent_on, t.category_id, t.currency,
       CASE t.type WHEN 'refund' THEN -t.amount_minor ELSE t.amount_minor END AS amount_minor
FROM transactions t
WHERE t.type IN ('expense', 'refund') AND t.deleted_at IS NULL
UNION ALL
SELECT e.spent_on, e.category_id, e.currency, s.share_minor
FROM expense_shares s
JOIN expenses e       ON e.id = s.expense_id AND e.deleted_at IS NULL
JOIN group_members m  ON m.id = s.member_id
JOIN users u          ON u.id = m.user_id;
