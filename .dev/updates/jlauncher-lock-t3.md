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

## Needs you
(none yet)
