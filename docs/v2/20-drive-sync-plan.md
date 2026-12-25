# V2-20. Plan: room for everyone, with personal sync in Google Drive

**25 December 2026. Status: part A is built and runs on the server; the app part is not released yet. Part B is only a plan, and it is decided later whether to do it.** It describes EvenUp 0.11.0.

## 1. Why

If EvenUp is open to everyone, for example on the Play Store, the free database could fill up. It [holds 500 MB](https://supabase.com/pricing). Our estimate is about 2 MB for each active person in a year ([architecture §3.7](../03-architecture.md)), so about 250 people would fill it in one year. That is an estimate, not a measurement.

Only people who sign in use the database. Without signing in, everything stays on the phone.

| Part | What it does | Size | Needed for |
|---|---|---|---|
| **A. Limits** | Limits the number of accounts and the space of each | Small | Any public release |
| **B. Personal sync in Drive** | Each person's own entries sync through their own Google Drive | Large | Many public users |

Part A works without part B. **For a closed test with invited friends, part A is enough.** Groups stay in the database in both cases, so part B does not replace part A.

## 2. What goes where

| Data | Today | After part B |
|---|---|---|
| Own entries, accounts, categories, budgets, repeating entries, loans | Our database | The user's own Drive |
| Groups: expenses, payments, members, comments | Our database | Our database |
| Sign-in, locked keys, invitations, notification addresses | Our database | Our database (very small) |
| Drive backup, if turned on | The user's own Drive | The user's own Drive |

Groups cannot move: nobody can open another person's hidden Drive folder, and files in it [cannot be shared](https://developers.google.com/workspace/drive/api/guides/appdata).

Everything stays encrypted before it leaves the phone. **Cost: ₹0.** The Drive API is [free at its standard limits](https://developers.google.com/workspace/drive/api/guides/quotas), and no payment card is needed.

## 3. Part A: limits

### What the user sees
- Someone new signs in when all places are taken: "Sync is full right now. You can keep using EvenUp on this phone." Nothing they entered is lost.
- Someone invited to a group can still join, up to a higher limit.
- Existing accounts notice nothing.

### Limits (all can be changed without a new app version)

| Limit | Proposed | Today |
|---|---|---|
| Accounts | 100 | None |
| Accounts including people invited to a group | 150 | None |
| Space for everything one account created | 10 MB | 100 MB |
| New accounts stop when the database reaches | 70% (350 MB) | Never |

**These limits do not add up to a guarantee.** 150 accounts of 10 MB would be 1.5 GB. Normal use is far below 10 MB, and the 70% stop leaves time to act, but existing accounts can still grow after it. A strict guarantee would need about 3 MB for each account, which is only one or two years of use.

### Changes
1. **Server update `0012_limits.sql`**, with a rollback file and server tests:
   - a private table with the limits
   - `save_account_keys` counts places when a **new** account is made, one request at a time, and answers `sync_full`. An existing account can always change its key
   - an invited person sends their invitation along, and it is checked the same way as when joining
   - the space for each account is read from the table. Before lowering it, check that no account is above it
2. **App:** the message, in English and Hindi, and passing on the invitation at sign-in. An app without this change shows its general error instead.
3. **Warning for the owner:** a scheduled check on GitHub asks the server once a day whether it is above 70%, and fails if so, which makes GitHub send an email. The server answers only yes or no. GitHub may switch off scheduled checks in a public repository after a long time without changes, so also look at the size in the Supabase dashboard now and then.

### As built
- `0012_limits.sql`, its rollback, `limits_test.sql`, and a test with two people taking the last place at the same moment. `checks/usage.sql` shows how full the server is
- The limits are one row in `private.limits`, changed in the Supabase SQL editor without a new app
- `0012` refuses to run if an account is already above 10 MB, and then changes nothing
- An invited person's app remembers the invitation until it is closed. After that they open the link again
- When the space of an account or group is used up, the app now says so. Before, it only said that it was waiting
- A group's records count towards the account that created the group, so a large and busy group can reach 10 MB sooner than one person
- `has_room` is the first server function that works without signing in. It answers only true or false

## 4. Part B: how sync through Drive works

### For the user
1. Sign in with Google and allow EvenUp to use its own hidden folder in Drive. Since 0.10.2 most people have already done this for their key.
2. Entries are saved on the phone first, as now. Offline works as now.
3. The phone encrypts the change and puts it in the hidden folder.
4. The user's other devices read it at their next sync.

**Speed:** personal entries sync when the app is opened, after a change, and once a day. That is the same today, so it should feel much the same. Drive is likely to need a little more time for each sync.

**Without Drive permission:** personal entries stay on that phone, with a clear message and a button to allow it. Groups keep working. This also applies to people who chose a recovery code instead of the key in Drive.

### Files
Each device writes only its own files and never changes another device's.

| File | Contents |
|---|---|
| Changes | Up to 100 changed records, numbered 1, 2, 3… for each device |
| Snapshot | The newest version of everything, and up to which number of each device it includes |

- Files are compressed, then encrypted with the existing key for personal data (AES-256-GCM). The locked copy of that key stays on our server, so Google cannot read the files.
- The encryption ties each file to its owner's space, its device and its number, so files cannot be swapped.
- After about 50 change files a device writes a snapshot, checks it, and only then deletes its **own** older files. Files of a device not seen for 90 days may be removed by another device, once a snapshot includes them.
- A missing number means a file was removed. The device then reads the newest snapshot instead of skipping silently.
- A batch is kept on the phone, unchanged, until Drive confirms it. If a reply is lost and the batch is sent twice, both copies are the same, and applying one twice changes nothing.

### Two devices change the same entry
Today the server decides which change came first. Drive cannot do that, so every device must reach the same result by itself.

Each record carries a small counter for each device that changed it, for example `phone 3, tablet 1`.

| Situation | Result |
|---|---|
| One version includes everything in the other | The newer version is kept |
| Both were changed without knowing of each other | The later time wins; if equal, a fixed order of devices decides. For an entry, the other version goes into the history, as now |
| One device edited it, another removed it for good | The edit is kept, so nothing is lost |

The order in which files arrive must not matter. This is the most important thing to test.

### Changes in the app

| Area | Change |
|---|---|
| `GoogleDrive.kt` | List by name over several pages, and read and write sync files |
| New `DriveSync.kt` | Files, numbering, snapshots, combining versions |
| `SyncRepository.kt` | The user's own data goes to Drive, groups to the server. A problem with one must not stop the other |
| `SyncStorage.kt`, `Migrations.kt` | Database version 11: this device's ID, how far each other device was read, batches not yet confirmed, counters for each record. Existing entries are not changed |
| Restoring a backup | The phone gets a new device ID, so its numbers never repeat |
| Account and settings screens | Asking for Drive, "Drive is full", "Drive access needed", in English and Hindi |
| Delete account | Also deletes the sync files. If Drive cannot be reached, say so |
| Privacy policy | What is now in Drive, and that removing EvenUp's hidden data there deletes the synced copy |

Entry screens, Home, Analytics, groups and loans do not change.

## 5. Moving over

**The backup code must change first.** Up to 0.11.0, Drive backup treats every file in the hidden folder except the key as a backup, and keeps only the newest four. It would delete sync files. So:

1. **First release:** Drive backup touches only its own files (their names start with `expenses-`). Nothing else changes.
2. **Second release:** personal sync in Drive. Every device must have at least the first release before this one is used.

Then, for each account:

1. The phone fetches everything from the server one last time.
2. It writes a snapshot to Drive, reads it back and compares it with the phone.
3. Only if they match, it marks the account as moved. The server then refuses personal records for it, so an old app cannot continue on the old copy.
4. Other devices see the mark, read Drive, and add changes they had not sent. The old server version counts as the common starting point, so nothing is doubled.
5. The server copy stays for 30 days for going back, then a phone asks the server to delete it, after checking Drive again.

This needs server update `0013_personal_in_drive.sql`, with a rollback file and tests.

**Going back** within 30 days is possible, but changes made after the move are then only on the phones and in Drive. A version that can send them back to the server must be tested before the second release.

While only our own test devices use EvenUp, this can be tried with little risk.

## 6. Risks

| Risk | Answer |
|---|---|
| An entry is lost or doubled | Automatic tests with random changes on three pretend devices, in random order and with interruptions; then a trial on real devices |
| The user removes EvenUp's data in Drive | Phones still have everything. After a clear message, the app writes a new snapshot |
| Drive is full | Message; entries stay on the phone and are sent later |
| Wrong clock on a phone | Counters decide wherever they can. The time matters only when both devices changed the same entry |
| Someone takes over the Google account | With the key in Drive they could already open the data today, so this does not get worse. A recovery code still protects the contents, but they could delete the files |
| Google sees more | Sizes and times of files, never contents. Our server sees less than today |
| Google changes its rules or limits | Phones keep everything; the Drive part is separate and can be replaced |

## 7. Tests

- **Server:** the last place taken by two people at once, invited people, existing accounts when full, the space limit, moving and going back
- **Combining:** any order gives the same result; repeated, missing and damaged files; the same time on two devices; edited and removed
- **Moving:** stopped at every step and started again; an old app after the move; changes that were not sent before
- **Database:** upgrade from version 10 with all data kept
- **Backup:** old backups still open; making a backup never deletes sync files
- **By hand, on three devices:** both offline and editing the same entry, a new device, permission removed, a restored backup, delete account

## 8. Order of work

Each step has its own pull request, and is tried in EvenUp test before a release.

| Step | Contents | Needs from you |
|---|---|---|
| 1 | Limits (part A) | Run `0012`, try it |
| 2 | Drive backup touches only its own files | Install on all devices |
| 3 | Files and combining, with tests, not used by the app yet | – |
| 4 | Connect it to the app, database version 11, messages | Try it on three devices |
| 5 | Moving over, delete account, privacy policy | Run `0013`, try it, approve the text |
| 6 | Release | Check your data, approve publishing |

**Stop after step 1** if EvenUp stays with invited friends.

## 9. To check before starting part B

- The current limits of the Drive API for our Google project
- Whether Google asks for a check of the app before everyone can sign in. The Drive permission used here is [classed as non-sensitive](https://developers.google.com/workspace/drive/api/guides/appdata)
- Real sizes: measure what one person's entries need in the database
- How quickly a sync with 50 files runs on a slow connection

## 10. Decisions for later

| Question | Suggestion |
|---|---|
| Open to everyone, or only invited people? | Start with invited people |
| Build part A only, or both? | Part A before any public release; part B only for a public app |
| 100 accounts, 150 with invitations, 10 MB each? | Yes; raise the number of accounts after part B, based on measured sizes |
| Keep Drive backup as well? | Yes. Sync also copies mistakes and deletions to every device; a backup does not |
| Must personal sync have Drive? | Yes, so there is only one way to maintain. Without it, entries stay on the phone |
