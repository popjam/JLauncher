# AGENTS.md changes, for the final switch

Apply with `READY = true`, then delete `.dev/updates/card-lists.md` and its folders; keep `.dev/lists/API.md`.

## Standard UI: replace the opening, down to "Projects are a file system…"
Every page is a list; build new pages from `ui/DataLists.kt` sources, not by hand (`.dev/lists/API.md`). No card version of a new page.
- **List page**: `ui/ListPageFragment`. Plain title with the list's pixel icon, rows (icon, name, one number on the right) in one hand-ordered list without headings, `HoldList`
  for dragging and the hold menu, order and hidden rows in `Arrangement` (`arrangeName`). A project's folder is `ProjectFolders.custom` (`ui/ProjectTrees.kt`).
- **Row page**: a row's own page (`RowPage` of `RowPart`s: bars, line, calendar, timeline, rows, custom). Charts open on Week, with Week, Month, Year and All at the
  bottom; a tapped bar fills the rows under it. Sideways = the next row's page.
- **Settings page**: `ui/SettingsBaseFragment`, rows too. Icons by key in `ui/RowIcons.kt` (`RowIconsTest`); pages call `present(…)`. `ui/SettingKinds.kt` has the
  controls: up to 4 choices change with each tap, more open under the row, numbers and names are typed in the row, a slider opens under it, sixteen colours and the wheel. A
  heading only stays as a parent row (`helper/SettingShape.kt`, tested). A page's hidden rows are switches in its settings; Settings › Home screen › Hidden lists them all.
- **Old card pages** (`ui/CardPageFragment`) only show when Settings › Cards › Pages is Cards (`Lists.pages`). A destination that had cards picks its form through
  `ui/ListHost.kt`; both use the same functions for their numbers (`StatFigures`, `OverviewFigures`, `BatteryFigures`), and a row's key is its old card's title.
- Exceptions: Money starts with what's left of the week and a bar; a place has its map on top; a Meowfia role and a Tama encyclopedia page start with their picture.
  Quizzes, passwords, yes/no, New update, the newsletter reader and Tama's game and editors keep their own pages.
- A row without data says what's missing (`ListRows.missing`). Can't connect = a dim Offline row on top with the time of the last numbers (`ListRows.offline`); a read that
  failed = `ListRows.failed`; both retry on a tap, never the error's own text.
- Longer text saves by itself and says Saved (`SavedWord`): the Journal, Massage's notes (`ui/MassageNotesFragment.kt`), names and sentences in settings.

## Standard UI: change these lines
- "Only a single item … or a chart … opens a card page" → "A single item (one client, one appointment, one voucher) is a page of rows: facts first, then what
  you can do, the red one last. A chart (Takings, Your use) is a row page."
- "opens as a list page of that data, never as a card" → "opens as a list page of that data".
- "holding a row gives its options sheet, no drag" → "holding a row gives its button row, no drag".
- Every "T3 › Stats" → "T3 › Computers", and add: "Tap a meter = its history (`ui/T3HistoryPage.kt`, `t3/T3History.kt`), from `GET /stats/history?env=&measure=&range=`, loaded only
  when shown; 404 = needs a T3 update. Heat has a red zone."
- "A `HoldList` inside a card page … still shows the `Sheet`" → remove.
- "Hold the header (card page band / list page title)" → "Hold the title"; "card pages → their list" → "things → their list".
- "A thing's own settings live in Settings, not as cards on its page" → "… not as rows on its page".
- "Cards keep their size when their toggles change…" → prefix with "Old card pages:". "…; cards never expand" → remove.
- T3 project: "reset in Settings › Projects › T3 › Reset menu order" → "reset with the hold menus' own order in Settings › Lists". Summary page: it is plain text, "Show full" / "Show short" is a row, and
  a permission's Allow, Always allow and Deny are rows.
- Home's layouts, Classic: holding a widget opens Settings › Home screen; in the other layouts it opens that widget's settings.

## Standard UI: add
- Delete = gone for good, Remove = off this list only, Hide = can be brought back. Ask first only when others see it or a lot is lost (a stat, a supplement, a visited place, newsletter issues,
  times on the booking site); otherwise do it at once with `deleteWithUndo` (`ui/UndoDelete.kt`). A deleted shortcut or website is only hidden until the Undo bar
  is gone (`helper/PendingDelete.kt`).
- Hold menu order: Open, Lock, the row's own, Select, red Delete last. An app has the same buttons on Home and in the app list: Lock, Rename, Icon, Info, Replace, Remove, Hide, Uninstall, only those
  that apply. Select shows where a source has `deletes`; `deleteLabel` changes its word, `gone` closes a page whose thing was deleted, `nameColor` makes a row's name red.
