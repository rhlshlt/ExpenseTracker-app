# V2-06. Final requirements

**Approved scope, 21 December 2026** (decisions D-1 to D-11 in [00](00-proposed-scope.md)). Target version **0.10.0**. Every requirement has an ID and a check that can be tested. ⏳ marks what is still unresolved.

## 1. Overview and objectives

EvenUp V2 keeps everything that works in 0.9.2 and adds:
- proper member management;
- expense ownership enforced by the server;
- two group modes;
- easier recovery;
- group reports and analytics.

| Objective | Measure |
|---|---|
| Families can share a spending record without debts | A tracking group shows no "owes", "settle up" or balances anywhere |
| Nobody changes someone else's expense | The server refuses it; tested |
| Fewer recovery code prompts | Signing out and back in, or adding a phone next to the old one, needs no code |
| Zero running cost | No new paid or outside service |
| No data lost in the update | 0.9.2 → 0.10.0 on the phone keeps every entry, group and balance |

## 2. Scope

**In:** P0 and P1 from [00 §3](00-proposed-scope.md). **P2 if time allows:**
- email through your own email app;
- archived groups;
- date presets;
- sync status;
- muting a group;
- UPI link.

**Out:** receipts and photos, server-sent email, read-only members, group budgets, passkeys, Block Store (planned for a later version).

## 3. Functional requirements

### Members (MEM)

| ID | Requirement | Acceptance criteria | P |
|---|---|---|---|
| FR-MEM-001 | A Members screen lists everyone in the group by kind: admin, member, guest, invited, former | Each kind shows its label; former members appear under "Left"; screen test in English and Hindi | P1 |
| FR-MEM-002 | Any member can add a guest by name (D-1) | A member who isn't an admin adds a guest; it syncs to others | P1 |
| FR-MEM-003 | "Add people" suggests people from your other groups | Suggestions come only from this phone; none for a new user | P1 |
| FR-MEM-004 | An admin can create a personal invitation for a guest | Link works once; the joiner sees "Join *group* as *name*?"; after joining, the guest's past expenses and balance belong to the new account unchanged | P1 |
| FR-MEM-005 | A new personal invitation for the same guest stops the older one | The older link gives "doesn't work any more" | P1 |
| FR-MEM-006 | Open invitations list: who it's for (or "Anyone"), uses left, expiry; Stop for each; Send again | Stopping one leaves the others working; server test | P1 |
| FR-MEM-007 | Shared link and QR code keep working as today | Regression tests pass | P0 |
| FR-MEM-008 | An admin can make a member admin, or an admin a member | A group can't lose its last admin; server refuses a non-admin; server test | P1 |
| FR-MEM-009 | An admin can remove a member (exists) | Regression; the group gets a new key | P0 |
| FR-MEM-010 | Invite by email opens the user's own email app with the link filled in (D-9) | Android share intent with recipient, subject and body; no server email | P2 |
| FR-MEM-011 | Joining as a guest always needs the joiner's confirmation | No automatic match by name or email; test | P0 |

### Permissions and ownership (OWN)

| ID | Requirement | Acceptance criteria | P |
|---|---|---|---|
| FR-OWN-001 | Owners of a group expense: who added it, plus every payer who has an account | Shown on the expense as "Added by … · Paid by …" | P0 |
| FR-OWN-002 | Only active owners can change or delete an expense | Server refuses others with `not_an_owner`; the app hides Edit and Delete; server and screen tests | P0 |
| FR-OWN-003 | Owners of a settlement: who recorded it, plus both people in it who have accounts | Same tests as FR-OWN-002 | P0 |
| FR-OWN-004 | Admins have no extra rights over expenses (D-2) | An admin who isn't an owner is refused; server test | P0 |
| FR-OWN-005 | If no owner of a record is an active member any more, admins may change it | Server test: owner leaves, admin edits | P0 |
| FR-OWN-006 | When a guest who paid joins, the creator's phone adds them as an owner | After sync, the new member can edit; test | P1 |
| FR-OWN-007 | Existing records: the admin's phone fills in owners from history, using the first author (D-3). Records without history stay open to every member. | After update, owners match history; test with a 0.9.2 database | P0 |
| FR-OWN-008 | Non-owners get "Suggest a change", which posts a comment to the expense | The comment names the field; test | P1 |
| FR-OWN-009 | Group name, icon, mode and settings: admins only, enforced on the server | Server refuses a member; test | P1 |
| FR-OWN-010 | Comments and activity can be changed only by their author | Server test | P1 |

