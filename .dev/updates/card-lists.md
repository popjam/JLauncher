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

## Decisions from the quiz (25 Dec 2026)

Pictures: `G:\My Drive\JLauncher\2026-12-25 List quiz` (made-up data; source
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

## Titles that fit (James, 25 Dec 2026, 1:02 pm)
"Also unrelated and can be done later. Um, titles Are cut off and they should be like shortened to A few words." With a screenshot of an update's page: "Every page as…".
- T3 Mod gives updates and threads a short name of 2 to 3 words (step `shortnames`, optional `shortName` and `ownName` fields); the phone shows it as the page's title and
  the full name as a row on the page (step `titles`, after the leftovers).
- No page title ends in "…": one that is still too long gets smaller, then two lines. A name he typed stays as he wrote it. Checked on every page with a back arrow and icon, at his T3
  text size and at 480x854.
- Before picture: Drive, `2026-12-25 List quiz/Titles`. The final report shows before and after.

# Building plan

James chose **Build all of it** on 25 Dec 2026 as the last answer of the quiz. Everything under "Decisions from the quiz" and the lock
above is in; "Found in the audit, not asked and not planned" is out. Neon gave a second opinion on this plan (25 Dec); its points are worked in.

## How the work lands
- No side branch. Each lane works in its own worktree and pushes to master when its part builds and its unit tests pass, rebased first.
- Everything James can see stays off until the end: `Lists.on(context)` (from `base`) is false until the last commit of `merge`
  turns it on, so a build another thread makes meanwhile looks and works as today. This covers new pages, the new hold menus, Lock,
  Undo instead of asking, wording and time formats. A debug build can switch it on (`adb shell am broadcast`, see `.dev/lists/API.md`).
- Real old bugs found on the way that need no new look may be fixed for everyone at once.
- What's new, `ops.json` order and AGENTS.md: each lane writes its lines into `.dev/updates/card-lists-notes/<lane>.md`; `merge` puts them in.
- New strings go in `res/values/strings_lists_<lane>.xml`. New ops go in the lane's own `*Ops.kt`; registering one is a one-line edit.
- No new navigation destinations outside `base`.

## Order
1. `before`: lag and battery on the Mac on today's master. `history`: T3 Mod, on the PC, beside everything else.
2. `base` alone (with `lock`), pushed before the lanes start.
3. `stats`, `things`, `settings`, `projects`, `same` side by side.
4. `rename`, then `ahead`, once those five are on master.
5. `merge` (switch on, notes in), `words`, `review`, `device`, `fixes`, `after`, `install`.

## base
- **One destination per page.** The nav destination and its arguments stay as they are; inside it the fragment shows the list or the old cards.
  So every caller, `Nav.keyArgs`, Where I was and locks keep working, and the cards switch can't undo a lock. The switch (`pageStyle`: Lists, the
  default, or Cards) has its `SettingDef`. New pages are lists only.
- **Rows** in `ListPageFragment`: one number, optional thin bar, own colour; faded empty row, Offline row with the time (tap = try again), last
  numbers faded while loading, plain error words; search row; Add on top. `DataLists` uses the same ones.
- **Keys carry over.** A converted page's rows use the exact `Arrangement` keys its cards have now (`Title`, `Title#2`, shared by stats of a
  kind), apart from the shown name, and report `AssistantCards.seen`. Order and hidden rows survive both ways.
- **Loading off the main thread**: every converted page works out its rows in `load` (`loadsOffMain`); the numbers come from the same functions as the
  card, moved out of the drawing code, so a list and its card can't disagree.
- **Chart page**: bars, line with a red zone, groups, ranked bars; always opens on Week; Week/Month/Year/All at the bottom, arrows for older; a tapped
  bar fills the rows. It never writes the cards' remembered period. **Calendar page**: a month of faces or coloured squares, totals below.
  **Timeline**: rows in time order.
- **Row pager**: sideways goes to the next row's page (`siblingPager`). A locked row's page is left out of every pager, never shown mid-swipe.
- **Settings rows** (`SettingsList`, `SettingsBaseFragment`): the settled controls; choices under a row; a list of more than ten in the `Sheet`; typing in
  the row; slider under the row; sixteen dots and the wheel; three device icons; hold = About, Rename, Icon (the last two arrive with `rename`).
  Pictured choices (`Control.Chips`) open under the row with their pictures.
- **Drags**: sliders, the wheel and a sideways-scrolling hold menu take the drag before the pager and the pull-down. The map on a place's page doesn't
  move; a tap opens the full map.
- **Hold menu**: `HoldButtons`, `HoldRowOrder` (Open first, Lock second; an app row has no Open, so Lock stays first), red Delete last, buttons that
  stay open and refresh, Select everywhere rows can be hidden or deleted, the Undo bar. Buttons also inside card pages' lists.
