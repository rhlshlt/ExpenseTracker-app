# V2-00. Proposed Version 2 scope and open decisions

**Status: scope approved on 21 December 2026.** You accepted every recommendation in section 5 (D-1 to D-11). When the decisions below are made, the next documents follow: 06 final requirements, 07 technical design, 08 UI and UX, 09 roadmap, 10 version and release plan. No code is written before then.

| Document | Contents |
|---|---|
| [01](01-existing-application-analysis.md) | What the app does today, verified in the code |
| [02](02-market-research.md) | Splitwise, Tricount, Settle Up, SplitPro, with sources |
| [03](03-encryption-recovery-design.md) | Encryption today and easier recovery |
| [04](04-application-flow-improvements.md) | Members, invitations, ownership, group modes, New Entry, reports |
| [05](05-analytics-improvement-plan.md) | Personal and group analytics |
| [06](06-final-requirements.md) | Final requirements with IDs and acceptance checks |
| [07](07-technical-design.md) | Modules, database, server migrations, sync, security |
| [08](08-ui-ux-design.md) | Screens and flows |
| [09](09-implementation-roadmap.md) | Phases, tests and definition of done |
| [10](10-version-and-release-plan.md) | Version 0.10.0, branches, release checklist |

## 1. Cost

**Everything recommended for Version 2 costs nothing.** It uses the same Supabase free plan, Firebase, GitHub and Google Play services.

| Item that could cost money or add an outside service | Status |
|---|---|
| Server-sent invitation emails | **Not recommended.** It would need an email service account (free plans exist, with daily limits), a sender domain, and storing addresses on the server. Use your own email app instead. |
| Supabase storage | Stays far below the free 500 MB; an owner list adds about 16 bytes per record and person |
| Google Play developer account (Play Store) | Still optional and later, as before |

## 2. Additional features considered

| Feature | Problem solved | Effort | Security impact | Priority |
|---|---|---|---|---|
| Activity for members (joined, left, admin) | You can't see who joined | S | None | P1 |
| Open invitations list | Only "stop all" today | S | Better control | P1 |
| Archived groups | Old trips clutter lists and the selector | S | None, stored on the phone | P2 |
| Sync status ("Saved on this phone, waiting to sync") | Unclear when offline | S | None | P2 |
| Mute a group's notifications | Too many alerts | S | None | P2 |
| UPI link when settling up (requirement GR-11) | Paying needs another app | S | Opens your UPI app; nothing goes through us | P2 |
| Recurring group expenses (rent, internet) | Retyping each month | M | None | P2 |
| Group budgets | Family limit per month | M | None | P3 |
| Duplicate warning in groups | Two people add the same bill | M | None | P3 |
| Saved report filters | Repeated filtering | S | None | P3 |
| Read-only members | Someone who should only look | M | Server role | P3 |
| Member departure | Exists: settle first warning, new key | — | — | Done |
| Backup and restore | Exists | — | — | Done |

## 3. Priorities

| Priority | Items |
|---|---|
| **P0 (correctness, security)** | Server-enforced expense ownership ([04 §2](04-application-flow-improvements.md)); roles on the server; tested database migrations; group modes, so families stop seeing debts |
| **P1 (core V2)** | Personal guest invitations; Members screen with open invitations; more admins; New Entry context selector; group Summary tab; group and member report filters, group export; sign-out keeps the key (R1); add a phone from a trusted phone (R2); "Save to Password Manager" (R4); member activity |
| **P2** | Email through your email app; Block Store backup (R3); archived groups; date presets; sync status; mute; UPI link; recurring group expenses; analytics extras |
| **P3** | Server email; read-only members; group budgets; duplicate warning; saved filters; insights; passkeys |

## 4. Proposed Version 2 scope

P0 and P1 above. P2 items join only if time allows, without delaying the release. P3 is deferred.

| Phase | Contents | Server change |
|---|---|---|
| 1. Data and permissions | Owner list, roles, group mode field, Room migration 8 → 9 | `0008` |
| 2. Members | Members screen, personal invitations, admins, member activity | Small additions to `0008` |
| 3. Group modes | Mode in creation, tracking screens, switching rules | None |
| 4. New Entry selector | Personal or group | None |
| 5. Recovery | R1, R2, R4 | `0009` transfer table |
| 6. Reports and analytics | Filters, group export, Summary tab | None |
| 7. Quality and release | Accessibility, regression, migration tests on the phone, release | — |

Receipts and photos stay out, as you decided.

## 5. Open decisions

| # | Question | Options | Decision (approved 21 December 2026) |
|---|---|---|---|
| **D-1** | Can ordinary members add guests? | Yes / admins only | Yes: harmless, and helps on trips |
| **D-2** | Can admins edit or delete others' expenses? | No / yes / delete only | **No.** Admins manage people, not money. |
| **D-3** | Existing group expenses: who owns them? | Fill in from history (the first author) / everyone keeps editing old ones / creator of the group | Fill in from history; without history, open to everyone |
| **D-4** | Group mode at creation | Must choose / default Split / default Track | Must choose, explained in one line each |
| **D-5** | New Entry default | Always Personal / last used | Always Personal; preselect the group when opened from it |
| **D-6** | Tracking group: does what you paid count as your personal spending? | Yes / no / ask per group | Yes, marked with the group, so personal analytics stay complete |
| **D-7** | Owner list on the server (reveals which accounts own which record, never amounts) | Accept / creator only, which reveals less / no server check | Accept; it's the only way to meet "enforced on the server" for payers |
| **D-8** | Recovery | E: R1 + R2 + R4 now, R3 later / only R1 and R4 / keep as is | E |
| **D-9** | Email invitations | Your email app (free) / server email (outside service) / none | Your email app |
| **D-10** | Version number | 0.10.0 / 1.0.0 | **0.10.0**: V2 work while still testing with friends; 1.0.0 after the two-week trial |
| **D-11** | Branches | One `feat/v2-...` branch per phase, merged into `main` when green (your current convention) / a long-lived `release/v2` | Per phase. `main` stays releasable; releases are tags, so 0.9.2 is never touched. |

## 6. Risks

| Risk | Mitigation |
|---|---|
| 0.9.x phones meet the new ownership rule | The server refuses; the old phone keeps the change in history. Ask everyone to update; the update notice from 0.9.2 helps. |
| Owner list wrong for old records | D-3, plus "Suggest a change" through comments |
| Room migration fails on a real phone | Migration tests on GitHub, then update over 0.9.2 on your phone before friends |
| Transfer between phones is misused | Same Google account only, QR only, unlocked phone, single use, 10 minutes |
| Scope grows | P2 and P3 stay out unless time allows |
| Block Store behaviour differs by phone | Opt-in, P2, tested on your phone first |

## 7. Not changed

Home screen, Entries layout, personal entry form, debt calculations, encryption of records, sync method, backups, bank messages.