### Groups (GRP)

| ID | Requirement | Acceptance criteria | P |
|---|---|---|---|
| FR-GRP-001 | Create a "Track group spending" group | Group screen shows total and contributions; no owes, settle up, balances or fewest payments anywhere (group screen, home, notifications, export) | P0 |
| FR-GRP-002 | Create a "Split expenses and settle up" group | Behaves exactly like 0.9.2 groups | P0 |
| FR-GRP-003 | Mode must be chosen at creation (D-4) | Create is disabled until a mode is chosen; each has a one-line explanation | P0 |
| FR-GRP-004 | Tracking expenses have title, amount, category, date and one or more payers | Saved with each payer's share equal to what they paid; balances are zero | P0 |
| FR-GRP-005 | In a tracking group, what you paid counts as your personal spending, marked with the group (D-6) | Personal analytics include it once | P0 |
| FR-GRP-006 | Admin switches tracking → split | Past expenses stay unchanged; only new ones split; activity entry | P1 |
| FR-GRP-007 | Admin switches split → tracking only when all balances are zero | Otherwise "Settle up first"; nothing recalculated | P1 |
| FR-GRP-008 | Existing groups become split groups | After update all old groups are split groups with the same balances | P0 |
| FR-GRP-009 | Expenses show who added them | "Added by Asha" on the expense and in activity | P1 |
| FR-GRP-010 | Activity also lists joins, departures, removals, role changes and used invitations | Each appears once in the group's history | P1 |
| FR-GRP-011 | Archive a group: hidden from lists and New Entry, still in reports | P2 | P2 |
| FR-GRP-012 | Mute a group's notifications | Muted group sends no notification on this phone | P2 |

### New Entry (ENT)

| ID | Requirement | Acceptance criteria | P |
|---|---|---|---|
| FR-ENT-001 | New Entry has a context selector: Personal, then active groups | One "For" button that opens a list of Personal and all groups; screen-reader labels | P1 |
| FR-ENT-002 | Default is Personal, or the place the user ticked as the start; opened from a group, that group is preselected (D-5) | Test all three | P1 |
| FR-ENT-003 | Choosing a group shows that group's form and rules (mode, members) | Tracking group: payers only; split group: the existing form | P1 |
| FR-ENT-004 | The Save button names the destination | "Save to Goa Trip" | P1 |
| FR-ENT-005 | Switching context with typed data asks first; personal-only fields never reach a group | Tags, notes and account aren't in the group record; test | P1 |

### Recovery (SEC-R)

| ID | Requirement | Acceptance criteria | P |
|---|---|---|---|
| FR-SEC-001 | Recover encrypted data with the recovery code (exists) | Regression | P0 |
| FR-SEC-002 | Sign out keeps the key; "Sign out and remove keys from this phone" removes it | Sign in again without a code; the other choice asks for it | P1 |
| FR-SEC-003 | Add a phone from a trusted phone by QR code | Works once, same Google account only, expires after 10 minutes, needs PIN or fingerprint on the old phone; server tests | P1 |
| FR-SEC-004 | "Save to Google Password Manager" next to the recovery code | Uses Android's Credential Manager; works if declined | P1 |
| FR-SEC-005 | Losing every phone and the code still can't recover personal data, and the app says so honestly | Text reviewed | P0 |

### Reports (REP) and analytics (ANA)

