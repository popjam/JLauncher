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

## Tasks
- t1 Home hold → inline row (Lock, Replace, Rename, Remove, Info, Uninstall), lockdown fading. Owner: builder (Mac).
- t2 Single-app lock: AppLocks + blockFor/blockForSite + Home time left + long-list Lock + settings + tests. Owner: builder (Mac).
- t3 Mac app and TV tool honour appLocks. Owner: builder (Mac) for the Mac app; orchestrator (PC) for tv-time deploy.

## Progress
- 2026-12-20: quiz done, spec written.
