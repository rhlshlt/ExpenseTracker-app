# 6. Roadmap

## Changes from the order in the brief

| Change | Reason |
|---|---|
| Encryption and sync move before groups | Groups cannot work without sync. Adding encryption last would mean converting everyone's data. |
| The encrypted phone database comes first | It is far easier to start encrypted than to convert later |
| Sign-in moves after personal expenses | Personal tracking works without an account, so you can start using the app sooner |
| SMS becomes "share or paste" | Android blocks side-loaded apps that ask for SMS access |
| Barcode scanning and the Play Store move after version 1 | Neither is needed by a small private group |

```mermaid
flowchart LR
    P0["0 Foundation"] --> P1["1 Personal money"]
    P1 --> P2["2 Dashboard"]
    P1 --> P3["3 Sign-in and app lock"]
    P3 --> P4["4 Encrypted sync"]
    P4 --> P5["5 Groups"]
    P5 --> P6["6 Receipts"]
    P1 --> P7["7 Bank messages"]
    P2 --> P8["8 Release to your group"]
    P6 --> P8
    P7 --> P8
    P8 --> P9["9 Barcode"]
    P8 --> P10["10 Play Store, optional"]
```

**Size:** S = small, M = medium, L = large, XL = largest. Sizes compare phases with each other; they are not time estimates.

---

### Phase 0: Foundation — M
**Goal:** an empty app that builds on GitHub and opens on your phone.
- Project setup, modules, automated builds, code checks
- Theme, light and dark, English and Hindi, money formatting
- Encrypted database with its key in Android Keystore
- Navigation with the four tabs

**Needs:** GitHub repository, phone with USB debugging.
**Done when:** a push to GitHub produces an app that installs on your phone, and the database file cannot be read without its key.

### Phase 1: Personal money — L
**Goal:** useful every day for one person, offline.
- Accounts, expenses, income, refunds, transfers
- Categories, tags, search, filters
- Recurring entries, budgets, delete with undo

**Needs:** phase 0.
**Done when:** you can use it for a week in place of your current method, and balances match your own records.

### Phase 2: Dashboard and analytics — M
**Goal:** answer "where does my money go?" at a glance.
- Daily, weekly and monthly spending; category breakdown; income against expense
- Planned against actual, upcoming recurring entries, widget

**Needs:** phase 1.
**Done when:** totals match the entry list exactly, and the dashboard stays quick with 10,000 entries.

### Phase 3: Sign-in and app lock — M
**Goal:** protect the app and prepare for sharing.
- Fingerprint or face lock with PIN fallback
- Google sign-in, account key, recovery code
- Account deletion

**Needs:** phase 1, a free Supabase project, Google sign-in setup.
**Done when:** the recovery code restores the account key on a freshly installed app.

### Phase 4: Encrypted sync and backup — XL
**Goal:** your data on a new phone, unreadable by the server.
- Server database and access rules, with tests that try to break them
- Limit on stored data
- Upload queue, download, conflicts (history and the request limit moved to phase 5, step 3)
- Google Drive backup, CSV, PDF and file export

**Needs:** phase 3.
**Done when:** these pass: restore on a second phone; both phones edit offline and agree afterwards; the app is killed mid-sync with nothing lost; a signed-in stranger can read nothing.
**Main risk:** the hardest phase. It gets the most testing.

### Phase 5: Groups — XL
**Goal:** the main feature. Steps and choices: [10-groups-plan.md](10-groups-plan.md).
- Groups, guests, invite link and QR code
- All split types, item splitting, several payers
- Balances, fewest payments, settle up, comments, activity, notifications
- Removing members and changing the group key

**Needs:** phase 4, Firebase for push.
**Done when:** three real people share expenses for two weeks and every phone shows the same balances.

### Phase 6: Receipts and OCR — L
**Goal:** photo to split bill with little typing.
- Camera, shrinking, encryption, upload, 90-day clean-up
- Reading totals, dates and items, with a review screen
- Assign items from the receipt

**Needs:** phase 5. Collect 30 or more real receipts for testing.
**Done when:** the total and date are right on at least 85% of those receipts. Item accuracy is measured and reported, not promised.

### Phase 7: Bank messages — M
**Goal:** add a bank SMS in two taps.
- Share, text selection and paste
- Detection for your group's banks, duplicate warning, one-time passwords ignored

**Needs:** phase 1. Sample messages with personal details removed.
**Done when:** common messages from your group's banks are read correctly, and nothing saves without confirmation.

### Phase 8: Release to your group — M
**Goal:** version 1 on everyone's phone.
- Security checklist, accessibility pass, slow-phone test
- Signing key and its offline copy, free developer account, install guide

**Needs:** phases 1 to 7.
**Done when:** everyone in the group has it installed and can receive an update.

### Phase 9: Barcode scanning — S
Product name and category from a free product database. Price from what you last paid.

### Phase 10: Play Store — M, optional
Registration fee, privacy policy, data safety form, and a closed test with [12 testers for 14 days](https://support.google.com/googleplay/android-developer/answer/14151465) for newer personal accounts. Automatic SMS detection could be requested here.

---

## How each phase ends

1. Tests pass on GitHub.
2. You try it on your phone.
3. You approve before the next phase starts.

## Risks

| Risk | Plan |
|---|---|
| Sync bugs damage data | Full history, weekly backup, random offline-edit tests |
| Someone loses phone and recovery code | Clear warning at setup; reminder to check the code is saved |
| Supabase pauses or changes its free plan | App works offline; phones hold full data; standard Postgres can move elsewhere |
| OCR is poor on thermal-paper bills | Quick manual item entry designed first; OCR only speeds it up |
| Google tightens installing outside the Play Store | Free limited distribution account; Play Store as fallback |
| Slow feedback without local builds | Group changes; add command-line SDK on D: if needed |
