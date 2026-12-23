# 4. Database design

Full SQL: [phone database](sql/local-schema.sql) and [server database](sql/server-schema.sql).

| Schema | Status |
|---|---|
| Phone (SQLite) | **Tested** on SQLite 3.51. See [Test results](#test-results). |
| Server (Postgres) | **Reviewed, not yet run.** There is no Postgres on this PC. It gets tested on a real Supabase project in phase 4. |

## 4.1 Why there are two kinds of money table

| | `transactions` | `expenses` |
|---|---|---|
| Answers | What left or entered **my** accounts? | What did **the group** buy, and who had what? |
| Who sees it | Only you | The whole group |

**Example:** you pay ₹840 for dinner and your share is ₹367.50.
- `expenses` holds the ₹840 bill and everyone's shares.
- `transactions` holds a `group_payment` of ₹840 from your bank.
- Your bank falls by ₹840. Your spending rises by ₹367.50. You are owed ₹472.50.

Without this separation, group bills would be counted twice.

## 4.2 Diagram

```mermaid
erDiagram
    USERS ||--o{ GROUP_MEMBERS : "is"
    GROUPS ||--o{ GROUP_MEMBERS : has
    GROUPS ||--o{ EXPENSES : has
    GROUPS ||--o{ SETTLEMENT_RECORDS : has
    EXPENSES ||--|{ EXPENSE_PAYERS : "paid by"
    EXPENSES ||--o{ EXPENSE_ITEMS : contains
    EXPENSES ||--|{ EXPENSE_SHARES : "split into"
    EXPENSES ||--o{ EXPENSE_COMMENTS : has
    EXPENSES ||--o{ RECEIPTS : has
    EXPENSE_ITEMS ||--o{ EXPENSE_ITEM_PEOPLE : "shared by"
    GROUP_MEMBERS ||--o{ EXPENSE_SHARES : owes
    GROUP_MEMBERS ||--o{ EXPENSE_PAYERS : pays
    GROUP_MEMBERS ||--o{ EXPENSE_ITEM_PEOPLE : had
    ACCOUNTS ||--o{ TRANSACTIONS : "moves money"
    CATEGORIES ||--o{ TRANSACTIONS : groups
    CATEGORIES ||--o{ BUDGETS : "limited by"
    TRANSACTIONS ||--o{ TRANSACTION_TAGS : has
    TAGS ||--o{ TRANSACTION_TAGS : labels
    TRANSACTIONS ||--o{ RECEIPTS : has
    RECURRING_RULES ||--o{ TRANSACTIONS : creates
    EXPENSES |o--o{ TRANSACTIONS : "group payment"
    SETTLEMENT_RECORDS |o--o{ TRANSACTIONS : "settled from"
```

## 4.3 Tables

### The 13 you asked for

| Requested | Phone table | Server side |
|---|---|---|
| Users | `users` | `auth.users`, `account_keys` |
| Groups | `groups` | `spaces` |
| GroupMembers | `group_members` (includes guests) | `space_members` |
| Expenses | `expenses` | `record_versions`, encrypted |
| ExpenseItems | `expense_items` | inside the expense document |
| ExpenseShares | `expense_shares` | inside the expense document |
| Receipts | `receipts` | `attachments` and file storage |
| Categories | `categories` | `record_versions`, encrypted |
| Transactions | `transactions` | `record_versions`, encrypted |
| SettlementRecords | `settlement_records` | `record_versions`, encrypted |
| Notifications | `notifications` | not stored; push has no content |
| Devices | `devices` | `devices` |
| SyncQueue | `sync_queue` | not needed |

### Added, because the features need them

| Table | Purpose |
|---|---|
| `expense_payers` | More than one person can pay a bill |
| `expense_item_people` | Who had each item |
| `expense_comments` | Comments |
| `accounts`, `budgets`, `recurring_rules`, `tags`, `transaction_tags` | Personal money features |
| `drafts` | Scanned receipts and bank messages awaiting confirmation |
| `merchant_rules` | Category suggestions learned on this phone |
| `space_keys`, `sync_state`, `record_revisions`, `edit_history` | Encryption, sync and "restore this version" |

Balances are three **views** calculated from the entries: `account_balances`, `group_balances` and `my_spending`.

## 4.4 Design decisions

| Decision | Reason |
|---|---|
| IDs created on the phone | Entries can be made offline without clashing |
| Whole paise | Decimals cause rounding errors |
| Shares stored as a final result | Every phone shows the same number, even on different app versions |
| Links between documents are not enforced | A comment can arrive before its expense during sync. Enforcing the link would make sync fail. |
| No uniqueness rules on synced tables | Two offline phones may create the same tag. The ID is calculated from the name, so the copies merge. |
| Dates stored as local dates | An expense at 11 pm must not move to the next day or month |
| Group expenses use built-in categories only | Custom categories exist only on their owner's phone |

**Note for the build.** Room cannot describe `CHECK` rules or partial indexes in its annotations. The domain layer enforces the same rules with tests, and partial indexes become ordinary ones. The SQL file remains the reference.

## 4.5 Size

| Data | Size | For |
|---|---|---|
| Personal entry on the phone | about 240 bytes with indexes (measured) | 10,000 entries = about 2.4 MB |
| Encrypted record on the server | about 1.5 KB (estimate) | 1,200 a year = about 2 MB |
| Receipt photo | about 200 KB (estimate) | 120 a year = about 24 MB |

Measured without SQLCipher, which adds a small overhead.

## 4.6 What is built so far

| Version | Tables | Added in |
|---|---|---|
| 1 | `categories` | Phase 0 |
| 2 | `accounts`, `transactions` | Phase 1, step 1 |
| 3 | `tags`, `transaction_tags` | Phase 1, step 2 |
| 4 | `recurring_rules`, `budgets` | Phase 1, step 3 |
| 5 | `sync_records`, `sync_space` | Phase 4, step 1 |
| 6 | `shared_groups`, `group_members`, `expenses`, `settlements` | Phase 5, step 1 |
| 7 | `activities`, `sync_spaces` (was `sync_space`) | Phase 5, step 3 |
| 8 | `group_members.public_key` | Phase 5, step 5 |
| 9 | Columns for group kinds, roles and owners | Version 2 of the app (0.10.0) |
| 10 | `loan_moves` | Borrow & Lend (0.11.0) |

**Money borrowed and lent** is one table: a row for each loan, and a row for each time some of it came back, linked by `loan_id`. Returns are rows of their own so that two phones can each record one offline. They are not in `transactions`: the balance calculation reads both tables. Which way a return went follows from its loan.

**Groups the user left** keep their row in `sync_spaces` with the kind `left`, so they stay on the phone as they were and are never uploaded again as if they were new. The row's `key_bytes` holds every key the group ever had, 32 bytes each, oldest first.

**Changed while building groups.** Who paid and who owes what is stored inside the expense as one piece of text, and not in separate tables. It travels as one document anyway, and this way the parts can never drift from the total. Group balances are worked out in the domain layer.

The other tables are added when the feature that needs them is built.

## 4.7 Changing the database later

- Every change to the phone database ships with a tested upgrade step. "Delete and recreate" is never used.
- Each encrypted document carries a format number. Older apps that meet a newer format ask the user to update and leave that document alone, so they cannot overwrite new fields.
- Server changes are numbered files in `backend/supabase/migrations`. `backend/supabase/checks/live_check.sql` shows whether the real server follows its rules.

## Test results

Run against [local-schema.sql](sql/local-schema.sql) with Node's built-in SQLite:

| Check | Result |
|---|---|
| Pizza, Coke and Fries example, with and without GST | Correct |
| 20,000 random item bills with tax and discounts | All add up exactly; no negative shares |
| Leftover paisa over 3,000 three-way splits | Spread 1,033 / 940 / 1,027 |
| Group balances add to zero, before and after a settlement | Correct |
| Account balances with group payment, refund, transfer, settlement | Correct |
| Spending counts only your share and ignores settlements | Correct |
| Invalid entries (negative amount, transfer with no destination, share without an expense) | Rejected |
| Monthly category totals over 10,000 entries | 1 ms on this PC; a phone will be slower |

These checks become automated tests in the app.
