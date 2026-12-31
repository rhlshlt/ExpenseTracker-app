# 8. Security review

This reviews the design. The code gets its own review at the end of phases 4, 5 and 8.

## 8.1 What we protect

| Data | Where it is readable |
|---|---|
| Personal entries | Only on your phones |
| Group entries, receipts | Only on members' phones |
| Encryption keys | Only on phones; server copies are locked |
| Name and email | Supabase, through Google sign-in |
| Who is in a group, and when it changes | Supabase can see this |

**We trust:** your phone, your group members, Google sign-in. **We do not trust:** the network, the server's operators, invite link finders, or strangers with an account.

## 8.2 Threats and protections

Level = how serious it would be, taking both likelihood and harm into account, **before** protection.

### Data leakage

| Threat | Level | Protection |
|---|---|---|
| Server or Supabase account is breached | High | Only encrypted records are there. Two-step login on the Supabase account. |
| Amounts appear in crash reports or logs | Medium | Logging wrapper strips data; release builds have no detailed logs; automated check |
| Android backup copies data | Medium | Automatic Android backup is turned off; we use our own encrypted backup |
| App preview shows balances | Medium | Screen hidden in the recent apps list; screenshots blocked only on recovery code and PIN screens |
| Notifications show amounts on a locked phone | Medium | Amounts hidden on the lock screen; push messages carry no content |
| Photos contain location | Medium | Location data removed before saving |
| CSV or PDF export is readable | Medium | Warning before export; temporary files deleted after sharing |

### Device theft

| Threat | Level | Protection |
|---|---|---|
| Thief opens the app | High | App lock after 1 minute away (adjustable): the phone's own lock (fingerprint, face, PIN, pattern or password), or a separate app PIN with fingerprint or face |
| Family or friends who know the phone's PIN | Medium | With the phone's lock they can open the app too, and the setting says so. The separate app PIN keeps them out, unless their fingerprint or face is on the phone |
| The phone's lock is removed while the app uses it | Low | The app stays closed until the phone has a lock again. No data is lost |
| Thief copies the database file | High | AES-256 through SQLCipher; key locked by Android Keystore |
| Guessing the PIN | Medium | 6 digits; waiting time grows after 5 wrong tries; biometric or Google sign-in to reset |
| Modified (rooted) phone | Medium | Warning only. A rooted phone cannot be fully protected, and blocking it would be false comfort. |

### Unauthorized access

| Threat | Level | Protection |
|---|---|---|
| Google account is taken over | High | The attacker still needs the recovery code. They could damage or delete cloud data; phones and Drive keep copies. |
| Invite link is leaked or forwarded | High | Expires in 7 days, limited uses, can be cancelled. Everyone is told when someone joins. |
| Removed member keeps reading | High | Server access stops at once. The next phone of a remaining member makes a new group key for later data, and open invitations stop. |
| Removed member kept older data | Low | Cannot be prevented, as with any shared information. Stated clearly in the app. |
| Stranger signs up with the app's public key | Medium | Access rules show them nothing; limits on groups and photos; sign-ups can be switched off in Supabase |

### Sync attacks

| Threat | Level | Protection |
|---|---|---|
| Server or network changes a record | High | Encryption detects any change |
| An old version is replayed | Medium | Version is part of the encrypted data; phones never go backwards |
| Server swaps in a fake member key | Medium | Members' public keys are read from encrypted group data, not from the server's table. The server's copy is used only for a member whose phone has not synced since step 5. |
| Server hides recent changes | Low | Phones compare counters, but a dishonest server could still delay updates. Accepted. |
| Member enters false expenses | Medium | Author comes from the login; history keeps every version; everyone is notified |
| Two edits collide | Medium | Server refuses stale edits; the other version is kept |

### API abuse

| Threat | Level | Protection |
|---|---|---|
| Filling the free storage | Medium | 64 KB per record, 50 MB per space, 100 MB for all spaces of one user, 50 groups per user. Each record also counts 200 bytes for its row, so millions of tiny ones cannot get past the limit. Photos get their own limits in phase 6. |
| Flooding with requests | Medium | 120 saving calls a minute for each user. Reading is not counted. With no payment card, the worst case is the service stopping, not a bill. |
| Guessing invites | Low | 128-bit random secret; only its fingerprint is stored; all failures look the same |
| Calling server functions directly | High | Every function checks sign-in and membership itself |

### SMS misuse

| Threat | Level | Protection |
|---|---|---|
| App reads private messages | High | The app has **no SMS permission**. It sees only what you share, unless you turn on noticing messages (next row). |
| Noticing bank messages needs access to all notifications | High | Off until you allow it in Android. Anything that is not from the messages app is dropped unread, nothing leaves the phone, and only a fingerprint of a message is kept. Only the test version and the Play Store version have it. |
| Message text is leaked | Medium | Processed on the phone; only detected fields are kept |
| Shared one-time password | Medium | Recognised and ignored |
| Fake bank message creates an entry | Low | Always needs confirmation |

### Injection

