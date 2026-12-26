# JLauncher in recent apps

**Status, 26 Dec 07:00: built, checked and measured on Android 13. Waiting for the orchestrator's review. Not in the app yet.** Newest findings are at the end.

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

### Phase 1, interim (Mac lane, 23 Dec). Android 14 partly checked; Android 13 and 16 not yet run
Prototype: Mac worktree `~/jl-recents`, commits on top of origin/master, not pushed. Debug build, JLauncher_Pixel.

Recommended so far: design 1 (launch-behind), kept out of the list while JLauncher is in front.
- Made about 0.7 s after the first page settles, with `EXCLUDE_FROM_RECENTS`; `AppTask.setExcludeFromRecents(false)` in
  MainActivity's `onStop`, `true` again in `onStart`. The activity finishes in its `onPause`, so the entry stays with nothing alive.
- Flags: NEW_DOCUMENT, RETAIN_IN_RECENTS, NO_USER_ACTION, NO_ANIMATION. The binder calls run on a background thread
  (47-490 ms on the slow emulator).

Seen on Android 14:
- A HOME task is never listed, even without `excludeFromRecents`: a second task is needed.
- Page > app: order is app, card, older app. With recents opened from a JLauncher page the card isn't listed, as today.
- Made without hiding, or made in `onStop`, the card lands ahead of the app just used, so a quick switch goes to the card.
- Making it logs no pause, stop or focus change in MainActivity. With the keyboard open: not tested.
- Finishing in `onCreate` or `onResume` drops the card; `onEnterAnimationComplete` never comes for a launch-behind activity.
- The card's picture is plain black, no page content.
- The card opens JLauncher and `WhereIWasPages.restore` runs. In one return Where I was had nothing remembered: not explained yet.
- A quick switch right after making can land on the card while it is still alive: a second `onResume` then opens JLauncher.
- Switching back within about 0.5-2 s of leaving can come before `onStop`, so the card isn't there yet.

Open:
- In one loop the card was missing after card > JLauncher > app. Repeated runs kept it, cause unknown. The prototype now looks at
  the real list on every settled page instead of a "made" flag, so a lost card comes back on the next visit (not yet run).
- Usage events: a made card writes ACTIVITY_PAUSED and STOPPED for our package. By reading the code, `OwnUse.foregroundMs` and
  `PhoneHabits` would end JLauncher's visit there, so both must ignore the card's class. `BackToApp` and `T3AutoInstall` read only
  RESUMED, which may be written when the card is tapped.
- Untested: killed process, swiped away, Clear all, page > Home > app on this build, the text seen after a tap, flash,
  notification path, `addAppTask`, everything on 33 and 36.

### Phase 1 stopped, 23 Dec 20:25
The Android 13 turn was stopped seconds after it got the emulator, before anything was installed. Android 13 and 16: no results.

| | Android 13 | Android 14 | Android 16 |
|---|---|---|---|
| Card listed right behind the app just used | not run | yes | not run |
| Not listed while in JLauncher | not run | yes | not run |
| Card or quick switch opens JLauncher | not run | yes | not run |
| Still there after card > JLauncher > app | not run | failed once, held in 3 later tries | not run |
| Page restored on return | not run | nothing remembered in one return | not run |
| Typed text back, no flash, keyboard open | not run | not tested | not run |
| Killed process, swiped away, Clear all | not run | not tested | not run |

Why it can't be built from this: both Android 14 failures are unexplained, one of them (nothing to restore, so Home) breaks the
very thing James asked for, and how recents treats a finished launch-behind task may differ on the Android version his phone has.
The fix for the lost card (`a5dfb297`, now `bec06889`: look at the real list on each settled page) compiles but has never run.

#### Picking it up
- First find out the phone's Android version; that version decides, the others are a bonus.
- Mac worktree `~/jl-recents`: three local prototype commits on `c47931cb`, ending in `bec06889`, not pushed. Off unless
  `debug.jlcard.when` is set (`hidden` is the recommended way). It has debug logging and must not ship as it is.
- `~/jl-recents/.dev/recents-tools` (local): `turn.sh 33|34|36` takes the lock, boots, installs, runs `tests.sh` in order of risk,
  ends before the turn limit and gives the lock back. It has never run to the end. A first boot may use most of a turn.
- `~/jl-recents/.dev/recents-shots` (local): `api34-card-behind-app.png` and three of the failures. The card shows only at the edge.
- Android 13 and 16 images (12.5 GB) and the devices `JL_Recents_33` and `JL_Recents_36` are still on the Mac. Delete them when this
  is finished or dropped.
- Then: explain the empty Where I was, run the table, tell `OwnUse` and `PhoneHabits` to ignore the card's class, and build phase 2.

