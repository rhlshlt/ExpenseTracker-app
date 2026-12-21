# 12. Phase 6 plan: receipts

**Status:** 19 December 2026. **The whole phase is postponed.** The app has no pictures of bills for now, neither on the phone nor uploaded. Whether to add them is decided at the end. Code for step 1 was written but never compiled, and is set aside on the development PC (`git stash list`).

The requirements are RC-1 to RC-7 and the receipt part of GR-8 in [02-requirements.md](02-requirements.md). This page says in which order they are built, and what changed since the first design.

## 12.1 Steps

Each step ends with passing tests and a version on your phone.

| Step | What you can do afterwards | Size | Needs from you |
|---|---|---|---|
| **1. Photos on one phone** | Scan a bill or pick a picture, keep it with one of your entries or a group expense, open it full screen, save a copy or delete it. Encrypted on the phone. | M | Try it |
| **2. Read the bill** | Shop, date and total fill in the form. You can also share a picture of a bill to the app. | M | 30 or more photos of bills |
| **3. Read the items** | The bill's lines fill in the split by item, with a warning if they do not add up to the total. | L | The same photos, try it |
| **4. Photos in groups** (postponed) | Everyone in the group can open the photo. The cloud copy goes after 90 days, and anyone can ask for it again. | L | OK to run a setup file |
| **5. Backup of photos** (postponed) | Photos come back on a new phone from your own Google Drive. | M | Try it |

Step 1 needs no bills to test with, so it can start at once. Steps 2 and 3 can only be as good as the photos they are tried on.

Removing the app deletes the photos, and a photo added to a group expense is seen only by you.

## 12.2 What changed since the first design

| First design | Now | Why |
|---|---|---|
| The app takes the photo itself | Google's [document scanner](https://developers.google.com/ml-kit/vision/doc-scanner/android), with Android's photo picker where it is missing | It finds the edges and straightens the page, which helps reading. It works on the phone, and the app needs no camera permission. |
| Photos of your own entries could go through the server | They never do. Only your own Google Drive gets them, in step 5. | Nobody else needs them, and it leaves the free 1 GB to the groups |
| The text reader is part of the app | The reader that Google Play services provides | About [0.3 MB instead of 4 MB](https://developers.google.com/ml-kit/vision/text-recognition/android) for each processor type. It has to be downloaded once, so the very first scan may need a connection. |
| A separate screen to check the result | The normal form, filled in, as for bank messages | You can correct everything in a place you know |

## 12.3 Choices

| Question | Choice | Why |
|---|---|---|
| Photos for each entry | Up to 3 | Long bills need more than one |
| Size | About 2 megapixels, whatever the shape, and never more than 1 MB | Small, and a long narrow bill stays readable |
| Location in the photo | Removed before saving | It says where you were |
| Protection | AES-256-GCM with its own key for each photo. The key is in the encrypted database. | As designed |
| Language | Latin letters and digits first. Hindi is added if your bills need it. | Printed bills in India are mostly in English |
| Unsure about a total | The field stays empty | An empty field is better than a wrong one |

## 12.4 Your photos of bills

- Any kind: restaurants, groceries, fuel, pharmacy, online orders. Crumpled and faded ones are the most useful.
- They stay on your PC and phone, in a folder outside the repository. The tests keep only the recognised text, with names, phone numbers, card digits and GST numbers changed.
- Half of them are used for building. The other half is only used to measure, so the result is honest.

## 12.5 Tests that must pass

- A photo can be opened again, and the file on the phone cannot be read without its key.
- A saved photo contains no location.
- Deleting an entry for good deletes its photos. Undo keeps them.
- Recognised lines, tax and discount that do not add up to the total give a warning and are never adjusted silently.
- Strangers, removed members and expired photos: the server gives nothing.
- A group cannot store more than 100 MB, and no photo is larger than 1 MB.

**Done when:** the total and the date are right on at least 85% of the photos kept for measuring. The result for items is measured and reported, not promised.

## 12.6 Risks

| Risk | Plan |
|---|---|
| Thermal paper is faded or crumpled | Entering it by hand always works, and the photo can still be kept |
| A bill has several totals (subtotal, round off, grand total) | Checked against the items and tax; left empty if unclear |
| The scanner is missing on an old phone (it needs 1.7 GB of memory and Google Play services) | Android's photo picker |
| Photos fill the phone | About 24 MB a year at 10 photos a month; the app says so if there is no space |
| The free storage fills up | Limits for each group, and 90 days |
