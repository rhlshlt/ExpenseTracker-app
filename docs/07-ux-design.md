# 7. UX design

## 7.1 Principles

1. **Amount first.** Adding starts with the number pad already open.
2. **Never block.** Saving is instant. Sync happens quietly.
3. **Undo instead of "Are you sure?"** Confirm only what cannot be undone.
4. **Show the working.** Every balance can be opened to see how it was reached.
5. **Calm with money.** Owing is shown plainly, never in alarming red.

## 7.2 Look and feel

| Element | Decision |
|---|---|
| Design system | Material 3, light and dark, with optional colours from the user's wallpaper |
| Amounts | Large, with equal-width digits so columns line up. Indian grouping: ₹1,23,456.50 |
| Owed and owing | Colour **plus** words and an arrow, never colour alone |
| Motion | An expense row grows into its detail screen. Motion is reduced if the phone asks for it. |
| Touch | 48 dp targets, with main actions in thumb reach |
| Feedback | Light vibration on save and when assigning items |

## 7.3 Navigation

```mermaid
flowchart TD
    SP["Splash"] --> ON["Onboarding"] --> HOME
    SP --> LK["App lock"] --> HOME
    HOME["Home"] --- TR["Transactions"] --- GRP["Groups"] --- AN["Analytics"]
    HOME --> NOTI["Notifications"]
    HOME --> SET["Settings"]
    HOME --> ADD["Add expense"]
    TR --> DET["Expense detail"] --> RV["Receipt viewer"]
    GRP --> GD["Group detail"]
    GRP -->|first time| LOGIN["Google login and recovery code"]
    GD --> ADD
    GD --> DET
    GD --> SETL["Settle up"]
    ADD --> SPLIT["Split by item"]
    ADD --> SCAN["Scan receipt"] --> SPLIT
    SHARE["Shared bank SMS"] --> CONF["Confirm entry"] --> TR
    INV["Invite link or QR"] --> JOIN["Join group"] --> GD
```

Four tabs and one central **Add** button. Sign-in appears only when someone first opens Groups or turns on cloud sync.

## 7.4 Key journeys

| Journey | Steps |
|---|---|
| Add a simple expense | Add → amount → category → Save |
| Split a restaurant bill | Add → scan → check items → tap people → Save |
| Add from a bank SMS | Share message → check → Add |
| Join a group | Open link → Google sign-in → save recovery code → "Are you one of these guests?" → group |
| Settle up | Group → Settle up → choose person → Record payment |
| Move to a new phone | Install → Google sign-in → recovery code → data returns |

## 7.5 Wireframes

### Splash and onboarding
Splash shows only the logo while the database opens, with no artificial delay. Onboarding is three short screens: what the app does, how your data is protected, and choosing accounts to track. **Skip** is always available.

### Login and recovery code
```
┌──────────────────────────────┐   ┌──────────────────────────────┐
│ ←                            │   │  Save your recovery code     │
│                              │   │                              │
│   Share expenses with        │   │  ┌────────────────────────┐  │
│   your group                 │   │  │  KP7M  4XQ2  N9TD      │  │
│                              │   │  │  W3HC  8RVE  Z6JA      │  │
│   Your data is locked before │   │  └────────────────────────┘  │
│   it leaves this phone.      │   │  Without it, nobody can      │
│   We cannot read it.         │   │  restore your data on a new  │
│                              │   │  phone. Not even us.         │
│  [ G  Continue with Google ] │   │                              │
│                              │   │  [ Save to file ] [ Copy ]   │
│  Not now                     │   │  [ I have saved it        ]  │
└──────────────────────────────┘   └──────────────────────────────┘
```
The next step asks for two groups from the code, to check it was really saved. (The code shown is an example; the final length is set in phase 3.)

### Home
```
┌──────────────────────────────┐
│ December           🔔2   (A) │
│                              │
│ Spent this month             │
│ ₹18,240.50                   │
│ ₹1,320 less than November    │
│                              │
│ Today ₹420   Week ₹3,150     │
│                              │
│ Budget   ▓▓▓▓▓▓▓░░░  73%     │
│ ₹6,759.50 left, 18 days      │
│                              │
│ Groups                       │
│ You are owed ↙       ₹472.50 │
│ You owe ↗            ₹120.00 │
│                              │
│ Coming up                    │
│ Rent         1 Jan   ₹12,000 │
│                              │
│ Recent               See all │
│ 🍽 Dinner, Goa trip  ₹367.50 │
│    your share of ₹840        │
├──────────────────────────────┤
│ Home   List  (+) Groups  Stats│
└──────────────────────────────┘
```

### Add expense
```
┌──────────────────────────────┐
│ ✕   Expense ▾           📷   │
│                              │
│            ₹840              │
│                              │
│ What for?   Dinner           │
│ 🍽 Food  🚕 Travel  🛒 Shop › │
│                              │
│ Paid from   Beta ••42      › │
│ Date        Today          › │
│ Share with  Goa trip       › │
│ Split       By item        › │
│ + Note, tag, repeat          │
│                              │
│   1      2      3            │
│   4      5      6            │
│   7      8      9            │
│   .      0      ⌫            │
│ [           Save           ] │
└──────────────────────────────┘
```
The last used account and the likely category are filled in already.

In the app, the tabs are Home, Entries, Groups and Analytics. The transaction list is called **Entries** on screen because "Transactions" does not fit on narrow phones. At large text sizes the tabs show icons only.

