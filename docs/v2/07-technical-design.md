# V2-07. Technical design

Builds on the existing [architecture](../03-architecture.md) and [database](../04-database.md). Points marked **verify** are checked in the code at the start of the phase that needs them.

## 1. Modules

| Module | Changes |
|---|---|
| `core:domain` | `GroupMode` (Tracking, Split); `Group.mode`; `SharedExpense.createdBy`; ownership rules (`canChange(record, me, group)`); tracking expense builder (shares = paid); group summary calculations; filter additions |
| `core:data` | Room 9 migration; sync format 3; owners in uploads; role and invitation calls; owner backfill; phone transfer; Credential Manager call |
| `core:ui` | Context selector component; member label chip |
| `feature:groups` | Members screen, personal invitation, mode in the group editor, tracking group screen, Summary tab, "Suggest a change" |
| `feature:personal` | New Entry selector hosting the group form; filter sheet additions; analytics switch |
| `feature:settings` | Sign-out choices, "Add a phone", receive on the new phone, Password Manager button |
| `app` | Navigation entries for new screens; Koin wiring |

No new modules. The group expense form becomes callable from New Entry: `feature:personal` gets a small interface that `feature:groups` implements, wired in `app`, so the two feature modules still don't depend on each other.

## 2. Data model

### 2.1 Phone (Room 8 → 9)