- **Formats**: 9 pm and 9:30 pm, ages, amounts, zeros, in one place.
- **`lock`**: as described above. Every way in asks one gate: `Nav.open`, direct `navigate` calls (Home's widgets and swipes, MainActivity, T3Folders),
  notifications, hints, `WhereIWasPages.keep`, pagers, search results. A locked row can't be ticked in Select. A page already open when its lock starts closes, except
  that T3 pages keep their own minute. The no-lock list is in `RowLocks` itself and refuses the assistant's op too: Settings, Lockdown, Massage, everything
  inside them, and the rows leading to them (Projects, JLauncher). A T3 row's lock is only that row; "Lock T3" stays the lock on the T3 app.
- `.dev/lists/API.md` (added with `git add -f`) for the lanes, with one converted stat as the example.

## Lanes and files
Every file has one owner; another lane asks for a change in its report instead of editing it.

| Step | Pages | Files |
|---|---|---|
| `stats` | Every stat page, Overview, medicines, Battery, Weather | `StatPage*` except `StatPageMoney`, `StatsHomeFragment`, `StatFragment`, `SupplementsFragment`, `BatteryFragment`, `WeatherFragment` |
| `things` | Day, place, suggested place, person, app, shop, category, all money | `Day*Fragment`, `PlacePageFragment`, `SuggestedPlaces`, `PersonPageFragment`, `AppPageFragment`, `DetailCards`, `DetailPagerFragment`, `MoneyCards`, `MoneyPages`, `MoneyListFragments`, `StatPageMoney` |
| `settings` | Every settings page, Lockdown, Hidden | `Settings*`, `Lockdown*Fragment`, `HiddenFragment`, `HomeSettingsPage`, `StatSettingsPage`, `ProjectSettingsPage`, `ItemSettings`, `QuickSheetSettings`, `T3*Settings*`, `NewsletterSettings*` |
| `projects` | Massage, T3 update, reply, permissions, usage, Computers with its history, newsletter, Meowfia, Tama encyclopedia, Your use | `MassagePages`, `T3Pages`, `T3Folders`, `T3StatsPages`, `T3UsagePages`, `T3NewUpdateFragment`, `NewsletterPages`, `NewsletterCustomRun*`, `ProjectCardPages`, `MeowfiaCardPages`, `Tama*Pages` |
| `same` | Home, app list, chat, Journal; the twelve repairs; ask or Undo | `HomeFragment`, `AppDrawer*`, `AssistantPageFragment`, `Journal*` |
| `rename` | Name and icon for every row, drawn icons | new `helper/RowNames.kt` (in the backup), `IconRequests`, `tools/app-icons` (older phones' requests must keep working), and the servers' part: a client's name in Massage (asks first), a project's or thread's name in T3 |
| `ahead` | Pages read on unlock | `ListPages`, `HomeFragment.warmLists` |
| `history` | Both computers' readings, the route for the phone, the morning brief | T3 Mod. Its route and JSON go in this file when it reports; `projects` draws from that |

`HiddenFragment` stays as the one list of everything hidden, as rows; pages also get their own switches.

Each lane also does its assistant actions (op, `areas.py` row, help line, tests) and unit tests. No comments in code. No emulator in the lanes: the build
and unit tests only; one device agent checks the running app after `merge`.

## The computers' history (T3 Mod `61bfe8db64`, on main, not installed yet)
`GET /api/mods/jlauncher-quiz/stats/history?env=&measure=&range=`; measure `cpu|heat|memory|battery|disk|agents`, range `day|week|month|year|all`.
```json
{"environmentId": "env-pc", "name": "PC", "measure": "heat", "range": "day", "unit": "celsius", "recording": true, "hotAt": 95,
 "from": "2030-01-01T09:00:00.000Z", "to": "2030-01-02T09:04:00.000Z", "stepSeconds": 600,
 "points": [{"at": "2030-01-02T08:40:00.000Z", "average": 71.4, "highest": 78, "program": "WSL VM"},
            {"at": "2030-01-02T08:50:00.000Z", "average": 90.2, "highest": 97, "program": "chrome", "hot": true}],
 "unavailable": null, "reason": null}
```
- At most 200 points. Break the line where the next `at` is more than one step later. `program` only for cpu and heat.
- Disk = used percent of the fullest disk, with `disk {name, totalBytes}`: show it as free space. Always drawn from this, never made up.
- Offline or older machine: 200 with no points, `unavailable` `offline|outdated` and a `reason`. An older T3 Mod answers 404: say it needs a T3 update.
- To do at the end: check it on the Mac (cost of a reading, heat, the answer over the link), then install T3 Mod on both machines.

## Risks to watch
- Lockdown and Home: a mistake can leave the phone unusable. `settings` and `same` keep every rule function as it is and change only drawing;
  the device agent checks Home, the app list and starting and ending a lockdown first.
- `ahead` reads only what is on the phone (no network), on its own low-priority thread, never in the queue a tap waits in, only when
  the launcher itself is showing, and at an interval that is a setting. It is left out if the measurements are worse.
- A day's timeline has nine sources and three days are built at once: rows are worked out off the main thread and the neighbours after the first frame.
- Heat and load readings: no more PowerShell starts than now.
