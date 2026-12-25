# settings lane

Everything below shows only while `Lists.on`; off, the pages run their old code.

## What each page is now
| Page | Now |
|---|---|
| Settings pages (Home screen, Gestures, Apps, Check-in, Lists, Cards, Money, Tracking, Notes, Backup, About) | Rows with icons, one list, no headings. Meaningful headings are a parent row with its rows under it |
| One stat, place, shop, person, project, Home part | Rows; names, labels and sentences are typed in place, save by themselves and say Saved; colour is the sixteen dots and the wheel |
| Hidden rows | Switches on the page's own settings, flipped in place |
| Hidden | One list of everything hidden: each row's page on the right, Unhide on hold, Select, Unhide all with Undo; hidden apps are one row |
| T3 settings, inbox, phone settings, newsletter | Rows with the same controls |
| Lockdown and its sections, Apps and websites, App limits, one app's limits, Setup | Rows. Blocking is three small icons (tap = block, hold = blocked on breaks too, red) |

Popups that stay: model, project and time pickers, comma lists, "Use for" lengths, what ending early and breaks need, the lockdown phrase, passwords,
recovery clue, server address and pairing code, days of a schedule, each day of an app limit, Claude key, Home on Home without the accessibility service.

## Lockdown: the check behind each control, before and after
No rule function was edited (`LockdownGate`, `Lockdown`, `Limits`, `BlockItems`, `Breaks`, `Challenge`, `AppLocks`, `T3Lock`, `T3LockSync` have no change in this lane).

| Control | Check before | Check after |
|---|---|---|
| Block new apps, off | `gate.loosen` | same line |
| Start, Add time | `askLockFor` (`lockForTotal`, `addTime`, refuses to shorten) | same function |
| Take a break, End break, End early | `gate.takeBreak`, `gate.endBreak`, `gate.endEarly` | same call |
| Keep on | `toggleManual`, asks first | same function |
| 500 taps on the status | `countRecoveryTap` (recovery on, tap way on, password set) | same function, on the new status row |
| Settings changes locks, Take back Home, off | `gate.loosen` | same line |
| Lock one app: website, Mac, TV, off while an app is locked | `gate.loosen` when `AppLocks.active` | same line |
| T3 lock rows | `T3LockSync.change` (a running lock keeps its snapshot) | same `change`, choices cycle or open under the row |
| Schedule added / edited / removed | `confirmStartsNow` / `Lockdown.coverageLost` then `gate.loosen` / `gate.loosen` | same functions; a tap opens Edit |
| Place added / removed | `confirmStartsNow` / free only in `addedHere`, else `gate.loosen` | same functions |
| Screen time amount edited / removed | `Lockdown.triggerLoosens` and `addedHere`, `confirmStartsNow` / `gate.loosen` | same functions; a tap opens Edit |
| Defensive mode, every row | `defensiveChange` refuses while `Lockdown.isOn` | same function |
| Pause length | `seconds < prefs.pauseSeconds` then `gate.loosen`; 5 to 60 | typed, same comparison in `setPause`, still 5 to 60 |
| Pause grows, off | `gate.loosen` | same line |
| Use for lengths | longer `max()` then `gate.loosen` | same popup |
| Break minutes / every / most saved | `saveBreaks` → `Breaks.Config.loosensTo` → `gate.loosen`; 0–30 / 15–240 / 0–120 | typed, same `saveBreaks`, same ends; an empty box is 0 for minutes and most saved |
| Break reset, make up, no breaks during, automatic breaks | `saveBreaks` | same call |
| What breaks need, what ending early needs | `pickChallenge` → `saveBreaks` / `setEndChallenge` (`Challenge.loosens`) | same popup |
| Phrase | shorter → `gate.loosen`, 4 characters at least | same popup |
| Change password | `gate.requirePassword` then `gate.setNewPassword` | same call |
| Password recovery and its three ways | `gate.loosen` both ways | same line |
| Greyscale, off | `gate.loosen` | same line |
| Mac, TV, Assistant | `gate.setDeviceOn`, `gate.setAssistantOn` (off loosens) | same popup |
| Block list: tap and hold on a device | `tap` / `hold` → `setState` → `BlockItems.loosens`, free in `addedHere`, else `gate.loosen` | same `tap` and `hold`; only the drawing of the button differs |
| Remove an app's limits | `removeLimits` → `gate.loosen` | same function |
| App's daily time, opens, when reached | `setRule` → `Limits.loosens` → `gate.loosen`; up to 180 minutes, 20 opens | typed, same `setRule`, same ends (or the app's current limit when that is higher) |
| App's pause, use for a set time, blocked in lockdown, off | `gate.loosen` | same call, as switches |
| Setup: suggested apps, off | `gate.loosen` | same call, as switches |
| Hidden apps | row locked by `Lock.HIDDEN_APPS`, unhide `stopIfLocked` | same; the new row on Hidden is locked by the same check |
| Screen time on Home, off | `gate.loosen` | same; Undo of Unhide all never hides it again |
| Default launcher, app info, calls, double tap, counts | `Lock.LAUNCHER`, `systemPagesLocked()` | same |
| Week limit off, carry over off, finding places off | `gate.loosen` | same |