### Phase 1 again, 24 Dec, Android 13 (Mac lane)
- Android 16 image and device deleted.
- **Lost card, cause found** (Android 13's `RecentTasks.java`, and seen in the log: one card when made, none on leaving): a task
  marked "exclude from recents" is dropped as soon as any *new* task is added to recents (`trimInactiveRecentTasks`, because
  `isTrimmable` is true for a task without activities and for one behind Home). Going back to an app already in recents adds no
  task and trims nothing, hence "sometimes". So a hidden card can't be relied on.
- New way: still hidden while JLauncher is in front, but shown again right before JLauncher starts an app itself, and made
  again on leaving if something else (a notification, a link) got it dropped meanwhile. In that last case it sits on the newer
  side of the app instead of the older side, until the next return.
- Lost page: not explained yet; every Where I was change is logged with its reason in the trial build.
- The settled Android 13 device is kept as an emulator snapshot (`ready`), as the first boots used up whole turns. Recents does
  open there: Android 13 keeps the focus on the app under it, so don't wait for the launcher's focus.
- Local branches in `~/jl-recents`: `recents-final` (the real build), `recents-trial2` (the same plus logging).

### 24 Dec, 05:20: turns 6 to 8 on Android 13
- Lost card, second cause: the card finished before its first frame was drawn, and Android removes an empty task that was never visible. It now finishes
  500 ms after the first frame. 12 of 12 loops then had exactly one card, right behind the app.
- CORRECTED 05:35: the 12 returns by the card are NOT passes. The log shows the page restored and focused, but pictures show the screen stuck in
  Android's recents, with JLauncher's page drawn inside the last app's tile, still so 18 s after the tap. Opening JLauncher later (once recents' own
  animation is over) is being tried. If no way fixes it, this must not ship.
- The lost page hasn't happened again in a logged run; its cause isn't known yet.
- An existing card keeps its old place, so a page visited again left it behind newer apps. The first page of a visit now makes it again (not yet
  checked on the emulator).
- Going from recents to JLauncher by the card takes 3 to 6 s on this emulator. An ordinary app takes about 4 s and the Home key 3 to 4 s, so
  most of it is the emulator. Whether the card adds anything is being measured.
- In Android's recents, Back goes Home, not to the app behind it; an earlier failed loop was the script doing that.
- Not run yet: the password page, keyboard, killed process, swiped away, Clear all, and all of parts C and D.
- Turn 9: a card made again on each visit sits right behind the app opened next, 12 of 12 times.

### 24 Dec, 07:55: part A done on Android 13, bar the notification path
- Stuck in recents, fixed: JLauncher was opened while recents still ran its own animation. The card now waits for `onEnterAnimationComplete` (3 s at most).
  12 of 12 returns after that show the right page with the exact text, by picture and by reading the box; one card each time.
- Lost page, most likely cause: JLauncher's process was ended while another app was in front, so nothing was remembered. Caught live once: typing the first
  letter in Settings' search blocked the debug build for over 5 s on this slow emulator, and Android ended it ("not responding"). The hang began before
  the card was made and its stack has nothing of the card. The first case, from the prototype, was never logged.
- Passed: password page (both boxes, twice), quick switch from a page (3 of 3), keyboard open while the card is made, process ended (Home), swiped away,
  Clear all, page > Home > app > card, an app opened from JLauncher's Home (card right behind it, 3 of 3).
- Known limit: when something other than JLauncher opens an app that isn't in recents yet, the card can land on its newer side. It still works.
- Lockdown: the app list left open isn't shown. The hidden apps list WAS: `WhereIWasPages.keep` checks `hiddenFragment`, but that list is
  a page of Settings. Already so on master with Home on Home set to Where I was. Fixed in this change, being checked again now.

### 24 Dec, 13:35: parts B and C done, D nearly (Android 13)
The build is one local commit on the Mac, branch `recents-final` in `~/jl-recents-b`; not on master. 1,385 unit and 162 + 59 Python tests pass.
- Lockdown, at normal size and 480x854: a hidden apps page left open is dropped ("Locked until ..."). App list and T3 reply: Home. The unlock after the
  password ends on leaving: the next change after coming back by the card asks again. A blocked app is still blocked.
- Switch: off removes the card at once, on brings it back on the next visit, on the phone and through the assistant.
- Home on Home, all three choices, card on and off: unchanged. Side key sheet, light theme, file picker, notification page: the page comes back.
- The card is plain black in recents, also at 480x854.
- "Not responding" stops in testing: the main thread was drawing Settings' search results on an overloaded emulator. Also seen on the build without
  the card. If JLauncher is ended while in front, its card stays hidden until the next page is opened.
- Speed, phone builds, 14 to 16 runs each, median before / after: page to app 2426 / 2320 ms, app to Home 1916 / 1687 ms, opening recents (middle frame)
  650 / 650 ms, memory on Home and idle Home the same. Making the card costs the main thread about 50 to 220 ms on this emulator, against about 250 ms for
  opening the page itself; once per visit.
- So that this never lands on a scroll, the card now waits until the page hasn't been touched for 1.5 s (6 s at most). Limit: leave while still scrolling,
  and an existing card keeps its old place in the list. 8 of 8 returns since. Not run: scrolling right after opening a page, before and after (it waited 50 minutes
  for the emulator and was stopped at the two-hour limit). Script: `ps.sh` in `~/jl-recents/.dev/recents-tools`. The speed numbers above are from the build without this wait.

