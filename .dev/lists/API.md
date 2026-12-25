# Lists: how to turn a card page into a list

The look and James's answers are in `.dev/updates/card-lists.md` and `card-lists-mockups/quiz/`. This file is the code.
The finished example is the exercise stat: `ui/StatLists.kt` (its list, Workouts calendar, Steps chart, How often, By weekday).

## The switch
- `Lists.on(context)`: the whole update. False in every build until `merge` sets `READY`. While it's off nothing may look or behave differently.
- `Lists.pages(context)`: also "Pages" is set to Lists, not Cards. Ask this where a page that had cards chooses what to show. New pages ask `on`.
- Settings and the hold menu ask `on` (they have no card version to go back to).
- Debug build: `adb shell am broadcast -n app.olauncher.debug/app.olauncher.helper.ListsTestReceiver --ez on true`, also
  `--es style cards|lists` and `--ez unlock true` (drops every row lock). Reopen the page afterwards.
- Debug build, a lock that starts while a page is open: `--es lock t3 --ei inSeconds 15 --ei minutes 2` locks T3 Code (needs `t3-code-stub.apk`);
  `adb shell "am broadcast -n … --es lock 'dataListFragment|folder/t3/updates' --ei inSeconds 15"` locks that row (`RowGate.thing`'s key). logcat `ListsTest`.

## Converting a page
1. Keep the nav destination and its arguments. Inside the destination's fragment show the list or the old cards:
   `StatLists.page(context, id) ?: StatPageFragment()`. Add no destination: `rowPageFragment` opens every row's own page.
2. Move the numbers out of the card's drawing code into plain functions both use (`ui/StatFigures.kt`), so a list and its card can't disagree.
3. Add a `DataLists.Source` and register it in `DataLists.sources`:

```kotlin
fun source() = DataLists.Source(
    title = { context, id -> … }, icon = { context, id -> … }, iconColor = { context, id -> … },
    parent = { f, id -> Routes.list(f, ListPages.PLACES) },
    settings = { f, id -> … },
    arrangeName = { id -> Arrangement.… },
    host = { _, id -> NavRoute(R.id.placePageFragment, PlacePageFragment.args(id.toInt())) },
    empty = { R.string.… },
    load = { context, id -> rows },
)
```

   - `arrangeName` is the name the cards use now, and each row's `key` is its card's key (its title, `Title#2`), so order and hidden rows carry over.
   - `host` is the page's real destination. Without it Back, swipe up and locks would treat the list as another page.
   - `load` runs off the main thread. Call `AssistantCards.seen(context, arrangeName, keys)` in it, as the cards did.
   - `DataListPageFragment.of(SOURCE, id)` is the page to show. The pager around it implements `PageHost`.
   - `DataLists.cached`, `rowsNow` and `snapshot`-style caches are shared; the last rows show at once and fade only when a read takes over 0.4 s.
   - `searchable = { false }` for a page of parts.

## Rows
```kotlin
DataRow(name, name, StatIcons.STEPS, color, Formats.count(today), page = RowPage { context -> RowContent(…) })
ListRows.missing(name, name, icon, color, getString(R.string.lists_needs_access)) { page -> … }
ListRows.withOffline(context, offline, updatedAt, rows)
ListRows.ranked(rows, amounts)
ListRows.status(name, icon, value, onTap)
```
- One number per row, today's. No headings between a page's rows, no second line.
- `page`: the row's own page. `open`: a page that exists already. `onTap`: neither; add `lock = { f -> route }` if it still leads to a page.
- `missing`: a row without data says what's missing. Never leave a card's row out silently if the card showed a message.
- `bar` (0–1): the thin bar for ranked rows; `ranked` works them out from the amounts.
- `part`: draw a `RowPart` at the top of the list itself (a big number, a timeline) instead of a row. It isn't dragged or hidden.
- `status`: pinned on top, not dragged, hidden or locked (Offline, "Couldn't load").
- `(page as? DataListPageFragment)?.ask(Manifest.permission.X) { app -> … }` asks for a permission and reads the list again.

## A row's own page
`RowPage(title, settings) { context -> RowContent(listOf(parts), same = key) }`. `load` runs off the main thread. `same` is any value that equals itself
while the page would look the same (a data class, a list of the numbers); without it every read redraws the page and loses the tapped bar.
Set `readsItself = true` for a page whose `load` reads its own data, so an edit reads it again.
Sideways goes to the next row that has a `page`, locked ones left out.

| Part | For |
|---|---|
| `RowPart.Bars(values, color, name, icon, text, …)` | A number per day. Week, Month, Year, All and arrows come with it; always opens on Week and saves nothing. `total = true` adds a longer bar's days up, otherwise it averages. `goal`, `top`, `barColor`, `axis`. `rows(days)` under it, `dayRows(date)` for a tapped bar. |
| `RowPart.Groups(groups, color, top, axis, rows)` | Fixed groups (weekdays, hours). |
| `RowPart.Line(spans, color, text, hot, top, low)` | Readings over time; `hot` draws the red zone; more than one `LineSpan` gives the bottom bar; `gapMs` breaks the line; `rows` per span. |
| `RowPart.Calendar(days, name, icon, dayText, totals)` | A month of faces (`Day.face`) or coloured squares, `hollow` for a zero. |
| `RowPart.Timeline(moments, empty, times)` | Rows in time order. A timeline cut in two gives both halves all its `times`, so their columns line up. `Moment(time, DataRow)`; put totals in a `Rows` part after it. |
| `RowPart.Rows(rows, empty)` | Plain rows. |
| `RowPart.Custom { page -> view }` | Anything else (a map, a picture). |

```kotlin
RowContent(listOf(RowPart.Bars(values = days, color = color, name = name, icon = icon, text = { Formats.count(Math.round(it)) },
    goal = goal, rows = { days -> listOf(DataRow("average", …)) })), same = days to goal)
```
One part with a bottom bar per page: the first gets the place at the bottom of the screen, a second one is drawn in the page.
Holding a bar or a day opens that day. Tapping it shows its rows.

## Lock
`RowGate` is the one gate, `RowLocks` the rules (tested) and the store.
- A row gets Lock by itself when it has `page`, `open` or `lock`; in a hand-built list pass `open = route` to `HoldList.item`. That also adds Open, fades
  the locked row, shows the time left, and refuses Delete, Hide, Rename and ticking while it's locked. `unhide` keeps working.
- `Nav.open` asks the gate. A direct `navigate(…)` must ask first: `if (RowGate.refuses(context, destination, args)) return`.
- A pager of siblings: `RowGate.unlocked(context, keys, opened) { route }` for its pages and `refuses` in `onPageSelected` (see `StatFragment`); one that swipes along a list uses
  `siblings(context, list, …)` and `refusesSwipe`, so a locked list isn't swiped through.
- Locking a list, folder or project locks only that row's page: what is in it still opens from other pages and stays open. Hints into it refuse by themselves (`HintTarget.path`).
- What's locked is the thing opened (destination + `Nav.keyArgs`), so the same place locked in one list is locked in all, and with cards too. A new page
  argument that names a thing must be in `Nav.keyArgs`.
- Never lockable: Settings, Lockdown, Massage, everything in them, and Projects and JLauncher which lead to them (`RowLocks.allowed`). Requests
  (passwords, yes/no, permissions) always open: `RowGate.opensForRequests`.
- App rows open `appPageFragment` and use the app's own lock (`AppLocks`).
- A place that deletes, hides or renames without the hold menu asks `RowGate.until(context, route) != null` first. In an assistant op:
  declare the rows in `Op(locks = …)` (`Locks`); a new list in `ListOps.defs` also needs its route in `RowLockOps.route`.

## Hold menu
`HoldList.Action(label, icon, id, enabled, stays) { … }`. Open is first, Lock second, red Delete last (`HoldRowOrder`). `stays = true` keeps the menu open and
draws the buttons again after the press. A new button needs a `Kind` in `HoldButtons` and a line in ops.json `holdButtons`. The card pages' lists get
the same button row while `Lists.on`. Undo: `undoBar(text) { … }`; hiding rows goes through `hideItems` or `hideRows`, other hides through `undoHide`. A button's word is at most
9 characters and never the plain dot (`HoldWordsTest`).

## Settings
Pages keep building `SettingRow`s with `row`, `switch`, `segment`, `cycle`; the new look is drawn from the same items. Give each row its icon:
`switch(…).copy(icon = FolderIcons.CLOCK)`. No row with an icon on the page = no room kept for icons. `color` defaults to the page's.

| Control | Use |
|---|---|
| `Control.Segment` / `Control.Cycle` | Any choice. Up to 4 change with each tap, 5 to 10 open under the row, more open the `Sheet`. Replace rows that call `choose(…)`. |
| `Control.Chips` | Choices with pictures; open under the row. |
| `Control.Number(value, min, max, decimals, onClear) { v -> … }` | Typed in its row. `SettingRow.value` is what shows ("$150"); an empty box calls `onClear`, or changes nothing. |
| `Control.Slider(value, min, max, step, words, onMove) { v -> … }` | Opens under the row; `onChange` once, when the finger lifts. |
| `Control.Colour(color) { c -> … }` | Sixteen dots and Any colour. |
| `Control.Devices(listOf(DeviceButton(label, on) { … }, …))` | Phone, Mac, TV icons in that order; `null` keeps a place empty; `icon` for another device. |

`Number`, `Slider` and `Colour` are drawn only while `Lists.on`; with it off return the old row:
`if (Lists.on(context)) row(…, control = Control.Number(…)) else row(…, onTap = ::oldPopup)`.
`onChange`, `onPick` and `onSet` save and call `render()`; the open row stays open. Holding gives About; add `hold = listOf(HoldList.Action(…))` for more.
`show(pageRows(arrangeName, listOf(PageRow(key, title, icon))))` adds the switches for a page's rows, hidden ones off. It replaces "Hidden cards".
A new setting still needs its `SettingDef`.

## Formats
`Formats.time`, `timeRange`, `ago` ("3h ago"), `date`, `count` ("12,000"), `folderCount` (null for 0), `decimal`, `money`, `moneyShort`. No format strings of your own.

## Not to do
- No new destination, no new `Arrangement` name for a page that had cards, no write to the cards' remembered period (`chartPeriod`, …).
- No reading of files, stats or purchases in `render()` or on the main thread.
- No views built by hand where a row or part exists, no headings, no explanation lines.
- Nothing visible while `Lists.on` is false.
- Don't edit the shared parts (`DataLists`, `ListPageFragment`, `HoldList`, `HoldRow`, `RowPage`, `RowParts`, `RowGate`, `RowLocks`, `ListRows`, `SettingsRows`,
  `SettingsList`, `SettingsBaseFragment`, `Formats`); registering a source is the exception. Ask for a change in your report.
- No code comments. Delete one on code you change.
