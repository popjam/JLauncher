# JLauncher in recent apps

James goes back and forth between Bitwarden and a box in JLauncher and wants to switch back from recent apps.
His condition: no lag. Orchestrator: PC thread 710a4bc5-2124-49c6-a794-e7faf9ab0980 (Jomes, 84c24064-7c4f-40f7-9cc4-0bd05ee21960).

## Result
- A "JLauncher" card in recent apps. Tapping it returns to the page he left with what he typed (as "Where I was" rebuilds it);
  with nothing to go back to, Home.
- Home, and all three Home on Home choices, behave exactly as before.
- Setting: Settings > Gestures, after Home on Home, a switch, on by default. Off removes the card at once.
  Assistant: a `SettingDef` (`gestures.recentsCard`), so `settings get|set` covers it; nothing else to add.

## Why not just drop excludeFromRecents (from AOSP knowledge, to be confirmed on a device)
MainActivity is started by a HOME intent, so its task has activity type HOME, and `RecentTasks.isVisibleRecentTask` never
lists HOME tasks whatever the flag says. The card must therefore be a second task.

## Design to try, lightest first
`RecentsCardActivity`: not exported, own taskAffinity, nothing but a plain page (black, JLauncher's icon). It never shows
app content, so the card's picture can't leak anything; also `setRecentsScreenshotEnabled(false)` on API 33+ if it looks fine.
1. Started behind the launcher: `ActivityOptions.makeTaskLaunchBehind()` + `FLAG_ACTIVITY_NEW_DOCUMENT` (+ `RETAIN_IN_RECENTS`,
   so it can finish and cost no memory). Android documents this as a task that is never shown and is second in recents.
   MainActivity should not pause: check that (keyboard stays up, no onPause/onResume).
2. `ActivityManager.addAppTask`: no activity start at all, but it is added at the END (oldest) of recents. Only if 1 fails.
3. A `NoDisplay` activity that finishes at once: pauses the launcher, so last choice.

When: once per visit, a moment after the first page above Home has settled (idle, not during its animation), only if JLauncher
was left since the card was last made or used. Never on start, on Home, or in a timer. Compare with making it while leaving
(`onStop`) if the first costs anything measurable; the card must already be there when recents opens.

Tapped: the card starts MainActivity (explicit component, MAIN + HOME, an extra, marked with `OwnIntents`) and gets out of the
way without a flash. `onNewIntent` sees the extra before the Home on Home logic: on Home with a snapshot, `WhereIWasPages.restore`;
a page still open stays as it is; else Home. A process that was killed just shows Home.

## Must hold
- Lockdown, app locks and T3 locks: everything goes through `WhereIWasPages.restore`, which drops locked pages. The card is no
  other way in. Test with the app list and hidden apps locked, and with a T3 lock.
- Passwords never appear in the card. `t3RequestFragment` is skipped by restore today; the password-text thread
  (54770bce-2f2b-449a-b2a7-e475f80e4662, Jomes) owns that page and the kept text. The card must bring the password page back:
  that is James's own case.
- Swiping the card away or "Clear all" does nothing to Home or running recordings; the card is made again next visit.
- `BackToApp.frontApp`, `T3AutoInstall`, screen time, the "screen shared" check and the lockdown service must not take the card's
  own activity for JLauncher being opened or in front.
- Rotation, light theme `recreate()`, side key sheet, voice note and the T3 pair page keep working.

## No lag
Phone builds (`assembleFast`) of the commit before and after, same session, same emulator, alternating. `.dev/bin/measure`
(start, mem, homeidle, frames, opens, bg) plus: opening a page from Home, opening recents, switching to another app and back
(Home and the card). At least 7 runs each, medians and spread. Slower beyond the spread and not fixable: don't ship, report.

## Files
Ours: `RecentsCardActivity.kt`, a small helper with the pure rule (tested), its manifest entry, a few lines in `MainActivity`,
`Prefs`, `SettingsFragment`, `AssistantSettings`, strings, whats_new.md, AGENTS.md.
Not ours: `WhereIWasPages`, `Sheet`, `SecretField`, `RequestSlot`, `T3Pages` (54770bce); Home's layout files (2f2ee5d3).

## Notes
