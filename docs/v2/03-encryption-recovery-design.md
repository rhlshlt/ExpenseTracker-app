# V2-03. Encryption and recovery design

**Status: proposal, nothing decided.** The current design works and is described in [01, section 2](01-existing-application-analysis.md). Nothing below weakens it without saying so.

## 1. Answers to the investigation questions

| Question | Answer (verified in code) |
|---|---|
| What is encrypted? | On the phone: the whole database (SQLCipher). In the cloud: every record, group name, guest name, comment and backup. |
| Local or end to end? | Both. Cloud data is end-to-end encrypted: only members' phones hold the keys. |
| Where are keys made? | On the phone: the account key pair at first sign-in, space keys when a space is created, new group keys after a removal. |
| How are they stored? | Phone: private key in a file locked by Android Keystore. Server: public key, private key locked with the recovery code, and space keys locked with each member's public key. |
| How does a user recover? | Google sign-in, then the recovery code opens the private key, which opens every space key |
| How does a new phone get access? | Same as recovery. There's no other way today. |
| How are group records shared? | Each group has a key, locked once for each member. The newest copy holds all older keys too, so new members read the whole history. |
| New member? | The invitation link's secret opens the group keys. The new phone then locks them with its own account key. |
| Member leaves? | Their key copy is deleted and open links stop. A remaining phone makes a new group key. Data they already had stays on their phone. |
| Recovery code lost? | With a working phone: make a new code in Settings. With no phone: personal data is lost; groups come back through a new invitation. |

**Sign-in recovery and data recovery are different.** Google sign-in proves who you are to the server. It doesn't open any data: only the private key does. Resetting a Google password never restores encrypted data.

## 2. Why the code is asked for so often

| Situation | Asks for the code? | Avoidable? |
|---|---|---|
| Signing out and back in on the same phone | Yes: `signOut()` deletes the private key from the phone | Yes, see R1 |
| Clearing app data or reinstalling | Yes: the Keystore-locked file is gone | Partly, see R3 |
| New phone, old phone still works | Yes | Yes, see R2 |
| New phone, old phone lost | Yes | Partly, see R3; otherwise the code is the only way |

## 3. Threat model (what we defend against)

| Attacker | Must not get | Current protection |
|---|---|---|
| Supabase, or anyone who breaks into it | Any readable data or key | Keys are only ever stored locked |
| Someone who takes over the Google account | Data | They still need the recovery code |
| Thief with the phone | Data | App lock, Keystore, SQLCipher |
| A removed member | New data | New group key |
| Someone who gets an invitation link | The group, after it has expired or been stopped | Expiry, use limit, hash on the server, stop |

Any new recovery method must keep the first two rows true, or clearly say where it doesn't.

## 4. Options

| | A. Recovery code only, better presented | B. Encrypted backup of the key in Google's device backup (Block Store) | C/D. Approve a new phone from a trusted phone | E. Hybrid: B + C + code as last resort |
|---|---|---|---|---|
| How | Keep the key on sign-out (R1); offer "Save to Google Password Manager"; clearer screens | Store the private key, locked, in Android Block Store. Google Play services restores it on a new phone set up from a backup. End-to-end encrypted when the phone has a screen lock (Android 9 or later). | New phone shows a QR code holding a one-time public key. The old phone scans it and sends the private key, locked to that key, through the server. | All three; the code only when the others aren't possible |
| Code prompts | Fewer | Rare when restoring from backup | None when an old phone is at hand | Rarest |
| Security | Unchanged. Password Manager: the code is as safe as the Google account, unless the user turned on on-device encryption. | Google says the data is end-to-end encrypted with the screen lock. Without a screen lock, Google can read it. | The QR code goes from screen to camera, so the server can't swap keys. The server sees only locked data. | Each part as stated |
| Works when the old phone is lost | Code needed | Yes, if the new phone was restored from that phone's Google backup | No | Yes, through B or the code |
| Cost | 0 | 0 (part of Google Play services) | 0 (one small table) | 0 |
| Effort | S | M | M | L |
| Server change | None | None | Migration `0009`: short-lived transfer table | Same as C |

**Not considered**
- Storing the private key on Supabase without the code: Supabase could then read everything. Rejected.
- Passkeys with the PRF extension: support on Android is still uneven. Revisit later (P3).

## 5. Recommendation: option E, in three steps

| Step | Change | Priority |
|---|---|---|
| R1 | **Signing out keeps the key on the phone** by default. A "Sign out and remove keys from this phone" choice is for selling or lending the phone. Deleting the account still removes everything. | P1, S |
| R2 | **Add a phone from a trusted phone**: new phone shows a QR code. On the old phone: Settings → Account → "Add a phone", unlock with PIN or fingerprint, scan. The transfer expires after 10 minutes and works once. | P1, M |
| R3 | **Device backup through Block Store**, off by default with a clear explanation. Only used when the phone has a screen lock, so it's end-to-end encrypted. On a new phone restored from backup, the app unlocks without the code. | P2, M |
| R4 | Recovery code stays, as the only method that always works. "Save to Google Password Manager" button next to it. It is still shown once at first sign-in. | P1, S |

**Not promised:** losing every phone, the recovery code and the Block Store backup still means personal data can't be recovered. Group data returns through a new invitation, as now.

### Approval sequence (R2)

```mermaid
sequenceDiagram
    participant N as New phone
    participant S as Supabase
    participant O as Old phone
    N->>N: Make a one-time key pair
    N->>N: Show QR: transfer ID + one-time public key
    O->>O: Unlock with PIN or fingerprint, scan QR
    O->>S: Private key locked to the one-time key (transfer ID)
    N->>S: Fetch transfer (same Google account only)
    S-->>N: Locked key, then delete it
    N->>N: Unlock, check it matches the public key on the server
```

The server refuses a transfer to a different Google account, and deletes it once fetched or after 10 minutes.

## 6. Group encryption

| Topic | Today | V2 |
|---|---|---|
| Group key and member keys | One key per group, locked for each member | Same |
| Key distribution | Invitation secret, then locked for the member | Same; personal invitations ([04](04-application-flow-improvements.md)) use the same method |
| Rotation | After each removal or departure | Same |
| Forward secrecy | None within a key version: a member had the whole history | Same; this is required, because new members see the full history |
| Historical records | Kept for everyone who had them | Same |
| Device replacement | Through the account key | Through R1 to R4 |

**Ownership needs a little metadata.** The server can't read who paid, so it can't enforce "the payer may edit". The design in [04, section 2](04-application-flow-improvements.md) stores a list of owner account IDs next to each group record. The server then learns which accounts may change which record, but still not amounts, titles or who owes whom. **This is a small privacy trade-off you need to approve.**

## 7. Migration

- R1 changes only the phone. Users who already signed out enter the code once more.
- R2 adds server migration `0009` with a transfer table and two functions, covered by server tests. A 0.9.x phone ignores them.
- R3 needs no server change; it's opt-in on each phone.
- Rollback: remove the button in the app. The table stays empty and harmless.

## 8. Tests to add

- Sign out and back in: no code asked (R1).
- Transfer: works once; a second fetch fails; a different account fails; it expires after 10 minutes; a wrong QR code gives a clear error.
- Block Store: saved only with a screen lock; restore opens the key; a wrong key is refused.
- Regression: recovery with the code, new code, wrong code, account deletion.

## Sources

[Block Store](https://developer.android.com/identity/block-store) ·
[Restore Credentials](https://developer.android.com/identity/sign-in/restore-credentials)
