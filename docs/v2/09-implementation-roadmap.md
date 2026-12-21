# V2-09. Implementation roadmap

Ordered by what depends on what. No dates: one phase at a time, each merged only when every GitHub workflow passes. Every phase ends with an update of [11-progress](../11-progress.md) and a completion report: what was done, files, tests run and their real results, known issues, next phase.

| Phase | Depends on | Size |
|---|---|---|
| 0. Baseline | — | S |
| 1. Data model and permissions | 0 | L |
| 2. Members and invitations | 1 | M |
| 3. Group modes | 1 | M |
| 4. New Entry selector and shared visibility | 3 | M |
| 5. Recovery | 0 (independent of 1–4) | M |
| 6. Reports | 3 | M |
| 7. Analytics | 3, 6 | M |
| 8. Quality | all | M |
| 9. Release 0.10.0 | 8 | S |

## Phase 0: Baseline

- **Objective:** a known-good starting point.
- **Tasks:**
  - Confirm `main` builds green.
  - Record the test count.
  - Save a Room 8 database made with 0.9.2's schema as a migration test fixture.
  - Make a Drive backup on your phone.
- **Done when:** fixture committed; baseline recorded in the progress page.

## Phase 1: Data model and permissions

- **Affected:** `core:domain` (`Groups.kt`), `core:data` (`GroupStorage.kt`, `SyncStorage.kt`, `SyncRepository.kt`, `Migrations.kt`, `ExpenseDatabase.kt`), `backend/supabase/migrations/0008_owners_roles.sql` and its down file, `backend/supabase/tests`, `checks/live_check.sql`.
- **Tasks:**
  - `GroupMode`, `createdBy`, the ownership rule in the domain.
  - Room 9 migration.
  - Format 3.
  - Owners sent with uploads.
  - Server `owners`, `set_owners`, `set_role`, compatible `push_records`.
  - Backfill (D-3).
  - The app hides Edit and Delete for non-owners.
- **Risks:**
  - Old phones are refused; covered by the wrapper and conflict handling.
  - Backfill misattributes; covered by history and tests.
- **Tests:**
  - Server tests for every rule in [07 §2.3](07-technical-design.md).
  - Migration test from the fixture.
  - Domain tests.
  - Old-call compatibility test.
- **Acceptance:** FR-OWN-001 to 005, 007, 009, 010; NFR-003 to 006.
- **Done when:**
  - Green on GitHub.
  - 0008 run on Supabase only with your OK.
  - `live_check` shows all OK.
  - Ownership tried with EvenUp and the test app on your phone.

## Phase 2: Members and invitations

- **Affected:** `feature:groups` (new `Members.kt`, `Invite.kt`, `Join.kt`), `core:data/InviteRepository.kt`, `Members.kt`, `0008` additions (`single_use`, `revoke_invite`, `my_invites`).
- **Tasks:**
  - Members screen and member labels.
  - Personal invitations.
  - Open invitations list with Stop for each.
  - Make admin.
  - Member activity.
  - Suggestions from other groups.
  - "Suggest a change".
- **Risks:** link format change. Shared links keep their format; personal links add a field in the secret part, which old phones ignore. **Verify** that old phones ignore it.
- **Tests:**
  - Server tests for single use and revoking one link.
  - Screen tests.
  - Join as guest with confirmation.
- **Acceptance:** FR-MEM-001 to 009, 011; FR-OWN-006, 008; FR-GRP-010.
- **Done when:** a personal invitation is tried between the two apps on your phone.

## Phase 3: Group modes

- **Affected:** `GroupEditor.kt`, `GroupScreen.kt`, `SharedExpenseScreen.kt`, `Groups.kt`, `PersonalRepository.kt` (personal side of tracking, D-6), Home group lines.
- **Tasks:**
  - Mode choice at creation.
  - Tracking form and group screen.
  - Hide balances everywhere for tracking groups, including notifications and export.
  - Switching rules.
  - Existing groups become split.
