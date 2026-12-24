# Card pages as lists

**Status, 25 Dec 2026: James chose "Build all of it" in the last question of the quiz. Being built; see "Building plan".**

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

**Part 2, charts and lists** (pictures in `Round 3, Charts and lists`)
- Chart: plain bars (`look-bars`), always opening on the week. A tapped bar puts that day in the rows below, one of which
  opens the day (`tap-rows`). Week, Month, Year and All sit in a bar at the bottom (`per-bottom`).
- Sideways on a chart page: the next row's page (`swipe-row`).
- Calendars: a month of faces with totals below (`cal-faces`); stats without faces use coloured squares.
- Two stats together: bars by group (`cmp-groups`). Ranked lists: thin bars under the rows (`rank-bars`).
- A row without data says what is missing ("Connect TV", "After 7 days"). Hidden rows are switches in the page's settings.

**Part 3, pages about one thing** (pictures in `Round 4, Single pages`)
- Older weeks: arrows above the chart, as now (`old-above`), with the period bar at the bottom.
- A single day: a timeline in time order (`day-timeline`). Mood's faces open under its row and close on a pick; his words:
  "And tapping away closes it" (`mood-under`).
- A medicine and a person: rows only. A place: a map on top (`place-map`). Money: what is left of the weekly limit big, with
  a bar, then rows (`money-bar`); it is the one exception to plain titles.
- Massage: actions as rows below the facts, the red one last (`act-rows`). A voucher is edited on an edit page with Save.
- A T3 update and newsletter runs: the steps first (`upd-steps`). A T3 reply: plain text without a card.

**Part 4, the same everywhere** (pictures in `Round 2, Consistency`; where it differs today is in `card-lists-audit/`)
- Holding a row: buttons over the row, everywhere. An app has the same buttons in the same order on Home and in the app list
  (Replace, Remove and Hide only where they apply). Rows with no menu get useful buttons (an appointment: Open, Client,
  Calendar, Copy, Cancel).
- Holding an assistant message: Copy, Select, Share, Reply. Holding a Home widget: its settings. Picking several: Select in
  the hold menu of every list whose rows can be hidden or deleted.
- Delete = gone for good, Remove = off this list only, Hide = can be brought back. Ask only when others see it or a lot is
  lost (free times on the booking site do); else do it at once with Undo.
- Inbox Clear stays as it is: it clears everything and stops waiting updates, without asking. His choice over the
  recommendation.
- Offline: a dim Offline row on top with the time of the last numbers, tap to try again. Loading: the last numbers, faded;
  "But should already be loaded": fetch ahead so this is rarely seen. Empty: a faded "No vouchers" row.
- Search: a row with a line. Adding: at the top. Renaming: in the row. "Also all list entries should be renamable and ability
  to generate new icon."
- Longer text saves by itself and says Saved. T3's Stats becomes Computers. Times: 9 pm, 9:30 pm.
- Small repairs, all twelve: swiping up on Show more lists, app pages swiping sideways, holding every title, Home closing
  full-screen pictures, one way to hold a journal note, Delete red and last, Cancel never doing the thing ("Don't send"),
  plain error words with a retry, one format for amounts, ages and zeros, missing button icons, one reset for menu order, Add
  for new things and Save for changes.

**Part 5, settings, Lockdown and computers** (pictures in `Round 5, …` and `Round 4, …`)
- A day's totals go below its timeline (`tot-below`). The note sits in the timeline at its time (`note-line`); "Just the
  summarized version", so its summary, not the whole note.
- Rename and Icon: every row, settings included, and a new name shows everywhere, also in the booking system and in T3.
  (Mine: renaming a client asks first, by his rule for changes others can see.)
- A new icon is drawn from a description, the way apps have it (`ico-sheet`); "And should be in same style".
- Fetch ahead when the phone is unlocked, at most every few minutes; "Measure any lag" (before and after).
- Settings: a choice changes with each tap (`cho-tap`); a number is typed in its row (`num-type`); a slider opens under its row
  (`sli-under`); rows look like every other list (`set-big`); sixteen colours, any other through the wheel (`col-dots`).
- Lockdown: rows only (`loc-rows`). Blocking: three small icons for phone, Mac and TV (`blo-icons`).
- Computers: both record processor use, heat, memory, battery, the busiest program, free disk space and agents running. Every
  minute for a week, then one number an hour for a year. The page stays rows (`pc-now`); Heat is a line with a red zone
  (`heat-zone`). Too hot = the number turns red on its row, and "assistant could tell me during its morning brief".

