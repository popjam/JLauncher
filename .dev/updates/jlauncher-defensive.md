# Defensive mode (goosepipe `jlauncher-defensive`, Moderate, PC)

Builds on the 15 Dec design pass (thread "Defensive Mode, quick app lockdowns and update summaries").
Quick app locks (`helper/AppLocks.kt`, 20 Dec) are the app-lock fix; no second lock store.
Already settled by Lock one app: locks survive breaks, can't be shortened, no undo.

## Decisions (quiz, 20 Dec)
- Suggest only: nothing changes until James confirms; Not now snoozes that suggestion.
- Habits watched: total screen time, late at night, right after waking, one app too much, spending.
  - Vibe coding dropped as its own habit.
  - YouTube is not its own rule: it's "one app too much". App usage counts combined apps together
    (YouTube and its clones, as Screen time's `AppGroups` combines them) and counts every device (phone, Mac, TV).
- Fixes: lockdown for a while, lock one app (existing app lock), lockdown times for about a week.
  Every fix ends by itself after a set time; nothing permanent, schedules included.
- Prompt: a `Sheet` (worried mascot) shown over Home the next time James goes Home, never over an app.
  Mockups: `.dev/updates/jlauncher-defensive-mockups/` (where_home, btn_three).
- Buttons: three lengths (shorter, suggested, longer) plus Not now; the lengths vary with the habit and how far over.
- Strictness: Gentle / Standard / Firm, Standard by default (agent pick). Re-ask after Not now by strictness:
  Gentle 24 h, Standard 8 h, Firm 3 h.
- Never shown: during a call; when the app left just before Home (last 60 s) was a maps or camera app (try next
  trip Home); when lockdown or an app lock already covers the fix for as long. Just-after-unlock is not a quiet time.
- Settings: one strictness setting and an on/off switch per habit. No per-habit pages, no history list.
- Settings can't be changed at all while lockdown is on (every row refuses with the RESTRICTIVE sheet).
- Spending: over a seventh of the existing weekly limit on 3 days in a row, or over the whole limit in 7 days,
  essentials excluded. Fix locks a list of shopping and delivery apps together.
- Suggestions on the phone only; accepted fixes reach the Mac and TV through the existing sync.
- Several due at once: one after another; answering one brings up the next.
- Tapping beside the card: it comes back on the next trip Home (doesn't count as Not now).
- Night lockdown: no app-wide sleep schedule exists, so it runs from the usual bedtime to the usual wake-up the
  Sleep page already works out (fallback 23:00–06:00 without sleep data).
- Morning lockdown: from waking until a set time of day; the three buttons are three end times.
- Shopping apps: seeded with installed delivery and shopping apps (Uber, Uber Eats, DoorDash, Menulog, Amazon…),
  editable from one row in Defensive mode's settings.

## Design (agent, from the decisions)

### Where
- Settings › Lockdown › Defensive: a `SettingsBaseFragment` page, wired in `SettingsLinks` like other lockdown pages.
  Rows: Defensive mode (switch, off by default), Strictness (Gentle/Standard/Firm picker sheet), then a switch per
  habit: Screen time, Late nights, Mornings, One app, Spending (off by default; turning it on without notification
  access opens the existing Spending access flow), then Shopping apps (count hint; opens the app picker, only when
  Spending is on). All rows refuse while `Lockdown.isOn`.
- Prefs: `DEFENSIVE_ON`, `DEFENSIVE_STRICTNESS`, `DEFENSIVE_OFF_RULES`, `DEFENSIVE_SHOP_APPS`, `DEFENSIVE_STATE`
  (per rule: snoozed until, quiet until, pending-next-Home), `DEFENSIVE_WINDOWS` (week-long windows, `formatWindows`).
  `Lockdown.sharedPlan` adds `DEFENSIVE_WINDOWS` (unexpired) to `windows`, so they show as lockdown, sync to the Mac
  and TV as windows, and can't be loosened.

### Engine (`helper/Defensive.kt`, pure; tested in `DefensiveTest`)
Input: per-day totals, per-day per-app (combined name) totals across devices, sleep nights, daily non-essential
spending + weekly limit, strictness, state, now. Output: due suggestions, worst first, each with rule, subject (app
name and package where needed), evidence numbers, three fix options (suggested in the middle).
Days are local days; "last 4 days" includes today.

| Habit | Standard trigger | Fix and three options |
|---|---|---|
| Screen time | total phone+Mac+TV over 6 h on 3 of the last 4 days | lockdown now: base 2 h (+1 h per 25% over, max 8 h); options base/2, base, base×2 |
| Late nights | `Night.lateMs` over 15 min on 3 of the last 7 nights | nightly window usual bedtime → usual wake; 3, 7, 14 nights |
| Mornings | `Night.morningMs` over 20 min on 3 of the last 7 mornings | window from earliest recent wake (rounded down to 30 min) to an end time; 7 mornings; options usual wake +30/+60/+90 min rounded to 30 min |
| One app | one combined app over 2 h a day on 3 of the last 4 days | app lock (`AppLocks.add`); 1, 3, 7 days, suggested by how far over |
| Spending | non-essential over weekly limit ÷ 7 on 3 days in a row, or over the limit in 7 days | app lock on every shopping app; 1, 3, 7 days |

Strictness: thresholds ×1.25 (Gentle) / ×1 / ×0.8 (Firm); fix lengths ×0.5 / ×1 / ×2 (lockdown hours; day counts
round to whole days, min 1); re-ask 24 h / 8 h / 3 h.
One app never suggests: JLauncher, default dialer, default SMS, contacts, clock, camera, calendar, maps, apps
`AppLocks.canLock` refuses, and apps with no phone package to lock.
After Confirm: the rule is quiet while its fix runs plus 1 day. After Not now: snoozed for the re-ask time.
Tap beside: shown again next trip Home. Already covered (lockdown until ≥ fix end; app lock until ≥ fix end;
windows already covering): skipped silently, rule quiet until the cover ends.

### When
Checked when Home resumes, off the main thread, at most every 15 min (the cached result used in between); shown
only on Home, when no other sheet is open and the What's new sheet isn't showing. No background loop.

### Prompt text (Neon pass before release)
- Title: evidence, e.g. "YouTube: 2h 40m a day for 3 of 4 days", "Screen time: 7h a day for 3 of 4 days",
  "Phone after bedtime 4 of 7 nights", "Phone after waking 3 of 7 mornings", "Spending over your limit 3 days in a row".
- Line: the question, e.g. "Lock YouTube for how long?", "Lockdown for how long?", "Lockdown each night from 11:40pm?",
  "Lockdown each morning until when?", "Lock shopping apps for how long?".
- Three buttons in a row ("1 day" "3 days" "7 days" / "1h" "2h" "4h" / "7 nights"… / "7:30am" "8am" "8:30am"), then Not now.

## Tasks (gp ids)
- engine: `Defensive.kt` + tests
- rules: signals collection (`AppGroups.usage`, `Sleep.nights`, `Spending.dailyCents`, weekly limit)
- prompt: Home sheet, queue, quiet times
- schedule: week-long windows in `sharedPlan`
- settings: Defensive settings page, lockdown refusal
- spending: spending rule + shopping app list
- sync: check windows and app locks reach Mac/TV (no new fields)

## Second opinion (Neon, 20 Dec) — acted on
- Long app locks were dropped when lockdown took the app over: `AppLocks.prune` now drops only when lockdown's known end ≥ the
  lock's; Defensive uses `AppLocks.addAtLeast` (never adds on top).
- Late window starts at the earlier of 11 pm and the usual bedtime, so it covers the use that triggered it; title says "after 11 pm".
- Screen time totals from MoodStore's daily totals plus today's live total (not the capped per-app lists).
- One app locks every installed package of the combined group; rideshare (Uber) not seeded in shopping apps.
- Settings refuse with the RESTRICTIVE sheet inside each handler (covers Settings search too). Own prefs file (no backup churn).
- `Why.DEFENSIVE` so the Lockdown page doesn't say "After screen time". Three length buttons auto-shrink on the small phone.
- Morning start clamped to at most an hour before the usual wake; screen-time options capped at 12 h; covered = the middle option.
- Call check via AudioManager mode; last app tracked by the accessibility service when Home shows.

## Progress
- 20 Dec: quiz done, spec written, second opinion folded in.
- 20 Dec: built on the PC; unit tests pass (DefensiveTest, AppLocksTest, full suite), debug build OK. Next: emulator check
  and phone build on the Mac (heavy-work machine).
