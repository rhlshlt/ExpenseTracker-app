# Play Store: closed testing for friends

**26 December 2026. Status: the account deletion page and the corrected privacy policy are published. Nothing is sent to Google yet.** The user decided to prepare closed testing, because friends can then join through a Google Group without giving their email address first. Family members stay in [internal testing](22-play-internal-testing.md).

## 1. Before sending it to Google

| Step | Who |
|---|---|
| 1. A first install from the Play Store works on a new phone | Owner |
| 2. A real bank payment is noticed, and data and sync are fine after the update | Owner |
| 3. Publish the [account deletion page](../../website/delete-account/index.html) and the corrected privacy policy | Claude. Done on 26 December 2026 |
| 4. Make a separate Google account for Google's reviewers (section 5) | Owner |
| 5. Lower the open places for sync (section 6) | Owner, in Supabase |
| 6. Create the Google Group (section 7) | Owner |
| 7. Fill in the store page and the forms (sections 2 to 5) | Owner |
| 8. Create the closed test with the group and India, and send it for review | Owner |
| 9. After approval, send friends the two links | Owner |

The review can take several days, and the result cannot be promised. **Cost: none.**

## 2. Store page

**Contact email:** it is shown publicly on the store page, and people may use it to ask for deletion of their account. Use the address meant for the app, not a private one, and read it regularly.

**Category:** Finance. **Tags:** choose those about budgeting or expense tracking, none about loans or payments. **Website:** `https://rhlshlt.github.io/`. **Privacy policy:** `https://rhlshlt.github.io/privacy/`

**Pictures** in [`store/`](../../store/): `icon.png` (512 × 512), `feature.png` (1024 × 500) and six phone pictures. All names and amounts in them are made up.

### English (en-IN)

App name (at most 30 characters):
```
HisaabSaathi
```
Short description (at most 80):
```
Your spending, shared bills and money lent, together in one private app.
```
Full description (at most 4000):
```
HisaabSaathi keeps your own expenses and the ones you share with friends and family in one place.

You pay ₹840 for dinner and your share is ₹367.50. Your bank balance falls by ₹840, your spending rises by ₹367.50, and the app remembers who owes you the rest.

YOUR OWN MONEY
• Note expenses, income, refunds and transfers
• Keep cash, bank accounts, cards and UPI apart
• Set a budget for the month or for a category
• Get reminded of rent, bills and other repeating entries
• See where your money went, month by month

SHARED EXPENSES
• Make a group for a trip, a flat or the family
• Split equally, by amount, percentage, shares or item
• See who owes whom, and settle up with few payments
• Invite people with a link or a QR code
• Comment on an expense and see its history

BORROW & LEND
• Note money you borrowed from or lent to someone you know
• Record part returns
• Get a reminder on the return date

BANK MESSAGES, IF YOU WANT
• The app can notice your bank's message about a payment and offer to add it
• This is off until you turn it on
• Messages are read on your phone only, and nothing is added until you save it

PRIVATE
• Works offline, and without an account
• Synced entries and backups are encrypted on your phone before they are sent
• No advertising
• Lock the app with your phone's lock or a separate PIN

In English and Hindi, with a light and a dark theme.

HisaabSaathi only keeps records. It does not move money, does not connect to your bank, and does not offer loans or financial advice.
```

### Hindi (hi-IN)

