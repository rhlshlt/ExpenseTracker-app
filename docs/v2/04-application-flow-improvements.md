# V2-04. Application flow improvements

**Status: proposal.** Each section gives the options, a recommendation and the open decisions (marked **D-n**, collected in [00](00-proposed-scope.md)). Home and Entries stay as they are, apart from the small changes listed.

## 1. Members and invitations

### 1.1 Where members are managed

| Option | How | For | Against |
|---|---|---|---|
| A. Within each group (today) | Members belong to a group | Simple; matches encryption, one key per group | Retyping the same names in every group |
| B. Global contacts list | People you know, reused in groups | Faster group creation | Server would learn who knows whom, or a separate encrypted contacts space is needed |
| **C. Within groups, with suggestions** | Still per group, but "Add people" suggests people from your other groups (read from your phone) | Faster, no new data on the server | Suggestions only from groups you're in |

**Recommendation: C.** No server change, no new privacy cost.

### 1.2 Kinds of member

| Kind | Meaning | Shown as |
|---|---|---|
| Admin | Account, active | Name · Admin |
| Member | Account, active | Name |
| Guest | Name only, no account | Name · Guest |
| Invited | Guest with a personal invitation open | Name · Invited |
| Former | Left or removed; kept for older expenses | Name · Left |

### 1.3 Invitations

| Option | How | Cost | Recommendation |
|---|---|---|---|
| Shared link and QR (today) | One link for up to 10 people, 7 days | 0 | Keep |
| **Personal invitation for a guest** | "Invite Priya" makes a single-use link. The guest's ID sits in the secret part after `#`, so the server never sees it. Priya sees "Join *Family* as Priya?" and confirms. | 0 | **Add (P1)** |
| **Email through your own email app** | "Send by email" opens your email app with the address, subject and link filled in. Sent from your own address. | 0 | **Add (P2)** |
| Email sent by our server | A server function emails the link | Supabase's built-in email reaches only the project team. A free email service would mean a new account (for example Brevo: 300 emails a day), storing recipients' addresses on the server, and a sender domain. **Possible cost and privacy impact.** | Not now (P3) |

**Invitation lifecycle**

```mermaid
stateDiagram-v2
    [*] --> Open: admin creates
    Open --> Used: joined (single use) / use limit reached
    Open --> Expired: 7 days
    Open --> Stopped: admin stops it, or member removed, or new group key
    Used --> [*]
    Expired --> [*]
    Stopped --> [*]
```

**New screen: Members** (from the group menu): members by kind, plus **Open invitations** with who it's for, uses left and expiry, and **Stop**, **Send again** (same link if still valid) and **New link**.

**Edge cases**

| Case | Behaviour |
|---|---|
| Existing user | Opens the app, confirms, joins |
| New user | Join page → install page → sign in → recovery code → confirm → joins |
| Expired, used or stopped | "This invitation doesn't work any more. Ask for a new one." (exists) |
| Two invitations for one guest | Making a new one stops the old one |
| Wrong email address | Nothing joins until someone opens the link; the admin can stop it |
| Wrong person opens a personal link | They see the name and can decline. The admin sees "Priya joined" in the activity and can remove them. |
| Replay | Single use, hash only on the server, expiry; already the case for shared links |
| Already a member | "You are already in this group" (exists) |

Identities are never merged by name or email: joining as a guest always takes the joiner's own confirmation, and a personal invitation also shows the admin's intention.

### 1.4 Roles

| Can | Admin | Member |
|---|---|---|
| Change group name, icon, mode, settings | ✓ | ✗ |
| Add guests | ✓ | ✓ (**D-1**) |
| Invite, stop invitations | ✓ | ✗ |
| Remove members, make someone admin | ✓ | ✗ |
| Add expenses and settlements | ✓ | ✓ |
| Edit or delete an expense | Owners only (section 2) | Owners only |
| See everything, reports, analytics | ✓ | ✓ |

More than one admin allowed. An admin can't remove the last admin. Enforced on the server: `set_role` in migration `0008`; inviting and removing already check for admin.

## 2. Expense ownership

### 2.1 Who owns an expense

| Option | Owners | For | Against |
|---|---|---|---|
| A. Everyone (today, like Splitwise) | Any member | Anyone fixes mistakes | Doesn't meet the requirement |
| B. Creator only | Who added it | Simple, verifiable on the server | The payer can't fix their own expense |
| **C. Creator and payers with an account** | Who added it, plus every payer who has joined | Meets the requirement | The server must store the owner list (see the privacy note in [03, section 6](03-encryption-recovery-design.md)) |
| D. Creator, plus payer confirmation | Payer confirms before it counts | Strongest | Extra step for every expense |

**Recommendation: C**, with:
- Others can comment, and a **Suggest a change** button sends the owner a comment.
- Admins don't get edit rights to others' expenses unless you choose so (**D-2**).
- Settlements: owned by whoever recorded it and both people in it.
- An expense paid by a guest: owned by its creator. When the guest joins, the creator's phone adds them as an owner on its next sync. It can check this, because it can read who paid.