**Parts 6 and 7, last details** (pictures in `Round 6, Last details`)
- A setting with more than four choices opens them under its row (`many-under`); up to four change with each tap.
- Holding a setting: About, Rename, Icon (`seth-band`). A full hold menu scrolls sideways, as now (`many7-scroll`).
- In a day's timeline: waking and bed, places, purchases, calls, mood and check-in answers, Massage appointments, app sessions
  of 15 minutes or more, music, walks. Not messages: they only count in the totals.
- Only the newsletter's reading page stays as it is. A Meowfia role: picture, words, rows (`meow-art`). Tama's encyclopedia:
  picture, then rows (`tama-art`); the game and its editors keep their screens. T3 permissions: Allow, Always allow and Deny
  as rows (`perm-rows`). Quizzes stay as they are (`quiz-now`).

**Mine, not asked** (change if he says otherwise)
- The cards switch starts on lists. New pages show as lists whatever it says.
- Money without a weekly limit shows what was spent this week in the big number's place.
- "Too hot" and how long before it counts are T3 Mod settings; the morning brief mentions it only when it happened.
- A new name in Massage or T3 goes through those projects' own tools; Android's own app names stay, only our label changes.

**Found in the audit, not asked and not planned** (`card-lists-audit/`)
- Title styles (three) and section headings (four looks): the new lists make most of these one.
- The drop area for hiding moves between top, middle and bottom. Add opens a popup on some lists and a page on others.
- Holding a quiz question and holding the send arrow offer overlapping menus. A stuck message has different buttons in the
  chat and in the Inbox. Journal notes have no Delete. The newsletter reader has no swipe up.
- Hidden things come back through different words (Unhide, Restore, a switch); part 2's "switches in the page's settings"
  settles where, not every word.

## Lock on every row (James, 25 Dec 2026, 9:41 am)
"I forgot, any list item should have a lock option for 1hr like apps do". Decided, not a question.

How the app lock works today (`helper/AppLocks.kt`, `HomeFragment.lockApp`): Lock in the hold menu locks for the lockdown
widget's length (`prefs.lockdownWidgetMinutes`); pressing again adds the same again; the button then shows the time left as its word
("1h", "2h"), one buzz, no toast. It ends by itself only: no early unlock, breaks don't lift it, and it survives a changed clock and
a restart. The locked app is faded with a lock and the time left; opening it refuses with the block sheet.

For rows:
- Lock sits second in the hold menu, after Open, with the same word, icon, length, adding up, buzz and time left.
- Own store `helper/RowLocks.kt` (pure rules, tested) on `AppLocks.Lock`/`msLeft`, so the clock handling is shared. A lock is kept by
  the thing it opens (`NavRoute` destination + key), not by the row: the same place is locked in every list, from a hint, a swipe to a
  sibling, a link inside another page, Where I was and a notification. The check sits in `Nav.open` and the pagers.
