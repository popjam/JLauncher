# Lock one app (goosepipe `jlauncher-app-lock`)

Moderate update. Orchestrator: Opus thread on the PC (Jomes). Builds, emulator and the Mac app run on the Mac
(the heavy-work machine). This file is force-added (`.dev/` is excluded) so both machines can read it.

## Request
Holding an app on Home should go back to an inline row of buttons like holding an app in the long app list
(no popup card). Add a Lock option that locks just that app for a while, shows the lock and the time left next to
it on Home, and unlocks by itself.

## Decisions (from the quiz, 2026-12-20)
1. **Home hold = inline button row.** Holding a Home app (and letting go without dragging) turns that app's name
   into a row of buttons, the same look as the long list's row (`adapter_app_drawer_menu.xml`: icon over small
   label, `primaryShadeDarkColor` background). Buttons, in this order: **Lock, Replace, Rename, Remove, Info,
   Uninstall**. No Close button: a tap anywhere else, Back, Home, or leaving Home puts the name back. The popup
   Sheet (`showHomeAppOptions`) goes. Hold-and-drag to move/remove a Home app keeps working as now; an empty slot
   still opens the app list. Shortcuts: no Info/Uninstall (as now); Lock only for real apps (not shortcuts, not
   JLauncher itself, not apps `Lockdown.canBlock` refuses — those buttons are left out).
2. **Long app list also gets Lock** in its held row (Uninstall, Rename, Hide, Lock, Info, Close), same rules.
3. **How long:** the lockdown widget's amount (`prefs.lockdownWidgetMinutes`, 1 hour by default).
4. **Lock again** on a locked app adds another widget amount to its end.
5. **No early unlock.** Not lifted by lockdown breaks either. No Unlock button.
6. **On Home:** a locked app is already faded with the pixel lock before its name (`HomeFragment` ~line 1525).
   Add the time left after the name, small (like "58m", "1h 20m"; same formatting as the lockdown widget's
   `widgetDuration`), kept current by the widget's existing tick while Home shows. In the long list the row is
   faded as now (time optional there).
7. **When it opens:** the lock, fading and time just go away. No notification, no buzz.
8. **Lockdown's "Changing apps" lock** (`Lockdown.Lock.APP_CHANGES`): every button except Lock is faded and refuses
   with the usual locked message (`LockdownGate.locked`). Lock always works (it only tightens). Update
   `info_lock_app_changes` to match.
9. **Overlap with lockdown:** when lockdown is on (`Lockdown.isOn`) and the app is one of lockdown's blocked phone
   apps, its single lock is dropped (lockdown takes over, breaks included). If the app is not part of lockdown,
   the single lock keeps running alongside.
10. **Where it applies** (Settings › Lockdown, a new "Lock one app" group, three switches, all **on** by default):
    - the app on the phone: always;
    - **Its website on the phone** (Chrome/Firefox via `Lockdown.blockForSite`, sites from `Limits.APP_SITES`);
    - **On the Mac**: the matching Mac app (the shared block list item for that phone app with a Mac `bundle`, if
      any) and the app's websites, blocked on the Mac until the lock ends, whatever the Mac's lockdown is doing;
    - **On the TV**: the matching TV app (that item's `tvName`, if any), closed by tools/tv-time until it ends.
    Mac/TV only when that device is paired and switched on (`Lockdown.paired`/`deviceOn`).
11. Phone-only state; the lock is not added to the shared block list (`BlockItems`).

## Design sketch (builder may improve)
- New pure helper `helper/AppLocks.kt` (unit-tested in `app/src/test`): `Map<pkg, untilMs>` encode/decode
  (prefs key `appLocks`), `lock(map, pkg, addMs, now)` (extends from max(now, current end)), `active(map, now)`,
  `prune(map, now, lockdownOn, lockdownBlocked)` (drops expired and the ones lockdown took over), `until(pkg)`.
- `Lockdown.blockFor`: after limits, a live single lock → `Block(Reason.BLOCKED, until)` (not gentle), so the
  block screen, Home fade/lock and the list fade all work unchanged. `blockForSite`: same for the app's sites when
  the phone-website switch is on.
- Expiry: no alarm needed for the phone (checked on use); Home's existing lockdown tick refreshes Home so the lock
  disappears on time. Make sure Home refreshes once when a lock ends even if the lockdown widget is hidden.
- Sync: `LockdownSync.phoneState` adds `"appLocks": [{"until": ms, "bundle": "…"|null, "sites": [...], "tv": "…"|null}]`
  (only live locks, only fields whose switch is on). Locking/unlocking changes the state so it is sent; the Mac
  and TV drop entries past `until` by themselves.
  - Mac (`mac/Sources/LockdownCore/State.swift` PhoneState decode; `JLauncherMac/Model.swift` `blockedApps` and
    the blocked sites): union live `appLocks` bundles/sites into what is blocked, independent of `blocking` and
    breaks. Add checks in `LockdownChecks/main.swift`. Older Macs ignore the field.
  - TV (`tools/tv-time/tv-time.py` `blocked_apps`): union `key(tv)` of live `appLocks` whatever lockdown is doing.
    The TV tool runs on the PC; redeploy it there after the change.
- Strings: buttons "Lock", "Replace", "Remove"; settings "Lock one app", "Its website on the phone", "On the Mac",
  "On the TV", each with a plain one-line info text. What's new entry under `# 2026-12-20`.

## Second opinion (Neon), adopted — these override the sketch above
1. Long list: `AppDrawerFragment` sets `longPressEnabled = !APP_CHANGES`; keep long press on and instead fade +
   refuse every button except Lock and Close when APP_CHANGES is locked. Fade blocked rows in the normal launch list
   too (now only when picking). After Lock, close the row and rebind it.
2. Mac/TV matching: look up the `BlockItems` item by pkg first; else match the app's label (`BlockItems.key`)
   against `LockdownSync.macInstalled` / `tvInstalled` (and pkg in macInstalled), as `BlockItems.known` does;
   `runCatching` around PackageManager (Private Space / work profile). Mac sites = `Limits.APP_SITES[pkg]` when the
   Mac switch is on, independent of the phone-website switch. Omit entries with nothing for Mac/TV.
3. Mac block sheet (`mac/Sources/JLauncherMac/Blocker.swift` reasonLines): when blocked by an appLock, say
   "Blocked until <time>" with the latest matching `until`.
4. Clock-proof: store per package wall end + `elapsedRealtime` end + boot count (like the lockdown timer;
   `Lockdown.msUntil`), in its own SharedPreferences file (not the main prefs, so no backup churn).
5. Home row: simplest is one full-width row overlaid on the main layout at the held app's height (held name set
   INVISIBLE) above a transparent full-screen backdrop that closes it, rather than restructuring `homeApp1..8`
   (drag code expects them as direct children; also `layout-land`). Close on Back (callback), Home pressed on Home
   (`MainActivity`, next to `HoldMenu.dismissAll()`, without firing Where I was / recents), `onPause`, page change,
   drag start. Six buttons must fit 320 dp: smaller horizontal padding; check on the small emulator. With
   APP_CHANGES locked, dragging a Home app to "Remove from home" must refuse too. Keep the system-app and other-
   profile rules for Uninstall.