### Split by item
```
┌──────────────────────────────┐
│ ←  Who had what?             │
│ (Asha)  (Bilal)  (Chen)  All │
│  ₹367.50  ₹262.50  ₹210.00   │
│                              │
│ Pizza                 ₹500   │
│ ● Asha  ● Bilal  ○ Chen      │
│                              │
│ Coke                  ₹100   │
│ ● Asha  ○ Bilal  ○ Chen      │
│                              │
│ Fries                 ₹200   │
│ ○ Asha  ○ Bilal  ● Chen      │
│                              │
│ GST 5%, by share       ₹40   │
│ + Add item                   │
│                              │
│ ✓ Adds up to ₹840            │
│ [           Done           ] │
└──────────────────────────────┘
```
- Select a person, then tap every item they had. This is quicker than opening each item. Tapping names under an item also works.
- Shares at the top update live.
- Press and hold a name to set unequal portions.
- **Done** stays off until every item has someone and the total matches. A line explains what is missing.

### Expense detail
```
┌──────────────────────────────┐
│ ←                    ✎   ⋮   │
│ Dinner                       │
│ ₹840.00                      │
│ 12 Dec · Food · Goa trip     │
│ Asha paid ₹840               │
│                              │
│ Asha    Pizza ½, Coke ₹367.50│
│ Bilal   Pizza ½       ₹262.50│
│ Chen    Fries         ₹210.00│
│ Tax included by share        │
│                              │
│ [receipt photo]              │
│                              │
│ Bilal: I had 2 slices 😅     │
│ History: edited by Asha    › │
│ [ Write a comment          ] │
└──────────────────────────────┘
```

### Receipt viewer
Full screen with pinch zoom and share. If the photo has expired: "This photo is no longer in the cloud. **Ask for photo**".

### Groups and group detail
```
┌──────────────────────────────┐   ┌──────────────────────────────┐
│ Groups                    +  │   │ ←  Goa trip          👤+  ⋮  │
│ Overall you are owed ₹352.50 │   │ You are owed ₹472.50         │
│                              │   │ [ Settle up ]  [ Balances ]  │
│ 🏖 Goa trip                  │   │                              │
│    3 people                  │   │ December                     │
│    you are owed ↙   ₹472.50  │   │ 12  Dinner                   │
│                              │   │     Asha paid ₹840           │
│ 🏠 Flat                      │   │     you lent ↙      ₹472.50  │
│    4 people                  │   │ 11  Cab                      │
│    you owe ↗        ₹120.00  │   │     Bilal paid ₹600          │
│                              │   │     settled                  │
│ 👪 Family                    │   │                              │
│    settled up ✓              │   │              [ + Add ]       │
└──────────────────────────────┘   └──────────────────────────────┘
```

### Settle up
```
┌──────────────────────────────┐
│ ←  Settle up                 │
│ 2 payments settle everyone   │
│                              │
│ Bilal → Asha         ₹262.50 │
│ [ Record payment ]           │
│                              │
│ Chen → Asha          ₹210.00 │
│ [ Remind ]  [ Record ]       │
│                              │
│ How is this worked out?    › │
└──────────────────────────────┘
```
Recording a payment only notes that it happened. The app never moves money.

### Analytics
Month picker on top, then category breakdown as sorted bars, income against expense over six months, planned against actual per category, and top merchants. Tapping any bar opens the entries behind it. Each chart also has a text summary for screen readers.

### Notifications
Grouped by day. Each opens the related item. Conflicts read: "Bilal also edited Dinner. His later version was kept. **See yours**".

### Settings
Account and recovery code · App lock · Accounts and categories · Budgets · Notifications · Sync and backup · Export · Language and theme · Delete account.

### Confirm a bank SMS
Built as the normal add-entry form, filled in from the message, so everything can be corrected in a familiar place. A card at the top says what was found or missing. The sketch shows the idea.
```
┌──────────────────────────────┐
│ Detected ₹650 at Amazon      │
│ Add to expenses?             │
│                              │
│ Amount      ₹650.00        ✎ │
│ Merchant    Amazon         ✎ │
│ Category    Shopping       ✎ │
│ Account     Beta ••42      ✎ │
│ Date        12 Dec         ✎ │
│                              │
│ [ Discard ]        [  Add  ] │
└──────────────────────────────┘
```

## 7.6 Empty states

| Screen | Message | Action |
|---|---|---|
| Home | Add your first expense to see where your money goes | Add expense |
| Transactions, filtered | Nothing matches these filters | Clear filters |
| Groups | Split trips, rent or dinners. Friends without the app can be included too. | Create group |
| Group detail | No expenses yet | Add expense |
| Analytics | Charts appear after a few entries | Add expense |
| Budgets | Set a limit and see how the month is going | Set budget |
| Notifications | You're all caught up | none |

## 7.7 Error states

Each message says what happened, whether data is safe, and what to do.

| Situation | Message |
|---|---|
| Offline | Small "Offline" label. Changes are saved and will sync later. No pop-up. |
| Sync keeps failing | 3 changes have not synced. They are safe on this phone. **Try again** |
| Invite expired or cancelled | This invite no longer works. Ask for a new one. |
| Wrong recovery code | That code does not match. Check for mixed-up characters. |
| Items do not add up | Items come to ₹760 but the bill is ₹840. Add the missing ₹80 or change the total. |
| Receipt unreadable | We could not read this photo. Retake it in better light or enter the bill yourself. |
| Bank SMS not understood | We could not find an amount. Enter it yourself. |
| One-time password shared | This message contains a one-time password, so it was ignored. |
| Removed from group | You are no longer in Goa trip. Your own payment records are kept. |
| Older app version | Someone used a newer version to edit this. Update to change it. |
| Storage full | This phone is out of space, so the photo was not saved. The expense was. |

## 7.8 Accessibility checks for every screen

- Reads sensibly with TalkBack, including amounts ("eight hundred forty rupees").
- Works at 200% text size without cutting off amounts.
- Text contrast of at least 4.5:1 in both themes.
- Every swipe action also has a button or menu item.
- Hindi text fits without shrinking.
