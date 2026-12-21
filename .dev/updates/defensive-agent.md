# Defensive mode, run by the Personal Assistant

Size: moderate (one thread, JLauncher + a small Personal Assistant part). Orchestrator: Opus 5.5 (this thread).

## Decisions (James, 2026-12-21 quiz)
- Suggestions come from a Personal Assistant agent that reads his usage, not from fixed rules on the phone.
- Shown in the same place as today: the Home sheet on the next trip Home (same quiet rules: not during a call,
  not within a minute of maps or camera). Buttons apply the fix on the phone at once. No typed reply.
- The agent runs once a day, around 8 pm, on the PC.
- The phone's own rules and the Strictness setting are removed: no fallback when the PC is off.
- Heading style: "You've been on Reddit a lot this week" (plain, factual). Body: the number, then a plain
  question: "About 3 hours a day. Want to block it for a couple of days?" Buttons: "1 day / 2 days / 4 days",
  "6:30 am / 7 am / 7:30 am", "1 hour / 2 hours / 4 hours", then "Not now".

## Decisions, quiz rounds 2–4 (2026-12-21)
- Longest app lock offered: 7 days. Longest lockdown offered (screen time, starts on tap): 4 hours.
- Late nights and mornings both offer the same thing: a lockdown every day from 10 pm to 9 am, lasting a chosen
  time and then removing itself. Buttons: 3 days / 1 week / 2 weeks.
- How often: up to one suggestion a day.
- Wording:
  - One app: "You've been on Reddit a lot this week" / "Want to block it for a few days?" / 1 day · 2 days · 4 days
  - Screen time: "You've been on your phone a lot this week" / "Over 7 hours a day for 4 days. Lock down your phone now?" / 1 hour · 2 hours · 4 hours
  - Late nights: "You've been up late on your phone" / "Lock it every night from 10 pm to 9 am, for how long?" / 3 days · 1 week · 2 weeks
  - Mornings: "You've been on your phone most mornings" / "Lock it every night from 10 pm to 9 am, for how long?" / 3 days · 1 week · 2 weeks
  - Spending: "You've spent $240 this week" / "Block your shopping apps for a few days?" / 2 days · 4 days · 7 days
- You decide (mine, final):
  - Already covered: the phone hides a suggestion whose middle option is already in force (that app locked, lockdown
    running long enough, an overnight schedule from Defensive mode still running). It shows again later if still valid.
  - Link off: Settings › Lockdown › Defensive mode shows "Needs Mac or TV link" as its value.
  - Shared usage: only switched-on habits, in whole minutes, last 14 days; removed from the database when Defensive
    mode is turned off.
  - Waiting on Home: 20 hours (4 hours for a lockdown that starts on tap), never more than 48.
  - Back-off (agent note): leave a thing 3 days after Not now, a week after two in a row.
- Talking to the assistant (round 5):
  - Any Personal Assistant chat can explain a suggestion (the numbers behind it and his answer). The card stays as is.
  - "Stop suggesting X" = never again until he says otherwise, kept in one place for his lockdown preferences:
    `notes/lockdown.md` in the Personal Assistant repo, read by every evening check and any lockdown question.
  - "What should I lock?" in chat is answered in chat only; changes go through lockdown.py's plan-and-yes flow.
- You decide (round 5): Settings keeps Defensive mode on/off, the five habit switches (as "Can suggest about") and
  Shopping apps; the check stays at 8 pm.
- Supersedes the draft below where they differ (mornings/nights windows, 14-day locks, 6-hour lockdowns, 3 a week).

