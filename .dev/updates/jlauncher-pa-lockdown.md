# Assistant runs lockdown (goosepipe `jlauncher-pa-lockdown`, Moderate)

Orchestrator: PC thread (Opus 5.5). Asked by the Personal Assistant thread on 2026-12-21; decisions from
James's quiz there (Sun 20 Dec) are fixed and listed first.

## Fixed decisions (from James)
- The PA changes lockdown the way the Mac app does: commands in `/lockdown/<key>/mac/commands` of the shared
  Firebase database, from a small tool on the PC (it already has the database for `tools/tv-time`).
- Confirming: the PA repeats the exact change in the chat and acts only after James says yes.
- Scope: any change. Anything that loosens (shorter, removed, ended early, a break) needs the same unlock
  challenge the phone would ask for, as the Mac app does.
- Phone checking stays as is: it reads commands only while the phone is used, at most once a minute, never
  with the screen off. So a change lands the next time James uses his phone.
- Questions the PA answers: lockdown on or off and time left, schedules and the next start, what's blocked
  (and locked apps), breaks left, history (time in lockdown, ended early). The phone may send more of its state.
- Written down: full how-to in JLauncher's AGENTS.md; one line in Personal Assistant's AGENTS.md pointing there.

## Design

### t1 · PC tool `tools/lockdown-pa/lockdown.py` (Python 3, stdlib only, runs in WSL)
Reads the pairing from `~/.local/share/jlauncher-tv/lockdown.json` (same file as tv-time; never printed).
Own state (pending plans, wait requests, grace) in `~/.local/share/jlauncher-pa/state.json` (mode 600).

- `status [--json]`: plain-English report: on/off, why (until turned off, timer, schedule, screen time,
  place/other window), ends at, next start; schedules and screen-time triggers in words; breaks (pool left,
  next earn, running break); what ending early needs; blocked apps/sites per device (from `/items`); app locks;
  history (today, last 7 and 30 days: phone/Mac/TV hours, breaks, early ends); when the phone last sent its
  state; commands still waiting for the phone.
- `plan <change …>`: works out the exact change against the live state, prints the one-line description the
  PA must repeat, whether it loosens, and what the unlock needs; saves it under a short plan id (expires after
  30 min, except a wait challenge which keeps the plan until it is ready). Changes:
  - `start [--for 2h | --until 22:30]` (no option = until turned off), `add 30m`, `end`, `break`, `end-break`
  - `schedule-add --days daily|weekdays|weekends|mon,tue,… --from 22:00 --to 07:00`, `schedule-remove <n>`
  - `trigger-add --after 3h --until 07:00`, `trigger-remove <n>`
  - `challenge <TYPE[:amount]>`, `phrase "<text>"`, `breaks key=value …` (minutes, every, cap, reset, makeUp,
    autoMinutes, autoEvery, challenge, off)
  - `block <name> [--phone] [--mac] [--tv] [--hard]`, `unblock <name> [devices]` (existing items in `/items`,
    matched by name; a new site can be added by domain)
- `confirm <plan-id> [--answer-file F | --password-file F]`: only after James said yes. Checks the unlock if the
  plan loosens, then POSTs the command(s) with `from: "assistant"`, a fresh id, `devices: 3`, `at: now`.
- `check [<plan-id>]`: whether the phone has done it (its id in `/phone.applied`).

Loosening rules, ported from the Mac (`LockdownCore/LockdownSettings.swift`, `Guard.swift`):
- `end` and `break`: always the unlock (`break` uses the breaks' own challenge), like the Mac's `Unlocking`.
- Settings and items: free while lockdown is off, or for 5 min after an unlock (grace); refused while a timer
  runs anywhere ("Locked until …"); otherwise the unlock. Loosens = schedule coverage lost, a trigger removed or
  looser, breaks easier (Mac `BreakConfig.loosens`), challenge easier (by effort), phrase shorter, an item
  switched to a less strict state.
- The unlock in chat: NONE = the yes; NEVER = refused; PASSWORD = James types it into a `request_secret` card
  (`delivery: "file"`), the tool compares SHA-256 with `/phone.passwordHash`; PHRASE = the phrase typed N times
  (one per line, exact); RANDOM = the tool prints N random characters at plan time, the answer must match,
  spaces ignored; HOLD N s and TAPS N (effort N/4 s) = the confirm is refused until that long after the plan;
  WAIT N min = the plan starts the wait; confirm works from N min to N+10 min after.
- Tightening needs only the yes.

### t2 · Phone (JLauncher app)
- Commands with `from: "assistant"` run whenever the shared lockdown link is on (Mac or TV switched on), even
  with the Mac switched off (`AppLocks.runsFromMac` gets the `from`). Breaks taken by the assistant are logged as
  the Mac's device (no new device kind).
- `/phone.phone.windows`: the phone's own lockdown windows (schedules, screen time, places, Defensive
  windows) for the next week, as the Mac's are sent, so "next start" is exact.
- Early ends logged: `Lockdown.endedEarly(context, prefs, by)` from `LockdownGate.endEarly` and the `end`
  command (by = phone / mac / assistant), last 100 kept in their own prefs key, sent as `/phone.earlyEnds`
  `[{at, by, manual, timedUntil}]`.
- History: the last 31 days of `LockdownLog` (`p m t b` ms per day) PUT to `/lockdown/<key>/history` at most
  every 30 min while it changes (not in `/phone`, so `/phone` isn't resent every tick).
- Unit tests for the `from` rule and the early-end log trimming.

### t3 · Docs
- JLauncher AGENTS.md: a "Personal Assistant runs lockdown" section: the tool, the confirm-then-act rule, the
  unlock in chat, timing (lands next time the phone is used), what it can answer.
- Personal Assistant AGENTS.md (`C:\Users\james\Personal-Assistant`): one line pointing there.

## Tasks
| id | what | owner | state |
|---|---|---|---|
| tool | PC tool + its tests (pure rules tested with sample states) | orchestrator | done, 23 tests pass |
| state | phone changes + unit tests, debug build | orchestrator (Mac agent builds) | built, testing |
| docs | both AGENTS.md files | orchestrator | done |

## Progress notes
- 2026-12-21: spec written; Neon second opinion merged (re-check the unlock at confirm, check reports a kept phone change, end refuses schedule-only lockdown, assistant breaks start on receipt, phone also sends manual, windows, phone-only locks, macOn/tvOn). Tool, phone code and docs written (c2adc008); Mac agent building, testing and making the phone build.

## Needs James
- Nothing yet. The phone part reaches the phone with the next phone build (Drive + self-update).
