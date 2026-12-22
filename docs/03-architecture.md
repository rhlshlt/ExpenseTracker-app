# 3. Architecture

## 3.1 Overview

```mermaid
flowchart LR
    subgraph Phone["Android phone (all readable data lives here)"]
        UI["Compose screens"] --> VM["ViewModels<br/>one state per screen"]
        VM --> D["Domain logic<br/>splits, debts, budgets"]
        VM --> R["Repositories"]
        D --> R
        R --> DB[("Room + SQLCipher")]
        S["Sync engine"] --> DB
        S --> C["Encryption"]
    end
    subgraph Supabase["Supabase free plan (sees only encrypted data)"]
        A["Google sign-in"]
        P[("Postgres")]
        ST["Receipt storage<br/>90 days"]
        F["Edge Functions"]
    end
    S <--> P
    S <--> ST
    P -->|"something changed"| S
    F --> FCM["Firebase push<br/>no content"] --> S
    DB -->|"encrypted weekly backup"| GD["User's Google Drive"]
```

Screens only ever read from the phone's database. Saving writes to that database and returns at once. Sync happens separately, so the app behaves the same with or without internet.

## 3.2 Stack

| Area | Choice | Why this and not the alternative |
|---|---|---|
| Language, UI | Kotlin, Jetpack Compose, Material 3 | Best fit for a native Android interface. Flutter or React Native only pay off with a second platform. |
| Screen pattern | ViewModel with one state object and one-way events | Plain MVVM with many separate values lets parts of a screen disagree |
| Structure | UI → domain → data. Domain only where there is real logic. | Full Clean Architecture adds pass-through classes that do nothing. Google calls the domain layer optional. |
| Navigation | Navigation 3 | Stable, made for Compose |
| Connecting parts | Koin | Light on build time. Also works outside Android, unlike Hilt. |
| Database | Room 2.8 with SQLCipher | Room 3 is still in alpha |
| Encryption | Google Tink, Android Keystore | Maintained library; we do not invent our own cryptography |
| Background work | WorkManager | Survives restarts and respects battery limits |
| Network | supabase-kt | Official docs cover it, though it is community maintained. Kept behind our own interface. |
| OCR | ML Kit text recognition, on the phone | Free, offline, private |
| Invite QR | ML Kit barcode scanning | Same library covers product barcodes later |
| Push, crash reports | Firebase Cloud Messaging, Crashlytics | Free without a payment card |
| Charts | Small custom Compose charts | Few chart types needed; full control over look and accessibility |
| Tests | JUnit, Turbine, Roborazzi screenshots | Run on the build server, no emulator needed |

## 3.3 Supabase or Firebase

| | Supabase Free | Firebase Spark (no card) |
|---|---|---|
| Records | 500 MB Postgres | 1 GB Firestore; 50,000 reads and 20,000 writes a day |
| Photo storage | 1 GB | **Not available** |
| Server functions | 500,000 calls a month | **Not available** |
| Access rules | Database rules and transactions | Separate rules language |
| Moving away later | Standard Postgres | Harder |
| Sleeps when unused | Yes, after about 7 days of low activity | No |
| Server backups | No | No |

**Decision: Supabase.** Group notifications need a server function and receipts need storage, and Firebase offers neither for free. Daily background sync from each phone should keep the project awake. If it does pause, Supabase emails the owner, data is kept, and the app keeps working offline.

## 3.4 Sync

Data is grouped into **spaces**: one personal space per user and one per group. Each space has its own encryption key and a counter that goes up with every change.

```mermaid
sequenceDiagram
    participant A as Asha's phone
    participant S as Supabase
    participant B as Bilal's phone
    A->>A: Save expense and queue the upload (one step)
    A->>S: Encrypted document, "based on version 3"
    S->>S: Version is still 3, so store it as 4
    S-->>A: Saved
    S-->>B: Space changed
    B->>S: Give me everything after number 118
    S-->>B: Encrypted documents
    B->>B: Decrypt, save, refresh screen
```