### 2.2 Enforced on the server

- Migration `0008` adds `owners uuid[]` to `records`. `push_records` refuses a change or delete of an existing group record if the caller isn't an owner.
- Only an owner can change the owner list.
- **Existing records** (no owner list): **D-3**. Recommended: the admin's phone fills them in from history, using the first "Added" version's author. Records without history stay open to every member.
- The app hides Edit and Delete for non-owners and shows "Added by Asha · Paid by Amit".
- A 0.9.x phone trying to change someone else's expense gets a refusal, keeps it in history and syncs the owner's version.

## 3. Group creation flow

Today it's a single screen. Proposed: still one screen, with the order and clarity improved. No wizard, to keep it simple:

1. Name and kind (exists)
2. **Mode**: "Track group spending" or "Split expenses and settle up" (new, required, nothing preselected — **D-4**)
3. People: suggestions from other groups, add guests by name (exists)
4. Settings: "Fewest payments" (only for split mode)
5. **Create**, then an optional "Invite people now" sheet

## 4. Shared visibility and activity

| Need | Today | V2 |
|---|---|---|
| Others see new expenses | Yes, synced with a push message | Same |
| Creator shown | In history only | On the expense: "Added by Asha" |
| Payer shown | Yes | Same |
| Activity for expenses and settlements | Yes, with every version | Same |
| Activity for members | No | Joined, left, removed, made admin, invitation used |
| Notifications | One per change | Mute per group; option "only when I'm involved" (**P2**) |
| Offline, conflicts | Later edit wins; other version kept | Same; an ownership refusal is shown as "Only Amit can change this" |

## 5. New Entry: Personal or group

| Option | How | Recommendation |
|---|---|---|
| **A. Selector on New Entry, opens the group form** | A row at the top: Personal, then groups. Choosing a group shows the existing group form (payers, split) under the same header. | **Recommended.** Reuses both working forms. |
| B. One merged form | Rewrite both forms into one | Too much rework and regression risk |

- **Component:** filter chips in a scrolling row for up to 5 groups; a drop-down menu for more. Archived and left groups aren't listed.
- **Changed 22 December 2026:** the chips became one "For" button that opens a list, with an optional "Start with my choice next time". It sits below the category, within reach of a thumb.
- **Default:** Personal; opening New Entry from inside a group preselects that group (**D-5**: or remember the last choice).
- **Safety:** the Save button names the destination: "Save to Goa Trip". Switching from Personal to a group with text typed asks first. Personal fields (account, tags) never go to the group; your account is only used for your own part.
- Mode rules: in a tracking group no split is shown, only "Paid by".

## 6. Group modes

### 6.1 Behaviour

| | Track group spending | Split expenses and settle up (today) |
|---|---|---|
| Expense form | Title, amount, category, date, paid by (one or more) | As today |
| Group screen | Total spent, each person's contribution, list | As today: owes, gets back, settle up |
| Hidden | You owe, you're owed, settle up, fewest payments, outstanding balances | Nothing |
| Your personal entries | **D-6**: what you paid counts as your spending (recommended), or nothing is counted | Your share counts, as today |

**How it's stored:** the mode is a field in the encrypted group settings, so the server sees nothing new. In a tracking group each payer's share equals what they paid. Existing debt calculations then give zero for everyone without any special case, and reports can still add up contributions.

### 6.2 Switching modes

| Switch | Recommendation |
|---|---|
| Tracking → Split | Allowed for admins. Old expenses stay "each paid their own", so no debts appear for the past; only new expenses are split. Shown in the activity. |
| Split → Tracking | Allowed only when everyone is settled (all balances zero). Otherwise: "Settle up first." Nothing is recalculated or erased. |
| Existing groups | All become "Split expenses and settle up", which is how they work today |

## 7. Reports (Entries and export)

Entries keep their look. The filter sheet gains:

| Filter | Today | V2 |
|---|---|---|
| Dates | This month, last month, this year, range | Add today, yesterday, this week, last week (P2) |
| Context | Personal only | Personal, one group, all groups (P1) |
| Member | — | Added by, paid by, part of (group context only) (P1) |
| Category, tag, amount, text, account | ✓ | Same |
| Payment method | Accounts serve this | Same |
| Receipt | — | Not possible until receipts are decided |
| Settlement | — | Expenses or settlements (P2) |

- **Group reports:** in a group context, the list shows group expenses with totals by member and category, and CSV or PDF export of that group (P1).
- **No double counting:** in "All", a group expense shows once with your share. In a group context, it shows with the full amount. The total line always says which.
- Sorting by date or amount (P2). Saved filters (P3).
- Permissions: reports show only what's already on your phone, which is only what you're allowed to see.
