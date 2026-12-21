# V2-02. Market research

**Researched 21 December 2026.** "Verified" means an official help page, app store listing or source code says so. Many vendor help pages are old, so they're marked with how reliable they are. Our own suggestions are kept separate, in section 3.

## 1. What each app does (verified)

### Splitwise (commercial; free with limits, Pro paid)

| Feature | How it works | Source |
|---|---|---|
| Inviting | By email or phone number; you can add bills with people before they "claim" their account | [Help: adding friends](https://splitwise.uservoice.com/knowledgebase/articles/206028-why-do-i-have-to-add-friends-in-order-to-use-split) (older article) |
| Placeholders | On the website a group member can be added by name only. A user reported duplicates when a name-only member later joined by invitation. | Same article; [user request for guests](https://splitwise.uservoice.com/forums/162446-general/suggestions/6336816-add-the-ability-to-add-guests) |
| Permissions | **Anyone in the group can view, edit or delete any expense.** No admin and no roles; deliberately "wiki-style" so anyone can fix mistakes. | [Help: who can edit](https://splitwise.uservoice.com/knowledgebase/articles/89944-why-can-other-people-edit-or-delete-expenses-that), [Help: group admin](https://splitwise.uservoice.com/knowledgebase/articles/264547-can-i-set-a-group-admin-or-set-different-permis) |
| History | Edit history for each expense; deleted groups and bills can be restored | [App Store listing](https://apps.apple.com/app/id458023433) |
| Debt simplification | Optional "simplify debts" per group | App Store listing |

### Tricount (owned by bunq)

| Feature | How it works | Source |
|---|---|---|
| Joining | Anyone with the link can join; no account needed. The app asks "who you are" in the group to calculate your total. | [FAQ: do I need a login](https://www.tricount.com/en/do-i-need-a-login-or-account), [Join page](https://tricount.com/link/join) |
| Removing | A removed participant is notified, can still settle their balance, but can't add expenses or be picked in new ones | [Help center](https://help.tricount.com/d/61447) |
| Statistics, export | The App Store listing says search, charts, categories and export were removed in an update. Not reliable either way. | [App Store listing](https://apps.apple.com/app/id349866256) |
| Bank import | bunq card payments can become expenses (iOS only) | [Features page](https://www.tricount.com/en/features) |

### Settle Up (commercial; ads, Premium paid)

| Feature | How it works | Source |
|---|---|---|
| Read-only access | Members can be given read-only access | [App Store listing](https://apps.apple.com/app/id737534985) |
| Reports | Member statistics, transaction filtering, CSV export by email | Same |
| Offline | Works offline and syncs | Same |
| Receipts, no ads | Premium only | Same |

### SplitPro (open source, self-hosted; [repository](https://github.com/oss-apps/split-pro))

Checked in the README and `prisma/schema.prisma` on GitHub.

| Feature | How it works |
|---|---|
| Inviting | By email (magic-link sign-in, needs an email server), or add an existing friend directly |
| Roles | **None.** `GroupUser` is just group and user. Only the creator is recorded on the group. |
| Ownership data | Each expense keeps `paidBy`, `addedBy`, `updatedBy`, `deletedBy`, and a soft-delete time. This separates creator from payer, as V2 asks. |
| Debt simplification | Optional, **off by default** (`simplifyDebts false`) |
| Other | Archived groups (`archivedAt`), default split per group, activity feed with edits and deletions, recurring expenses, currency conversion, export, push notifications (PWA) |
| Money | All amounts are whole numbers, never floats; leftover paise are spread in a fixed order. EvenUp already does both. |

## 2. Comparison matrix

✓ = verified, ✗ = verified absent, ? = not verifiable, ◐ = partly.

| Capability | Splitwise | Tricount | Settle Up | SplitPro | **EvenUp 0.9.2** |
|---|---|---|---|---|---|
| Placeholder members | ◐ website | ✓ (participants) | ? | ✗ | ✓ guests |
| Link invitation | ? | ✓ | ? | ✓ | ✓ |
| QR invitation | ? | ? | ? | ✗ | ✓ |
| Email invitation | ✓ | ✗ (link sent by email) | ? | ✓ | ✗ |
| Claim a placeholder on joining | ✓ ("claim account") | ✓ ("who you are") | ? | ✗ | ✓ |
| Roles or admins | ✗ | ✗ | ◐ read-only | ✗ | ◐ one admin |
| Edit limited to owner | ✗ | ? | ? | ✗ | ✗ |
| Edit history and restore | ✓ | ? | ? | ✓ feed | ✓ |
| Optional debt simplification | ✓ | ? | ? | ✓ | ✓ |
| Spending-only group mode, no debts | ✗ | ✗ | ✗ | ✗ | ✗ |
| Group statistics | Pro | removed? | ✓ | ✗ | ✗ |
| End-to-end encryption | ✗ | ✗ | ✗ | ✗ | ✓ |
| Works offline | ◐ | ✓ | ✓ | ✗ (web) | ✓ |
| Free with no limits | ✗ | ads | ads | self-host | ✓ |

**Takeaways**

1. None of the four limits editing to an expense's owner. Splitwise deliberately lets everyone edit and relies on history. V2's ownership rule is stricter than the market, so it must not get in the way of fixing mistakes.
2. None of them has a spending-only mode. People use workarounds, such as one person "paying" everything. EvenUp's two modes would be a real difference.
3. Duplicates when a placeholder later joins are a known problem (Splitwise). A personal invitation bound to one guest avoids it.
4. End-to-end encryption is unique to EvenUp. It's why ownership is harder to enforce: the server can't read who paid.

## 3. Our suggestions (not verified competitor features)

| # | Suggestion | Why | Approach |
|---|---|---|---|
| S1 | **Personal invitation for one guest** | Stops the wrong-name problem in point 3 | Single-use link that names the guest inside the secret part of the link; the joiner confirms "Join as Priya?" |
| S2 | List of open invitations with stop for each | Today only "stop all" exists | Show each link with uses left and expiry |
| S3 | Ownership rule with "suggest a change" for others | Stricter than the market without blocking fixes | Others can comment, or ask the owner by a comment with one tap |
| S4 | Spending-only mode | Gap in every app | Payers count as their own share, so balances stay zero |
| S5 | Group statistics | Paid in Splitwise, removed in Tricount | Computed on the phone from decrypted data, free |
| S6 | Archived groups | SplitPro has it | Local flag, hidden from lists and the context selector |
| S7 | Email invitation through the user's own email app | No email server, no cost | Android share sheet with the link filled in |

## 4. Prioritised recommendations

| Priority | Recommendation |
|---|---|
| P0 | Server-enforced ownership (S3); group modes (S4) |
| P1 | Personal invitations (S1), open invitation list (S2), easier recovery, New Entry context selector, group analytics (S5) |
| P2 | Email through the share sheet (S7), archived groups (S6), more report filters, more admins |
| P3 | Server-sent email, read-only members |

## Sources

[Splitwise: who can edit](https://splitwise.uservoice.com/knowledgebase/articles/89944-why-can-other-people-edit-or-delete-expenses-that) ·
[Splitwise: group admin](https://splitwise.uservoice.com/knowledgebase/articles/264547-can-i-set-a-group-admin-or-set-different-permis) ·
[Splitwise: adding friends](https://splitwise.uservoice.com/knowledgebase/articles/206028-why-do-i-have-to-add-friends-in-order-to-use-split) ·
[Splitwise App Store](https://apps.apple.com/app/id458023433) ·
[Tricount FAQ](https://www.tricount.com/en/do-i-need-a-login-or-account) ·
[Tricount help: removing participants](https://help.tricount.com/d/61447) ·
[Tricount features](https://www.tricount.com/en/features) ·
[Tricount App Store](https://apps.apple.com/app/id349866256) ·
[Settle Up App Store](https://apps.apple.com/app/id737534985) ·
[SplitPro repository](https://github.com/oss-apps/split-pro)
