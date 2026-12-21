# 2. Software requirements

**Priority:** **M** = must be in version 1, **S** = should be in version 1 if time allows, **L** = later.

## 2.1 Functional requirements

### Account and app lock

| ID | Requirement | Priority |
|---|---|---|
| AC-1 | Use personal tracking without signing in. Signing in is needed only for groups and cloud sync. | M |
| AC-2 | Sign in with Google. | M |
| AC-3 | On first sign-in, show a recovery code and confirm that the user saved it. | M |
| AC-4 | Lock the app with fingerprint or face, with an app PIN as fallback. | M |
| AC-5 | Create a new recovery code from a signed-in phone. The old code stops working. | M |
| AC-6 | Delete the account and its cloud data from inside the app. | M |
| AC-7 | Sign in with a passkey. | L |

### Personal money

| ID | Requirement | Priority |
|---|---|---|
| PE-1 | Add, edit and delete an expense or income. Deleting offers Undo, and items stay restorable for 30 days. | M |
| PE-2 | Keep cash, bank, wallet and credit card accounts, each with a starting balance. | M |
| PE-3 | Transfer between accounts without counting it as spending. | M |
| PE-4 | Record a refund, which lowers spending. | M |
| PE-5 | Use built-in categories and create custom ones with an icon and colour. | M |
| PE-6 | Add several tags to an entry. | M |
| PE-7 | Set recurring entries (daily, weekly, monthly, yearly). Each rule either asks first or adds automatically. | M |
| PE-8 | Set a monthly budget overall and per category. | M |
| PE-9 | Search and filter by text, date, category, account, tag and amount. | M |
| PE-10 | Suggest a category from earlier entries for the same merchant. | S |

### Groups

| ID | Requirement | Priority |
|---|---|---|
| GR-1 | Create a group with a name, icon and one currency. | M |
| GR-2 | Invite by link or QR code. Invites expire after 7 days and can be cancelled. | M |
| GR-3 | Add a guest by name. If they join later, link them to their login and keep their history. | M |
| GR-4 | Add an expense with one or more payers. | M |
| GR-5 | Split equally, by exact amount, by percentage, by shares, or by item. | M |
| GR-6 | Show who owes whom, with the fewest payments that settle the group. | M |
| GR-7 | Record a settlement, in full or part. The other person is notified. | M |
| GR-8 | Comment on an expense and attach a receipt. | M |
| GR-9 | Show an activity history of adds, edits, deletes and joins. | M |
| GR-10 | Remove a member or leave a group. The app warns if a balance is not settled. | M |
| GR-11 | Offer a UPI link that opens the user's own payment app with the amount filled in. The app never moves money. | S |
| GR-12 | Use a different currency per group with conversion. | L |

### Item-level split

1. Add items by hand or from a receipt.
2. Tap the people who shared each item. An item can have unequal portions, such as 2 of 3 slices.
3. Tax, service charge, tip and discount are divided in proportion to what each person's items cost.
4. The shares always add up to the bill exactly.

**Example 1: from the brief**

| Item | Price | Eaten by |
|---|---|---|
| Pizza | ₹500 | A and B |
| Coke | ₹100 | A |
| Fries | ₹200 | C |

Result: **A ₹350, B ₹250, C ₹200** (total ₹800).

**Example 2: the same bill plus 5% GST (₹40)**

Each person's tax follows their items: A ₹17.50, B ₹12.50, C ₹10.
Result: **A ₹367.50, B ₹262.50, C ₹210** (total ₹840).

**Leftover paise.** ₹100 split three ways is ₹33.34 + ₹33.33 + ₹33.33. The person who gets the extra paisa is chosen from the expense's ID, so every phone picks the same person and it is not always the same one.

### Receipts

| ID | Requirement | Priority |
|---|---|---|
| RC-1 | Take a photo or pick one from the gallery. | M |
| RC-2 | Read text on the phone and suggest merchant, date, total and items. | M |
| RC-3 | Show the suggestions beside the photo for correction. Nothing saves by itself. | M |
| RC-4 | Warn when items and tax do not add up to the total. | M |
| RC-5 | Shrink to about 200 KB and encrypt before storing or uploading. | M |
| RC-6 | Delete the cloud copy after 90 days. Copies already on phones stay. | M |
| RC-7 | Ask the group to share an expired photo again. | S |

### Bank SMS

