# Play Store: internal testing for the family

**25 December 2026. Status: steps 1 to 8 are done. 0.12.1 is in internal testing and installed on the owner's phone. The checks of step 9 are next.** The user decided to use internal testing, so that only invited family members get the app from the Play Store, with noticing of bank messages included.

## 1. What internal testing gives

| Question | Answer |
|---|---|
| Who can install it? | Only people whose Google account is on the tester list, at most [100](https://support.google.com/googleplay/android-developer/answer/9845334?hl=en). Others cannot find it |
| Cost | None beyond the fee that is already paid |
| Updates | Through the Play Store |
| 12 testers for 14 days | [Only before a public release](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en) |
| Data safety form | [Not needed](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en) while the app is only in internal testing |
| Review | Google says internal tests [might not get](https://support.google.com/googleplay/android-developer/answer/9845334?hl=en) the usual review. Its rules still apply, and it may look at any time |

## 2. Noticing bank messages

- Play Protect [blocks](https://developers.google.com/android/play-protect/warning-dev-guidance) apps with notification access when they come from a browser, a chat or a file manager. The Play Store is not one of these, so the Play version can have the feature. The version on the website stays without it
- It stays off until the user reads the explanation in the app and allows it in Android's settings
- **Not guaranteed:** Google wants clear consent and a good reason for such access. We found no rule that forbids it for an expense app, and none that promises approval. If Google objects, it is removed from the Play version again; sharing a message keeps working
- Whether it notices a real new payment is still to be confirmed in the test app

## 3. Two versions of the same app

| | Website | Play Store |
|---|---|---|
| Notices bank messages | No | Yes, off by default |
| Tells about updates | A notice in the app | The Play Store |
| File of a release | `HisaabSaathi-X.apk` | `HisaabSaathi-X-play.aab`, only for uploading |
| ID, signing key, data, server | Same | Same |
| Version number inside the file | Even | The next, odd number |

Both come from the same tag. The Release workflow checks the key, the ID, and that only the Play version has notification access.

The Play file has the higher number, so that the Play Store replaces the website version of the same release. In 0.12.0 both files had 1010, so **the Play file of 0.12.0 must not be uploaded**. The first upload is 0.12.1.

A phone should stay with one of them. Installing a newer website version over the Play version takes the bank message feature away again.

## 4. The signing key: a decision for the owner

The Play Store signs apps itself, so Google must hold a signing key. This is chosen before the first upload, and is hard to change later.

| | Give Google our existing key (recommended) | Let Google make a new key |
|---|---|---|
| Phones that have the app from the website | Updated in place, data stays | Must remove the app first, then get the data back through sync |
| Invitation links and Google sign-in | Keep working | The new key must be added in Google Cloud, Firebase and on the website |
| Website and Play Store | One app, can be exchanged | Two apps that refuse to replace each other |
| Risk | Google also holds the key that signs the website version | Google holds only the Play key |

What Google could do with the key is sign an update. It cannot read anyone's entries with it: the keys for the data are different and never leave the phones unlocked. With either choice, Google controls what the Play Store installs.

The owner encrypts the key on their own PC with Google's tool and uploads it. The key file and its password never go into the chat, the repository or a screenshot. The owner made a backup copy of the key on 25 December 2026.

## 5. Steps

| Step | Who |
|---|---|
| 1. Build the Play version and check it on GitHub | Claude. Done |
| 2. Publish the new privacy policy, which describes bank messages | Claude. Done on 25 December 2026 |
| 3. Release the next version (0.12.0): website file and Play file | Claude. Done on 25 December 2026 |
| 4. Play Console: finish the checks of the developer account, if any are open | Owner |
| 5. Play Console: **Create app**. Name HisaabSaathi, English, App, Free. Accept the declarations | Owner |
| 6. **Test and release, Testing, Internal testing**: make an email list with the family's Google accounts | Owner |
| 7. Create the first release. **Before uploading, choose the signing key** (section 4) | Owner, guided step by step |
| 8. Upload `HisaabSaathi-0.12.1-play.aab`, add the notes, start the test | Owner |
| 9. Open the test link on the owner's phone, install over the website version, and check: data, sign-in, sync, an invitation link, a bank message | Together |
| 10. Send the test link to the family | Owner |

The names of the buttons can differ a little, because Google changes the Play Console now and then.

**If Android says "Restricted setting"** when turning on notification access: this happened on the owner's phone, which had the website version before. Probably Android kept its block for apps from outside the Play Store. In the phone's settings, open the app info of HisaabSaathi, tap the three dots, then **Allow restricted settings**, and try the switch again. Do not uninstall the app for this, because that deletes the data on the phone. A first install from the Play Store should not show the block; this is not tested yet.

**What testers see:** the app's page with the developer name of the account, and possibly its contact email. Family members need a Google account, and must use the one on the list in the Play Store.

## 6. Checked already

- The app is built for Android 16 (API 36)
- The native libraries of 0.11.1 fit phones with 16 KB memory pages. The release now also checks the alignment of the Play version
- The signing key can be used by the Play Store: it accepts RSA keys of 2048 bits or more

## 7. Only for a public release, not now

A page on the website for deleting an account, the Data safety form, content rating, pictures and store text, a trademark check of the name, the 12 testers, and a full review that may not accept notification access.