### 26 Dec, 07:00: final version, `f54c8305` on `4111700d` (Android 13)
Local commit on the Mac, branch `recents-final` in `~/jl-recents-b`. Patch in Drive `JLauncher/recents-card.patch`, sha256 `2e723803ef45e715b8d50944c22c6cdf5c13951dafdfa49e7873fe59ed6aad3d`.
It applies to master `d4e5ccf0` without conflicts; the two haven't been built or tested together. 1,668 unit and 168 + 59 Python tests pass.
- The card is hidden whenever JLauncher is in front, Home included. A quick switch from Home or a page goes to the last app, as on master.
- Opening: the card used to stay blank until Android said its animation was over. It now shows a picture of the page (Android 13 and later), made in memory
  when the card is opened and never on leaving a page. The page itself takes over on Android's signal. Backup if no signal comes: after 3 s, only with
  window focus; after 10 s in any case. Opening before the signal leaves the screen stuck in recents.
- Blank time, card on screen to page on screen (n=10, 480x854, measured on `2aa346ec`): quick switch 3.70 s before, 0.22 s now; tap 2.16 s before, 0.10 s now.
- STILL SLOWER than an ordinary app until it takes touches (same version): quick switch 7.78 s against 4.49 s, tap 5.05 s against 2.10 s.
- Tap on an app on Home, `f54c8305` against `4111700d`, n=10 each: 1376 ms without, 1406 ms with the card.
- "Not responding" in testing: the traced one was the overloaded emulator (main thread idle, 8.6 s run, 40 s waiting for the processor). One on the
  card's own screen has no trace and hasn't come back.
- Known limits: after leaving through a notification the card is listed only once Android has stopped JLauncher (mostly 2.5 to 4 s here, 8 s at most);
  the "Locked until" sheet shows over recents up to about 1.5 s before the page; password boxes look empty until the page itself takes over.
- Script lessons: wait until the card is listed before opening recents; set the clock to noon, or the test's lockdown schedule blocks the apps.

### 26 Dec, 15:50: last round, `ecc174f6` on `478d4b11` (Android 13)
Local commit on the Mac, branch `recents-final` in `~/jl-recents-b`. Patch in Drive `JLauncher/recents-card.patch`, sha256 `e1514ebc693f16b2ba21fefc3436e15fcb0dec465b8908a2a7118c1c041759fc`.
It applies to master `9fad3f23` without conflicts; the two haven't been built or tested together. 1,720 unit and 168 + 59 Python tests pass.
- Changed: no 6 s cap any more, and a page still moving counts as touched; the page's picture is drawn once, not twice; the chat's connection and the app list's keyboard
  wait until the page is really in front.
- Time until the page takes touches, median [middle half], 480x854, one build with logging, runs alternated. The app code timed is the final one with the second picture switched off:
  card tap 4.71 s [4.29-4.95] (n=10), ordinary app tap 1.96 s [1.57-2.33] (n=10); quick switch to the card 8.08 s [7.49-9.46], worst 16.8 (n=10), ordinary app
  4.57 s [4.02-4.95] (n=8); today's way back without the card (Home, then Home again) 2.90 s [2.54-3.06] (n=10), about 0.6 s of it the script's own wait.
- The second picture cost about 0.9 s (first 6 runs of each, same session): tap 5.58 s with, 4.71 s without; quick switch 8.54 and 7.62 s.
- Where a card tap's time goes (medians): picture shown 0.32 s, Android's signal 1.31 s, page drawn 3.19 s, takes touches 4.71 s. In the traces our main thread ran about
  0.4 to 0.7 s of an opening, and both processors were 85 to 100 % busy, mostly with Android's drawing and window work. NOT near an ordinary app, and it can't get there this way: the
  page is a second app opening that may only start after the signal, and it alone takes 3.35 s here.
- Long chat flings, main thread, n=12 each: 718 ms [590-934] without, 816 ms [762-1067] with the card; slow frames 44 and 42. In 3 of 12 runs the card was made early (3.5 to 8.4 s
  in; 1214 ms median, the other 8 undisturbed ones 781 ms): a page not touched since it opened counts as quiet after 0.7 s, so a first fling right then can meet it.
- KNOWN FLAW, not fixed: Android drops the hidden card now and then while JLauncher is in front. `left` makes a new one, and Android lists it before the app just opened.
  After one more app, a quick switch goes to JLauncher instead of the app used last: 2 of 10 in the timing runs. Showing the card again in `onPause` might prevent it; untested,
  and it could make a double press of recents from a page land on the card.
- Repeated on this commit: typed text back 5 of 5; quick switch from a page 3 of 3 and from Home 4 of 4 to the last app; password page with two boxes 2 of 2, password only as
  dots; Hidden apps left open and lockdown on: the card opens Apps with Hidden apps locked; setting off removes the card, on brings it back. No "not responding" from this build.
