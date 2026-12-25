# HisaabSaathi: design documents

**Status:** 19 December 2026. Phases 0 to 3 are done, phase 4 (encrypted sync and backup) is built, and phase 5 (groups) is at step 6 of 7. See [what is done and what is left](11-progress.md).

An Android app for personal and shared expenses. Works offline, encrypts everything before it leaves the phone, and costs ₹0 to run for a small group.

| Document | Read it for | Brief step |
|---|---|---|
| [1. Product discovery](01-product-discovery.md) | Who it is for, competitors, what is in version 1 | 1 |
| [2. Requirements](02-requirements.md) | Every feature, calculation rules, backup | 2, 3 |
| [3. Architecture](03-architecture.md) | Technology, sync, encryption, receipts | 4 |
| [4. Database](04-database.md) | Tables, diagram, sizes, test results | 5 |
| [5. Repository and workflow](05-repository-and-workflow.md) | Building without Android Studio, Git, releases | 6 |
| [6. Roadmap](06-roadmap.md) | Phases and when each is done | 7 |
| [7. UX design](07-ux-design.md) | Screens, journeys, empty and error states | 8 |
| [8. Security](08-security.md) | Threats, protections, accepted risks | 9 |
| [9. Sign-in setup](09-sign-in-setup.md) | Steps for you: creating the Supabase and Google projects | |
| [10. Groups plan](10-groups-plan.md) | Phase 5: order of work, choices and risks | |
| [11. Progress](11-progress.md) | What is done and what is left | |
| [12. Receipts plan](12-receipts-plan.md) | Phase 6: order of work, choices and risks | |
| [13. Release plan](13-release-plan.md) | The final app for friends: steps, choices and what you need to do | |

**Short on time?** Read [Version 1 scope](01-product-discovery.md#version-1-scope), the [wireframes](07-ux-design.md#75-wireframes) and the [roadmap](06-roadmap.md).

## Decisions so far

| Topic | Decision |
|---|---|
| Platform | Android only. iPhone is decided later. |
| Cost | ₹0. No payment card on any service. |
| App | Kotlin, Jetpack Compose, Material 3 |
| Phone database | Room with SQLCipher |
| Server | Supabase free plan, storing only encrypted data |
| Receipts | Kept on phones and in each user's Google Drive; cloud copy deleted after 90 days |
| Sign-in | Google, needed only for groups, sync and Drive backup |
| Bank SMS | Shared or pasted into the app; no SMS permission |
| Building | GitHub Actions, tested on a real phone. No Android Studio. |

## Still to decide

| Question | Needed by |
|---|---|
| App name and package ID. For now: "Expense Tracker" and `io.github.rhlshlt.expensetracker`. The ID cannot change after people install the app. | Before friends install it, in phase 5, step 7 |
| Which banks your group uses, for message detection | Phase 7 |
| Roughly how many people will install it | Phase 8 |
