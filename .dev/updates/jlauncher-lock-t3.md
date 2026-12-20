# Lock T3 everywhere (goosepipe `jlauncher-lock-t3`, Large)

Orchestrator: PC thread "Lock T3 everywhere" (Opus 5.5). Build runs on the Mac (heavy work machine).
Repos: JLauncher (Android app + `mac/` JLauncher Mac app), T3 Mod (`~/Developer/t3-mod` on the Mac,
`C:\Users\james\t3-mod` on the PC; includes `raycast/`).

## Goal
Holding T3 Code on Home and pressing Lock (or T3 Code being on lockdown's blocked list) locks T3 for
human use on the phone and the Mac, while agents keep running and doing everything.

## Decisions (two quizzes, 20 Dec; don't re-ask)
### Model
- T3 is a normal app family, like YouTube and its look-alikes: T3 Code (`com.t3tools.t3code`) + T3 Mod
  (Mac bundle) + JLauncher's T3 surfaces form one family (`Limits.SAME_APP` / `sameFamily`). No second lock store:
  `AppLocks` holds the lock; lockdown's blocked list covers it the same way.
- Can't be ended early. No length limit (each tap adds the lockdown widget's amount, as today).
- Not the PC's T3 window, and not the PC's T3 reached from the Mac (another window or its web address).
### Starting
- Phone: hold T3 Code on Home (or the app list) → Lock, as today. Not from the Projects list.
- Mac: a "Lock T3 · 30m" item in the JLauncher Mac menu (the phone's widget amount; each click adds it again),
  next to a new "Locked apps" submenu listing every locked app with its time left. The Mac's lock must reach the
  phone (it holds the lock), so the phone and Mac agree on one end time.
- Mac offline or asleep at lock start: it locks as soon as it's back, for the time left.
### Phone: what locks
- Inside T3 (Projects › T3) only Inbox, Old mail and New update lock. Updates (goosepipe progress, fully as normal)
  and Stats stay open, as do Settings › Projects › T3 pages. The T3 row in Projects stays a normal row.
- Locked rows: faded with the lock, keeping their standard hint (no time left). Tap = the standard block sheet.
- Hints anywhere that would jump into a locked T3 page (the T3 row's hint, inbox counts, an update's thread) still
  show but don't jump while locked.
- Quiz, reply, approval-from-Inbox, queue, Added and summary pages are locked (they hang off Inbox/New update).
  Where I was never restores them while locked (existing rule for pages lockdown blocks).
- Block sheet: the standard one (with its time left) plus "N agents working".
- Already on a locked T3 page when a lock starts (or lockdown kicks in): one minute's grace, shown with the
  timer the app already uses (the break/lockdown countdown, e.g. `BreakBubble`); then the page closes to the block
  sheet. Picks and typed text are kept (drafts already persist).
- Sends already on their way (T3Outbox "Waiting for <machine>", instant voice sends still writing out) still go.
- Approvals and sign-in/secret cards work from their notification during a lock. A swiped-away approval waits for
  the lock to end (Inbox is locked). Quizzes and replies wait for the lock to end; agents aren't told about the lock.
- The T3 Code app's own notifications are left alone.
### Switches (Settings › Lockdown › Lock one app, next to the Mac/TV/sites switches; also in T3 Mod's settings,
synced both ways; a change made during a lock applies after it ends). On = locked during a T3 lock. All on by default:
- Personal Assistant quick sheet.
- Personal Assistant replies (PA's replies and quizzes in the Inbox/notifications).
- T3 in a web browser (phone and Mac).
- Raycast's T3 commands (Mac).
### Notifications during a lock (setting, synced, T3 Mod's Mac alerts follow the same choice)
Choices: arrive as normal (tap shows the lock; approvals still work), arrive silently, held until it ends,
only urgent ones (approvals, sign-ins), per-kind (finished threads, questions, approvals each choose).
**Default: only urgent ones.** Held notifications each arrive on their own when the lock ends; nothing else.
### Mac
- JLauncher Mac's `Blocker` must never terminate T3 Mod (agents run in its backend child process).
- T3 Mod replaces everything but its Settings with a lock screen: "T3 locked until 3:30 pm", "3 agents working",
  the titles of the running threads (no content), and waiting approvals and secret/sign-in requests answerable there.
- Same minute's grace on the Mac (a countdown in the window), then the lock screen.
- Astra computer use: the lock screen steps aside while an agent's computer-use job runs, returns when it ends
  or fails (no time limit).

## Design notes (proposal; builders verify against code)
- Lock state reaches T3 Mod from the phone through the existing `/lockdown/<key>/phone` `appLocks` Firebase sync,
  read by the JLauncher Mac app; T3 Mod learns it from JLauncher Mac (local file/socket/HTTP on the Mac) or from
  the phone through `/api/mods/jlauncher-quiz` (phone pushes `{until, switches, notifications}`). Pick one source of
  truth for T3 Mod; it must survive the phone being offline (lock end time is absolute).
- Mac → phone lock: JLauncher Mac writes a lock request that the phone's `LockdownSync` applies via `AppLocks.add`.
- Phone enforcement: a `T3Lock` helper (pure rules, tested) answering "is T3 locked, until when, which surfaces";
  `ListPageFragment`/`T3Folders` fade rows; `Nav.open` / T3 page entry points refuse with the block sheet;
  `T3Push` routes notifications per the setting (hold queue persisted, released when the lock ends; approvals
  get their Allow/Deny actions whatever the setting except "held").
- Browser: phone `blockForSite` and the Mac's site blocking get T3 Mod's web hosts (the Mac's LAN/Tailscale address
  and port), only for the Mac's own T3.
- Raycast: the extension's T3 commands check the lock (from T3 Mod's API) and refuse with the time left.