A number box also takes the current value when that is already past an end, so leaving it untouched changes nothing. A refused number leaves the old one in the row. A choice is read again from storage when it is made, not from when the row was drawn (app limits).

Assistant: `lockdown.pauseLength` is now a whole number from 5 to 60 (was one of seven choices) with the same "lower loosens" guard.

## What's new
- Every setting is a row with its icon. Tap a choice to change it, type numbers and names in the row.
- Apps and websites in Lockdown shows three small icons for phone, Mac and TV. Hold one to keep it blocked on breaks.
- Hidden, in Settings › Home screen, lists everything you've hidden, from every page.

## AGENTS.md
- Settings rows get their icon from `ui/RowIcons.kt` by key (`RowIconsTest` fails when one is missing); pages call `present(...)`, not `show(...)`.
- `ui/SettingKinds.kt`: `picked`, `numbered`, `lookSize`, `lookColour`, `textRow` (saves by itself; its `onText` must not call `render()` at once and must read
  the stored thing again), `grouped`. Each falls back to the old row while `Lists.on` is false.
- A setting's heading is dropped unless the rows under it have level 1 or more; then it becomes their parent row (`helper/SettingShape.kt`, tested).
- Settings › Home screen › Hidden (`ui/HiddenRows.kt`) reads `ListOps.defs`, so a new list shows there by itself.

## Device agent, first
1. Start a lockdown for a set time, end it early, take a break; the status row's value and colour.
2. With lockdown on: turn off a lock, raise an app's limit by typing, lower the pause, raise break minutes, unblock an app with its icon. Each must ask for the unlock, and Cancel must leave the old value.
3. Apps and websites at 480x854: names beside three icons, scroll, search, add a site.
4. A place's name: type, swipe back at once, open again.
5. Hidden: unhide one, Unhide all, Undo.

## From the main thread and `same`
- **Opens** is done: a row on Clock's, Date's and Screen time's settings, and the three rows at the end of Settings › Home screen on Classic. The picker is
  the one the held widget opened, with no lock check added or removed. `part.opens.` is phone only for the assistant.
- Holding Hidden's title opens Settings › Home screen. A new schedule, place or screen time amount says Add. "Reset menu order" is off T3's settings.
- **Sky rows** (`drawingSky`, `skyHot`, `skyFrosty`, `skyWindy`) weren't on master when this landed. When they arrive, wrap each value row in
  `numbered(row, value, min, max) { … }` (20 to 50, -20 to 10, 20 to 100), which gives the old row while the lists are off, and add their icons to `RowIcons`
  (`RowIconsTest` fails until then). The Assistant face rows in `homeRows` weren't moved or changed.
