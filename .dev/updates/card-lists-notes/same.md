# Notes from `same`

## Must do in `merge`
- **Opens** (Settings › Home screen › Clock, Date, Screen time): holding those widgets used to pick the app they open and now opens their settings, so the
  picker needs a row there or it can't be reached. In `HomeSettingsPage.partRows`, after `showRow(part, on)`:
  `if (WidgetOpens.has(part)) page.row("part.opens.${part.id}", getString(R.string.same_opens), 0, WidgetOpens.value(context, part), Control.Opens) { WidgetOpens.pick(page, part) } else null`
  It must also work on Classic, where the held widget opens Settings › Home screen, so list the three rows there when Classic is on.
  `AssistantCoverageTest` needs `"part.opens" to "phoneOnly"` in `AssistantSettings.elsewhere`.
- **Journal note, one hold menu**: `DayPageFragment` and `StatsHomeFragment` still start a recording on a held note. With lists on call
  `JournalRows.hold(this, view, date, note, day = false) { redraw }`. On the Days list use it with `day = true` or keep its row's buttons.
- **Holding a title**: Overview and Day (Settings › Stats), Battery (Settings › Stats), New update (Settings › Projects › T3) and Hidden have none. Use
  `pageHeader(...).holdOpens(this) { Routes.settings(this, SettingsFragment.STATS) }` (`ui/PageHeaders.kt`).
- **One reset**: `HoldRow.resetOrder` now resets both menus' orders. Remove "Reset menu order" from the T3 settings (`T3Folders.kt`) and its coverage entry.
- **Add for new, Save for changes**: a new Lockdown schedule (`LockdownBaseFragment` 606) still says Save.
- **App page swiped sideways**: `DetailPagerFragment` and the nav graph's app page (things lane).
- **Select** on data lists: a `DataLists.Source` with `deletes = { f, keys -> … }` gets Select and Delete for rows that have a Delete button. Journal and newsletter
  issues use it. Vouchers, free times, Old mail and purchases can.
- Formats left in other lanes' files: `StatPageSocial` 549, `MassagePages` 51, `T3InboxSettings`, `ProjectCardPages` 307, `T3UsagePages`, `MoneyCards` 467,
  `MassageData.money` (its callers are the Massage pages).

## Parts to use
- `deleteWithUndo(text, listOf(UndoDelete.step(op, args…)), gone, redraw)` in `ui/UndoDelete.kt`: runs assistant delete ops and Undo restores their snapshots, last first.
- `settingsAction { route }`: a held row's Settings button, null with lists off.

## What's new lines
- The Journal is a list: hold a day to record, copy or delete it. Deleting can be undone.
- Journal entries save as you type and say Saved.
- Hold an assistant message to copy, select, share or reply to it.
- Hold a widget on Home to open its settings. Rename an app right in its row.
- Deleting a website, a note or an unused place happens at once, with Undo.

## AGENTS.md
- Delete = gone for good, Remove = off this list only, Hide = can be brought back. Ask first only when others see it or a lot is lost (a stat, a visited place, a
  newsletter issue); otherwise do it at once with `deleteWithUndo`. Delete and Uninstall are red and last.
- Held app, on Home and in the app list: Lock, Rename, Icon, Info, Replace, Remove, Hide, Uninstall, only those that apply.
- Holding a Home widget opens its settings; the lockdown widget keeps its own hold. Dragging is unchanged.
- A deleted shortcut or website is only hidden until the Undo bar is gone (`helper/PendingDelete.kt`), then unpinned; if the app stops first, it stays.
- Assistant messages: `ui/t3ui/MessageHold.kt`. Hold opens the buttons where the finger is; words can only be selected after Select. Reply quotes the message into
  the box and is left out while the chat is blocked or recording.

## Decided here
- Wording, times and zeros are fixed with lists off too; everything else follows `Lists.on`.
- Deleting a stat, a supplement or a visited place keeps asking: its history goes too.
- Deleting newsletter issues keeps asking: they go from the phone, Drive and the PC.
- The newsletter reader has no swipe up: scrolling past the end of an article shouldn't leave it.
- Swipe up on a Show more list goes to the page it was opened from.

## For the device agent
1. Home, all three layouts: hold clock, date, weather, money, screen time; drag each; hold the lockdown widget; rename an app in its row (Done, tap beside, Home, Back).
2. Assistant page: hold short, long, link-only and picture messages; Select, then copy a part; Reply with text already in the box; the same over another app.
3. Journal: type, leave, come back; delete one and several, then Undo; search.
4. App list: delete a website, then Undo, and once without Undo.
5. Full-screen reply picture, then Home.
All at 480x854 as well.
