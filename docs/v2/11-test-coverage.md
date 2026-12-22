# V2-11. Test coverage of the planned scenarios

**22 December 2026, Version 2 phase 8.** Every scenario from the plan's testing list, with the automatic test that covers it and what was tried on a phone. File names are under `core/*/src/test`, `app/src/test` and `backend/supabase/tests`.

## Member management

| Scenario | Automatic test | On the phone |
|---|---|---|
| Invite someone who has an account | `InviteTest`: a friend joins, says who they are | Test app → EvenUp, 21 Dec |
| Invite someone without the app | Install page and join page (website); `InviteTest` | Install page, 19 Dec |
| Accept | `PeopleTest`: a personal invitation joins as that person, once | 21 Dec |
| Decline | `GroupScreensTest`: "This isn't me" leaves without joining | — |
| Expired | `invites_test.sql`, `personal_invites_test.sql` | — |
| Duplicate | `PeopleTest`: a new personal invitation stops the older one | — |
| Remove a member | `MembersTest`, `members_test.sql` | — |
| Change a role | `PeopleTest`: a group always keeps an admin; `owners_test.sql` | — |
| A guest becomes a member | `PeopleTest`: owns what they paid for before; `InviteTest` | 21 Dec |

## Permissions

| Scenario | Automatic test |
|---|---|
| Creator edits own expense | `OwnersTest`, `owners_test.sql` |
| Payer edits an expense someone else added | `OwnersTest`: whoever paid may change it |
| Someone else tries to edit | `OwnersTest`: refused, kept in history; `owners_test.sql` |
| Someone else tries to delete | Same path as editing (a deletion is a change); `owners_test.sql` |
| Admin tries | `OwnersTest`, `owners_test.sql`: refused while an owner is in the group |
| Removed member tries | `members_test.sql`, `MembersTest` |
| Only admins change the group's name | `OwnersTest`, `owners_test.sql` |

## Group modes

| Scenario | Automatic test |
|---|---|
| Create a tracking group | `GroupScreensTest`: shows what everyone paid, no debts |
| Create a split group | `GroupScreensTest`: create a group, split a bill and settle up |
| Expenses in each, totals, amounts owed | `GroupsTest`, `GroupsRepositoryTest`, `GroupScreensTest` |
| Settle up only in a split group | `GroupScreensTest` |
| Switching | `GroupsTest`, `GroupScreensTest`: stops splitting only when settled |
| Older apps cannot save over a tracking group | `SyncTest`: format 3 |

## Sync

| Scenario | Automatic test |
|---|---|
| Two people add at the same time | `SyncTest`: random changes in a group end up the same on three phones |
| One edits while another looks | `SyncTest`: two phones change the same expense |
| Offline, then reconnect | `SyncTest`: losing the connection at any point loses nothing |
| A conflict | `SyncTest`: the other version stays in the history |
| Someone joins while syncing | `MembersTest`, `PeopleTest` |
| A group from a newer app | `SyncTest`: does not hold up personal entries |

## Recovery

| Scenario | Automatic test | On the phone |
|---|---|---|
| New phone with the recovery code | `AccountScreenTest`: a second phone needs the code; `SyncTest`: a new phone gets everything | 0.9.0, 19 Dec |
| Signing out and in without the code | `AccountScreenTest` | Build 1011, 21 Dec |
| Adding a phone from a phone | `TransferCodeTest`, `transfer_test.sql`, `AccountScreenTest` | **Not yet: needs a second phone** |
| Lost code with a working phone | `AccountScreenTest`: new code | — |
| Joining and leaving an encrypted group | `MembersTest` | — |

## Reports and analytics

| Scenario | Automatic test |
|---|---|
| Each filter, and several together | `EntryFilterTest`, `GroupReportTest` |
| A large history | `SpeedTest`: 5,000 expenses in under a second |
| Export | `GroupReportTest` (table), `PdfReportTest` (device test) |
| Only what the user may see | Reports read only what is on the phone, which the server already limits |

## Regression

All tests from before Version 2 still run on every push: about 300 unit and screen tests, 21 device tests, the server tests and the live check. Bill photos are not part of the app, so there is nothing to test there.
