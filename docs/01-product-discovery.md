# 1. Product discovery

## The product in one paragraph

An Android app that tracks your own money and the money you share with friends or family in one place. It works without internet, encrypts everything before it leaves the phone, and costs nothing to run for a small group.

## Who it is for

| Person | What they need |
|---|---|
| The organiser | Pays the bill, adds it in seconds, knows who owes what |
| The group member | Opens an invite, sees their share, checks it is fair |
| The person without the app | Is included in splits without installing anything (a "guest") |
| The careful budgeter | Sees planned against actual spending each month |

First audience: a small private group on Android phones, mostly in India. INR is the default currency.

## Competitors

| App | What it does well | Gap we can use |
|---|---|---|
| Splitwise | The reference for group balances and settling up | Its free plan limits how many expenses you can add per day. Sources disagree on the number (2 to 4) and Splitwise does not publish one. |
| Split Pro | Free, open source (MIT), exact money handling | No item-level splitting in its data model, one payer per expense, web app only, and the server can read all data |
| Google Pay India | Split a bill inside a chat and pay at once | Handles bill splitting, not full personal tracking or budgets |
| Axio (formerly Walnut) | Logs spending automatically from bank SMS | Needs access to your SMS inbox, and misses cash |
| Money Manager | Accounts, budgets, recurring entries, detailed reports | Strong personal tracking; shared expenses are not its focus |
| Wallet (BudgetBakers) | Budgets and account overview | Shared expenses live in a separate BudgetBakers product, ShareCost |
| CRED | Polished visual design | Useful as a design reference only. Its expense features were not verified. |
| Family expense apps | One shared household budget | Little privacy between members |

The competitor review used public articles and store pages, several written by rival app makers. Treat it as direction, not proof.

## Opportunities

1. **Personal and shared money together.** When you pay ₹840 for a group and your share is ₹367.50, your bank balance should fall by ₹840 but your spending should rise by only ₹367.50. Many people do this by hand.
2. **Fair item splitting without a paywall.** Tap people onto the items they had; tax and tip follow automatically.
3. **Real privacy.** Amounts, merchants and receipts are unreadable to the server.
4. **Speed.** An everyday expense in under 10 seconds, from the app, a widget or a shared bank SMS.
5. **Works offline**, such as while travelling, which is when groups spend most.

## What we borrow, and from whom

| Idea | Inspired by |
|---|---|
| Simplified debts, activity feed, settle up | Splitwise, Split Pro |
| Whole-number money, balances calculated from expenses, fair handling of leftover paise | Split Pro |
| Accounts and planned-against-actual budgets | Wallet, Money Manager |
| Filling in an expense from a bank SMS | Axio, but only for messages you choose to share |
| Calm, confident use of type and motion | CRED |

## Version 1 scope

| Include | Leave out for now | Why it waits |
|---|---|---|
| Personal expenses, income, transfers, accounts | Automatic SMS reading | Android blocks side-loaded apps that ask for SMS access |
| Categories, tags, budgets, recurring entries | Barcode and product QR scanning | Useful but not central; price data is not reliable |
| Dashboard and analytics | Passkeys | Supabase still marks them experimental |
| Groups, guests, item splitting, settle up, comments | Email codes | Supabase's free email does not reach ordinary users |
| Receipt photos with OCR | Currency conversion | One currency per group is enough to start |
| Share or paste a bank SMS | Making payments in the app | Regulated, and not needed |
| End-to-end encrypted sync, recovery code, Drive backup | iPhone and web | Decided later |
| App lock, widget, English and Hindi | Play Store release | Has a registration fee |

## How we will know it works

- The whole group uses it for a month without falling back to a spreadsheet or another app.
- Adding a simple expense takes under 10 seconds.
- Nobody disputes a balance because of a calculation error.
- Running cost stays at ₹0.

## Sources

[Split Pro repository](https://github.com/oss-apps/split-pro) ·
[Splitwise on the App Store](https://apps.apple.com/us/app/splitwise/id458023433) ·
[Splitwise pricing review](https://getfinny.app/blog/splitwise-pricing-2026) ·
[Google Pay split feature](https://www.businesstoday.in/technology/story/google-pay-gets-split-expense-feature-heres-how-it-works-316663-2021-12-23) ·
[Expense apps in India](https://getfinny.app/blog/best-expense-tracker-apps-india-2026) ·
[Household expense apps review](https://calcwise.finance/guides/best-expense-tracking-apps-indian-households-2025/) ·
[ShareCost vs Splitwise](https://budgetbakers.com/es/products/sharecost/vs-splitwise/)
