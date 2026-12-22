# The phone installs JLauncher's updates by itself (moderate)

Main thread: 29042624-8c38-4d87-93f8-7356e1b89352 on the PC. Worktrees: `~/jl-autoupd` (JLauncher), `~/t3-mod-autoupd` (T3 Mod).
The emulator test and the phone build run on the Mac.

James (22 Dec 2026): "What if the phone automatically updates?" ... "Yeah, sure. It should be a setting And Build it and turn it on."
Agreed: only tested builds, only with the phone idle and its screen off, then the assistant's chat says what is new, with a switch to go
back to tapping. He is in a lockdown until Sunday 27 Dec: no quizzes.

## What was there
- Publishing = an agent copies the APK to `~/.config/t3-mod/jlauncher.apk` on the PC. Nothing says whether it was tested, or stops an
  older commit replacing a newer one (versionCode is always 105).
- The phone compares hashes (`T3AppUpdate`), shows "Update ready", downloads and installs on the tap, already asking Android for no prompt.
- "What's new" sheet on the first Home after an update.

## Decisions
1. **Settings** live in T3 Mod's catalogue, group Updates, section "JLauncher on your phone": `phone.autoInstall` (On),
   `phone.autoInstallIdleMinutes` (15), `phone.autoInstallBattery` (30 %), `phone.autoInstallWifiOnly` (On). T3 Mod, JLauncher (drawn from
   the server's list) and the assistant (`settings` tool) all change the same copy. Changing them is guarded like other settings that
   widen what happens unasked, if the guard list has such entries. The phone reads them fresh from the server right before each install; no
   answer = no install.
2. **Tested**: a sidecar `jlauncher.json` `{sha256, tested, commit, checked, at}` beside the APK, written by `tools/release/publish.py`
   (`--tested "<what was checked>"` or `--untested`). The script checks the signing key, `google_app_id`, that the commit is on
   origin/master and contains the published build's commit, and copies by rename. `GET /app` gives `tested: true` only when the sidecar's
   sha256 is the APK's. The phone installs by itself only then; a build copied the old way stays a tap.
3. **When**: a WorkManager check every 15 min (battery-saving batching by Android), needing a network. It goes on only if the setting is on,
   the T3 link works, the build is new, tested and not refused before, and `AutoInstallRules.blocker` finds nothing:
   screen on, off for less than the setting, battery under the setting and not charging, metered network with Wi-Fi only on, a call or
   ringing, anything recording, an alarm sounding or due within 20 min, a clock-app timer or alarm notification, JLauncher recording or
   writing out words, a message being sent, or text typed and unsent in an open JLauncher page. Asked again right before the commit.
4. **Never a prompt**: needs "Install unknown apps" already allowed; if Android still wants a confirmation, the session is abandoned,
   nothing is opened, and that build stays "Update ready".
5. **Failures**: bad hash, a refusal by Android or a prompt = that build is never tried by itself again. A download that breaks is retried
   on later checks, 3 times per build. The tap always works. Sessions are abandoned on every failure and at the next check.
6. **News**: after any install the phone posts `POST /app/installed {sha256, points, byItself}` (kept until it gets through). The server adds
   one assistant message per sha256, made from the "What's new" points; it is a quiet notification at any hour. When the chat has it and the
   install was by itself, the What's new sheet doesn't also show.
7. **Lockdown**: nothing in the accessibility rules changes. The installer's pages are never opened. Lockdown's state is on disk and
   clock-proof, the same as for a tapped update.
8. **Assistant**: the `settings` tool for the switches; `jlauncher.py app-update` says what is published, whether it is tested, what
   the phone runs and why it is waiting (state area `update`). Installing at once from afar stays phone only: Android may ask on its screen.

## Tasks
- [ ] Phone: rules + tests, worker, installer, report, state area
- [ ] T3 Mod: settings, `/app` tested, `/app/installed`, quiet message, tests, help text by Neon
- [ ] publish.py + tests, AGENTS.md
- [ ] jlauncher.py `app-update` + test
- [x] Emulator (Mac): A→B screen off, setting on and off, during lockdown, failed install, no prompt
- [ ] Release: T3 Mod with the other thread's build, one phone build with the voice and face work

## Notes

## After the second opinion
- Kept: own prefs written before the install, caps on tries, commit stamp in the APK and refusing older builds, one lock for
  tap and automatic installs, dropping Android's prompt silently, stopping when the screen turns on, What's new points
  saved before the sheet marks them seen.
- Not done: update ownership and a rising versionCode (both would block a rollback by hand).
- Server half is in T3 Mod main (656fc9391d). Phone half: `T3AutoInstall.kt`, `AutoInstallRules.kt`, `T3AppUpdate.kt`,
  `tools/release/publish.py`, `tools/assistant/app_update.py`.
- Next: Mac compiles, runs unit tests and the emulator list, then the phone build.

## Mac compile and emulator run (23 Dec, Android 14)
- Compiled with no fixes; unit, assistant and publish tests pass.
- Passed: screen-off install and report; same during lockdown with an app lock; setting off then tap; wrong hash,
  truncated download, other signing key and a build that needs a confirm; report sent once after the server was down.
- Fixed: the first check used settings up to any age, so loosening a setting on the computer could go unnoticed.
- Not run on the emulator (unit tests only): screen turning on mid-download, running timer, unsent text, recording.

## Second emulator run (23 Dec)
- Passed: screen-off install during lockdown; Clock in front; running timer; unsent reply text (kept, and once it is a
  saved draft the install goes ahead); Journal recording; screen on mid-download, then a later install.
- Fixed: Google Clock's timer notification didn't count as a timer; a download stopped by the screen coming on counted
  as a failed try.
