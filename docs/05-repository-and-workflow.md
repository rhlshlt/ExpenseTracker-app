# 5. Repository, build and workflow

## 5.1 Building without Android Studio

Android Studio is an editor. The app itself is built by command-line tools, which can run anywhere.

**This PC:** Core i5-8265U, 8 GB RAM with under 1 GB free when checked, 330 GB free on D:. Google's minimum for Android Studio is 8 GB, so it would struggle, and even a command-line build here would be slow.

**Decision: build on GitHub's servers and test on a real phone.**

```mermaid
flowchart LR
    A["Write code<br/>on this PC"] -->|push| B["GitHub Actions<br/>build and test"]
    B -->|"APK file"| C["Download<br/>to this PC"]
    C -->|"USB, adb install"| D["Your phone"]
    D -->|"logs and screenshots"| A
```

| Need | Android Studio way | Our way |
|---|---|---|
| Edit code | Android Studio | Claude Code, or any light editor |
| Build | On this PC | GitHub Actions |
| Run the app | Emulator | Your phone |
| Preview a screen | Preview panel | Screenshots made by tests on GitHub |
| Read errors | Logcat panel | `adb logcat` |
| Check the database | Database inspector | Debug-only screen inside the app |

**Cost.** A private repository on GitHub's free plan includes [$12 of build time a month](https://docs.github.com/en/billing/concepts/product-billing/github-actions), which is about 2,000 minutes at [$0.006 a minute](https://docs.github.com/en/billing/reference/actions-runner-pricing). At an estimated 5 to 8 minutes a build, that is roughly 250 to 400 builds. Without a payment card, builds stop at the limit instead of charging. GitHub's 500 MB of free artifact storage was already used up in this account, so the latest app and screenshots are published on a private release page called `dev-build` instead.

**Trade-off.** Each change takes several minutes to reach the phone instead of seconds, so changes are grouped. If that becomes annoying, the command-line Android SDK can be added on D: without Android Studio.

### What is needed before coding

| Item | Who | Status |
|---|---|---|
| Java 21, Git, `adb` | | Already on this PC |
| Public repository, [rhlshlt/ExpenseTracker-app](https://github.com/rhlshlt/ExpenseTracker-app) (from 22 December 2026; the earlier private one is kept as a backup) | | Done |
| GitHub command-line tool, to download builds | | Done |
| Phone with USB debugging on | You | To do |

**To prepare the phone:** Settings → About phone → tap **Build number** 7 times. Then Settings → Developer options → turn on **USB debugging**, connect the cable and tap **Allow**. Some brands, such as Xiaomi, also need **Install via USB**. Turn USB debugging off when you are not testing.

Supabase and Firebase accounts are needed only from phase 4.

## 5.2 Folder structure

```
ExpenseTracker/
├── app/                    App entry point, navigation, widget, share target
├── core/
│   ├── domain/             Splits, debts, budgets, recurring dates. Plain Kotlin, no Android.
│   ├── data/               Database, repositories, sync, encryption, Drive backup
│   └── ui/                 Theme, shared components, money formatting
├── feature/
│   ├── personal/           Dashboard, transactions, accounts, budgets, analytics
│   ├── groups/             Groups, split editor, settle up, invites
│   ├── capture/            Receipt scan, bank message parser, barcode (later)
│   └── settings/           Sign-in, lock, recovery, export, notifications
├── backend/supabase/       Migrations, Edge Functions, access rule tests
├── docs/
├── gradle/                 libs.versions.toml (all library versions in one place)
└── .github/workflows/
```

Modules are added when their phase starts. Phase 0 has `app`, the three `core` modules, `feature/personal` and `feature/groups`.

This is 8 modules instead of the 13 in the brief. The same features are present, with fewer parts to build:

| Brief | Now in |
|---|---|
| `feature-auth`, `feature-settings` | `feature/settings` |
| `feature-expense`, `feature-dashboard` | `feature/personal` |
| `feature-group` | `feature/groups` |
| `feature-receipt`, `feature-sms`, `feature-qr` | `feature/capture` |
| `feature-sync` | `core/data` |
| `common` | `core/ui` and `core/domain` |

Feature modules never depend on each other. Split a module only when it becomes hard to work in.

## 5.3 Git workflow

- `main` always builds and can be installed.
- Work happens on short branches: `feat/item-split`, `fix/rounding`.
- Merging needs a passing build. There is no separate `develop` branch; a small team does not need one.
- Releases are tags: `v1.0.0`.

**Commit messages:** `type(area): summary`, such as `feat(groups): split tax by item share`.
Types: `feat`, `fix`, `refactor`, `test`, `docs`, `build`, `chore`.

## 5.4 Automated builds

| When | What runs |
|---|---|
| Any push, except documents only | Build, unit tests, screen tests, screenshots, code checks, test app |
| Change in `core/data` | Encrypted storage tests on an Android emulator |
| Version tag such as `v0.9.0` | Signed app, published only if the tests of that commit passed, and the key, ID and permissions are right |
| Change in `backend/` (from phase 4) | Run migrations and access rule tests on a temporary Postgres |

## 5.5 Releases

1. **During development:** installed on your phone over USB.
2. **For your group:** a signed APK on the [install page](https://rhlshlt.github.io/install/), and a free limited distribution account before Google requires one.
3. **Play Store:** optional, later.

Version numbers follow `major.minor.patch`. An in-app notice tells people when a newer version exists.

To release a version, after the build of that commit passed:

1. Push the tag, such as `v0.9.2`. GitHub builds, signs and checks the app.
2. Attach that file as `HisaabSaathi.apk` to a release of the public repository rhlshlt/rhlshlt.github.io, and test the download.
3. Only then put the new number into `website/version.txt` and publish it. Every app reads it once a day and shows the notice.

> **Protect the signing key.** Android only accepts updates signed with the same key. If it is lost, everyone must uninstall and start again from backup. Keep one copy in GitHub's secrets and one offline, and never in the repository.

## 5.6 Secrets

- The Supabase address and public key ship inside the app. That is expected; access rules protect the data.
- The Supabase secret key and Firebase service account live only in Supabase's secret storage.
- The release signing key and its passwords live only in GitHub secrets and the offline copy.
- `app/debug.keystore`, the test app's key, is **not** in the repository, which is public. GitHub writes it from the `DEBUG_KEYSTORE` secret before each build, so each test build can replace the last one without wiping the app's data, and nobody else can sign a test app as ours.
- Two checks look for secrets. `.githooks/pre-commit` stops a commit on this PC; turn it on once per copy of the repository with `git config core.hooksPath .githooks`. [Gitleaks](https://github.com/gitleaks/gitleaks) then searches every commit on GitHub after each push, with more rules.
- If GitHub reports a secret, it has already left the PC. Replace it with a new one first; removing it from the code is not enough.
