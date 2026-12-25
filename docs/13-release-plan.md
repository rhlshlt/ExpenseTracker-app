# 13. Plan for the final app

**Status:** 19 December 2026, approved. The app was called **EvenUp** up to 0.11.1, and is called **HisaabSaathi** from 0.12.0 (decided on 25 December 2026). Step 1 is done: the key exists, and GitHub has it. Step 2 is done: the first signed trial build passed all its checks. Step 3 is set up: the app is registered in Firebase, Google sign-in and Supabase ([part 8 of the setup guide](09-sign-in-setup.md#part-8-the-final-app-evenup)). Versions 0.9.0 to 0.9.2 are released in the private repository. On the phone, sign-in, the recovery code, sync and an update that keeps all data work. Step 4 is done: the website and the app file are public, and invitation links open the app. Version 0.9.2 adds a notice about newer versions.

This is step 7 of the [groups plan](10-groups-plan.md) and the first part of phase 8 of the [roadmap](06-roadmap.md): an app that friends can install and keep.

## 13.1 What can and cannot change later

| Part | Value | Can it change? |
|---|---|---|
| Name | HisaabSaathi from 0.12.0, EvenUp before. EvenUp is also a US legal software company and several expense apps | Yes, with any update. Before a public release it needs a proper trademark check |
| Internal ID | `io.github.rhlshlt.expensetracker` | No. A new ID is a new app for everyone. |
| Signing key | One key, kept for good | No. Without it, nobody can be given an update. |

The test version keeps its ID ending in `.dev` and is called "Test HisaabSaathi". Both can be on one phone and do not share data.

## 13.2 Steps

| Step | What happens | Who |
|---|---|---|
| **1. Signing key** | A command asks for a password and makes the key on your PC. The key goes into GitHub's secrets and, as a copy, on a USB stick. The password never passes through the chat or the repository. | **You**, with exact commands |
| **2. Build** | GitHub builds a signed app when a version such as `v0.9.0` is tagged. It refuses to build if the key, or the notification access of the test version, is not as it should be. | Claude |
| **3. Google sign-in and Firebase** | The final app is registered in both, with the fingerprint of the new key. The name on Google's sign-in screen becomes the name of the app. | **You**, with a guide |
| **4. Website** | Invitation links open the final app as well as the test version. The page for invited friends says how to install. | Claude, published with your OK |
| **5. Try it on your phone** | Sign-in, sync, a group, an invitation, a notification, a bank message by sharing, and an update over an older build | Together |
| **6. Move your data** | Your entries go from the test version to the final app | Together |
| **7. Two friends** | Install guide in English and Hindi, then two weeks of use | **You** and two friends |

**Fingerprints of the key** (public):

- SHA-1 the SHA-1 of the release key (from `keytool -list`)
- SHA-256: the same, and in `website/.well-known/assetlinks.json`

## 13.3 Choices

| Question | Recommended | Why |
|---|---|---|
| How do friends get the app? | A download on the website, which you link to | No account needed. The app holds no secrets. Strangers could download it too, but would see nobody's data. |
| How do they learn about updates? | The app looks for a newer version once a day and shows a notice | Otherwise everyone stays on an old version |
| What about Google's new rule for developers? | Register for the free limited distribution account before it applies in India | Google [plans](https://developer.android.com/developer-verification/guides) to require it worldwide from 2027. The final ID and key are needed first. |
| Noticing bank messages | Not in the final app | Play Protect could refuse to install it. Sharing a message works. |
| Crash reports | None | They could contain private data. Friends send a screenshot instead. |

## 13.4 Moving your data

The final app is a separate app, so it starts empty. Signing in with the same Google account and the recovery code brings entries and groups back through sync. A backup file is made first, in case something goes wrong. Afterwards only one of the two apps should be used for real entries.

**Find your recovery code before step 6.** Without it, the final app cannot open the synced data.

## 13.5 Checks before friends install

- [x] The [security checklist](08-security.md) is gone through
- [ ] The key has a copy that is not on this PC, and the copy was tried
- [x] An update keeps all data
- [ ] The privacy policy names the app correctly and matches what it does
- [ ] Group notifications work on two phones. Between two accounts on one phone they do (20 December 2026)
