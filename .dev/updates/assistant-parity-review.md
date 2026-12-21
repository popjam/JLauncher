# Assistant parity: diff review (Neon, 2026-12-21) and what to do

Paths are relative to the repo. Line numbers are as of 6ca62f4c. "Owner" is the fix lane: **phone**
(Mac, Kotlin) or **pc** (PC, tools/). Fix everything below unless marked otherwise.

## Decisions on the findings (orchestrator)
- R1 (phone) Switch off must still publish: `setAssistantOn` pushes (`final = true`) like `setDeviceOn`. Sync runs
  whenever the phone is linked: state and schema keep publishing and queued commands are answered `off` with the
  switch off, even with Mac and TV off. `/phone.assistantOn` is always current.
- R2 (pc) `home set` sends the Home slot's hash as `expect` (from `/assistant/state/home`), not the app's.
  `home rename|remove|move` send the slot's `expect` too.
- R3 (both) Unlocked loosening: the phone accepts `unlocked` when its `lockdownStamp` matches and `at` is within
  24 h, allowing 2 minutes of clock skew either way (phone). The PC refuses to plan an unlock when `/phone` hasn't been
  sent since the current lockdown began (a schedule or trigger started while the phone was asleep), with
  "Open the phone once, then try again." (pc).
- R4 (phone) No races: `pull()`'s apply, JournalSync/StatsSync takes and `AssistantSync.sync` run in order on one
  thread (or the main-thread parts are awaited), and `sync` holds a lock so overlapping forced pulls can't interleave.
  A failed results PATCH leaves the commands queued and the ids un-run, so the next pull answers them again.
- R5 (both) Defensive mode follows the switch: `defensive suggest|clear` refuse with the switch off (pc), and the phone
  doesn't show a suggestion while it's off (phone).
- R6 (phone) Undo and restore:
  - `lists.pages` and `gestures.swipeLeft|swipeRight` undo: `convert` accepts every value `get` can return.
  - Place delete + undo restores Wi-Fi-only history, and cleans `former_homes` and `DISMISSED`.
  - `null` in changes means "clear": check `isNull` before `optString` everywhere (`wifi`, `question`, `unit`, ...).
  - `home.theme`: set the night mode before recreating.
- R7 (phone) Battery: no per-minute rebuilds. Schema rebuilt and hashed only when a setting value changed (cache the
  hash, compare a cheap digest), no `stateBuilt` write unless something was sent, drop `/assistant/state/settings`
  (the PC reads the schema), and after a command rebuild only the areas that op touches. Place suggestions at most
  hourly.
- Gaps:
  - G1 (pc) `money icon none` sends no icon (default).
  - G2 (pc) `money essential|group-essential ... auto` sends `null`.
  - G3 (pc) `places night ... nowhere` sends `-1`.
  - G4 (phone) `lists ... people` works (`ListOps.kt` `defs(..., id == PEOPLE)`).
  - G5 (pc) `settings set` on list settings matches and shows choice labels.
  - G6 (phone) `limits.remove` removes only the limit rule, not `paused`/`useFor`.
  - G7 (phone) `supplements.add` doesn't mark changed when nothing was added.
- Text (exact wording below), phone strings in Kotlin, PC strings in tools.

## Text replacements
- phone `AssistantSettings.kt` ~461-494: name settings by label, choices by label:
  "<name> is on or off." / "<name> takes one of: <labels>." / "<name> takes a whole number." /
  "<name> goes from <min> to <max>." / "<name> takes a time like 22:00." / "<value> isn't a choice for <name>." /
  "That setting isn't on the phone."
- phone `AssistantSettings.kt:379` "secure settings (greyscale setup)" → "greyscale".
- phone `AssistantSync.kt:76` exception text → "Something went wrong on the phone."
- phone `PlaceMoneyOps.kt` 49-50, 62, 73, 219, 244: "Latitude must be between -90 and 90." / "Longitude must be between
  -180 and 180." / "Give latitude and longitude together." / "The amount can't be zero." / "The amount must be more
  than zero."
- phone `StatOps.kt` 99, 163: "nextDay" → "next day"; "Days on must be at least 1, and days off at least 0."
- pc `areas.py:231` → "Couldn't read those changes."; `areas.py:331` → "Give the <display name>." (no "cents",
  "package").
- pc help: `areas.py:67` "set a shop's, category's or project's icon (leave off for default)"; `areas.py:76`
  "mark a subscription (weekly, fortnightly, monthly, yearly)"; `jlauncher.py:85` add `cards` to the list.

## Neon's full review
(see the orchestrator thread; the items above cover every finding)