## Data
Both live under the existing shared lockdown database (`/lockdown/<key>/`), so they need the phone's link to the
Mac or TV to be on (same as the assistant's lockdown commands).

`usage` (phone → PC): PUT at most every 30 minutes while Defensive mode is on and only when changed.
```
{ "at": ms, "tz": "Australia/…", "habits": ["screen","late","morning","app","spend"],
  "days": { "2026-12-21": { "screen": ms, "apps": { "Reddit": ms, … },   // app groups ≥ 10 min, as Screen time shows them
                            "late": ms, "morning": ms, "bed": "23:40", "wake": "06:50", "spend": cents } },  // last 14 days
  "lockable": { "Reddit": ["com.reddit.frontpage"] },   // groups with ≥ 30 min on any of those days, minus never-suggested apps
  "weekLimitCents": n, "shopApps": [{"p": pkg, "n": name}] }
```

`defensive` (PC → phone), read with the existing pull (added to `PULLED`):
```
{ "suggestion": { "id": "s-20261221", "at": ms, "expires": ms, "habit": "app",
                  "title": "You've been on Reddit a lot this week",
                  "body": "About 3 hours a day. Want to block it for a couple of days?",
                  "options": [ { "label": "1 day", "fix": { "kind": "lock", "pkgs": [...], "days": 1 } }, … ] } }
```
Fix kinds: `lock` {pkgs, days 1–30}, `lockdown` {minutes 30–720}, `mornings` {start, end "HH:mm", days 1–14},
`nights` {start, end, days 1–14}. These map onto the existing `Defensive.Fix` types and `DefensiveCheck.accept`.

`defensiveAnswers/<id>` (phone → PC): `{ "pick": index or -1 for Not now, "label": "...", "at": ms }`.

## Phone (JLauncher)
- Drop `Defensive.due` and the per-habit rules, `Strictness`, `RuleState`, snoozes; keep `Fix`, `windows`, `endOf`.
- New pure parser/validator for the suggestion (tested): options with unknown kinds, out-of-range numbers, or
  packages not installed / not lockable / never-locked are dropped; none left = not shown. Not shown when expired,
  already answered, its habit switched off, or Defensive mode off.
- `DefensivePrompt` shows the title, body, the option buttons and Not now. Accept = existing accept path; both
  answers are saved locally (so it's never shown twice) and sent to `defensiveAnswers`. A tap beside the sheet
  asks again next trip Home.
- Settings › Lockdown › Defensive mode: on/off, the habit switches (what the assistant may bring up), Shopping
  apps. Strictness row removed. Settings still can't be changed while lockdown is on.
- Debug test receiver writes a fake suggestion in the new format.

## PC (tools/lockdown-pa/defensive.py, run by the Personal Assistant)
- `usage`: readable summary of the digest for the agent (top apps per day and week, mornings, late nights,
  spending), plus what's already locked or scheduled (from `phone`), plus past suggestions and answers.
- `suggest <file.json>`: validates (same limits as the phone, packages from `lockable`) and writes `defensive`;
  records it in `~/.local/share/jlauncher-pa/defensive.json`.
- `answers`: reads `defensiveAnswers` into that history. `clear`: removes the current suggestion.
- Tests next to the tool.

## Personal Assistant
- A daily T3 scheduled task at 20:00 on the PC in the Personal Assistant project ("Defensive check"). Its prompt
  points to `notes/defensive-mode.md` in that repo: when to suggest (a clear pattern over several days, at most one
  per day, often none; nothing already locked or scheduled; leave a thing alone ~3 days after Not now and a week
  after two in a row), what to offer (three sizes, middle one the sensible one), the wording rules above, and how
  to run the tool. No inbox card unless something went wrong.

## Tasks
- design (Opus) – done
- usage-upload: phone digest + `defensive` pull + answers (Opus)
- phone-card: parser, prompt, settings clean-up, tests (Opus)
- pa-watcher: defensive.py + tests + PA note + scheduled task (Opus)
- wording: Neon pass over user-visible text
- tests: unit tests, debug build, emulator check of the sheet
- release: phone build to Drive and self-update

## Progress
- 2026-12-21: design agreed with James (quiz). Spec written.
- 2026-12-21: Neon's spec review adopted (stricter checks, covered check, separate throttled read, minutes, privacy).
- 2026-12-21: quiz rounds 2–5 done, wrapped up. Phone code, defensive.py (+ tests passing), AGENTS.md, What's new
  written on the PC (not compiled: builds run on the Mac). PA notes `defensive-mode.md` and `lockdown.md` written.
- Next: Mac agent builds, runs unit tests, checks the sheet on the emulator (normal + small), fixes, pushes, and
  makes the phone build. Then PC: scheduled task `PA: Defensive check`, publish the APK for self-update.