| Table | Column | Default for existing rows |
|---|---|---|
| `shared_groups` | `mode TEXT NOT NULL` ('split', 'tracking') | 'split' |
| `shared_groups` | `archived INTEGER NOT NULL` (P2, local only, never sent) | 0 |
| `shared_groups` | `muted INTEGER NOT NULL` (P2, local only) | 0 |
| `expenses` | `created_by TEXT` (member ID) | Filled from the first "Added" activity; otherwise null |
| `settlements` | `created_by TEXT` | Same |
| `group_members` | `role TEXT` ('admin', 'member'; copied from the server's member list, never sent) | null until the next sync |
| `sync_spaces` | `role TEXT NOT NULL`, `owners_filled INTEGER NOT NULL` | 'member', 0 |

`activities` gets new actions (Joined, Left, Removed, RoleChanged, InviteUsed, ModeChanged) in the existing `action` column. No new tables.

### 2.2 Sync documents

- `GroupEntity.mode`, `ExpenseEntity.createdBy`, `SettlementEntity.createdBy` are new fields.
- `SyncDocument.FORMAT` goes from 2 to 3. A document is written with `v = 3` if it carries a tracking mode or a `createdBy`. 0.9.x phones already refuse to save over a newer format and ask to update.

### 2.3 Server, migration `0008_owners.sql` (as built)

```sql
alter table public.records add column owners uuid[];   -- null: any member (legacy, personal space)

-- push_records gains an optional p_owners jsonb: {"record id": ["user id", ...]}
--  new group record:   owners = given list ∪ {caller}  (caller always included)
--  existing record:    allowed if owners is null
--                      or caller is an active member listed in owners
--                      or no listed owner is an active member and caller is admin
--                      otherwise returned with saved = false, reason 'not_an_owner'
--  group settings record (record_id = space_id, verify): admins only
--  personal spaces: unchanged

create function public.set_owners(p_space uuid, p_record uuid, p_owners uuid[]) ...
--  allowed for an active listed owner; for a null owners list only for an admin (backfill, D-3)

create function public.set_role(p_space uuid, p_user uuid, p_role text) ...
--  admins only; refuses to leave the group without an admin

alter table public.invites add column single_use boolean not null default false;
create function public.revoke_invite(p_space uuid, p_invite uuid) ...   -- stop one link
create function public.my_invites(p_space uuid) ...                     -- id, uses, expiry; admins only
```

The guest a personal invitation is for travels only in the encrypted part of the link. The server only knows it's single-use.

**As built in phase 1** (the invitation changes come in phase 2):
- `owners` is only set when the phone sends it, for expenses, settlements and history entries. People and the group's own record never get owners, so adding guests and joining keep working for everyone.
- Someone who may change a record that has owners may also replace them, as when the people who paid change.
- `set_owners(p_space, p_items)` takes up to 100 records at once.
- `my_spaces` also returns the user's `role`.
- The undo file is `backend/supabase/rollback/0008_owners_down.sql`. It is kept outside `migrations/` so it never runs by accident; the server tests run it and then `0008` again.

**As built in phase 2** (`0009_invites.sql`): `invites.for_member` (a random member ID, never a name), `create_invite(..., p_for_member)` (one use, and stops the older invitation for the same person), `revoke_invite`, `open_invites`. Who a personal link is for, with their name, travels in the locked keyring of the link. Admins are read from `space_members`, which members may already read. No new phone database columns. Undo file: `backend/supabase/rollback/0009_invites_down.sql`.

**Compatibility:** the old three-argument `push_records` stays as a wrapper, so 0.9.x phones keep working. Their new records get `owners = {caller}`. A refused save comes back like a conflict, which 0.9.x phones already handle by fetching the newer version.

### 2.4 Server, migration `0009_phone_transfer.sql`

```sql
create table public.key_transfers (
    id          uuid primary key,
    user_id     uuid not null references auth.users (id) on delete cascade,
    public_key  bytea not null,        -- the new phone's one-time key
    locked_key  bytea,                 -- filled by the old phone
    expires_at  timestamptz not null default now() + interval '10 minutes'
);
-- start_transfer(id, public_key)       new phone; one open transfer per user
-- complete_transfer(id, locked_key)    old phone; same user; only once; not expired
-- take_transfer(id) returns locked_key new phone; same user; deletes the row
-- Expired rows are deleted by each call. No row stays longer than 10 minutes plus one call.
```

RLS: no direct table access; functions only, all with `count_call()` limits.

## 3. Data flows

### 3.1 Saving a group expense with owners

```mermaid
sequenceDiagram
    participant P as Phone
    participant S as Supabase
    P->>P: Save locally (created_by = my member), queue upload
    P->>S: push_records(space, key, items, owners = {me} ∪ payers with accounts)
    alt allowed
        S-->>P: saved, rev
    else not an owner
        S-->>P: saved = false, not_an_owner
        P->>P: Fetch server version, keep mine in history, show "Only Amit can change this"
    end
```

### 3.2 Guest joins, then becomes an owner

1. Priya joins through a personal invitation (existing `accept_invite`, now single-use).
2. Her phone writes her member record with her user ID (exists).
3. On its next sync, the creator's phone sees that the guest now has an account. For each expense it created where that member paid, it calls `set_owners` with the list plus Priya.

### 3.3 Backfill of existing records (D-3)

On the first sync after the update, the admin's phone does the following, in batches of 100, retried until done:
1. Lists group records with `owners = null` (new `records_without_owners(space)`).
2. Finds each record's first "Added" activity and its author.
3. Calls `set_owners`.

Records without an activity stay null, so any member can edit them.

## 4. Sync cases

| Case | Handling |
|---|---|
| New expense | As 3.1 |
| Update | `base` revision as today; plus owner check |
| Delete | A `gone` document, same owner check |
| Member joins during sync | Member records are separate documents (exists); owners added by 3.2 |
| Member removed | Existing lock-out and new key; their ownership no longer counts (only active owners) |
| Invitation accepted | Single-use invitation: `use_count` reaches 1, so it's used up |
| Concurrent edits | Later edit wins (exists); owner check runs first |
| Offline | Everything queued as today; an owner refusal after reconnecting is shown on the expense |
| Sync failure | Growing retries (exists); `sync status` line (P2) |

## 5. Security

| Area | Design |
|---|---|
| Authentication | Google only (unchanged) |
| Authorisation | Membership (exists), owners, admin-only settings and roles, all in SQL functions with `security definer` and fixed `search_path` |
| Database access | RLS: select for members; every write through functions; `key_transfers` has no direct access |
| Encryption | Unchanged for records. The phone transfer uses Tink HPKE to the one-time key; the QR code carries the key, so the server can't swap it. |
| Invitation misuse | Hash only on the server, expiry, use limit, single use for personal links, stop for each link |
| Audit history | Activity records, now also for members and roles; written by their author only |
| Deletion | Unchanged: soft delete in documents, account deletion removes server data |
| Member removal | Unchanged: key copy deleted, links stopped, new key |
| Live check | `live_check.sql` gains checks for the new functions (no access without sign-in) |

## 6. Testing

| Layer | New tests |
|---|---|
| Server SQL (`backend/supabase/tests`) | owners on insert, update and delete; admin fallback; settings admin-only; set_role last admin; revoke one invite; single use; transfers (once, same user, expiry); old `push_records` call |
| Domain | tracking builder; mode switching rules; ownership; summary maths; filters; no double counting |
| Data | Room 8 → 9 migration with a 0.9.2-shaped database; format 3 round trip; backfill |
| Screens (Robolectric, Roborazzi) | Members, invitations, mode choice, tracking group, Summary, New Entry selector, sign-out choices, transfer screens, in English and Hindi |
| On the phone | update over 0.9.2; two accounts (EvenUp and the test app) for ownership and invitations; transfer between the two apps isn't possible (different accounts), so the second phone or a reinstall is used |

## 7. Migration and rollback

| Step | Forward | Back |
|---|---|---|
| Server 0008 | Run in Supabase after its tests pass | `push_records` wrapper keeps old phones working; to undo, a `0008_down.sql` drops the column and functions (written and tested with 0008) |
| Server 0009 | Same | Drop the table and functions |
| Room 9 | Automatic on update | No downgrade; the Drive backup made before the update is the safety net (the release notes say to make one) |
