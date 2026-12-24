# Card pages as lists

**Status, 25 Dec 2026: mock-ups only. Nothing is built, and nothing gets built until James says so.**

James (25 Dec): "Can you mockup lists for every type of card page? Including settings, stats, etc and how they would work",
then "List pages". On 23 Dec he said lists are simpler and easier to view.

- Pictures (30, numbered in viewing order): `G:\My Drive\JLauncher\2026-12-25 Card pages as lists`. The first three, from
  23 Dec: `G:\My Drive\2026-12-23 Cards to lists mock-up 1.png` to `3.png`.
- Source: `card-lists-mockups/` (`pics.js` holds every screen). `node shoot.mjs [picture numbers]` on Windows draws them into
  `out/`. The icons are the app's own, exported into `icons.json` and `hold.json`. All data is made up.
- Read against master `be44e824`. No second opinions or text pass were run (James asked for one thread).

## Types and the pages in each

| Type | Pages | Pictures |
|---|---|---|
| Stat: a list of its cards | Every stat page (`StatPageFragment`), a medicine, Overview, Battery, Supplements | 1, 7, 8, 10, 11 |
| Chart page (opened by a row) | Every chart card; Takings and Your use open straight on it | 2, 3, 4, 6, 7, 11, 18 |
| Calendar page (opened by a row) | Mood's and other stats' days, Stayed at, Taken, spent each day | 5 |
| One thing | Day, person, app, place, suggested place, shop, category, appointment, client, voucher | 9, 12 to 17 |
| Live job | T3 update, Newsletter Run, a computer's stats | 20, 21, 22 |
| Settings | Every settings page, Lockdown, Hidden, newsletter settings, Schedule, custom run's last step, voucher form | 17, 22 to 28 |
| Text | T3 reply, Meowfia role or flower, Tama encyclopedia page, newsletter reader | 19, 29, 30 |

Not in a type: password, yes/no and permission requests and quizzes. They keep their pages: each is one question.

## Rules
Everything not listed here follows "Standard UI" in AGENTS.md.

**List.** `ListPageFragment` header and `StatListFragment.statRow`: icon, name, main number in grey on the right, no second line.
The number is what the card's headline says now. A row opens a list, a chart page or a text page. Hold = `HoldRow`
(Open, Hide, Settings); hold-drag reorders. Order and hidden rows keep the page's `arrangeName`, so today's card
order and hidden cards carry over.

**Chart page.** Title, the period row (`periodNav`, unchanged: arrows step, the words go to the next length and are remembered),
one chart, then what the card's tiles and legend said as rows. A series' row has its colour and is the legend. Tapping a bar
fades the others, puts the day between the arrows and its numbers in the rows, with Open this day. Holding a bar opens the day.

**Ranking.** Rows with a thin bar underneath (apps, shops, artists, categories, storage).

**Calendar page.** The month, then a count of each answer. `headerAction` swaps Calendar and List; the choice is kept.

**Moving.** Swipe down = back, swipe up = the list it came from, sideways = the page of the next row in that list, holding the
title = its settings. Going sideways inside a stat therefore means the next row's page, not the next stat; the next stat is
sideways from the stat's own list.

**One thing.** Facts first, then what it leads to, then actions as rows, red ones last. Tapping a fact does what it is about (Call, the client,
the map). An action that adds something stays pinned at the top (Make a place). Cancel and delete ask in a `Sheet`.
A day's Mood opens its faces under the row. Notes open a full page to write in, with Save in the header.

**Settings.** `settingsList` already draws rows; this drops the bubbles and adds icons.
- Switch: a tap anywhere on the row.
- Choice: options open under the row, a tick on the current one, closing on a pick. More than about five: the `Sheet` as now.
  Replaces `Segment` and `Cycle`, which don't fit beside a 20sp name at 320dp.
- Number: − and + open under the row; tapping the number types it.
- Slider: opens under the row. It must take sideways drags before the pager does.
- Text: the row becomes the box, underlined like the search row. Typed text is kept (`KeptText`).
- Time and date: the wheel `Sheet`, unchanged.
- Hold = what it does (`explainSetting`), so settings rows have no button row and can't be reordered.
- Locked rows are faded and say Locked. Block lists keep `Control.Devices`.

**Text.** Short text sits under the title without a card; long text opens as a page. The reply box stays at the bottom.

## Costs
- One more tap to reach a chart, and two charts are no longer on one screen.
- Every card needs one headline value for its row, worked out without drawing its chart and off the main thread, or lists
  open slower than the cards do.

## Order to build
1. Stat pages with the chart and calendar pages: the most pages, and every other type reuses the parts.
2. One thing. 3. Settings (mostly a restyle). 4. Live jobs.

Better left alone: the newsletter reader's reading page and T3 replies (long text), Meowfia and Tama pages (a picture with words).
Overview loses the most as a list, since it exists to show several things at once.

## To ask James before building
- Sideways on a chart page: the next row's page (drawn) or the same chart of the next stat.
- Whether card pages stay available as a choice, or go.
- Settings: whether choices open under the row (drawn) or step on a tap as four- and five-way ones do now.

## Decisions from the quiz (25 Dec 2026)

These win over everything above. Pictures: `G:\My Drive\JLauncher\2026-12-25 List quiz` (made-up data; source
`card-lists-mockups/quiz/`). Confirmed differences inside the app, found by reading the code: `card-lists-audit/`.

**Part 1**
- Pages: all of them (stats, single days, places/people/shops/apps, Massage, updates and newsletter runs, Settings, Lockdown).
- Old card pages stay behind one switch in Settings (all lists or all cards). His words: "Yes, but future should only do list
  pages unless otherwise specified". So new pages are lists only, with no card version.
- A chart opens on its own page. A row has one number, today's size, its icon in the page's colour.
- Rows sit in one plain hand-ordered list with no headings, under a plain title (no coloured band, no big number).
- Overview becomes a list of its cards.
- Go into detail on: every area offered.