App name:
```
HisaabSaathi
```
Short description:
```
आपका खर्च, साझा बिल और उधार का हिसाब, एक ही निजी ऐप में।
```
Full description:
```
HisaabSaathi में आपका अपना खर्च और दोस्तों व परिवार के साथ का साझा खर्च एक ही जगह रहता है।

आपने खाने के ₹840 दिए और आपका हिस्सा ₹367.50 है। आपके बैंक बैलेंस से ₹840 घटते हैं, आपके खर्च में ₹367.50 जुड़ते हैं, और ऐप याद रखता है कि बाकी किसे देना है।

आपका अपना पैसा
• खर्च, आमदनी, रिफ़ंड और ट्रांसफ़र लिखें
• नकद, बैंक खाते, कार्ड और UPI का हिसाब अलग रखें
• महीने या किसी श्रेणी का बजट तय करें
• किराया, बिल और बार-बार होने वाले खर्च की याद पाएँ
• हर महीने देखें कि पैसा कहाँ गया

साझा खर्च
• यात्रा, फ़्लैट या परिवार के लिए समूह बनाएँ
• बराबर, रकम, प्रतिशत, हिस्सों या चीज़ों के हिसाब से बाँटें
• देखें कि किसे किसको कितना देना है, और कम भुगतानों में हिसाब चुकाएँ
• लिंक या QR कोड से लोगों को बुलाएँ
• खर्च पर टिप्पणी करें और उसका इतिहास देखें

उधार
• जान-पहचान वालों से लिया या उन्हें दिया उधार लिखें
• थोड़ा-थोड़ा लौटाया गया पैसा दर्ज करें
• लौटाने की तारीख पर याद पाएँ

बैंक के संदेश, अगर आप चाहें
• ऐप भुगतान के बारे में बैंक का संदेश पहचानकर उसे जोड़ने का सुझाव दे सकता है
• यह तब तक बंद रहता है, जब तक आप इसे चालू न करें
• संदेश सिर्फ़ आपके फ़ोन पर पढ़े जाते हैं, और आपके सेव किए बिना कुछ नहीं जुड़ता

निजी
• बिना इंटरनेट और बिना अकाउंट के भी चलता है
• सिंक और बैकअप का डेटा भेजे जाने से पहले आपके फ़ोन पर एन्क्रिप्ट होता है
• कोई विज्ञापन नहीं
• फ़ोन के लॉक या अलग PIN से ऐप को लॉक करें

हिंदी और अंग्रेज़ी में, लाइट और डार्क थीम के साथ।

HisaabSaathi सिर्फ़ हिसाब रखता है। यह पैसे नहीं भेजता, आपके बैंक से नहीं जुड़ता, और लोन या वित्तीय सलाह नहीं देता।
```

## 3. Forms on the App content page

The answers are suggestions. The owner signs them, so read each one and correct what is not right. Google's wording may differ a little.