- An app row anywhere uses the app's own lock (`AppLocks`), never a second one. T3 rows go through `T3Gate`.
- Locking never stops recording (steps, sleep, spending) or lockdown itself, and never hides a password, yes/no or permission request.
- Rows that open nothing (a fact, a tile's number) and Add rows have no Lock.
- A locked row can't be deleted, hidden or renamed to get around the lock; unhiding still works. The assistant gets `lock` as an action
  and its state; there is no unlock action, as with apps. The assistant's reads of locked data keep working.
- Not opened early by the restore of a backup: the store is left out of backups.
- Pictures: `quiz/r7.js`; drawn in Drive, `Round 7, Lock`.

James's answers (25 Dec, about 9:55 am):
- A locked row looks "Like it does in t3 project now with a lock": the look T3's rows have during a T3 lock (`row(locked = true)`),
  the same everywhere. This wins over the plain fade in the pictures.
- Locking a row that opens a list locks only that list; the things in it still open from other pages.
- Each press adds an hour (the app lock's length); no list of lengths.
- No Lock button on Settings, Lockdown and Massage, nor on the pages inside them. T3's Inbox can be locked, but password,
  yes/no and permission requests still open, as in a T3 lock.
- The Personal Assistant's chat row gets Lock. Only his own press locks it; "Lock Personal Assistant" stays off for lockdowns.

# Building plan

James chose **Build all of it** on 25 Dec 2026 as the last answer of the quiz. Everything under "Decisions from the quiz" and the lock
above is in; "Found in the audit, not asked and not planned" is out. The decisions win over the older "Rules" section where they differ.

## Order
1. `before`: lag and battery on the Mac (`.dev/bin/measure`) on today's master.
2. `base`: one lane, alone. Everything the others build on, pushed before they start.
3. Five lanes side by side, each in its own worktree on the Mac, one Gradle build at a time (`gradle-locked`): `stats`, `things`,
   `settings`, `projects`, `same`. The computers' history (`history`) is T3 Mod work on the PC and starts straight away.
4. `rename` and `ahead` once those are merged, as they touch every list.
5. `merge`, unit tests, `words` (Neon), `review` (Neon, diff and pictures), `device` (one agent), `fixes`, `after`, `install`.

Lanes don't push to master one by one: a half-changed app must not reach the phone through Tama's automatic build. They push to the
shared branch-free ref `refs/heads/card-lists` until `merge` puts it on master in one go.

## base
- `ui/ListPageFragment` rows: `ThingRow` (icon, name, one number, optional thin bar, optional chart), faded empty, offline and loading rows, search
  row, Add row on top. A page declares its rows once; hidden rows, hand order and hold buttons come with it.
- `ui/ChartPageFragment`: bars, line with zone, several series as groups, ranked bars, timeline; Week/Month/Year/All at the bottom,
  arrows for older, a tapped bar fills the rows below. Built on `PeriodMath` and `StatSceneView`; the card's numbers come from the same
  functions as today, moved out of the card code, so a list and its old card can never disagree.
- `ui/CalendarPageFragment`: month of faces or marks.
- Choices opening under a row, typing in a row, slider under a row, sixteen colours and the wheel.
- Hold menu: `HoldButtons` with the settled words, order, red Delete last, sideways scroll; Undo bar; `RowLocks` and Lock.
- `pageStyle` switch (Lists, the default; Cards) in Settings, read by `Routes`, with its `SettingDef`. New pages are lists only.
- A sample page behind the debug build and a `.dev/lists/API.md` for the lanes.

## Lanes
| Step | Pages | Main files |
|---|---|---|
| `stats` | Every stat page, Overview, medicines, Battery | `StatPage*`, `StatsHomeFragment`, `SupplementsFragment`, `BatteryFragment` |
| `things` | Day, place, person, app, shop, category, money | `DayPageFragment`, `PlacePageFragment`, `PersonPageFragment`, `AppPageFragment`, `MoneyCards`, `DetailCards` |
| `settings` | Every settings page, Lockdown | `Settings*`, `Lockdown*Fragment` |
| `projects` | Massage, T3 update, reply, permissions, Computers, newsletter, Meowfia, Tama encyclopedia | `MassagePages`, `T3Pages`, `T3Folders`, `NewsletterPages`, `MeowfiaCardPages`, `Tama*Pages` |
| `same` | Home, app list, chat, Journal, Inbox; the twelve repairs; ask or Undo; times as 9 pm | `HomeFragment`, `AppDrawer*`, `AssistantPageFragment`, `Journal*`, `HoldList` |
| `rename` | Name and icon for every row, icon from a description | new `helper/RowNames.kt`, `IconRequests`, `tools/app-icons` |
| `ahead` | Pages read on unlock | `ListPages`, `DataLists.preload` |
| `history` | Both computers' minute and hour readings, `GET` for the phone, line in the morning brief | T3 Mod `SystemStats.ts` and a store beside it |

Each lane also does its assistant actions (op, `areas.py` row, help line, tests), its unit tests and its What's new line. No comments in
code. No emulator in the lanes: the build and unit tests only; the one device agent checks the running app.

## Risks to watch
- Lockdown and Home: a mistake can leave the phone unusable. `settings` and `same` keep every rule function as it is and change only
  drawing; the device agent checks Home, the app list and starting and ending a lockdown first.
- Fetching ahead on unlock costs battery: only what is already on the phone, off the main thread, at most every 10 minutes; measured before and
  after, and left out of the build if it is slower.
- Heat and load readings every minute: appended to a small file, never PowerShell started more often than now.
- Swiping sideways now means the next row's page: sliders and pictures take the drag first.