| ID | Requirement | Priority |
|---|---|---|
| SM-1 | Accept a bank message through Android's share menu, text selection menu or paste. | M |
| SM-2 | Detect amount, merchant, UPI reference, last digits of the account, and whether money went in or out. | M |
| SM-3 | Show "Detected ₹650 spent at Amazon. Add to expenses?" **Never save without confirmation.** | M |
| SM-4 | Ignore messages that contain a one-time password. | M |
| SM-5 | Warn if the same message was already added. | M |
| SM-6 | Detect new messages automatically. Only in a Play Store version, after Google approves it. | L |

The app does **not** ask for SMS permission in version 1.

### Barcode and QR

| ID | Requirement | Priority |
|---|---|---|
| QR-1 | Scan a group invite QR code. | M |
| QR-2 | Scan a product barcode and suggest name and category. | L |
| QR-3 | Suggest the price you last paid for that product. | L |
| QR-4 | Allow every suggested value to be edited. | L |

### Dashboard and analytics

| ID | Requirement | Priority |
|---|---|---|
| DA-1 | Spending today, this week and this month, compared with the previous period. | M |
| DA-2 | Category breakdown. Tapping a category shows its entries. | M |
| DA-3 | Income against expense by month. | M |
| DA-4 | What you owe and are owed across all groups. | M |
| DA-5 | Upcoming recurring entries. | M |
| DA-6 | Planned against actual spending, with an early warning at 80%. | M |
| DA-7 | Home screen widget with today's spending and a quick-add button. | S |

### Sync, backup and notifications

| ID | Requirement | Priority |
|---|---|---|
| SY-1 | Every feature except joining a group and inviting works offline. | M |
| SY-2 | Changes reach other members' phones in near real time when online. | M |
| SY-3 | Show sync state honestly: synced, waiting, or needs attention. | M |
| SY-4 | If two people edit the same expense, keep the later edit, save the other, and tell both people. | M |
| SY-5 | Restore everything on a new phone with Google sign-in and the recovery code. | M |
| SY-6 | Back up weekly to the user's own Google Drive, encrypted. | M |
| SY-7 | Export to CSV and PDF, and to an encrypted backup file. | M |
| SY-8 | Notify about group changes, settlements, recurring entries and budgets. Each type can be turned off. | M |

## 2.2 Rules that keep the numbers right

1. Money is a whole number of paise. Decimals are never used.
2. Balances are calculated from entries, never stored as the source of truth.
3. An expense, its items, payers and shares are saved together or not at all.
4. In every expense, the payers' total and the shares' total both equal the bill.
5. All balances in a group add up to zero.
6. **Spending** = personal expenses − refunds + your *share* of group expenses.
7. **Account balance** = what actually left or entered the account, including the full amount you paid for a group and any settlements.
8. Expense records are never deleted automatically. Only cloud receipt photos expire.

## 2.3 Non-functional requirements

Speed figures are design targets. They get measured on a real mid-range phone during the build.

| Area | Requirement |
|---|---|
| Speed | Cold start under 1.5 s. Saving an expense feels instant. Lists stay smooth with 10,000 entries. |
| Sync | A change reaches an online member with the app open in under 3 s. |
| Security | AES-256 encrypted phone database, keys protected by Android Keystore, end-to-end encryption for group **and** personal data, biometric lock with PIN fallback. Details in [08-security.md](08-security.md). |
| Reliability | No data loss if the app is killed while saving or syncing. |
| Scale | Comfortable for 50 people and 10 years of records on free plans. Moving to paid plans needs no redesign. |
| Accessibility | Works with TalkBack, 200% text size, 48 dp touch targets, and never relies on colour alone. |
| Languages | English and Hindi from the start. Indian number grouping (₹1,23,456). No text fixed in code. |
| Privacy | No advertising or usage tracking. Crash reports contain no amounts, names or messages. |
| Devices | Android 8.0 (API 26) and above, targeting Android 16 (API 36). |
| Cost | ₹0 a month. No payment card attached to any service. |

## 2.4 Backup strategy

| What happens | How data comes back |
|---|---|
| Phone lost | Sign in on a new phone and enter the recovery code |
| Recovery code lost, phone still works | Create a new code in Settings |
| Phone **and** recovery code lost | Personal data **cannot be recovered**. Group data returns when a member sends a new invite. |
| Supabase is paused | The app keeps working offline and syncs after the project is resumed |
| Supabase data is lost | Phones hold full copies and upload them again |
| Entry deleted by mistake | Restore within 30 days |
| Receipt expired in the cloud | It is still on phones that opened it and in those people's Drive backups |
