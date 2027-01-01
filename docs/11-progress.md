# 11. Progress: what is done and what is left

**As of 31 December 2026, HisaabSaathi 0.13.1 is on the Play Store (internal testing) and on the website (called EvenUp before).** Update this page whenever a step is finished. The plan behind it is in the [roadmap](06-roadmap.md) and the [groups plan](10-groups-plan.md).

## 11.1 At a glance

| Phase | Status |
|---|---|
| 0. Foundation | Done |
| 1. Personal money | Done |
| 2. Dashboard and analytics | Done |
| 3. Sign-in and app lock | Done |
| 4. Encrypted sync and backup | Built. Sync is in use; Drive backup and export are being tried out |
| 5. Groups | Steps 1 to 6 of 7 built and tried with two accounts. Next: friends |
| 6. Receipts and OCR | Postponed; to be decided at the end. There is a [plan](12-receipts-plan.md) |
| 7. Bank messages | In progress: sharing works on the phone; noticing messages by itself is built, to be tried on the phone |
| 8. Release to your group | Started: EvenUp 0.9.2 is public on the install page; friends not yet invited |
| 9. Barcode scanning | Not started, after version 1 |
| 10. Play Store | Internal testing for the family is live since 25 December 2026; a public release is optional |

## 11.2 Done

**Foundation**
- GitHub builds and tests every push; the latest test app is on the `dev-build` release page
- Encrypted database on the phone, light and dark theme, English and Hindi
- A check for passwords and keys before each commit, and another on GitHub after each push

**Personal money**
- Accounts, expenses, income, refunds and transfers
- Categories (built-in and your own), tags, search and filters
- Recurring entries with reminders, delete with undo
- Budgets with a warning in the app and a notification at 80% and when exceeded (both tried on the phone on 19 December 2026)

**Dashboard and analytics**
- Spending by period, charts by category, income against expense
- Home screen widget

**Sign-in and app lock**
- PIN and fingerprint lock
- Google sign-in, recovery code, account deletion

**Sync and backup**
- Entries sync between phones, encrypted before they leave
- Weekly Google Drive backup, password-protected backup files, CSV and PDF export

**Groups**

| Step | Built | Status |
|---|---|---|
| 1. Groups on one phone | Guests, several payers, split equally, by amount, percentage or shares, settle up | In use |
| 2. Split by item | Bill items, with tax, tip and discount shared fairly | In use |
| 3. Group sync | Server rules, activity list, history, both versions kept when two people edit at once | In use |
| 4. Invites | Link and QR code, public join page, linking a guest to their account | In use |
| 5. Leaving and removing | A new group key for those who remain | In use |
| 6. Comments and notifications | Comments, push messages, the server's sending function | In use; notifications work between two accounts on one phone |

**Release (EvenUp, from 0.12.0 HisaabSaathi)**

| Version | Date | What changed | Status |
|---|---|---|---|
| 0.9.0 | 19 December 2026 | First signed EvenUp build, final app ID, Firebase and Google sign-in | Installed on the phone; sign-in, recovery code and sync work |
| 0.9.1 | 19 December 2026 | Recovery code can be typed with or without spaces and dashes, shown in groups of 4 with a character counter | Installed over 0.9.0, all data kept; also installed from the install page |
| 0.9.2 | 20 December 2026 | Notice in the app when a newer version is on the website (checked at most once a day) | Installed over Wi-Fi; opens and works |
| 0.10.0 | 22 December 2026 | Version 2: who may change what, personal invitations, tracking groups, choosing where an expense goes, adding a phone from a phone, group reports and summary, analytics by personal and groups | Installed over 0.9.2 by USB; all data kept |
| 0.10.1 | 22 December 2026 | A ready-made UPI account next to Cash, and UPI as a kind of account | Installed over 0.10.0 by USB; data kept, UPI in "Paid from" |
| 0.10.2 | 22 December 2026 | The key in Google Drive: the Google account is enough, the recovery code optional | Installed over 0.10.1 on the tablet; works |
| 0.10.3 | 22 December 2026 | Choose who an expense is for, faster and reordered entry page, new split starts with only the user, comments arrive reliably | Installed over 0.10.1 on the phone; the user confirmed the data |
| 0.10.4 | 23 December 2026 | A new Home, a clearer Analytics page also for one group, a choice of theme, an easier start for new users | Installed over 0.10.3 on the phone; the user confirmed the data. The tablet still to update from 0.10.2 |
| 0.10.5 | 23 December 2026 | Records from other phones are checked before saving, remove people and leave a group on the People page, no group notifications after signing out | Installed over 0.10.4 on the phone; the user confirmed the data |
| 0.11.0 | 23 December 2026 | Borrow & Lend: money borrowed from or lent to one person, with part returns and reminders | Installed over 0.10.5 on the phone; the user confirmed the data. The tablet still to update from 0.10.2 |
| 0.11.1 | 25 December 2026 | Limited places for sync, with places kept for invited people, and clear messages when sync is full | Installed over 0.11.0 on the phone; the user confirmed the data. The tablet still to update |
| 0.12.0 | 25 December 2026 | New name HisaabSaathi, and a separate Play Store file that can notice bank messages | Installed over 0.11.1 on the phone; the user confirmed the data. The tablet still to update |
| 0.12.1 | 25 December 2026 | The Play file has a higher number than the website file. Nothing new for users, so the website stays on 0.12.0 | In internal testing on the Play Store. Installed on the phone as an update of the website version; checks of data, sync and a real bank message still open |
| 0.13.0 | 31 December 2026 | App lock can use the phone's own lock: fingerprint, face, PIN, pattern or password | Updated from the Play Store on the phone; the user confirmed the data. The website file passed the checks on GitHub, but is not yet tried on a device. The tablet still to update |
| 0.13.1 | 31 December 2026 | Editing a group keeps people who join meanwhile, help for a forgotten PIN mentions the face. Server update `0013` | Updated from the Play Store on the phone; the user confirmed the data. The website file passed the checks on GitHub, but is not yet tried on a device. The tablet still to update |
| 0.13.2 | 1 January 2027 | A payment from a bank message can go to a group or to Borrow / Lend | Updated from the Play Store on the phone; the user confirmed the data. The website file passed the checks on GitHub, but is not yet tried on a device. The tablet still to update |