| Threat | Level | Protection |
|---|---|---|
| Database injection | Medium | Values are always passed as parameters; server functions use a fixed search path and no built-up SQL |
| Harmful text in receipts, messages or QR codes | Medium | Treated as plain text with length limits. QR codes open nothing except valid invites. |
| Spreadsheet formulas in CSV export | Medium | Cells starting with `=`, `+`, `-` or `@` are neutralised |
| False news about an update | Medium | Only a version number is read, over HTTPS from our own website. The button always opens the same install page, and Android refuses an update signed with another key. |
| Harmful links into the app | Medium | Only invite links are accepted, and joining needs confirmation |
| Broken encrypted document from a member | Low | Validated after unlocking; a bad document is set aside and the rest still syncs |

## 8.3 Choices in detail

| Topic | Choice |
|---|---|
| Records and photos | AES-256-GCM with a new random nonce each time |
| Sending keys to members | HPKE with X25519 (through Google Tink) |
| Recovery code | At least 128 bits, random, created on the phone, never sent |
| Phone database key | Random 256-bit, locked by a Keystore key that cannot leave the phone |
| Network | HTTPS only |
| App PIN | Only unlocks the app on that phone; it is not an encryption key. Stored as a slow hash. |

Certificate pinning is left out: Supabase can change certificates without notice, which would lock everyone out, and the data is already encrypted.

## 8.4 Risks we accept

1. Losing both the phone and the recovery code means losing personal data.
2. The server can see who shares groups and when.
3. Members can keep or screenshot anything they were shown.
4. If a group's key leaked, that group's records under that key could be read. Full chat-style protection would add much complexity for little gain here.
5. Malware with full control of an unlocked phone can see what the user sees.

## 8.5 Checks before release

Gone through on 19 December 2026 for version 0.9.1.

| Check | Result | How it was checked |
|---|---|---|
| Server refuses strangers, people not signed in and removed members | Passed | Automatic server tests. The real server also refused every table and 6 functions without signing in, and allows only Google sign-in. |
| Server holds nothing readable | Passed | Automatic app tests, and `backend/supabase/checks/live_check.sql` on the real server: all 8 checks OK |
| Phone database cannot be opened without its key | Passed | Automatic test on an emulated phone |
| No personal data in crash reports and logs | Passed | No crash reports are sent, the app's code writes no logs, and a short look at the log of the installed app showed none. |
| One user cannot fill the 500 MB database | Passed | Tiny records were not counted in full. `0007_storage.sql` fixed it and runs on the real server. |
| Old, used-up and cancelled invitations are refused | Passed | Automatic server tests |
| A removed member cannot read or write | Passed | Automatic server and app tests |
| Recovery on a clean app, and a wrong code | Passed | Tried on the phone with 0.9.0, and automatic tests |
| Libraries without known vulnerabilities | Passed | 298 libraries compared with osv.dev: none |
| No secrets in the repository | Passed | Gitleaks checks every push |
| The signing key has an offline copy | **To do** | Only the owner can say |
| Deleting the account removes the data, keys and devices | Passed | Automatic server tests. Push addresses go through a database rule (`on delete cascade`), which was read but has no test of its own. |

## 8.6 Version 2 review

Gone through on 22 December 2026 for 0.10.0: server steps 0008 to 0011 and the app changes around them.

| Area | Finding |
|---|---|
| Owners (0008) | Only an active owner changes an owned record; admins only when no owner is left; the group's record only by admins. Refusals change nothing on the server. Tested in `owners_test.sql`. |
| Filling in owners | An admin may give owners to records that have none. That trusts admins with older records, as decided (D-3). Records saved by 0.9.x apps after that stay open to all members. |
| Read-only functions | Two functions that count calls were marked read-only and failed on Supabase (fixed in 0010). `read_write_test.sql` now fails for any such function. |
| Personal invitations (0009) | The guest's name travels only in the link's locked part; the server keeps a random member ID. One use; a new one stops the old. |
| Adding a phone (0011) | The QR code carries a one-time public key, so the server cannot swap in its own. Same account, once, 10 minutes. The new phone checks the key it receives against the account's public key. The old phone asks before sending. |
| Member records | **Known gap**: any member may change any member record, as before Version 2. A member could rename others, or change the public key used when the group gets a new key, which would keep that person out until they join again. Low risk in a group of friends; a later step can limit member records to their own account and admins. |
| Libraries | 341 libraries checked against osv.dev on 22 December 2026: none with known vulnerabilities. The "Library check" workflow repeats this on every library change. |
| Secrets | Gitleaks on every push. The test app's key moved out of the public repository into a GitHub secret. |
| Text names shared by modules | One clash made a button say "Remove account"; renamed, and the other shared names were checked to have the same text. |

## 8.7 The key in Google Drive (0.10.2)

Decided on 22 December 2026, replacing D-8: the Google account is enough, the recovery code is optional. Plan: [v2/14](v2/14-key-in-google-drive.md).

| Who | Can they open a user's data? |
|---|---|
| Our server, or someone who breaks into it | No: it has the locked key, not the hidden code |
| Google alone | No: Drive has the hidden code, not the locked key |
| Someone who takes over the user's Google account | **Yes**: they can sign in to the app and allow Drive. Before 0.10.2 they also needed the recovery code |
| A user who chose a recovery code | Unchanged from before |

- The hidden code has the same 140 bits as a recovery code, and locks the key the same way (Tink, tied to the account ID).
- Drive holds only the hidden code, never the key. The file names the account, so a file left from a deleted account opens nothing.
- Drive is written first, then the server, so the server never holds a key locked with a code that is nowhere.
- Switching to a recovery code locks the key again with it; the Drive file then opens nothing and is deleted when Google allows it without asking.