| ID | Requirement | Acceptance criteria | P |
|---|---|---|---|
| FR-REP-001 | Filter by context: Personal, one group, all | Totals say "your share" or "group total"; no expense counted twice; test | P1 |
| FR-REP-002 | In a group context, filter by added by, paid by, part of | Combined with existing filters; test | P1 |
| FR-REP-003 | Group export, CSV and PDF | File contains that group's expenses and member totals | P1 |
| FR-REP-004 | Date presets: today, yesterday, this week, last week | Week starts Monday ⏳ (or follow phone setting) | P2 |
| FR-REP-005 | Sort by date or amount | P2 | P2 |
| FR-ANA-001 | Group Summary tab: total, contributions, by category, monthly trend, largest expenses | Matches the sum of the group's expenses; test | P1 |
| FR-ANA-002 | Split groups also show shares and balances, separate from contributions | Contribution − share − settlements = balance; test | P1 |
| FR-ANA-003 | Personal analytics: All, Personal only, Groups only | Parts add up to "All" | P1 |
| FR-ANA-004 | Every figure in the Summary opens the matching filtered list | Test | P1 |

## 4. Non-functional requirements

| ID | Requirement | Check |
|---|---|---|
| NFR-001 | Zero cost: no new paid or outside service | Review of dependencies and Supabase settings |
| NFR-002 | Works offline; everything syncs later | Offline tests |
| NFR-003 | Room migration 8 → 9 keeps all data | Migration test on GitHub and over 0.9.2 on the phone |
| NFR-004 | 0.9.x phones keep working with the 0.10.0 server; they can't overwrite new fields | Format number raised; server test with old-style calls |
| NFR-005 | Server enforces every permission; the app only hides buttons | Server tests for each refusal |
| NFR-006 | The server learns only owner account IDs per record, no amounts or names (D-7) | Review of migration 0008 |
| NFR-007 | English and Hindi for every new text | Lint and screen tests |
| NFR-008 | Accessibility: labels, 48 dp touch targets, contrast | Accessibility checks in tests |
| NFR-009 | Summary tab opens within 1 second with 5,000 group expenses on the build server's test | Timed test |
| NFR-010 | Lint with warnings as errors, Gitleaks, all existing tests pass | GitHub workflows green |

## 5. User stories (main)

- As a family member, I record what I spent in the family group, so everyone sees where the money went, without debts.
- As a trip member, I'm sure nobody changes the bill I paid for without me.
- As an admin, I invite Priya personally, so she can't pick someone else's name.
- As a user with a new phone, I scan a code with my old phone, so I don't need my recovery code.
- As a user, I add a group expense from New Entry without opening the group first.
- As a group member, I see how much each person contributed this month.

## 6. Invitation lifecycle

Open → Used, Expired (7 days) or Stopped (by an admin, a removal or a new group key). Shared links allow 10 uses; personal links allow one. See [04 §1.3](04-application-flow-improvements.md).

## 7. Migration requirements

- Room 8 → 9: `shared_groups.mode` (default split), `expenses.created_by`, `settlements.created_by`, `group_members.role`.
- Sync format 2 → 3 for group records whose mode is tracking and for records with the new fields. 0.9.x phones then ask to update and leave those records alone.
- Server `0008`: owners, roles, personal invitations. `0009`: phone transfer.
- Rollback: the app can't go back to 0.9.2 once updated (Room migrations only go forward). The server changes accept 0.9.x calls, so an old phone keeps working.

## 8. Risks

As in [00 §6](00-proposed-scope.md).

## 9. Decision log

| # | Decision | Date |
|---|---|---|
| D-1 | Members can add guests | 21 December 2026 |
| D-2 | Admins get no rights over others' expenses | 21 December 2026 |
| D-3 | Existing records: owners from history, otherwise open | 21 December 2026 |
| D-4 | Mode must be chosen at creation | 21 December 2026 |
| D-5 | New Entry defaults to Personal, or the group it was opened from | 21 December 2026 |
| D-6 | Tracking contributions count as personal spending | 21 December 2026 |
| D-7 | Owner list stored on the server | 21 December 2026 |
| D-8 | Recovery option E (Block Store later) | 21 December 2026 |
| D-9 | Email through your own email app | 21 December 2026 |
| D-10 | Version 0.10.0 | 21 December 2026 |
| D-11 | One `feat/v2-...` branch per phase | 21 December 2026 |

**Unresolved:** ⏳ FR-REP-004 week start (proposal: follow the phone's setting).
