# V2-05. Analytics improvement plan

**Status: proposal.** All analytics are calculated on the phone from data that's already decrypted. They need no server and cost nothing.

## 1. What exists (verified in `Insights.kt` and `Analytics.kt`)

| Analytic | Source | Notes |
|---|---|---|
| Spent this month compared with last month, and this week compared with last week | Personal entries, including your share of group expenses | Correct; no double counting |
| Daily spending chart for the month | Same | |
| Spending by category, by place | Same | "Show entries" opens the filtered list |
| Income against spending, 6 months | Same | |
| Planned amounts (budgets, recurring) | Planning | |
| Home screen widget | Same | |
| Groups | — | **Nothing yet** |

## 2. Personal analytics

| Item | Status | V2 |
|---|---|---|
| Monthly, weekly spending | ✓ | Keep |
| Category distribution | ✓ | Tap a category to open its entries (exists); add month-on-month change per category (P2) |
| Trends, monthly comparison | ✓ 6 months | Choose 3, 6 or 12 months (P2) |
| Average daily spending | Partly (daily chart) | Show the figure (P2) |
| Budget use | ✓ alerts | Show bars in analytics (P2) |
| Personal or group-only switch | — | "All", "Personal only", "Groups only", so you can see what groups cost you (P1) |

## 3. Group analytics (new, P1)

A new **Summary** tab on the group screen, with a period selector (this month, last month, all time, range).

| Metric | Tracking mode | Split mode |
|---|---|---|
| Total spent | ✓ | ✓ |
| Contribution: what each person paid | ✓ | ✓ |
| Share: what each person's part was | — (same as contribution) | ✓ shown **separately** from contribution |
| Balance: contribution − share − settlements | — | ✓ (exists on the group screen) |
| By category | ✓ | ✓ |
| Monthly trend | ✓ | ✓ |
| Largest expenses | ✓ | ✓ |
| Settlement history | — | ✓ |
| Most active: who added most | ✓ | ✓ |

Every figure can be tapped to open the matching filtered list from [04, section 7](04-application-flow-improvements.md).

## 4. Interactivity

| Control | Recommendation |
|---|---|
| Date range | Month arrows (exist) plus a range picker (P2) |
| Group selector | In personal analytics: All, Personal, or one group (P1) |
| Member selector | In group analytics (P2) |
| Category selector | Tap a category (exists) |
| Drill-down | Every bar and row opens a filtered list (P1 for groups) |

## 5. Insights

| Insight | Method | Priority |
|---|---|---|
| "You spent 30% more on Food than last month" | Simple comparison | P2 |
| A category far above its usual level | Compared with the 3-month average | P3 |
| Recurring payments that aren't set up as recurring | Same amount and place each month | P3 |
| AI features | Not recommended: ordinary calculations explain these well, and AI would need a paid service or sending data off the phone | — |

## 6. Tests

- Contribution and share kept apart in split mode; equal in tracking mode.
- Totals: personal + groups in "All" equals the sum of the parts, with no group expense counted twice.
- Period boundaries (month change, time zone), empty groups, former members.
- Screenshot tests for the Summary tab in light and dark, English and Hindi.
