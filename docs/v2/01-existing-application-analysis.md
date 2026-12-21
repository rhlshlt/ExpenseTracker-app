# V2-01. Existing application analysis

**As of 21 December 2026, EvenUp 0.9.2, commit `9700f30` on `main`.** This analysis comes from reading the code and the server migrations, not just the docs. Anything that was checked on a real phone says so.

## 1. Summary

EvenUp is a working Android app for personal money and group expenses. It works offline first, encrypts everything before it leaves the phone, and runs at no cost: Supabase free plan, Firebase push, GitHub builds and GitHub Pages.

The main gaps for Version 2 are:

| # | Gap | Effect |
|---|---|---|
| 1 | **The server does not check who may change a group expense.** Any active member can overwrite or delete any record in a group (`push_records` checks only membership). The app also lets everyone edit everything. | The ownership rule asked for in V2 is new work, both on the server and in the app |
| 2 | **Every group calculates debts.** There is no "just record spending" mode. | Family-style shared ledgers show "owes" and "settle up" that people don't need |
| 3 | **The recovery code is asked for after every sign-out, reinstall or phone change.** Signing out deletes the account key from the phone. | The friction you noticed with 0.9.0 |
| 4 | Members are only guests added by name, plus one shared invitation link. There's no personal invitation, no list of open invitations, no way to make someone else an admin. | Someone can pick the wrong guest name when joining |
| 5 | Reports and analytics cover personal money only. Groups have balances and history but no totals, contributions or charts. | No group reporting |
| 6 | New Entry is personal only. Group expenses are added from inside the group. | No context selector |

## 2. Architecture (verified)

| Area | What it is |
|---|---|
| App | Kotlin 2.4, Jetpack Compose, Material 3, Navigation 3, Koin, WorkManager. English and Hindi. |
| Modules | `app`, `core:domain` (pure logic: splits, debts, budgets, insights, recovery code), `core:data` (Room, sync, Supabase, encryption, backup), `core:ui`, `feature:personal`, `feature:groups`, `feature:settings` |
| Local database | Room 2.8 with SQLCipher, schema version 8, migrations in `core/data/.../Migrations.kt`. Key locked by Android Keystore. |
| Server | Supabase free plan. Postgres with row-level security, 7 migrations (`backend/supabase/migrations/0001` to `0007`), one Edge Function for push. Server tests in `backend/supabase/tests`, run on GitHub. |
| Sync | "Spaces": one personal space per user and one per group. Each change is one encrypted document with a revision number. A save based on an old revision is refused; the phone fetches the newer one and the later edit wins. The losing version is kept in history. |
| Push | Firebase Cloud Messaging, sent by the Edge Function, with no names or amounts |
| Backup | Weekly encrypted backup to the user's own Google Drive; password-protected files; CSV and PDF export |
| Builds | GitHub Actions: build, device tests, server tests, secrets check, signed release on a `v*` tag. Nothing is built on this PC. |
| Tests | 34 test files with about 320 tests (unit, Robolectric screen tests, Roborazzi screenshots), plus 6 SQL test files for the server |
| Branches | Only `main`. Short branches such as `feat/...` are the documented convention. Releases are tags `v0.9.0`, `v0.9.1`, `v0.9.2`; `dev-build` is the rolling test build. |

### Encryption (verified in `AccountKey.kt`, `AccountRepository.kt`, migrations 0001, 0002, 0004, 0005)

| Item | How it works |
|---|---|
| Account key | A key pair (Tink HPKE) made on the phone at first sign-in |
| On the phone | The private key sits in a file locked by an Android Keystore key that can't leave the phone |
| On the server | Public key in plain form. Private key locked with the recovery code (HKDF of the 128-bit code and the user ID, AES-GCM). |
| Space keys | Each personal or group space has its own key, locked separately for each member with their public key (`space_keys`) |
| Invitations | The link carries a secret after `#`, which never reaches the server. The server keeps only a hash of the token and the group's keys locked with that secret. A link expires after 7 days and allows 10 joins. |
| Removing someone | Their key copy is deleted, open links stop, and the next remaining member's phone makes a new group key for those who remain. Old data stays readable to whoever already had it. |
| What the server sees | Google name and email, who is in which space, when things change, and sizes. It can't see names of groups or guests, titles, amounts or comments. |

## 3. Verified feature inventory