- Add for new things, Save for changes, "Don't send" and the like for the way out. Times "9 pm", all formats from `helper/Formats.kt`.
- Assistant messages: `ui/t3ui/MessageHold.kt` (Copy, Select, Share, Reply). Words can be selected only after Select.
- A day (`ui/DayList.kt`) is a timeline from `helper/DayTimeline.kt` (pure, tested): app sessions of 15 minutes or more, no messages, a long note only as its summary. `helper/DayTimes`
  keeps when a mood, stat or note was set, `helper/Walks` a step count a minute; both start with this build and stay out of the backup.

- A row's name is never cut off: `rowName` in a `FlatRow` (`ui/FlatText.kt`, rules in `helper/TitleFit.kt`, tested) shrinks to 85%, then wraps. The value stays on one line and gets smaller
  only when it needs more than half the row and the name needs the rest. Keep names short anyway; a row whose old card title is long gets its shorter name in `ui/RowTitles.kt`, its key stays the title.

## New section: Lock on every row
- `ui/RowGate.kt` is the one gate, `helper/RowLocks.kt` the rules (tested) and the store (`row_locks`, never in the backup). Same length as Lock one app, adds up, no early unlock.
- What's locked is the thing opened (destination + `Nav.keyArgs`), so it is locked in every list, pager, hint and notification. `Nav.open` asks the gate; a direct `navigate` must ask it itself.
  A locked row refuses wherever it is tapped (`helper/RowTap.kt`, tested). An app row uses `AppLocks`.
- A lock is only that row. A locked list, folder, project or T3 row leaves the pages under it open from other routes, and never closes one that is open. What goes through the locked list
  refuses: its row wherever tapped, a hint into it (`RowGate.refusesPath`), sideways swipes along it (`siblings`, `refusesSwipe`) and, for the Inbox, its replies' notifications. "Lock T3" is
  the lock on the T3 app (`T3Lock`), which covers every T3 page. A lock on one thing holds from every route; the assistant's items follow the assistant's row.
- Requests get through a locked T3 or Inbox: both then list only those (`T3Gate.inboxView`; behind a locked T3 row, `T3Lists.REQUESTS`).
- The assistant's row locked = the side button's chat and card refuse too, Share included (`T3QuickRules.refuses`, tested); the chat still opens for a waiting request. A voice note isn't covered.
- Every assistant op says in `Op(locks = …)` which rows it changes (`Locks.now`, `undo`, `both`) or why none can be locked (`Locks.none`); `AssistantCoverageTest` fails without it. The rows
  are kept with the undo, so taking a change back is refused too while its row is locked; bringing back something deleted never is.
- Assistant: `lists lock <list> <row> [minutes]`, no undo and no unlock. The Personal Assistant chat's lock is only James's own press.

## New section: Names and icons
- `helper/RowNames.kt` (rules tested; prefs `row_names`, in the backup) keeps a name and icon per thing; `ui/RowLooks.kt` decides which thing a row is and who owns its name (`RowOwner`). Places, stats,
  supplements and apps keep their own store; massage clients, T3 projects and threads are renamed on their server. Never add a second store for a name. An empty name restores.
- `HoldList.named(… thing)` and `SettingRow.thing` say what a row is when its route doesn't. Something passing (a date, a status, one purchase) must not be renamable: add it to the
  `PASSING_*` lists. Arrangement keys, assistant ids and lock keys never change with a name; the phone shares `was` beside a changed one.
- A name is found by the thing's key, never by its words: a value that names a thing says so (`valueThing`), a longer text with a name in it uses `RowThing.inside`, a page's header `RowLooks.page`.
- Row icon requests carry `kind: "row"`, only the typed words and a salted id, never the row's name.
- Assistant: `lists rename`, `lists icon`, `people rename`, `projects rename`, `apps rename` (`help`).

## New section: Fresh rows and colours
- A row page keeps rows, not what its parent captured: `rebuild()` and coming back read the source again off the main thread (`DataLists.rowsSince`, `AheadRules.covers`, tested). A page that
  loads its own data sets `RowPage(readsItself = true)`.
- Loads run with `Context.inAppTheme()`. Page ink is never read there: leave a row's colour out (or `faint`) and it is resolved when drawn.
- An undo saves first and redraws only if its page is still there. Views kept between redraws are let go in `onDestroyView` (`OpenSetting.letGo`).

## New section: Loading ahead
- `ui/ReadAhead.kt` reads the likely pages' rows once Home itself is showing and has settled; rules in `helper/AheadRules.kt` (tested). Its own background-priority thread, one page at a time,
  stopped in `MainActivity.onPause`, never in battery saver, locked or in another app. Settings › Lists › Load ahead and Load ahead every (`lists.readAhead`, `lists.readAheadMinutes`, 5).
- Never the network: it runs inside `OnPhone.only { }`. A new source or helper that fetches must check `OnPhone` first, or it would fetch on every unlock. Massage's and T3's lists aren't read ahead.
- It is the only place that reads ahead; `DataLists.fresh` uses the same rule. How long it took is in logcat (`ReadAhead`).

## Settings › Lockdown
- The pages are rows; no rule changed. `lockdown.pauseLength` is a whole number from 5 to 60. Blocking an app or website is three small icons: tap = block, hold = blocked on breaks too.