**What travels together.** An expense with its items, payers and shares is a single encrypted document. This means nobody ever sees half an expense, and shares cannot drift from the total.

**If two people edit the same expense**
1. The server refuses the second upload because it was based on an old version.
2. That phone fetches the newer version and compares edit times.
3. The later edit wins. If it is the local one, it is uploaded on top.
4. The other version is kept in the expense's history, and both people are told, with a one-tap restore.

A phone with a badly wrong clock could win unfairly, so edit times are corrected using the server's time from the last sync.

**When sync runs:** right after a change, when the app opens, when another phone's change is announced, after a push message, and once a day in the background. A change that could not be sent is tried again when there is a connection, up to five more times with growing delays. If the server held back an announcement (at most one per group every 30 seconds), the phone asks once more after 35 seconds.

**Repeated uploads are harmless.** Every upload has a unique ID, so a retry after a lost connection does not create a duplicate.

## 3.5 Encryption keys

```mermaid
flowchart TD
    RC["Recovery code<br/>kept by the user"] -->|locks| AK["Account key"]
    AK -->|locks| PK["Personal space key"]
    AK -->|locks| GK["Group keys"]
    PK --> PD["Personal data"]
    GK --> GD["Group data"]
    GD -->|contains| FK["One key per receipt photo"]
    KS["Android Keystore"] -->|locks| DK["Phone database key"]
```

| Event | What happens |
|---|---|
| First sign-in | Phone creates the account key. The server stores it locked with the recovery code. |
| Invite | The link contains a secret after `#`, a part browsers never send to a server. The secret unlocks the group keys. |
| Join | The phone unlocks the group keys, then stores them locked with its own account key. New members see the group's full history. |
| Remove or leave | The next phone of someone who remains creates a new group key for the people who remain. Old invites stop working. Past data stays readable to whoever already had it, and the group stays on the phone of the person who left, without changes. |
| New phone | Google sign-in fetches the locked keys; the recovery code opens them. |

Each encrypted document is tied to its space, record, version and key version, so the server cannot swap or replay documents unnoticed.

**What the server can see:** Google account name and email of each user, who is in which space, when things change, and roughly how large they are. **What it cannot see:** group names, guest names, titles, amounts, merchants, comments and receipts.

## 3.6 Receipts

1. Shrink to about 1600 px WebP (about 200 KB), remove location data, and encrypt with a key made for that photo.
2. Reserve space on the server, upload, then mark as available.
3. Members' phones download it on Wi-Fi, or when opened on mobile data.
4. After 90 days a nightly function deletes the cloud copy.
5. Anyone opening an expired photo can tap **Ask for photo**. The next member's phone that has it uploads it again.

Server limits: 1 MB per photo, 100 MB per group at a time.

OCR reads text only. Our own parser finds the total, date, merchant and items, so item lines always go to a review screen.

## 3.7 Limits to keep in mind

| Resource | Free limit | Expected for 10 people |
|---|---|---|
| Records | 500 MB | about 20 MB a year |
| Receipt photos | 1 GB | about 60 MB, steady |
| Data transfer | 5 GB a month | well under 1 GB |
| Phones connected live | 200 | 10 |
| Build time | about 2,000 minutes a month | depends on activity; see [roadmap](06-roadmap.md) |
| App installs on a free developer account | 50 devices per Google's registration page (another Google page says 20) | 10 to 15 |

Usage figures are estimates: 100 records and 10 photos per person per month.

## Sources

[Supabase pricing](https://supabase.com/pricing.md) ·
[Project pausing](https://supabase.com/docs/guides/platform/free-project-pausing) ·
[Realtime limits](https://supabase.com/docs/guides/realtime/limits) ·
[Firebase pricing](https://firebase.google.com/pricing) ·
[Firestore free quota](https://firebase.google.com/docs/firestore/pricing) ·
[Android architecture guide](https://developer.android.com/topic/architecture) ·
[Limited distribution](https://developer.android.com/developer-verification/guides/limited-distribution)