- **Risks:** a balance shows up somewhere for a tracking group. Covered by a test that searches every screen for balance texts in a tracking group.
- **Acceptance:** FR-GRP-001 to 009.
- **Done when:** a family-style tracking group is tried with two accounts.

## Phase 4: New Entry selector and shared visibility

- **Affected:** `EntryEditorScreen.kt`, `EntryEditorViewModel.kt`, a new interface for the group form, `app` wiring, `core:ui` selector.
- **Tasks:**
  - Selector and defaults.
  - Hosting the group form.
  - Destination on Save.
  - Moving typed data.
  - "Added by" on expenses.
- **Acceptance:** FR-ENT-001 to 005; FR-GRP-009.
- **Done when:** adding to Personal, a split group and a tracking group from New Entry works on the phone.

## Phase 5: Recovery

- **Affected:** `AccountRepository.kt`, `AccountKey.kt`, `AccountScreen.kt`, new transfer screens, `0009_phone_transfer.sql` and tests.
- **Tasks:**
  - R1: sign-out choices.
  - R2: transfer by QR (reuses the existing QR scanner and generator).
  - R4: Password Manager.
- **Risks:**
  - Weakening security by mistake; covered by a security review of the transfer before merge, and server tests.
  - Credential Manager on the test phone; tried on the phone.
- **Acceptance:** FR-SEC-001 to 005.
- **Done when:**
  - Sign out and back in needs no code.
  - A transfer works between the phone and a second install signed in with the same account.

## Phase 6: Reports

- **Affected:** `EntryFilter.kt`, `FilterSheet.kt`, `EntriesViewModel.kt`, `Export.kt`, `PdfReport.kt`.
- **Tasks:**
  - Context and member filters.
  - Totals wording.
  - Group export.
  - P2: date presets and sorting.
- **Acceptance:** FR-REP-001 to 003 (004, 005 if done).
- **Done when:** filters and export match hand-calculated totals in tests.

## Phase 7: Analytics

- **Affected:** `Insights.kt`, `Analytics.kt`, new `GroupSummary.kt`.
- **Tasks:**
  - Summary tab.
  - Contribution and share.
  - Personal All, Personal and Groups switch.
  - Drill-down.
- **Acceptance:** FR-ANA-001 to 004; NFR-009.
- **Done when:** totals match the reports in tests.

## Phase 8: Quality

- **Tasks:**
  - Accessibility pass.
  - Hindi review.
  - Performance test with 5,000 group expenses.
  - Security review of 0008 and 0009 and the app changes (OSV, Gitleaks, live check).
  - Full regression list from the master prompt, stage 12.
- **Done when:** every P0 and P1 acceptance check passes; known issues written down.

## Phase 9: Release 0.10.0

- **Tasks:**
  - Version 0.10.0.
  - Release notes.
  - Ask testers to make a Drive backup.
  - Update over 0.9.2 on your phone.
  - Tag `v0.10.0`.
  - Public file, then `version.txt` (the release steps in [13](../13-release-plan.md)).
- **Done when:** the update notice appears on 0.9.2 and the update keeps all data.

## Testing scenarios (from stage 12) and where they're covered

| Area | Phase |
|---|---|
| Member management: invite registered or unregistered, accept, decline ("This isn't me"), expired, duplicate, remove, role change, guest to member | 2 |
| Permissions: creator edits, payer edits, non-owner refused for edit and delete, admin refused, removed member refused | 1 |
| Group modes: create both, record in both, totals, owed amounts, settle up only in split | 3 |
| Sync: two people add at once, edit while another views, offline then reconnect, conflict, member joins during sync | 1, 4, 8 |
| Recovery: new phone, encrypted records, lost code, trusted phone, joining and leaving encrypted groups | 5, 2 |
| Reports: each filter, combined, large history, export, permissions | 6 |
| Regression: personal, existing groups, balances, analytics, sign-in, encryption (receipts don't exist) | every phase, 8 |