| Area | Feature | Status |
|---|---|---|
| Personal | Accounts, expenses, income, refunds, transfers | In use |
| | Categories, tags, search, filters (text, type, account, category, tag, this month, last month, this year, date range, amount range) | In use |
| | Recurring entries, budgets with alerts at 80% and 100%, delete with undo, recently deleted | In use |
| | Bank messages: share or paste a message; automatic noticing (test app only) | Sharing tried on the phone |
| Analytics | Month view: spent compared with last month and last week, daily chart, by category, by place, income compared with spending over 6 months, planned amounts | In use |
| | Home screen widget | In use |
| Security | PIN and fingerprint lock, Google sign-in, recovery code, account deletion | In use |
| Groups | Create a group with a name, icon, kind (trip, home, family, food, event, other) and guests | In use |
| | Several payers; split equally, by amount, percentage, shares or bill items with tax and tip | In use |
| | Balances, settle up, "Fewest payments" switch | In use |
| | History of every version, restore, conflict copies kept | In use |
| | Invitation link and QR code (admin only), join page, "Who are you?" to claim a guest | Tried with two accounts |
| | Leave, remove (admin only), new group key afterwards | In use |
| | Comments, push notifications | Tried with two accounts on one phone, 20 December 2026 |
| Personal ↔ group | Your share of a group expense appears in your personal entries and analytics as one entry marked with the group. What you paid for others isn't counted as your spending. | In use. So **double counting is already handled.** |
| Receipts | Postponed by your decision; unfinished work kept in `stash@{0}` | Not in the app |

## 4. Current user flows

| # | Flow | Current behaviour | Problems | Security notes | Improvement |
|---|---|---|---|---|---|
| 1 | Registration | No separate registration. The app works without an account. Google sign-in in Settings → Account creates the server account. | None for a small group | Only Google sign-in is turned on | Keep |
| 2 | Sign-in | Google sign-in. If the server already has keys and this phone doesn't, it asks for the recovery code. | Asked again after every sign-out, reinstall or new phone | The code is the only way to open the private key | Section 5 of [03](03-encryption-recovery-design.md) |
| 3 | Recovery code creation | On first sign-in: shown in groups of 4, must be confirmed. Can be replaced from a signed-in phone. | Users must store a 28-character code somewhere | Never sent to the server; screenshots blocked | Offer to save it to Google Password Manager |
| 4 | Recovery | Sign in → enter code → keys unlock → data syncs down | Losing the phone and the code loses personal data | Correct: no hidden bypass | Add a trusted-phone transfer and device backup |
| 5 | Personal expense | New Entry: kind, amount, account, category, date, tags, note | None | Local and encrypted | Add the context selector |
| 6 | Create group | Name, kind, guests by name, "Fewest payments" | Always a debt group; no mode | Group name encrypted | Add group mode; invite step |
| 7 | Add members | Guests by name; one shared link or QR (admin only); joiner picks a guest or "Someone else" | Joiner can pick the wrong name; no personal invite; only "stop all links" | Link secret never reaches the server | Personal invites bound to a guest; list of open links |
| 8 | Group expense | From inside the group: payers, split, category, date | Not reachable from New Entry | Encrypted as one document | Context selector |
| 9 | Edit expense | Anyone in the group can edit anything. History keeps every version. | No ownership rule | **Not enforced on the server** | Ownership rule enforced by the server |
| 10 | Delete expense | Personal: undo and recently deleted. Group: anyone, restorable from history. | Same | Same | Same |
| 11 | Reports | Entries list with filters; CSV and PDF export | Personal only; no member or group filters; fewer date presets | Exports are local files | Context and member filters; group export |
| 12 | Analytics | Personal month view | Nothing for groups; no drill-down from charts except "show entries" | Local only | Group analytics by mode |

## 5. Technical debt and risks found

| Item | Severity | Note |
|---|---|---|
| No server ownership check on group records | High for V2 | Any member, or a changed copy of the app, can overwrite another person's expense. History lets others restore, but the server doesn't stop it. |
| Sign-out deletes the account key | Medium (usability) | Intended for shared phones, but it causes most recovery code prompts |
| Roles are `admin` and `member` on the server; guests are local only | Low | There's no way to add another admin. When the admin leaves, the longest-standing member takes over. |
| Group settings, guests and the group mode live inside encrypted documents | Neutral | Good for privacy. Anything the server must enforce, such as who owns a record, must be stored outside the encryption, which reveals a little to the server. |
| Activity history covers expenses and settlements only | Low | No entries for joins, removals or role changes |
| Free developer account limits installs (20 to 50 devices) | Low for a small group | Already known |

## 6. Data that must survive V2

- Local Room database version 8: every V2 change needs a tested migration to version 9 or later, with the same SQLCipher key.
- Server records from 0.9.x phones: new server columns must allow old records, and 0.9.x phones must keep working until they update. The update notice from 0.9.2 helps here.
- Group history and conflict copies, recovery codes already saved, Drive backups.