- Each release is built and signed on GitHub, then attached as `HisaabSaathi.apk` (`EvenUp.apk` before 0.12.0) to the public website repository. The steps are in the [release plan](13-release-plan.md)
- Install page in English and Hindi: https://rhlshlt.github.io/install/ (tried on the phone, the download matched the published file)
- `version.txt` on the website says 0.13.2; it is changed only after the new file is public
- Invitation links are verified for EvenUp and the test app

**Server and security**
- Supabase has migrations 0001 to 0007. 0007 makes the storage limit count each record's row as well
- The read-only live check passes all 8 checks
- Without signing in, the server refuses all 7 tables and 6 functions; only Google sign-in is turned on
- No known vulnerabilities in the 298 libraries (OSV), and the app writes no logs
- The [security checklist](08-security.md) is done except for the offline copy of the signing key

**Also done:** the public website with the privacy policy (in force from 20 December 2026), and the Google project is published.

## 11.3 Left

### Step 6: tested with two accounts on one phone, EvenUp and the test app (20 December 2026)
- [x] Sending key, setup file and sending function set up on the server
- [x] App installed on the test phone, which has registered with the server for push messages
- [ ] A second person with their own account in a shared group
- [x] Notifications allowed on the test phone
- [x] A change by the second person shows a notification in the other app, in both directions, and the balances match
- [ ] The same on two different phones, with the app closed
- [ ] The lock screen shows only "group changed", without names or amounts
- [ ] With the app lock on, the notification never shows details

