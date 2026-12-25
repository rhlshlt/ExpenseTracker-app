# 9. Setting up Supabase and Google sign-in

You create the accounts; the app code comes after. Allow about 30 minutes. Do it on your PC in a browser where you are signed in to the Google account that should own the project.

**Cost: ₹0.** None of these steps should need a payment card. If a page asks for one, stop. Skip any offer of a free trial or credits, because those are what ask for a card.

> Website buttons move and get renamed. If a page looks different, look for the closest match, or send me a screenshot with keys and passwords covered.

## What you will have at the end

Three values to send me. All three are made to be public and end up inside the app.

| Value | Looks like |
|---|---|
| Project URL | `https://abcdefgh.supabase.co` |
| Publishable key | `sb_publishable_...` |
| Web client ID | `1234567890-abc123.apps.googleusercontent.com` |

**Never send me, or anyone, these:**

| Secret | Why |
|---|---|
| Database password | Full access to the server database |
| Supabase **secret key** (`sb_secret_...`) | Ignores all access rules |
| Google **client secret** (`GOCSPX-...`) | Lets someone pose as your app |
| Any account password | |

---

## Part 1: Supabase project

1. Open [supabase.com/dashboard](https://supabase.com/dashboard) and sign up. Using your GitHub account is the easiest.
2. If asked to create an organization, choose any name, type **Personal**, and the plan **Free**.
3. Choose **New project** and fill in:

   | Field | Enter |
   |---|---|
   | Name | `expense-tracker` |
   | Database password | Use **Generate**, then save it in your password manager |
   | GitHub | Skip |
   | Region | Click **Need a specific region?** and choose **South Asia (Mumbai)**. It cannot be changed later. |
   | Enable Data API | **On**. The app uses it. |
   | Grant API access to new tables automatically | **Off**. Our setup file allows exactly what is needed. |
   | Enable RLS on new tables automatically | **On**. A table without access rules is then closed instead of open. |

   Leave the advanced configuration as it is.
4. Wait a minute or two until the project is ready.
5. Find the two values for the app. Choose **Connect** at the top of the project, or look in **Project Settings → API Keys**:
   - **Project URL**
   - **Publishable key**. If you see a long key starting with `eyJ`, that is the old kind. Use the one starting with `sb_publishable_`.

Do not create any tables. The app's server setup comes as a file in phase 4.

## Part 2: Google project

1. Open [console.cloud.google.com/projectcreate](https://console.cloud.google.com/projectcreate).
2. Project name: `Expense Tracker`. Leave the rest and choose **Create**.
3. Check that **Expense Tracker** is the selected project at the top of the page before continuing.
4. Open [Google Auth Platform](https://console.cloud.google.com/auth/overview) and choose **Get started**:

   | Field | Enter |
   |---|---|
   | App name | `Expense Tracker` |
   | User support email | Your email |
   | Audience | **External** |
   | Contact information | Your email |

> **Do not choose "Personal" as the audience.** It sounds right, but it lets only you sign in, never your group, and [it cannot be changed afterwards](https://support.google.com/cloud/answer/15549945).

5. Open [Data Access](https://console.cloud.google.com/auth/scopes), choose **Add or remove scopes**, and tick these three:
   - `openid`
   - `.../auth/userinfo.email`
   - `.../auth/userinfo.profile`

   Choose **Update**, then **Save**. Add nothing else. These only share a name, email address and profile picture.
6. Open [Audience](https://console.cloud.google.com/auth/audience) and add yourself and anyone else who should sign in under **Test users**.

**Publish app** stays grey until the Branding page has a home page, a privacy policy and their domain. Ours are on `https://rhlshlt.github.io` (the public repository rhlshlt/rhlshlt.github.io), and the project was published on 15 December 2026. Before that, only listed test users could sign in, and the Google Drive permission from Part 6 ran out after 7 days. "Publish" only concerns sign-in; it does not put the app in any store.

## Part 3: Two client IDs

Google needs one ID for the server and one that recognises the Android app. Create both on the [Clients](https://console.cloud.google.com/auth/clients) page with **Create client**.

### A. Web client (used by Supabase)

| Field | Enter |
|---|---|
| Application type | **Web application** |
| Name | `Supabase` |
| Authorized JavaScript origins | Leave empty |
| Authorized redirect URIs | Your Project URL followed by `/auth/v1/callback`, for example `https://abcdefgh.supabase.co/auth/v1/callback` |

Choose **Create**. Keep the window with the **Client ID** and **Client secret** open for Part 4. The client ID is the third value to send me. The client secret goes only into Supabase.

### B. Android client (the test app on your phone)

| Field | Enter exactly |
|---|---|
| Application type | **Android** |
| Name | `Android test app` |
| Package name | `io.github.rhlshlt.expensetracker.dev` |
| SHA-1 certificate fingerprint | `F6:0B:CA:9B:86:58:C6:D7:8C:77:0E:FD:08:3C:D8:E7:71:80:33:FF` |

Choose **Create** and copy this client ID too. You need it in Part 4, but not in the message to me.

The version for your whole group will be signed with a different key, so it gets its own Android client in phase 8.

## Part 4: Connect the two

1. In Supabase, open your project, then **Authentication → Sign In / Providers → Google**.
2. Turn on **Enable Sign in with Google**.
3. **Client IDs:** paste both IDs separated by a comma, with the **web one first**:
   `<web client ID>,<android client ID>`
4. **Client secret:** paste the secret from the web client.
5. Leave **Skip nonce checks** off. It is a protection.
6. Choose **Save**.

## Part 5: Protect the accounts

1. Turn on two-step login for Supabase: click your profile picture, then **Account preferences → Security**.
2. Check that two-step login is also on for GitHub and for your Google account.
3. Add no payment method on Supabase or Google Cloud.

## Check before you finish

- [ ] The Supabase region is Mumbai and the plan is Free
- [ ] The Google audience is **External** and the status is **In production**
- [ ] The Android client has the package name ending in `.dev`
- [ ] Supabase has both client IDs, the web one first
- [ ] The database password is saved somewhere safe
- [ ] No payment card was added anywhere

## Then send me

```
Project URL:
Publishable key:
Web client ID:
```

## What happens next

I add the **Continue with Google** button, your account key and the recovery code, and test it on your phone. Nothing is uploaded yet: backup and sync are phase 4.

The app keeps working without signing in. Sign-in is only for cloud backup and groups.

**Good to know**
- Supabase will store each person's Google name and email address. Amounts, descriptions and group names will be encrypted before they leave the phone.
- Supabase's free plan pauses a project after about a week with little activity. If you finish this guide and the next step waits for more than a week, you may get an email about it. Choose **Resume project** in the dashboard; nothing is lost.

## Part 6: Allow Google Drive backup

1. Open the [Google Drive API](https://console.cloud.google.com/apis/library/drive.googleapis.com) page, check that your project is selected at the top, and choose **Enable**. It is free.
2. Open [Data Access](https://console.cloud.google.com/auth/scopes) and choose **Add or remove scopes**.
3. Find and tick **only** `.../auth/drive.appdata`. It lets the app see its own hidden folder and nothing else in your Drive.
4. Choose **Update**, then **Save**.
5. In the app, open **Settings → Backup** and choose **Turn on weekly backup**. Google asks for your permission once.

To remove the backups later, open Google Drive on a computer, then **Settings → Manage apps**.

## Part 7: Notifications (Firebase)

Done on 18 December 2026: Firebase was added to the Google project `<Google project ID>` on the free Spark plan, without Google Analytics. The test app `io.github.rhlshlt.expensetracker.dev` is registered, and the Firebase Cloud Messaging API is on.

The app needs only these public values, which are in the code instead of a `google-services.json` file:

| Value | |
|---|---|
| Project ID | `<Google project ID>` |
| Sender ID (project number) | `<project number>` |
| App ID | `1:<project number>:android:<app>` |
| API key | The "Android key (auto created by Firebase)" in Google Cloud, Credentials. It is part of every copy of the app and is not secret. |

**The sending key, which only you handle.** The server needs a key to send push messages. It must never be put in this repository or in a chat.

1. Open [Google Cloud, Service accounts](https://console.cloud.google.com/iam-admin/serviceaccounts?project=<Google project ID>) and click **Create service account**.
2. Name: `push-sender`. Click **Create and continue**.
3. Role: search for **Firebase Cloud Messaging API Admin** and choose it. Click **Continue**, then **Done**. This key can send push messages and nothing else.
4. Click the new `push-sender` account, open **Keys**, then **Add key**, **Create new key**, **JSON**, **Create**. A file downloads.
5. Open [Supabase, Edge Functions, Secrets](https://supabase.com/dashboard/project/<project>/functions/secrets). Name: `FCM_SERVICE_ACCOUNT`. Value: open the downloaded file in Notepad, select everything, and paste it. Click **Save**.
6. Delete the downloaded file, and empty the Recycle Bin.

**The sending function** `notify` was deployed on 19 December 2026 from `backend/supabase/functions/notify/index.ts`, pasted into the dashboard editor. After changing that file, paste and deploy it again.

Its setting "Verify JWT with legacy secret" is on. This project signs its logins with the newer ES256 keys, and Supabase's pages do not say clearly whether the setting accepts them. If the first phone test shows `UNAUTHORIZED_ASYMMETRIC_JWT` for a signed-in user, turn the setting off: the function checks the login itself with `auth.getUser`.

## Part 8: The final app, HisaabSaathi

The final app has its own ID and its own key, so Google and Firebase have to know it as well. Everything here is free and nothing is secret.

### A. Google sign-in

1. Open [Google Cloud, Clients](https://console.cloud.google.com/auth/clients?project=<Google project ID>) and choose **Create client**.
2. Enter exactly:

| Field | Enter exactly |
|---|---|
| Application type | **Android** |
| Name | `HisaabSaathi` |
| Package name | `io.github.rhlshlt.expensetracker` |
| SHA-1 certificate fingerprint | the SHA-1 of the release key (from `keytool -list`) |

3. Choose **Create** and copy the client ID.
4. In [Supabase, Sign In / Providers](https://supabase.com/dashboard/project/<project>/auth/providers), open **Google**. Under **Client IDs**, add a comma and the new ID **at the end**. Keep the IDs that are there, with the web one first. Choose **Save**.

Keep the client of the test app: the test version still uses it.

### B. Firebase

1. Open [Firebase, Project settings](https://console.firebase.google.com/project/<Google project ID>/settings/general). Under **Your apps**, choose **Add app**, then **Android**.
2. Android package name: `io.github.rhlshlt.expensetracker`. Nickname: `HisaabSaathi`. **Leave the SHA-1 field empty**, because Firebase would otherwise create a second sign-in client.
3. Choose **Register app**. Skip the remaining steps with **Next** and **Continue to console**. The file it offers is not needed.
4. Under **Your apps**, choose HisaabSaathi and copy its **App ID**. It looks like `1:<project number>:android:<app>`.

Send me only the App ID. It is public.

### C. The name people see when signing in

Open [Google Cloud, Branding](https://console.cloud.google.com/auth/branding?project=<Google project ID>), change **App name** to `HisaabSaathi` and choose **Save**. If Google asks for a new review, leave the old name for now: sign-in works with either.

## If something goes wrong

| What you see | Likely reason |
|---|---|
| A page asks for a payment card | You are on a free trial or upgrade page. Go back; none of these steps need it. |
| "Publish app" is missing | The audience was set to Personal. Delete the Google project and repeat Part 2. |
| No "Android" in the list of types | You are not on the [Clients](https://console.cloud.google.com/auth/clients) page, or another project is selected at the top. |
| Google says the package name and fingerprint are already in use | An Android client with these values exists in another of your Google projects. Delete it there first. |
| You lost the client secret | Open the web client and add a new secret, then update Supabase. |

## Sources

[Supabase: Sign in with Google](https://supabase.com/docs/guides/auth/social-login/auth-google) ·
[Supabase: API keys](https://supabase.com/docs/guides/api/api-keys) ·
[Google: audience and publishing](https://support.google.com/cloud/answer/15549945) ·
[Google: clients](https://support.google.com/cloud/answer/6158849) ·
[Google: when verification is not needed](https://support.google.com/cloud/answer/13464323)