## After the second opinion (Neon, 20 Dec) — these override the design notes above
- Mac source of truth: the JLauncher Mac app. It resolves the lock (app locks, lockdown, schedules) with
  `LockdownCore` and writes an atomic state file (e.g. `~/.config/jlauncher/t3-lock.json`: until, switches,
  notification choice, lock-start snapshot) that T3 Mod watches, the way Raycast reads `server-runtime.json`.
  Only T3 Mod on macOS reads it; the PC's T3 Mod never locks.
- Mac → phone lock: a command `{at, addMs}` (like `startBreak`), applied at once on the Mac (`Model.appLocks` must go
  through `Lockdown.effective`, not `phone?.appLocks` directly) and by the phone when it next syncs, counted from `at`.
  Put the lockdown widget's minutes in the phone state so the Mac knows the amount.
- Settings sync: one path (pick T3 Mod's inbox settings or the Firebase settings, not both), with `updatedAt` so
  phone and Mac edits don't loop. Snapshot switches + notification choice at lock start; mid-lock edits apply at the
  end; adding time keeps the snapshot.
- A lock can't end early: `AppLocks.prune` must no longer drop a T3 (or any) single lock that outlasts a lockdown
  that takes the app over; keep it, it just isn't shown while lockdown covers the app.
- Mac clock: anchor the lock to monotonic uptime as well as wall time.
- Secrets: `request_secret` isn't an inbox item or push kind yet. T3 Mod's lock screen reads pending secret
  requests itself; the phone part covers approvals (and sign-in cards if they already are items).
- Astra step-aside: a run-level signal (a computer-use job running on this Mac), not per tool call, so the lock
  screen doesn't flicker between clicks.
- Hold queue: persisted (survives process death and reboot), released by `AlarmManager` at the end, items dropped
  when a `resolved` push arrives mid-lock; PA's inline Reply action is removed while PA replies are locked.
- Agents working count: `GET /inbox` filters `running` to Personal Assistant; add a total (`runningTotal`). Omit
  the line when it's 0 or the machines are offline; "1 agent working" / "3 agents working".
- Grace minute: reuse the countdown look (BreakBubble's), but not gated on the break-bubble setting.
- Browser blocking: `Limits.host` / `Sites.host` strip ports and reject `localhost`, and IP matching is loose. T3
  web hosts need exact host:port matching on phone and Mac.
- `Blocker` must neither terminate T3 Mod nor show its own block sheet for it.
- Mac alert clicks during a lock open the approval/secret on T3 Mod's lock screen, not Raycast.
- Wording: Mac menu "Lock T3 · 30m" ("+30m" while locked); lock screen "T3 locked until 3:30 pm" (or "Until lockdown
  is turned off"); switches "Personal Assistant quick sheet", "Personal Assistant replies and quizzes",
  "T3 in browser", "T3 in Raycast"; notification choices "Normal", "Silent", "Hold until lock ends", "Urgent only",
  "By type". Final Neon pass over user-visible text in the diff.

## Tasks (owner: Mac build lanes unless noted)
- [x] spec: second opinion (Neon) — PC orchestrator
- [ ] phone-family: T3 family in AppLocks/Lockdown, canLock for T3 Code, lock from lockdown list
- [ ] phone-surfaces: locked folders (faded), block sheet with agents, hint no-jump, grace minute
- [ ] phone-notifs: notification choices + hold queue + release at end
- [ ] phone-settings: switches + notification setting in Lock one app, sync with T3 Mod
- [ ] t3mod-lock: lock state, lock screen (time, agents, thread titles, approvals, secrets), grace, Astra step-aside
- [ ] t3mod-settings: settings section synced with the phone; Mac alerts follow the notification choice
- [ ] mac-app: never terminate T3 Mod; Locked apps submenu; Lock T3 item; Mac→phone lock; browser hosts
- [ ] raycast: T3 commands refuse during a lock
- [ ] tests: unit tests (phone pure rules, T3 Mod), builds
- [ ] device: one device agent after the merge (emulator), Mac check of T3 Mod's lock screen
- [ ] release: What's new, AGENTS.md notes, phone build on Drive + PC publish, T3 Mod installed on Mac and PC

## Progress
- 20 Dec: quizzes done (PA thread + this thread). Spec written.
- 20 Dec MacApp: Mac app built (not installed): Blocker skips T3 Mod, `lockApp` command (pkg, applied in Lockdown.effective),
  "Lock T3 · 30m"/"+30m" + "Locked apps" menu, `t3-lock.json` (until null whenever lockdown covers T3 with no end, even
  with an app lock), reads `t3-mod.json`, exact host:port browser blocking, `t3Hosts` patched into `/mac`. LockdownChecks pass.
- 20 Dec Notifs: phone-notifs built (5e228eee), unit tests pass, not device-tested. `t3/T3Hold.kt` routes pushes by the
  lock snapshot (route table tested) and keeps a persisted hold queue released at the lock's end (alarm, boot, next push,
  every `LockdownSystem` sync). Phone lane: `T3Hold.check(context)` is the hook to call whenever the lock may have started
  or ended (already called from `LockdownSystem.syncState` and every push); it also strips PA's inline Reply at lock start.

- 20 Dec Phone: phone-family, phone-surfaces, phone-settings built and unit-tested (6c0b85e3): T3Lock rules + cache, T3Gate (Nav.open, inbox items, notification taps, Where I was), locked folder rows, grace minute (T3Grace), quick sheet refusal, Lock one app switches + Notifications (t3Lock in inbox settings, local copy), /phone t3Lock/t3Settings/lockMinutes, Mac lockApp, t3Hosts exact host:port. AppLocks.prune keeps covered locks (merged over Defensive mode's partial rule). Not done: PA replies shown inside an open quick sheet aren't hidden when only PA replies are locked.
- 20 Dec T3Mod: t3-mod pushed (cfd09cf9c6 server, c86c27ddb7 web, 49547fb96b Raycast, 7c883a776a notes). Reads
  t3-lock.json every 2 s; writes t3-mod.json `{v:1, webHosts:["127.0.0.1:PORT","localhost:PORT", LAN/Tailscale host:port],
  settings, updatedAt}` atomically on start, every minute and on change. Lock screen + one-minute countdown (web/desktop,
  Settings reachable, approvals and secret requests answerable), computer-use runs step it aside, desktop alerts follow the
  snapshot (held in memory, lost on restart), Raycast `GET /lock` `{locked, until, byLockdown, raycast, message}` + 423 on
  other routes, extension refuses. `runningTotal` on GET /inbox. Settings `mods.inbox.t3Lock` via GET/PATCH /inbox/settings.
  Tested: unit tests, live dev server with fake lock file (screenshots in .dev/shots/lock-t3/t3mod-*), Raycast routes by curl.
  Not tested: Electron window, real computer-use step-aside, Raycast UI inside Raycast.
- 20 Dec Phone: review fixes built and unit-tested (not device-tested): grace window per lock (startedAt, elapsedRealtime, shared by Home's pages and the quick sheet; locked list siblings refused on swipe), T3 family sent to the Mac and lockApp applied whatever the Mac switches, cached t3Lock settings (parsed when the inbox settings are written) and hosts, until null under untimed lockdown, snapshot anchored to the lock (wall + elapsed + boot), hostPort default 80/443, settings page fetches once per start, T3 Code + T3 Mod one lockdown item, open quick sheet gets the grace countdown, PA answers not shown in the sheet and inline Reply refused (text kept in the reply draft) while PA replies are locked, "T3 locked" sheet wording, T3 left out of Defensive mode.
- 20 Dec T3Mod: review fixes pushed (bd6128398d server, 751800f68c web). Lock screen lists secret/sign-in cards (answered one live, shot t3mod-lock-secret.png); only /settings/* while locked, no command palette, pop-outs closed; "urgent" holds the rest, held Mac alerts persisted (t3-lock-held.json) and released one by one; PA alerts skip the lock when paReplies is off; web thread alerts follow the lock; computer-use check cached (10 s/30 s); webHosts add [::1], .local, MagicDNS; missing lock file keeps a live lock. Not live-tested: held-alert persistence/release (unit-free, logic only). auth_refresh has no creator or card anywhere in T3 Mod.
- 21 Dec Perf: start/idle regression hunt. Cause found in our code: MainActivity's T3Grace ticked every 5 s on Home and recomputed T3Lock.current each time (2 s cache); now it only runs while a page other than Home is on top (4a70d30a). Measured on this emulator, --runs 9, two rounds each (rebuilt 006c479c vs fixed 4a70d30a): cold 439/430 vs 401/410 ms, warm 532/364 vs 330/316, hot 179/146 vs 102/132, Home idle 110/120 vs 140/90 ms/min (per-thread 2-min idle: 300/170 vs 220/180 ms). The earlier 527->842 ms was mostly emulator noise (after runs spread 436-1373 ms). Defensive mode and shared quiz settings add nothing measurable at start or idle.

## Needs you
(none yet)

## Build contracts (Mac build agent, 20 Dec) — every lane builds to these
### Lanes
- **phone** (Opus subagent, `~/projects/JLauncher`, files under `app/` except the notification files below): phone-family,
  phone-surfaces, phone-settings, Firebase publish, Mac lock commands, browser hosts on the phone. Owns `t3/T3Lock.kt`.
- **notifs** (Opus subagent, own git worktree `~/projects/jl-notifs`): phone-notifs only (`t3/T3Push.kt`, a new
  `t3/T3Hold.kt` + receiver, `T3InlineReply`), against the `T3Lock.current` API below.
- **macapp** (Opus subagent, `~/projects/JLauncher/mac`): mac-app.
- **t3mod** (Opus subagent, `~/Developer/t3-mod`): t3mod-lock, t3mod-settings, raycast.

### Family
- Phone family root `com.t3tools.t3code` (`T3Lock.FAMILY`). JLauncher's T3 surfaces count as that app: locked whenever
  `AppLocks.until(ctx, FAMILY)` is live or lockdown (on, not on a break) blocks the family (`Lockdown.blockFor` rules).
- Mac bundle `com.t3tools.t3mod` (`T3Lock.MAC_BUNDLE`): the phone's `Remote` for the T3 family carries `bundle:
  "com.t3tools.t3mod"` (no sites: the T3 web hosts are handled separately) so the existing `appLocks` sync reaches the
  Mac. The Mac's `Blocker` skips T3 Mod (and never shows its sheet); T3 Mod locks itself. The official
  `com.t3tools.t3code` Mac app stays blockable like any app.
- `AppLocks.prune` keeps a lock that lockdown takes over (only expired ones go); UI hides it while lockdown covers the app.

### Phone API (`t3/T3Lock.kt`, stub committed; phone lane fills it in)
- `T3Lock.Settings` (wire JSON = `mods.inbox.t3Lock`, below), `T3Lock.State(until: Long?, byLockdown, settings, startedAt)`.
  `until == null` only when byLockdown and no app lock ("Until lockdown is turned off").
- `T3Lock.current(context): State?` — null when not locked. Fast (cached; it is called from Home's tick and push
  handling). `settings` is the **snapshot** taken at lock start (adding time keeps it); edits made mid-lock apply after.

### Settings (one sync path: T3 Mod's shared inbox settings)
- `mods.inbox.t3Lock` = `{quickSheet, paReplies, browser, raycast: bool (all true), notifications:
  "normal"|"silent"|"hold"|"urgent"|"byType" (default "urgent"), byType: {finished, questions, approvals:
  "normal"|"silent"|"hold"} (defaults hold, hold, normal)}`. Rides the existing `mods.inbox` server-stamped `updatedAt`
  (newer wins), phone `GET/PATCH /inbox/settings` (objects merge). The phone keeps the last copy (T3Store) for offline use.
- The phone also publishes the current settings in its Firebase `/phone` state so the Mac app sees them when T3 Mod
  hasn't written them yet (see state file).

### Firebase (`/lockdown/<key>/...`)
- `/phone` gains `t3Lock: {until: ms|null, byLockdown: bool, startedAt: ms, settings: {…snapshot…}} | null` (only while
  locked), `t3Settings: {…current…}`, `lockMinutes: <lockdownWidgetMinutes>`.
- Mac → phone lock: a new command type `lockApp` posted to `mac/commands`: `{id, type:"lockApp", at, ms (= addMs),
  pkg:"com.t3tools.t3code", devices: phone}`. The Mac applies it at once through `Lockdown.effective` (Model.appLocks goes
  through `state`, not `phone?.appLocks`); the phone applies it once per id on its next sync, counted from `at`:
  new until = max(current family until, at) + ms (anchored to its clock-proof Lock).
- Mac → phone hosts: the Mac app's own Firebase node gains `t3Hosts: ["192.168.1.5:3773", "100.64.0.3:3773", …]`
  (exact host:port of the Mac's T3 Mod web access, from T3 Mod's file below). The phone blocks exactly those
  host:port pairs in browsers when locked and the snapshot's `browser` is on.

### Mac files (`~/.config/jlauncher/`, written atomically: tmp + rename)
- `t3-lock.json` — written by the JLauncher Mac app on every change and at least once a minute while locked:
  `{v:1, locked: bool, until: ms|null, byLockdown: bool, startedAt: ms, settings: {…snapshot…}, lockMinutes: 30,
  writtenAt: ms}`. The Mac app anchors `until` to monotonic uptime and rewrites it if the wall clock jumps.
  T3 Mod (macOS only) watches it: locked while `locked && (until == null || now < until)`; a missing file = unlocked;
  a stale file keeps its `until` (a lock can't end early).
- `t3-mod.json` — written by T3 Mod (macOS): `{v:1, webHosts: ["host:port", …], settings: {…current t3Lock…},
  updatedAt}`. The Mac app reads it for browser blocking (exact host:port, not localhost-stripping `Sites.host`), the
  current settings (preferred over the phone's copy when newer) and publishes `t3Hosts`.
- T3 Mod's Settings → T3 lock section edits `mods.inbox.t3Lock`; T3 Mod's own lock decisions (alerts, Raycast,
  lock screen) use the snapshot from `t3-lock.json`.

### T3 Mod surfaces
- `GET /api/mods/jlauncher-quiz/inbox` (and `/api/mods/inbox`) adds `runningTotal: number` (all running threads on
  reachable machines). Phone line: "1 agent working" / "3 agents working", omitted when 0 or machines offline.
- Raycast: `GET /api/mods/raycast/lock` → `{locked, until, byLockdown, raycast}`; T3 commands refuse with
  "T3 locked until 3:30 pm" when locked and `raycast` is on.

### Wording
"Lock T3 · 30m" / "+30m" (Mac menu), "Locked apps" submenu, "T3 locked until 3:30 pm" / "Until lockdown is turned off",
"1 agent working" / "N agents working", switches "Personal Assistant quick sheet", "Personal Assistant replies and
quizzes", "T3 in browser", "T3 in Raycast"; notification choices "Normal", "Silent", "Hold until lock ends",
"Urgent only", "By type" (kinds "Finished", "Questions", "Approvals").

## Second opinions on the diff (Opus + Neon, 20 Dec) — merged, being fixed
- T3 Mod: lock screen shows secret/sign-in requests; Mac "urgent" holds (not drops), held desktop alerts persisted;
  PA desktop alerts follow paReplies; ThreadNotificationCoordinator gated; only /settings while locked, no command
  palette, pop-outs closed; computer-use check cached; more webHosts ([::1], .local, MagicDNS); missing lock file
  keeps the last live lock.
- Mac app: a phone lockdown item for T3 Code covers T3 on the Mac; "Lock T3 · +30m"; T3 browser sheet "T3 locked" /
  "Until …"; lock file rewritten at once when missing.
- Phone: grace tied to the lock (startedAt, elapsedRealtime; no fresh minute per visit; locked siblings refused on
  swipe); T3 family ignores the per-device Mac switch and always applies lockApp; T3Lock.compute cost (early return
  with no hosts, cached parsed settings); open quick sheet closes with grace when a lock starts, inline Reply refuses
  while PA replies are locked, PA replies hidden in the sheet; until = null under untimed lockdown; snapshot kept
  while locked (no wall-clock compare); host:port default 80/443; settings page refresh; T3 Code and T3 Mod paired as
  one lockdown item; block sheet title "T3 locked" without the duplicate "Blocked"; What's new wording; T3 family left
  out of Defensive mode suggestions.
- Declined: blocking the official T3 Code Mac app during a T3 lock (agents may run in it; it stays blockable through
  lockdown on its own).
