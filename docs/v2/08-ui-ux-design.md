# V2-08. UI and UX design

Follows the existing look (Material 3, the app's colours, English and Hindi) and the [UX design](../07-ux-design.md). Only the screens below change. Wireframes are text sketches; the screenshot tests become the real reference.

**Shared rules for every screen**
- **Loading:** a thin progress bar at the top; never a blank screen.
- **Offline:** everything saves on the phone. A small line says "Saved on this phone. It will sync when you're online." Server-only actions say "Needs internet." These are inviting, roles, transfer and stopping links.
- **Errors:** one sentence saying what happened and what to do, using the existing wording style.
- **Refused by permission:** "Only Amit can change this" with **Suggest a change**.
- **Accessibility:** every icon has a label; touch targets are at least 48 dp; chips announce "selected"; colour is never the only signal; works with large text.

## Flow 1: Create group

```
┌ New group ───────────────────────┐
│ Name  [Goa Trip            ]     │
│ Kind  (Trip)(Home)(Family)…      │
│ What is this group for?          │
│ ( ) Track group spending         │
│     Everyone records what they   │
│     spent. No debts.             │
│ ( ) Split expenses & settle up   │
│     Work out who owes whom.      │
│ People                           │
│ You · Admin                      │
│ [+ Add person]  Suggested: Amit  │
│ ▸ Fewest payments  [on]  (split) │
│              [ Create group ]    │
└──────────────────────────────────┘
→ "Group created" sheet: [Invite people] [Later]
```

- **Validation:** a name is required. A mode is required; the Create button stays disabled and says "Choose what the group is for".
- **Empty:** no suggestions for a first group.
- The **Fewest payments** switch appears only for split.

## Flow 2: Invite member

Group menu → **Members**:

```
┌ Members · Family ────────────────┐
│ Asha (you) · Admin              │
│ Amit · Member            ⋮       │
│ Priya · Invited          ⋮       │
│ Guest 1 · Guest  [Invite]        │
│ Left: Sam                        │
│ Open invitations                 │
│ For Priya · 1 use · 6 days [Stop]│
│ Anyone · 8 of 10 left · 2 days   │
│                         [Stop]   │
│ [ New link for anyone ]          │
└──────────────────────────────────┘
```

- `⋮` on a member (admins): Make admin, Remove.
- **Invite** on a guest → sheet: QR code, **Send link**, **Send by email** (your email app), **Copy**.
- Members who aren't admins see the list without the Invite, Stop and `⋮` actions.
- **Recipient** (personal link): "Asha invited you to *Family* as **Priya**. You'll see all of the group's expenses." [Join as Priya] [This isn't me]. "This isn't me" ends without joining.
- **States:** expired or used ("This invitation doesn't work any more. Ask Asha for a new one."); not signed in (existing sign-in step); already a member (exists).

## Flow 3: Placeholder member

Create group → add "Guest 1" → record expenses with Guest 1 as payer or participant → Members → **Invite** next to Guest 1 → Priya joins as Guest 1, who is renamed to her own name if she changes it → history, balance and expenses stay; the creator's phone makes her an owner of what she paid.

The activity shows "Priya joined as Guest 1".

## Flow 4: Add expense

```
┌ New entry ───────────────────────┐
│ For: (Personal)(Goa Trip)(Family)▾│
│ ...existing personal form...     │
│            [ Save ]              │
└──────────────────────────────────┘
Choosing "Goa Trip":
│ For: (Personal)(●Goa Trip)(Family)│
│ ...existing group form...        │
│        [ Save to Goa Trip ]      │
```

- More than 5 groups: the last chip is "More ▾", which opens a menu.
- Switching with typed data: "Move what you typed to Goa Trip? Tags and the note stay personal." [Move] [Cancel]
- Tracking group: amount, title, category, date, **Paid by** (you, preselected; more payers possible). No split section.
- Validation as today; payers must add up to the total.

## Flow 5: Report

Entries → filter icon → sheet:

```
Show: (All)(Personal)(Goa Trip ▾)
Dates: (Today)(Yesterday)(This week)(Last week)(This month)(Last month)(Range)
[Group only] Added by ▾  Paid by ▾  Part of ▾
Category ▾  Tag ▾  Account ▾  Amount from–to
                 [ Show 23 entries ]
```

- The total line says "Your share: ₹4,200" (All or Personal) or "Group total: ₹18,600" (a group).
- **Export** in a group context: CSV or PDF of that group.
- **Empty:** "Nothing matches these filters" with **Clear filters**.

**Group Summary tab** (group screen tabs: Expenses | Summary | History):
- Total for the period.
- Contributions as bars per person.
- Split groups only: shares and balances.
- By category, monthly trend and largest expenses.
- Every row opens the filtered list.

## Flow 6: Recovery

**New phone, signed in, keys missing:**
```
┌ Unlock your data ────────────────┐
│ Use your other phone             │
│ [ Show code to scan ]            │
│ Or enter your recovery code      │
│ [ Enter recovery code ]          │
└──────────────────────────────────┘
```

**Old phone:** Settings → Account → **Add a phone** → PIN or fingerprint → camera → "Send your keys to the new phone?" [Send] → "Done".

| State | Message |
|---|---|
| Expired (10 minutes) | "This code has expired. Show a new one." |
| Different Google account | "Both phones must use the same Google account." |
| Offline | "Needs internet on both phones." |

**Sign out:**
- [Sign out] keeps the keys on this phone.
- [Sign out and remove keys from this phone] adds the warning "You'll need your recovery code or another phone to unlock again."

**Recovery code screen:** adds **Save to Google Password Manager**. Declining or failing changes nothing.

## Home and Entries

No redesign. The only change: a tracking group expense on Home and in Entries shows "Paid · Family" instead of a share.