6. Time left: the lockdown tick doesn't refresh home apps. Add a Home tick that runs only while a shown Home app has
   a single lock (next minute or earliest end, ≤30 s), cancelled in onPause. Format rounded-up minutes as
   "58m", "1h 20m", "1h", "1m" (`Formats.minutes`). Only single locks show a time. Check right-aligned Home.
7. Overlap: prune in `blockFor`, `blockForSite` and `phoneState` too. Tapping Lock on an app lockdown already
   blocks while lockdown is on: toast "Locked by lockdown" and do nothing. Shared sites: take the latest end among
   matching locks. Put the single-lock check before `?: limit` so a gentle limit never overrides it.
   Turning any of the three switches off while a lock is live goes through lockdown's usual loosening gate.
8. Decode `appLocks` as list or index-keyed object (Firebase quirk) on the Mac and TV. TV: keep the whole phone
   object in `blocked_apps` and union live lock names whatever lockdown is doing. After locking, call
   `LockdownSystem.syncLater` so it's sent at once.
9. Use the short "Remove" and "Info" strings. On Lock: `buzz` + toast "Locked until 5:41"
   (`lockdown_locked_until`). Wording: Changing apps info "Blocks changing, removing, hiding or uninstalling apps
   when holding them on Home or in the app list. Locking an app still works."; "Its website on the phone" — "Blocks
   the locked app's website in browsers on this phone."; "On the Mac" — "Blocks the matching Mac app and its
   websites."; "On the TV" — "Closes the matching TV app."

## Tasks
- t1 Home hold → inline row (Lock, Replace, Rename, Remove, Info, Uninstall), lockdown fading. Owner: builder (Mac).
- t2 Single-app lock: AppLocks + blockFor/blockForSite + Home time left + long-list Lock + settings + tests. Owner: builder (Mac).
- t3 Mac app and TV tool honour appLocks. Owner: builder (Mac) for the Mac app; orchestrator (PC) for tv-time deploy.

## Progress
- 2026-12-20: quiz done, spec written, Neon second opinion folded in. Build delegated to an Opus agent on the Mac; tv-time done by the orchestrator on the PC.
- 2026-12-20 (Mac builder): t1 + t2 code in (AppLocks helper + tests, blockFor/blockForSite, Home inline row, long-list Lock, settings group, `appLocks` in phoneState). Debug build and AppLocksTest pass. Next: Mac app, then emulator tests.
- 2026-12-20 (Mac builder): t3 Mac side done (AppLock decode list/object, blocked regardless of lockdown, "Blocked until" sheet, LockdownChecks pass), app built and reinstalled. Normal emulator checks passed: Home row and every button, tap outside/Back/Home close it, Lock + time left + block screen, Lock again extends, Changing apps fades all but Lock (Home, list, drag-remove refuses), long-list Lock, 1-minute expiry clears by itself, settings group. Fixed: the Home tick re-showed the held name under the row. Note: the emulator's Google keyboard swallows Back everywhere; disable it (`ime disable`) when testing Back. Next: small emulator check, then the phone build.
- 2026-12-20 (Mac builder): small 480x854 emulator: six labels were cut ("Rena…", "Uninst…"), so labels now shrink together to fit (Home row and list row); checked both. Unit tests pass. Building the phone build.
- 2026-12-20 (Mac builder): t1, t2 and the Mac side of t3 done. Phone build from master f704748f is on Drive, sha256 e7c36ff4ed85efa5b273883ace084f1f615f7a6c3554943bdad947e42b1cea43. Left: tv-time (orchestrator); publishing the APK to the PC for self-update (a PC thread).
