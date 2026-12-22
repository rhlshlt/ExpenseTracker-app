# V2-14. Keeping the key in Google Drive, so no one needs a recovery code

**22 December 2026. Status: approved and built on `feat/key-in-drive`, for 0.10.2.** It replaces decision D-8 ("the recovery code always stays") with: **the Google account is enough; a recovery code is optional.**

## 1. Why

Everyone in the group must write down a 28-character recovery code before using groups. Many people in a group of friends won't, or will lose it, and a lost code means lost data. Everyone already signs in with the Google account on their phone, so that account should be all they need.

## 2. How it works now

- Each account has a key pair. The private key unlocks the group keys, so it opens everything.
- The server keeps the public key, and the private key **locked with the recovery code**. The server never sees the code, so it can't read anything.
- A new phone needs the code (or, since 0.10.0, the old phone's QR code).

## 3. The change

The app makes the "recovery code" itself: a long random one that nobody ever sees. It saves that hidden code in the user's own Google Drive, in the app's hidden folder (the same `drive.appdata` permission that Drive backup already uses). The server keeps the locked private key exactly as now.

| | Where | Alone it opens |
|---|---|---|
| Locked private key | Our server (Supabase), as now | Nothing |
| Hidden code | The user's Google Drive, in the app's hidden folder | Nothing |
| Both together | Only the app, signed in with that Google account | The key |

**New phone or tablet:** sign in with Google → allow Drive → the app reads the hidden code, unlocks the key, done. Nothing to type.

**No server change:** the server already stores "the private key locked with a code". Only the app changes. No migration, no cost.

## 4. Flows

| Situation | What happens |
|---|---|
| New user | After Google sign-in, one screen: "Keep your key safe in your Google Drive" → Allow. The key is made and saved. No code shown. |
| New user declines Drive | They make a recovery code instead, as now. |
| Existing user (has a code, phone unlocked) | Once, after the update: "Stop needing your recovery code?" → Allow Drive. The key is locked again with a hidden code that goes to Drive. **The old recovery code stops working**; the screen says so. |
| New device, Drive set up | Unlocks by itself after sign-in and the Drive permission |
| New device, Drive file missing | As now: "Use your other phone" (QR) or the recovery code |
| Settings → Account → "Use a recovery code instead" | Makes a code the user writes down, and deletes the Drive copy |
| Settings → Account → "Keep the key in Google Drive" | The reverse |
| Delete account | Also deletes the Drive file |
| Drive backup list | Ignores the key file (it lives in the same hidden folder) |

Groups: joining needs only "signed in, key ready", by either method.

## 5. Security

| Who | Before | After |
|---|---|---|
| Our server, or someone who breaks into it | Can't read data | Can't read data (no hidden code) |
| Google alone (Drive) | Can't read data | Can't read data (no locked key) |
| Someone who takes over the user's Google account | Also needed the recovery code | **Can unlock the key**: they can sign in to the app and allow Drive |
| The user loses their phone | Needed the code | Just signs in again |
| The user deletes the app's Drive data | — | Next new phone needs the other phone or a code; this phone keeps working |

**The trade-off:** the data is now as safe as the user's Google account. For a group of friends that's the right balance; the Google account protects their email, photos and phone too. People who want the stricter way choose a recovery code in Settings.

Other notes:
- The hidden code has 140 bits of randomness, like the recovery code, and the lock is the same (Tink, tied to the account ID).
- The Drive file holds only the hidden code. The app never writes the key itself to Drive.
- Only one way is active at a time, so there is never a forgotten second copy.
- Privacy policy: a new line under "Your encryption keys", and under "Google Drive": the app also keeps a small file there that unlocks your key together with our server.

## 6. Work

| Part | Change |
|---|---|
| `Drive` | Save, read and delete one named file; the backup list leaves it out |
| `AccountRepository` | `KeyStatus.NeedsDrive`; `keepInDrive()` (new user or existing), `unlockFromDrive()`, `useRecoveryCode()`; delete account also deletes the file |
| Account screen | New user: the Drive screen first, "Use a recovery code instead" below. Existing user: a one-time card. New device: tries Drive first, then QR and code |
| Join screen | Its message no longer mentions a recovery code |
| Tests | Unlock on a new phone through Drive; a missing or wrong Drive file; switching both ways; the old code stops working; the backup list skips the key file; screen tests for the new user flow |
| Docs | Privacy policy (English, Hindi summary), security §8.7, this page |

Released as **0.10.2**, the same way as before.

## 7. Not done

- Keeping both a code and the Drive copy at once
- Unlocking without any Google account (the app's sync and groups already need one)