| Form | Answer |
|---|---|
| Privacy policy | `https://rhlshlt.github.io/privacy/` |
| Ads | No, the app contains no ads |
| App access | Some features need signing in. Section 5 |
| Content rating | Category: utility or other, not a game or a social network. No violence, sexual content, strong language, drugs or gambling. **Users can interact or share content: Yes**, because group members can read each other's comments. Shares location: No. Digital purchases: No |
| Target age | **18 and over** only. The app is about money and not made for children |
| News app | No |
| Government app | No |
| Health | No health features |
| Financial features | **"My app doesn't provide any financial features."** The app only keeps records. It does not lend, pay, transfer, invest or advise. [Closed tests need this form too](https://support.google.com/googleplay/android-developer/answer/13849271?hl=en). Do **not** choose any loan option because of Borrow & Lend |
| Advertising ID | No, the app does not use it. The permission is not in the 0.12.1 Play file |

## 4. Data safety

**First questions**

| Question | Answer |
|---|---|
| Does the app collect or share user data? | Yes |
| Is all of it encrypted in transit? | Yes |
| Can people create an account? | Yes, by signing in with Google (OAuth) |
| Web address for deleting the account | `https://rhlshlt.github.io/delete-account/` (must be published first) |
| Can people ask for some data to be deleted without deleting the account? | Yes, on the same page |

**Data types.** "Collected" means that it leaves the phone. "Shared: No" everywhere: Supabase and Google work for the app as service providers, and people show a group their expenses by their own choice.

| Data type | Collected | Optional? | Purpose |
|---|---|---|---|
| Name | Yes | Optional, only when signing in | App functionality, account management |
| Email address | Yes | Optional | App functionality, account management |
| User IDs | Yes | Optional | App functionality, account management |
| Other personal info (address of the profile picture) | Yes | Optional | App functionality |
| Other financial info (entries that are synced) | Yes | Optional | App functionality |
| Other user-generated content (group names, comments) | Yes | Optional | App functionality |
| Device or other IDs (notification address, Google's code scanner) | Yes | Required | App functionality, analytics |
| Diagnostics (Google's code scanner) | Yes | Optional | Analytics |
| SMS or other messages | **No** | – | Read on the phone only, never sent |
| Location, contacts, photos, files, calendar, browsing | **No** | – | Not used |

**Two careful choices**
- Entries and comments are encrypted on the phone, and Google [does not ask for end-to-end encrypted data to be listed](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en). They are listed anyway: the server still sees how many records there are, their size and when they change. Naming too much is safer than naming too little.
- Google's code scanner [sends Google technical and usage data](https://developers.google.com/ml-kit/android-data-disclosure). The privacy policy now says so.

## 5. For Google's reviewers

Google wants [a test account that always works](https://support.google.com/googleplay/android-developer/answer/15748846?hl=en), also for "Sign in with Google".

1. The owner makes a **new Google account only for this**, never a private one or the Play Console account.
2. Sign in to HisaabSaathi with it once and allow the Google Drive folder, so that no recovery code is needed.
3. Add a few made-up entries and a group with made-up names.
4. Leave 2-step verification off for this account, because the reviewer cannot receive a code. Google may still ask for a check when somebody signs in from a new place; this cannot be ruled out.
5. The owner types the address and password into **App content, App access** themselves. They never go into the chat, this repository or a screenshot.

Text for "Any other instructions":
```
Most of the app works without signing in: open it and tap + to add an expense.

To test sync and groups: Settings > Account > Sign in with Google, using the test account given here. If asked, allow access to the app's own hidden Google Drive folder. It holds a small file that unlocks the account's encryption key. The group "Review" is then shown under Groups.

Notification access (optional, off by default): Settings > Notice bank messages. The app explains the use before it opens Android's setting. When a bank's text message about a payment arrives, the app offers to add it as an expense. It ignores notifications from every app except the messages app, and works only on the device. Message text is not stored or sent. Nothing is added until the user saves it. The app does not request any SMS permission.
```

**If Google refuses notification access:** the Play version can be built without it, like the website version. Sharing a bank message to the app keeps working.

## 6. Limits for sync

Anyone who gets the link can join an open Google Group. Before the test, lower the open places, but not to 0, so that reviewers can also use an account of their own. In Supabase, SQL Editor:

```sql
update private.limits set accounts = 20, invited_accounts = 100;
```

- Existing accounts keep working. All accounts count, so once there are 20, only people invited to a group can start syncing, up to 100
- To go back: the same line with `100` and `150`
- After the review, decide again. With `accounts = 0`, only invited people can start syncing

## 7. Google Group

1. At [groups.google.com](https://groups.google.com), create a group, for example "HisaabSaathi testers".
2. **Who can join:** anyone can join. Safer: anyone can ask, and the owner approves.
3. **Who can view members:** only owners or managers. Members must not see each other's addresses.
4. **Who can post:** only owners or managers, so that nobody can write to all testers.
5. Enter the group's address under **Closed testing, Testers, Google Groups**.

Message for friends, once the test is approved:
```
Please help me test HisaabSaathi, an app for your own and shared expenses.
Use the same Google account for all three steps, the one in your Play Store.
1. Join the group: [group link]
2. Accept the test: [test link]
3. Install the app from the Play Store link shown there.
```

For a public release later, a new personal developer account needs [at least 12 testers for 14 days in a row](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en).

## 8. When somebody asks for deletion by email

1. Check that the email comes from the Google address of the account. If not, ask them to write from it. Do not delete anything before that.
2. Run [`delete_account.sql`](../../backend/supabase/admin/delete_account.sql) in Supabase with this address. It does the same as the button in the app. "Delete user" in the Supabase dashboard would leave the person's encrypted entries behind.
3. Answer within 30 days.

Try the script once with a test account before the first real request.
