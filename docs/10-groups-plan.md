# 10. Phase 5 plan: groups

**Status:** 14 December 2026, approved. Steps 1 to 4 are built and in use. Step 5 is in use. Step 6 is built, its server side is set up (19 December 2026), and notifications work between two accounts on one phone (20 December 2026).

The requirements are GR-1 to GR-11 in [02-requirements.md](02-requirements.md). This page says in which order they are built, and what changed since the first design.

## 10.1 What had to change

Checking the first design against the app as it is now showed these gaps.

| Gap | Plan |
|---|---|
| **The losing edit is dropped.** The design promised to keep it and tell both people. Phase 4 was built with "the later edit wins" only. | Every change to a group adds an activity record with the version before it. That one mechanism gives the activity list, the history, and "See yours" after two people edit the same expense. |
| **A phone with a wrong clock can win unfairly.** | Edit times are corrected with the server's time, as designed. |
| **No limit on requests per user.** There is only a limit on stored data. | Added to the server functions in step 3. |
| **The phone syncs one space.** | Sync handles one personal space and any number of groups, each with its own keys and position. One broken group must not stop the others. |
| **Deleting an account ignores groups.** | It leaves every group first, so each one keeps an admin and its records. |
| **Friends would install a test build.** Moving them to the final app later means a new installation for everyone. | The final app name, ID and signing key come before friends are invited, not in phase 8. |

## 10.2 Steps

Each step ends with passing tests and a version on your phone.

| Step | What you can do afterwards | Size | Needs from you |
|---|---|---|---|
| **1. Groups on one phone** | Create a group with guests. Add expenses with one or more payers, split equally, by amount, percentage or shares. See who owes whom. Settle up. Your accounts, spending, budgets and analytics count it correctly. | L | Try it |
| **2. Split by item** | Enter a bill's items, tap who had what, and have tax, tip and discount shared fairly. | M | Try it |
| **3. Group sync** | Groups come back on a new phone. Server rules for groups exist and are tested against strangers and removed members. Activity list and history. | XL | OK to run the setup file |
| **4. Invites** | Invite by link or QR code. A friend joins, says which guest they are, and sees the whole group. | L | OK for a public page; publish the Google project |
| **5. Leaving and removing** | Remove someone or leave. The group gets a new key. | M | Nothing |
| **6. Comments and notifications** | Comment on an expense. Phones are told about changes even when the app is closed. | M | A free Firebase project |
| **7. Trial with friends** | Final app on three phones for two weeks. | M | App name, two friends |

Steps 1 and 2 need no server, so they are useful straight away and a mistake there cannot reach anybody else.

## 10.3 How money is counted

You pay ₹840 for dinner from your bank account, and your own share is ₹367.50.

| Where | Change |
|---|---|
| Bank account | −₹840 |
| Spending, budget, analytics | +₹367.50 |
| You are owed | ₹472.50 |

When a friend pays you back, your account goes up and what you are owed goes down. Spending does not change.

**Private:** which account you paid from is stored only in your personal space. The group sees that you paid, never from where.

## 10.4 Choices made

| Question | Choice | Why |
|---|---|---|
| Who may edit an expense? | Any member | Mistakes get fixed quickly. Every change shows who made it and can be undone. |
| Who may invite or remove? | Admins | An invite opens the whole group |
| What does a new member see? | The full history | Balances make no sense without it |
| Fewest payments? | On, can be turned off per group | Fewer transfers. Some people prefer to pay exactly whom they owe. |
| Two people record the same settlement? | The app warns and shows the first one | Nothing is removed automatically |
| QR scanning | Google's own scanner | No camera permission needed |
| Currency | One per group | Conversion is planned for later |

## 10.5 Tests that must pass

- Every split adds up exactly, over thousands of random bills.
- All balances in a group add up to zero, before and after settling.
- Suggested payments always settle the group completely.
- Three simulated phones with random offline edits end with the same balances.
- Strangers, removed members and expired invites can read and write nothing.
- A removed member cannot open anything saved after they were removed.
- Personal totals are the same before and after the database upgrade.

**Done when:** three real people share expenses for two weeks and every phone shows the same balances.

## 10.6 Risks

| Risk | Plan |
|---|---|
| A group change damages personal data | Steps 1 and 2 stay on the phone; a Drive backup is made before each update |
| Google does not accept a free `github.io` address for publishing. | Done: Google accepted `rhlshlt.github.io` and the project is published. |
| An invite link opens the browser instead of the app | The page shows a button, and the QR code works from inside the app |
| Notifications arrive late on phones that save battery strongly | Opening the app always fetches everything |
| A friend has an older version of the app | Documents carry a format number; an old app asks for an update instead of losing data |
| UPI links are refused by some payment apps for personal payments | Optional, last, and tested with your apps before it is offered |

## 10.7 Step 6: comments and notifications

**Comments** are built. Each one is an entry in the group's history, locked like everything else. Its author can take it back; nobody else can.

**Notifications** are built, and the server side (sending key, setup file, sending function) was set up on 19 December 2026. Real notifications work between two accounts on one phone; two phones are still to be tried:

| Part | How |
|---|---|
| The push message | Says only "group X changed", never what changed. Sent by Firebase Cloud Messaging, free. |
| Who sends it | A Supabase Edge Function (free), started when a phone saves records in a group. It tells every other member's phones, not the author's. At most one message per group and phone every 30 seconds. |
| What the phone does | Syncs, then reads what others added, changed or commented, and shows it: "Bilal added Dinner, ₹840 · Goa trip". The text is made on the phone, after unlocking the data. |
| Lock screen | Shows only "Goa trip changed". The details appear after unlocking. With the app lock on, only that line is shown at all, as on the widget. |
| Settings | Group notifications have their own channel, "Group changes", which can be turned off in Android's settings for the app. The app asks for permission once, when a group is first shared with someone else who uses it. |

**Needs, once:**

1. Firebase added to the existing Google project `<Google project ID>`, on the free Spark plan, with the app registered. Its settings file (`google-services.json`) holds no secret and goes into the repository.
2. A key that lets the Edge Function send messages. **You** create it in the Firebase console and paste it into Supabase's secret settings yourself, so it never passes through this chat or the repository.
3. A server setup file (phone push addresses, and the trigger), run with your OK as before.