### Phase 7: bank messages
- [x] Written: reading three banks' messages: credit card, card by UPI, and account payments
- [x] Written: share menu, selected-text menu and paste, the last digits of an account, a warning for a message added before, one-time passwords ignored
- [x] Tests pass on GitHub (build 53)
- [x] Sharing tried on the phone with real messages
- [ ] More samples (**you**): money received, refund, cash withdrawal, card bill payment, payment from a bank account by UPI
- [x] Written: noticing new bank messages by themselves, through Android's notification access. Off by default, new messages only, only from the messages app, and always asking before anything is saved
- [x] Noticing messages: tests pass on GitHub (build 54)
- [x] Card messages without digits, date or payment number are noticed too, if they warn like a bank ("Not you?"). The form then asks which account it was. Found 23 December 2026 with two real payments that were skipped (branch `fix/payments-without-digits`)
- [x] UPI AutoPay messages, which give the digits right after the bank's name (branch `fix/autopay-messages`)
- [ ] Messages without digits and AutoPay: checks on GitHub passed; in the test app since build 1074, still to be seen with a real payment
- [ ] Noticing messages: tried on the phone with the app closed
- [x] Written: a payment from a bank message can go to a group or to Borrow / Lend, like any new entry (branch `feature/group-from-message`). The amount, name, date and account go along. Groups are not offered for money that came in
- [x] The same: checks passed on GitHub, and the user confirmed it in the test app (build 115) on 1 January 2027
- [x] Released as 0.13.2: tag `v0.13.2` on `ae9e2f2`, website file 2030 and Play file 2031, public download checked, `version.txt` published
- [x] The install page offers the Play Store first and explains why; the direct download is the second choice
- [x] Written: the downloaded app says in Settings that noticing bank messages needs the Play Store version, and opens the install page (branch `feature/play-store-reminder`)
- [ ] The same: checks on GitHub, and tried in the downloaded app. The test app can notice messages, so it does not show this
- [x] Decided on 25 December 2026: the Play Store version gets it, the website version does not ([v2/22](v2/22-play-internal-testing.md)). In India, Play Protect [can refuse to install](https://developers.google.com/android/play-protect/warning-dev-guidance) an app that declares this access when it comes from a browser, chat or file manager. It is declared in `app/src/messages/AndroidManifest.xml`, used by the test and Play versions. The privacy policy must describe it before the first upload

### Next: step 7, trial with friends
- [x] Name: EvenUp up to 0.11.1. From 0.12.0 it is HisaabSaathi, chosen on 25 December 2026 because other products are called EvenUp. The ID, signing key, data and links stay the same. The owner still has to change the name on the Google sign-in screen
- [x] Final app ID and signing key
- [ ] A copy of the key that is not on this PC (**you**)
- [x] First signed build on GitHub
- [x] Firebase set up for the final app ID
- [x] Google sign-in set up for the final app ID, and tried on the phone
- [x] An update over an older version keeps all data (0.9.0 to 0.9.1)
- [x] Website with an install page in English and Hindi, tried on the phone
- [x] Invitation links open the final app
- [x] Security checklist, except for the copy of the key
- [x] Notice about newer versions, released in 0.9.2. The first one will appear with 0.9.3
- [ ] Two friends (**you**)
- [ ] Two weeks of use, with the same balances on all three phones

### Version 2 (0.10.0)
Plan: [V2 documents](v2/00-proposed-scope.md), scope and decisions approved 21 December 2026. Phases are in the [roadmap](v2/09-implementation-roadmap.md).

**Phase 0 baseline** (branch `feat/v2-baseline`)
- [x] Last code build of `main` passed (`b78ad64`; later commits only changed documents)
- [x] Tests before V2: 300 unit and screen tests in 35 files, 20 device tests, 6 server test files
- [x] A device test that opens a version 8 database as 0.9.2 makes it, with a group, a guest, an expense, a settlement, history and sync position. The upgrade to version 9 in phase 1 starts from it.
- [x] Device tests pass on GitHub with the new test: 21 of 21 on the emulator (build passed too)
- [ ] A Drive backup on your phone before phase 1 is installed (**you**)

| Phase | Status |
|---|---|
| 0. Baseline | Done (merged 21 December 2026) |
| 1. Data model and permissions | Done (21 December 2026) |
| 2. Members and invitations | Done (21 December 2026) |
| 3. Group modes | Done (21 December 2026); fixes from the phone test on `fix/v2-feedback` |
| 4. New Entry selector | Done (21 December 2026) |
| 5. Recovery | Done (21 December 2026); adding a phone end to end waits for a second phone |
| 6. Reports | Done (22 December 2026); sorting by amount left out (P2) |
| 7. Analytics | Done (22 December 2026) |
| 8. Quality | Done (22 December 2026) |
| 9. Release 0.10.0 | Done (22 December 2026) |

**Phase 1: data model and permissions** (branch `feat/v2-permissions`)
- [x] Server `0008_owners.sql`: owners of each group record, refusals, admin-only group settings, `set_owners`, `records_without_owners`, `set_role`, role in `my_spaces`. Undo file in `backend/supabase/rollback/`, which the server tests run too
- [x] Server tests: `owners_test.sql`
- [x] App: group mode, who added each expense and settlement, the ownership rule, admin flag
- [x] Phone database version 9, sync format 3
- [x] Sync sends owners; a refused change goes back to the server's version and stays in the history; an admin's phone fills in owners of older records from the history
- [x] Read-only view of expenses and payments the user doesn't own, "Added by", admin-only group settings (anyone can still add people)
- [x] Tests: domain rule, three-phone owner tests, repository, upgrade from 0.9.2, two screen tests
- [x] Build, device tests and server tests pass on GitHub (commit `4835ee4`; device tests 21 of 21, including the upgrade from 0.9.2)
- [x] Database description `9.json` committed
- [x] `0008` run on Supabase on 21 December 2026; live check: all 8 OK
- [x] Tried on the phone on 21 December 2026: the test app (build 70) joined a group made in EvenUp 0.9.2 by link, and an expense EvenUp added opens read-only there

**Phase 2: members and invitations** (branch `feat/v2-members`)
- [x] Server `0009_invites.sql`: personal invitations (one use; a new one stops the older one), stop one link, list of open invitations for admins. Undo file in `backend/supabase/rollback/`
- [x] Who a personal link is for travels in the locked part of the link; the server only keeps the member's random ID
- [x] People screen: everyone with what they are (admin, uses the app, invited, added by name, left), invite a guest, make or remove admins, open invitations with Stop
- [x] Joining with a personal link: "Join Goa trip as Priya?", no choosing a name
- [x] Send an invitation by email through the user's own email app (no cost)
- [x] History: joined, left, removed, made admin, removed as admin
- [x] Names from the user's other groups offered when adding people
- [x] "Suggest a change" on expenses the user doesn't own starts a comment
- [x] When a guest who paid joins, the phone of whoever added the expense makes them an owner
- [x] Tests: four three-phone tests, server tests, three screen tests
- [x] Build, device tests and server tests pass on GitHub (build `25b8b1e`; server and device tests `382ca11`, unchanged since)
- [x] `0009` run on Supabase on 21 December 2026; live check: all 8 OK
- [x] Tried on the phone. First try (21 December 2026): the People screen said "The server refused". Cause: `open_invites` and `records_without_owners` were marked STABLE, and Supabase runs those read-only, but they count calls, which writes. Fixed in `0010_read_write.sql`, with a server test that catches it. `0010` run on Supabase on 21 December 2026; the People screen then opened fine. A personal invitation made in the test app (build 74) was opened in EvenUp 0.9.2, and the guest joined

**Phase 3: group modes** (branch `feat/v2-group-modes`)
- [x] A new group must say what it is for: "Track group spending" or "Split expenses and settle up". Existing groups split, as before
- [x] Tracking groups: no split in the expense form (each payer's share is what they paid), "Spent together" and what each person paid instead of debts, no Settle up or Fewest payments, "Spent ₹…" in the list
- [x] What you paid in a tracking group counts as your spending (D-6)
- [x] Admins may switch: tracking to split at any time; split to tracking only when everyone is settled. Expenses already added stay as they are, and the history says who switched
- [x] Tracking groups use sync format 3, so older apps can't save over them
- [x] Tests: domain rules, repository, sync between two phones, three screen tests
- [x] Build and device tests pass on GitHub (`c76180b`)
- [x] Tried on the phone (build 78): a tracking group with an expense, in the test app
- [x] Found on the phone: EvenUp 0.9.2 joined a tracking group it cannot read, showed blank screens, and stopped syncing personal entries. Worked around by switching the group to splitting. Fixed for the new version (branch `fix/v2-feedback`):
  - "Who are you?" and the group screen say the group is not on this phone yet, and why, instead of staying empty
  - a group that needs a newer app no longer holds up the user's own entries
  - a name typed in, or already in the group, is not suggested again, so the same person is not added twice

**Phase 4: New Entry selector** (branch `feat/v2-new-entry`)
- [x] "For": Personal, then the user's groups, on New Entry and on a group's expense form. Four groups show as chips, the rest under "More"
- [x] New Entry starts at Personal; "Add expense" in a group starts at that group
- [x] Choosing another destination keeps the amount and the note or title; if something was typed, the app asks first and says what stays behind (tags and account stay personal; who paid and the split stay in the group)
- [x] The group form's button says where it saves: "Save to Goa trip"
- [x] "Added by" on expenses (done in phase 1)
- [x] Tests: two screen tests
- [x] Build passes on GitHub (`c5cbb08`)
- [x] Tried on the phone (build 1006): the selector, moving what was typed, "Save to …", and switching back to Personal

**Phase 5: recovery** (branch `feat/v2-recovery`)
- [x] Signing out keeps the key on the phone, so signing in again needs no recovery code. "Sign out and remove the key from this phone" removes it, after a warning
- [x] Add a phone from a phone: the new phone shows a QR code with a one-time public key; the old phone (Settings, Account, Add a phone) scans it and, after asking, sends the account key locked to it. The server only passes it on: same Google account only, once, within 10 minutes
- [x] Server `0011_key_transfers.sql` with tests and an undo file
- [x] "Save to Google Password Manager" next to a new recovery code
- [x] The QR drawing moved to the shared UI module (also used for invitations)
- [x] Tests: the code and the locked key, three screen tests, server tests
- [x] Build, device and server tests pass on GitHub (`8158953`). The tests caught a clash: the new "Remove" button shared its text name with "Remove account" in another module, and would have said that on a phone
- [x] `0011` run on Supabase on 21 December 2026; live check: all 8 OK
- [x] Tried on the phone (build 1011): signing out and in again no longer asks for the recovery code; the new account screen shows Add a phone and the separate "remove the key" choice
- [ ] Adding a phone from a phone, end to end: needs a second install of the same app, so later with a second phone

**Phase 6: reports** (branch `feat/v2-reports`)
- [x] Entries: "Show" all, only personal, or the user's part of one group, with a way to that group's report
- [x] Date presets: today, yesterday, this week, last week (the week starts as the phone's language says), next to this month, last month, this year and a range
- [x] Group report ("Report and export" on a group): full amounts, filters for dates, category, who added, who paid and who had a part; total, what each person paid and their share kept apart, totals by category
- [x] Group report saved as CSV or PDF
- [ ] Sorting by amount (P2): not done; the list stays newest first
- [x] Tests: group filters, totals and table; the personal/group filter; a screen test of the report
- [x] Build passes on GitHub (`2b8b76c`)
- [x] Tried on the phone (build 1014): the Show filter, the new date presets, the group report with filters, and saving it

**Phase 7: analytics** (branch `feat/v2-analytics`)
- [x] The group report becomes "Summary and report": spending by month for the last six months, the largest expenses, who added the most
- [x] Tapping a person shows only what they paid; tapping a category shows only it (tap again for everything)
- [x] Personal analytics: All, Personal or Groups, carried on to the list when a figure is tapped
- [x] Tests: monthly totals, largest and most active; two screen tests
- [x] Build passes on GitHub (`102eb55`, first try)
- [x] Tried on the phone (build 1016): the group summary with tap-to-filter, and the analytics switch

**Phase 8: quality** (branch `feat/v2-quality`)
- [x] Security review of server steps 0008 to 0011 and the app changes: [08-security §8.6](08-security.md)
- [x] "Library check" workflow: every library of the released app compared with osv.dev
- [x] Every English text has a Hindi one; one text that was worded two ways in Hindi made the same. The Hindi was written without a native reviewer
- [x] Accessibility: buttons on the People screen name the person for screen readers; summary rows are 48 dp high
- [x] Speed: 5,000 expenses worked out in under a second (`SpeedTest`)
- [x] Test map of every planned scenario: [v2/11-test-coverage](v2/11-test-coverage.md); declining a personal invitation now has a test
- [x] Build, library check (341 libraries, no known vulnerabilities) and secrets check pass on GitHub (`a568d74`, first try)

**Known issues for 0.10.0**
- Any member can change member records (names, and a key used for new group keys). See 08-security §8.6
- Adding a phone from a phone has not been tried on two phones
- EvenUp 0.9.x cannot read groups that only record spending; everyone in such a group needs 0.10.0
- Records that 0.9.x apps save stay open to all members
- Sorting reports by amount is not done
- Backup through Android's device backup (Block Store) is not done (planned for later)
- The signing key's offline copy (**you**)

**Phase 9: release 0.10.0** (branch `release/0.10.0`)
- [x] Release notes in English and Hindi: [v2/12-release-notes-0.10.0](v2/12-release-notes-0.10.0.md)
- [x] Install pages: back up first, and everyone in a group updates
- [x] Privacy policy: the server also sees admins and who may change each record; adding a phone passes the key through the server, locked, for at most 10 minutes
- [x] Tag `v0.10.0` on `56902d9`; the Release workflow built and checked the signed app (release key, package name, not a test build): `EvenUp-0.10.0.apk`, 27.3 MB, versionCode 1001
- [x] `EvenUp.apk` attached to release `v0.10.0` of the website repository with the notes; the public "latest" download is the same file (SHA-256 checked)
- [x] Installed over 0.9.2 on the phone by USB (22 December 2026): installs as an update, opens without a crash, and entries, groups and balances are unchanged
- [x] Website published (commit `7697d2f`): install pages, privacy policy, `version.txt` = 0.10.0, all checked live. 0.9.x apps show the update notice within a day (the notice itself was tried with 0.9.2 earlier)

**After 0.10.0: UPI accounts** (branch `feat/upi-account`, for 0.10.1)
- [x] UPI is a kind of account next to Cash, Bank, Wallet and Credit card, with its own icon, so "Paid from" can show UPI, Cash and Bank
- [x] Older apps: a UPI account travels as sync format 4, so 0.10.0 pauses personal sync and asks for the update instead of misreading it. An unknown kind from a newer app shows as a bank account
- [x] No database change (the kind is already stored as a word)
- [x] Tests: saving a UPI account, its sync format, an unknown kind, paying from it on the screen
- [x] Build, device tests and secrets check pass on GitHub (`aef2dec`, first try)
- [x] Tried on the phone (build 1025): a UPI account can be added. Feedback: UPI should be ready-made like Cash
- [x] A ready-made "UPI" account, like Cash: added once to new and existing users, right after Cash. Removing it keeps it removed. Same ID on every phone, so a second phone does not get two (branch `feat/upi-ready-made`)
- [x] Build, device tests and secrets check pass on GitHub (`00a7889`, first try)
- [x] Tried on the phone (build 1027, 22 December 2026): "Paid from" shows Cash and UPI straight away
- [x] Release notes: [v2/13-release-notes-0.10.1](v2/13-release-notes-0.10.1.md)
- [x] Released as 0.10.1: tag `v0.10.1` on `5df1944`, signed (versionCode 1002), `EvenUp.apk` on the website (download checked), installed over 0.10.0 with data kept, `version.txt` = 0.10.1 (website commit `60dfdb4`)
- Known: a backup containing a UPI account cannot be opened by 0.10.0; update first. Because every user now has a UPI account, a phone still on 0.10.0 that shares the account pauses personal sync until it is updated

**After 0.10.1: the key in Google Drive** (branch `feat/key-in-drive`, for 0.10.2)
- [x] Decided 22 December 2026: the Google account is enough, the recovery code optional ([v2/14](v2/14-key-in-google-drive.md), [08-security §8.7](08-security.md)). No server change, no cost
- [x] New users: "Keep my key in Google Drive" first, "Use a recovery code instead" below
- [x] New phones: unlock with Google Drive by themselves when Google allows it; otherwise a button, then the other phone or the code
- [x] Existing users: a card to stop needing the code; Settings can switch back to a code
- [x] The key file is left out of Drive backups; deleting the account deletes it
- [x] Privacy policy (not published yet), join and backup texts
- [x] Tests: the hidden code for one account only, it opens the server's key and the old code doesn't, damaged or missing files; four screen tests
- [x] Build, device tests and secrets check pass on GitHub (`2ce8d6c`; the first push had an unescaped apostrophe in one text, and Maven Central briefly refused the device tests)
- [x] Tried on the phone and the tablet (test app build 1034, 22 December 2026): the phone moved from its recovery code to Drive; the tablet, signed in with the same account, opened with Google Drive and no code
- [x] Release notes: [v2/15-release-notes-0.10.2](v2/15-release-notes-0.10.2.md)
- [x] Released as 0.10.2: tag `v0.10.2` on `f58e4e6`, signed (versionCode 1003), `EvenUp.apk` on the website (download checked), installed over 0.10.1 on the tablet, privacy policy and `version.txt` = 0.10.2 published (website commit `8fea037`)

**After 0.10.2: small changes** (branch `feat/focus-total`)
- [x] Adding a group expense: the Total field has focus and the number pad opens, as when adding a personal entry
- [x] Build and secrets check pass on GitHub (`1960549`, first try)
- [x] Tried on the phone (test app build 1040, 22 December 2026)

**Comments that arrived late** (branch `fix/comment-delay`)
- Reported 22 December 2026: a comment on another person's expense did not show for them until a sync. Two gaps found by reading the code; which one it was on the devices is not known
- [x] The server announces a group at most once in 30 seconds and dropped the rest. The phone now asks once more after 35 seconds, also if the app was closed
- [x] A change that could not be sent waited for the next change or for the app to be opened. It is now sent when there is a connection, with up to five retries
- [x] Tests for both. No server change, no cost
- [x] Build, device tests and secrets check pass on GitHub (`1219917`, first try)
- [x] Confirmed by the user with test app build 1040 on the phone, 22 December 2026

**A clear "For" selector** (branch `feat/for-selector`)
- Asked for 22 December 2026: the row of chips on New Entry was easy to miss, and an expense for a group should not need a visit to the group first
- [x] One button at the top, "For: Personal" or "For: Goa trip", opens a list from the bottom with Personal and all groups. It replaces the chips and "More"
- [x] "Start with my choice next time": only when ticked, kept on this phone, also used by the widget's add button. Never automatic, so a private expense does not land in a group by habit. Leaving the group goes back to Personal
- [x] Adding from inside a group still starts there; bank messages still start as personal
- [x] Tests: two changed, one new. No server or database change, no cost
- [x] Build and secrets check pass on GitHub (`f2d00bc`, first try)
- [x] Tried on the phone (test app build 1042, 22 December 2026). Feedback: it looks fine, but at the very top it is hard to reach

**The order of the entry page** (branch `feat/entry-order`)
- [x] New order: type, date, amount, category, For, paid from, description, tags
- [x] The group page follows it: date, total, category, For, title, paid by, split. The title stays above the split, which can be long
- [x] The button says "Save to Personal" or "Save to Goa trip". Without groups, and when editing, it stays "Save"
- [x] Tests adjusted; a picture of the group page added
- [x] Build and secrets check pass on GitHub (`c137b55`, first try)
- [x] Tried on the phone (test app build 1046, 22 December 2026). Feedback: For belongs above the category
- [x] For moved between the amount and the category, on both pages (branch `feat/for-above-category`)
- [x] Build and secrets check pass on GitHub (`28d2832`, first try)
- [x] Installed on the phone (test app builds 1048 and 1050), starts without a crash
- [ ] Confirmed by the user

**The entry page opens faster** (branch `perf/open-entry-faster`)
- Reported 22 December 2026. Measured on the phone (test build 1046, six openings): empty for 0.1-0.2 s while everything was read, then one frame of 0.16-0.2 s that drew the whole form
- [x] What earlier entries suggest (category order, last account, tags) and the groups are kept ready while the app is open; the rest is read at the same time
- [x] The form appears from the top down, one part in each frame, on both pages
- [x] One new test. No change to stored data, no cost
- [x] Build and secrets check pass on GitHub (`0215486`, first try)
- [x] Measured again (test build 1050, six openings after warming up): the top of the page after about 0.18 s instead of 0.35 s, the longest freeze about a third shorter, the whole page about 0.45 s instead of 0.35-0.4 s
- [x] For comparison, the released EvenUp 0.10.1: about 0.2 s once warm, 0.4 s at first. Much of the lag comes from the test build
- [x] Measured in the released 0.10.3 on the phone (six openings): about 0.2 s, also the first time; the longest freeze about 0.03-0.05 s

**A new split starts with only the user** (branch `feat/split-starts-with-me`)
- [x] "Equally" ticks only You; the user ticks whoever shares it. Before, everyone was ticked. Saved expenses are not changed
- [x] Tests adjusted
- [x] Build and secrets check pass on GitHub (`25ce1f2`, first try)
- [ ] Tried on the phone

**Released as 0.10.3**
- [x] Tag `v0.10.3` on `c2b93db`, signed (versionCode 1004), `EvenUp.apk` on the website (download checked), installed over 0.10.1 on the phone, `version.txt` published

**A clearer Analytics page** (branch `feat/analytics-page`)
- Asked for 22 December 2026: easier to use and more attractive; then also the choice of one particular group
- [x] A summary card with the total, the comparison, the month's budget and about how much is left per day
- [x] One highlight: the category that changed most (at least ₹100 and a fifth) since the same days of the month before
- [x] Categories in their own colours, with share and change; more than six are folded
- [x] "Your pace": a line for this month against the last one; the daily bars are one tap away
- [x] Income and spending have their own scale, so a salary does not hide the spending
- [x] "Came back" instead of a minus amount; a note about refunds that match no description
- [x] Groups opens a list with all groups or one. Entries opened from there keep the choice
- [x] Any month can be chosen from a list
- [x] Nine new tests. No change to stored data, no cost
- [x] Build and secrets check pass on GitHub (`091b5ce`, first try)
- [x] Tried on the phone (test app build 1056, 22 December 2026): looks good
- [x] More space around the charts, and a test and pictures with many categories (branch `feat/analytics-polish`)
- [x] Build and checks of the polish on GitHub (pull request 25)

**A choice of theme** (branch `feat/themes`)
- Asked for 22 December 2026
- [x] Settings, Theme: same as phone, always light or always dark; teal, blue, purple, rose, or the colours of the wallpaper (Android 12 and newer)
- [x] Used at once, also by the home screen widget. Kept on this phone only, not synced
- [x] Spending, income, errors and categories keep their colours in every theme. The opening screen follows the phone
- [x] Every fixed colour is tested for readable text in light and dark
- [x] Three new tests and five pictures. No change to stored data, no cost
- [x] Build and checks on GitHub (pull request 26)
- [x] Tried on the phone (test app build 1060)

**A new Home** (branch `feat/home-page`)
- Asked for 22 December 2026, because Home looked like Entries. The design was agreed first
- [x] A greeting, then one card in the colour of the theme: spent this month, the change, the budget as a ring and what is left for each day
- [x] Last 7 days as a chart, what you get back and owe in groups, accounts to swipe through, the next recurring entry
- [x] The list of recent entries is gone. Entries has it
- [x] Someone new sees how to start: a first expense, a budget, a group, signing in
- [x] The first name comes from the Google account and is only shown on this phone
- [x] Eight new tests and five pictures. No change to stored data or the server, no cost
- [x] Build, device tests and secrets check pass on GitHub (`ae8f4a2`, first try)
- [x] Tried on the phone (test app build 1062, 22 December 2026): looks good

**Released as 0.10.4** (Analytics, themes and Home together)
- [x] Tag `v0.10.4` on `e5ee57a`, signed (versionCode 1005), `EvenUp.apk` on the website (download checked), installed over 0.10.3 on the phone, `version.txt` published

**Released as 0.10.5** (safer groups, People page, signing out)
- [x] Records that arrive in a group are checked completely before they are saved (pull request 32)
- [x] Admins remove people and members leave on the People page; signing out stops group notifications (pull request 33). Tried on the phone (test app build 1074)
- [x] `main` on GitHub changes only by pull request, needs the secrets check, and cannot be overwritten or deleted
- [x] Tag `v0.10.5` on `5a63383`, signed (versionCode 1006), `EvenUp.apk` on the website (download checked), installed over 0.10.4 on the phone, `version.txt` published

**Borrow & Lend** (agreed 23 December 2026, for 0.11.0)
- [x] Written: its own table and page, a third choice under "For", a card on Home, a row in Settings, part returns, "Close without paying", reminders on the date and 3 days later. English and Hindi
- [x] Account balances change; spending and income do not. Only money that is never paid back counts: as an expense if it was lent, as income if it was borrowed
- [x] Database version 10: one new table, `loan_moves`; nothing that exists is changed. No server change, no cost
- [x] Checks pass on GitHub (pull request 36, main build 80). Tried on the phone (test app build 1080, 23 December 2026): works
- [x] On Home, a loan that is already late says "was due on" instead of "returns by"
- [x] Tag `v0.11.0` on `0fa9957`, signed (versionCode 1007), `EvenUp.apk` on the website (download checked), installed over 0.10.5 on the phone, `version.txt` published
- Several devices: all must be updated, because older versions stop syncing and ask for an update once a loan exists. Interest and instalments are not included

### Version 1, later phases
- [ ] **Phase 6, receipts:** postponed. Decide at the end whether the app gets pictures of bills at all (**you**). See the [plan](12-receipts-plan.md)
- [ ] **Phase 8, release:** accessibility pass, slow-phone test, free developer account (Google's limited distribution). Done already: [security checklist](08-security.md), install page

### Account and space limits ([v2/20](v2/20-drive-sync-plan.md), part A)
- [x] Written: server update `0012` (100 accounts, 150 with invited people, 10 MB each, no new accounts above 350 MB), messages in the app, daily check on GitHub
- [x] Checks pass on GitHub (pull request 40, main build 88), and the daily check answers "There is room"
- [x] `0012` run on Supabase on 25 December 2026; seen from outside: the new functions answer, and people who are not signed in are refused
- [x] Live check run again after `0012`: covered by the check after `0013`, all 10 OK
- [x] Tried on the phone (test app build 1088, 25 December 2026): sync works
- [x] Released as 0.11.1: tag `v0.11.1` on `251bd11`, signed (versionCode 1008), `EvenUp.apk` on the website (download checked), installed over 0.11.0 on the phone, `version.txt` published

### Play Store, internal testing ([v2/22](v2/22-play-internal-testing.md))
- [x] Written: a Play version with bank messages and without the website's update notice, checks in the Release workflow, new text for the privacy policy
- [x] Checks pass on GitHub (pull request 43, main build 94). A signed trial build of both versions passed before the rename
- [x] New name tried on the phone (Test HisaabSaathi, build 1094, 25 December 2026): works, data kept
- [x] Released as 0.12.0: tag `v0.12.0` on `198bd7f`, signed (versionCode 1010), `HisaabSaathi.apk` on the website (download checked), installed over 0.11.1 on the phone, pages with the new name and `version.txt` published. `HisaabSaathi-0.12.0-play.aab` is attached to the release of this repository, but must not be uploaded: it has the same number as the website file
- [x] Backup copy of the signing key, made by the user on 25 December 2026
- [x] Release 0.12.1: tag `v0.12.1` on `53d7387`, website file 2024 and Play file 2025, so the Play Store can replace the website version. `HisaabSaathi-0.12.1-play.aab` is the first file to upload
- [x] Privacy policy published on 25 December 2026
- [x] First release uploaded (**you**), and installed from the Play Store on the phone. Notification access was blocked by Android at first, and allowed in the app info page ([v2/22](v2/22-play-internal-testing.md), section 5)
- [ ] Checked on the phone after the update: data, sign-in, sync, an invitation link, a real bank message
- [ ] A first install on a new phone. On 26 December 2026 the Play Store showed "Something went wrong on our end" there; the cause is not known, to be tried again later. Invite the rest of the family after this works

### App lock with the phone's own lock
- [x] Written on 31 December 2026: App lock can use whatever opens the phone (fingerprint, face, PIN, pattern or password) without a separate app PIN. The separate PIN stays, and people who use it are not switched
- [x] Build and tests passed on GitHub (build 103), and tried on the phone in the test app on 31 December 2026: works
- [x] Released as 0.13.0: tag `v0.13.0` on `750e728`, website file 2026 and Play file 2027, public download checked, `version.txt` published

### Invitations and editing a group

Written after 0.13.0, on 31 December 2026.

- [x] Written: server update `0013` (an invitation always needs its secret), with server tests and line 10 in the live check. It changes no data, and links that were already sent keep working. It has no undo file on purpose
- [x] Written: saving a group only saves what the user changed. Someone who joined, or a change from another phone, while the page was open stays
- [x] Written: the help under "Forgot PIN?" also mentions the face
- [x] `0013` run on Supabase on 31 December 2026
- [x] Live check run again after `0013` on 31 December 2026: all 10 OK
- [x] Build (108), device tests and server tests passed on GitHub, and tried in the test app on 31 December 2026: works
- [x] Released as 0.13.1: tag `v0.13.1` on `160a1a7`, website file 2028 and Play file 2029, public download checked, `version.txt` published

### Play Store, closed testing ([v2/24](v2/24-closed-testing.md))
- [x] Drafts written on 26 December 2026: account deletion page, store text and pictures, answers for the forms, a script for deletion requests by email
- [x] Server tests passed with the script
- [ ] The script tried once with a test account
- [x] Account deletion page and corrected privacy policy published on 26 December 2026 (live pages checked)
- [ ] Forms filled in, Google Group and closed test created, sent for review (**you**)

### Kept for later
- The unfinished bill-photo work is in a git stash on this PC only (`stash@{0}`). Keep it until phase 6 is decided
- Personal sync in Google Drive, so the free database has room for a public app: planned, not approved ([v2/20](v2/20-drive-sync-plan.md), part B)

### Smaller gaps against the requirements

| Gap | Requirement |
|---|---|
| A receipt cannot be attached to a group expense; postponed with phase 6 | GR-8 (must have) |
| No UPI payment link when settling up | GR-11 (should have) |

### After version 1
- Barcode scanning
- Play Store, and automatic SMS detection if Google approves it
- A different currency per group, with conversion
- iPhone: to be decided later
