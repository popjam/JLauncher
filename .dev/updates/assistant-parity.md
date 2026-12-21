# Assistant parity: the Personal Assistant can do everything in JLauncher

Large update. Orchestrator: thread "Assistant parity" on the PC (Jomes), Claude Opus 5.5.
Started 2026-12-21. Heavy work (Gradle, emulator) on the Mac.

## Goal
Everything James can do in the running phone app (every setting, list and piece of data) gets a PC
assistant action in `tools/assistant/jlauncher.py`, unless it truly needs the phone's screen. The
lock-one-app action is already done (5325f8f4, `lockdown.py plan app-lock`); don't redo it.

## Decisions (quiz, 2026-12-21)
1. Scope: everything in the app, in this one update.
2. Asking first: only lockdown changes need James's yes in the chat (the existing plan/confirm).
   Everything else (settings, Home apps, places, deletes) happens straight away. This overrides the
   global "deleting needs a yes" rule for this tool, at James's request.
3. Lockdown rules: the assistant obeys exactly what the phone enforces. Anything the phone refuses
   during lockdown (Changing apps, Defensive mode settings, loosening limits...) is refused from the
   PC too, or goes through the same unlock as lockdown changes (plan, unlock, confirm). No way around
   lockdown from the PC.
4. On the phone: nothing is shown when a change lands. The assistant tells James in the chat once the
   phone has picked it up (`changes` / `check`).
5. Naming settings: any words James likes. The tool searches labels, pages and choices and the agent
   checks with James when more than one setting fits.
6. Link: a new **Assistant** switch, on by default, in Lockdown › Devices under Mac and TV
   (mockup: `assistant-parity-mockups/switch.html`). Assistant changes need only this switch, not the
   Mac or TV link. During lockdown it follows the same rule as the Mac and TV links.
   Turning it off stops all assistant changes (lockdown ones included); reads keep working.
7. Speed: as now, picked up the next time the phone is used (at most once a minute). No push.
8. Reading: the phone shares a fresh copy of its settings and lists (private data included: places,
   people, spending), sent when it changes. The assistant still shows private data to James only.
   The Drive backup stays the fallback for an old phone build.
9. Undo: any change the assistant made in the last 30 days can be undone, deletions included.
10. Phone only (not actions): playing with Tama, Tama's editors, recording voice notes, picking the
    backup folder and importing a backup, setting or changing the lockdown password, sign-ins (T3,
    Massage, Claude key) and Android permissions. The assistant can read Tama's state.
11. Projects: T3, Massage and the newsletter keep their own tools. JLauncher's tool covers only
    phone-side things: which projects show, hidden folders, the Personal Assistant sheet's settings.
12. Staying complete: settings are reachable automatically (one registry, no per-setting PC code), and
    tests fail when a Settings row or a data action has no assistant entry or explicit phone-only reason.

## Design

### Protocol (shared by both lanes, don't change without updating this file)
All under the existing lockdown database `/lockdown/<key>/`.

- **Ops list.** `app/src/main/assets/assistant/ops.json` is the single list of everything the
  assistant can do: `[{op, args: {name: type}, area, loosens: "never"|"always"|"<rule id>", undo: true}]`
  plus `phoneOnly: [{what, why}]`. Both the phone (Kotlin tests) and the PC tool (Python tests) read it.
- **Schema (settings).** The phone publishes `/assistant/schema`
  `{version, settings: [{id, page, label, type: bool|choice|int|text|time|list, choices?, min?, max?,
  value, loosens, phoneOnly?}]}`: every setting from the registry (below) with its current value.
  Sent when the app version changes or any value changes.
- **State (lists and data).** `/assistant/state` `{at, version, home: {pages, slots[...]},
  hiddenApps, apps (installed, label+package), places, people, stats (defs), checkin, supplements,
  limits, pauses, money (weekly limit, carry over, essentials, shops, categories, subscriptions),
  defensive (settings), projects (shown, hidden folders), paSheet, tama (read only status)}`.
  Sent at most once a minute while the phone is used and only when something changed (hash).
- **Commands.** The PC pushes to `/assistant/commands/<pushId>`:
  `{id, at, op, args, from: "assistant"}`. The phone runs each once by id (ids kept 30 days), only
  while the Assistant switch is on, ignores ones older than 24 h, and deletes it after writing
  `/assistant/results/<id>` `{at, ok, error?: "lockdown"|"unlock"|"invalid"|"missing"|"old-build"|
  <text>, before?: <the value or the whole deleted object>, after?}`.
  Lockdown-family ops keep using the existing `/mac/commands` queue and `lockdown.py`.
- **Lockdown rules on the phone.** Each op runs through the same checks the phone's own UI uses (e.g.
  Changing apps for Home edits, Defensive mode settings locked in lockdown, limits loosening). A
  refused op answers `error: "lockdown"`. An op the phone would allow only after the unlock answers
  `error: "unlock"` unless the command carries `unlocked: <plan id>`, which `lockdown.py` grants
  through its existing plan / unlock / confirm (James's yes + the unlock).
- **Undo.** The PC keeps every command, its result and `before` in
  `~/.local/share/jlauncher-pa/changes.json` for 30 days. `undo <n|last>` sends the reverse op
  (`restore` for deletes, with the saved object). Undo of a loosening goes through the same rules.

### Phone (Kotlin)
- `assistant/AssistantSettings.kt`: a registry of every setting on every Settings page (and each
  thing's own settings pages: a stat, a place, a shop, a project), each with id, page path, label,
  type, choices, get/set through the same code the Settings row uses, and its lockdown rule. Prefer
  making the Settings rows read their key from the registry so the two can't drift.
- `assistant/AssistantOps.kt`: data ops (Home slots: set, move, remove, rename, page count; hide/unhide
  app; combine/rename apps; places: rename, colour, icon, merge, split, delete, hide, add home;
  people: rename, combine, hide, count calls; stats: create, edit, delete, hide; check-in settings;
  supplements; app limits and pauses: add, change, remove; money: weekly limit, carry over,
  essentials, shops and categories rename/merge/icon/hide, subscriptions, delete purchase; Defensive
  mode on/off, habits, shop apps; journal replace and delete a day's note; projects shown and hidden
  folders; lockdown extras the Mac can't reach today: greyscale, notification, block new apps, keep
  Home, break bubble, widget, places that start lockdown). Pure rules (validation, lockdown checks,
  before/after) in tested helpers.
- `assistant/AssistantSync.kt`: publishes schema and state, runs commands, writes results; hooked
  into `LockdownSync.pull` (same once-a-minute rhythm), independent of the Mac/TV link.
- The Assistant switch row in Lockdown › Devices.
- Tests: every Settings row key maps to a registry setting or a `phoneOnly` entry; every op in
  `ops.json` has a phone handler and vice versa; lockdown rules per op; undo round trips.
- `whats_new.md`: one plain dot point for the switch / the assistant reaching everything.

### PC (`tools/assistant/jlauncher.py`)
- `phone` (state summary, freshness), `settings find <words>`, `settings get <id|words>`,
  `settings set <id|words> <value>` (ambiguous words list candidates and exit non-zero),
  and one subcommand per area in `ops.json` (`home`, `apps`, `places`, `people`, `stats define|edit|
  delete`, `checkin settings`, `supplements`, `limits`, `pauses`, `money`, `defensive settings`,
  `journal replace|delete`, `projects`, `pa-sheet`, `lockdown-extras`, `tama`), `changes` (recent
  changes, landed or waiting), `undo <n|last>`.
- Reads prefer `/assistant/state` and fall back to the backup with its age.
- Loosening ops during lockdown: hand off to `lockdown.py plan` (the same plan/unlock/confirm).
- Tests: every op in `ops.json` reachable from the CLI; matching; undo; refusal messages.
- AGENTS.md `## Assistant` rewritten: actions, what needs a yes (lockdown only), phone-only list
  with reasons, never-output list unchanged.

### Changes after the second opinion (Neon, 2026-12-21). These override the sections above.
- **Lockdown checks live on the phone.** Every op re-checks the phone's own state before applying,
  whatever the PC says: hard refusals (timed lockdown running, challenge "can't be ended early",
  Defensive mode settings while lockdown is on, Changing apps) answer `lockdown`. Loosening that
  the phone would allow after the unlock needs `unlocked: {plan, at, lockdownStamp}` from
  `lockdown.py confirm`. The phone accepts it only if lockdown hasn't changed since `lockdownStamp`
  (the same trust the Mac's commands get today). The Assistant switch is phone only; no op changes it.
- **One switch for everything the assistant writes.** With Assistant off the phone ignores *every*
  assistant write: `/assistant/commands`, `from: "assistant"` commands in `/mac/commands` (app locks,
  lockdown, T3 lock), and the journal, stats and check-in writes, which get a `from: "assistant"` tag
  in `jlauncher.py`. `lockdown.py`'s block-list edits move from writing `/items` directly to a
  command. Sync runs when `linked && (macOn || tvOn || assistantOn)`. JournalSync and StatsSync accept
  assistant-tagged writes with only Assistant on. The Assistant row pairs like Mac and TV when
  the phone isn't linked yet. Turning it off during lockdown follows the Mac and TV rule (it counts as
  loosening).
- **Conflicts.** Each command carries `expect` (the value, or a hash of the object, the PC read). If
  the phone's current value differs it answers `conflict` and changes nothing. Undo carries the
  `after` value as `expect`.
- **Undo of deletes uses phone tombstones.** Deletes keep a full tombstone on the phone for 30 days
  (stat plus every day's values, order, hidden, compared; place plus its painted history, nights,
  former homes, dismissed suggestions; shop merges and splits both maps). The result returns
  `tombstone: <id>`. `restore {tombstone}` puts it back exactly, with the same ids. Ops that change
  several stores at once snapshot all of them in `before`.
- **State split by area.** `/assistant/state/<area>` (home, apps, places, people, stats, checkin,
  limits, money, defensive, projects, settings, tama), each with its own `at` and hash, PATCHed only
  when it changes. Tama at most every 30 minutes. Results are pruned after 30 days. Run command ids
  are kept by time (30 days), not a fixed count.
- **Permissions and live UI.** Settings that need an Android permission answer `permission` (naming
  it) when it isn't granted. Settings that restyle the running UI (text size, theme, status bar)
  apply the way the Settings row does, including recreating the activity when that is safe.
- **Old builds.** The schema publishes `version` and `ops` (the op names this build supports).
  `jlauncher.py` refuses before queuing anything the phone doesn't list: "The phone needs a newer
  JLauncher build for this action."
- **Coverage that can't drift.** `AssistantSettings` holds typed `SettingDef`s, and the Settings
  helpers take a `SettingDef` (`switch(Setting.X)`), so a row and its assistant entry are one thing.
  A JVM source-scan test over `ui/*Settings*.kt`, `ui/Lockdown*.kt`, `ui/ItemSettings*.kt`,
  `StatSettingsPage`, `ProjectSettingsPage` and `QuickSheetSettings` fails on any row key that isn't a
  `SettingDef`, a `phoneOnly` entry or marked navigation-only. A second test checks `HoldButtons`
  action ids against `ops.json` plus `phoneOnly`.
- **ops.json gets audited against the real UI first** (the draft guesses: places have no merge or
  split but do have bubble size, Wi-Fi, tag and nights; people only hide, and counting calls needs a
  permission; categories only icon and hide; missing: adding a purchase by hand, marking a purchase
  essential). The phone lane owns the audit and commits the final ops.json before the op batches.
- **Names.** No `lockdown-extras` or `pa-sheet` commands: lockdown's extra switches and the Personal
  Assistant sheet's switches are settings (`settings`). Lockdown places become `lockdown place-add`
  and `place-remove` in `lockdown.py`. Stats: `stats create|edit|delete`.
- **Switch row:** title "Assistant", note "Changes from the Personal Assistant", like Mac and TV.
- **Refusal messages** (relayed by the assistant, plain):
  - off: "Assistant changes are turned off on the phone (Lockdown › Devices › Assistant)."
  - lockdown: "Blocked by lockdown on the phone." / "Can't change during a timed lockdown (until 22:30)."
    / "Defensive mode can't be changed while lockdown is on."
  - unlock: "Needs the lockdown unlock first."
  - conflict: "Not applied: changed on the phone since this was sent."
  - permission: "Needs the <name> permission on the phone."
  - old build: "The phone needs a newer JLauncher build for this action."

### Protocol notes (PC lane's side, 2026-12-21; the phone lane amends here if it differs)
What `tools/lockdown-pa/assistant_queue.py`, `lockdown.py` and `jlauncher.py` send and expect.
- **Switch.** `/phone` carries `assistantOn` (beside `macOn`, `tvOn`). When it is `false` the PC refuses every write
  before sending (the "off" message); missing = on (older builds). A command the phone ignores because the switch is
  off: result `{ok: false, error: "off"}`, then the command is deleted.
- **Old builds.** The PC reads only `/assistant/schema/ops` (array of op names) before queuing; no schema or op not
  listed = "The phone needs a newer JLauncher build for this action."
- **Command** `/assistant/commands/<pushId>` = `{id, at, op, args, from: "assistant", expect?, unlocked?}`. `id` is an
  upper-case UUID, `at` ms. Args carry ids, never names: the PC resolves James's words against the state.
- **expect.** `setting.set`: the setting's `value` from the schema. Ops on one object: that object's `hash` from
  `/assistant/state/<area>` (opaque string the phone computes; the PC never computes hashes). Missing = no check.
  Undo sends the change's `after` as `expect` (`after.hash` when `after` is an object with a hash).
- **State** `/assistant/state/<area>` = `{at, hash, ...}`. Every object the PC can name carries `id` (apps:
  `package`), `name` (apps: `label`) and `hash`; the PC walks the whole area for such objects, so lists can sit under
  any key. Places also carry `lockdown: true` when lockdown starts there. `at` is shown as the area's freshness.
  Shapes the PC relies on beyond that: `/assistant/state/lists` = `{lists: [{id, name, rows: [{key, name, hidden}]}]}`
  (the `id` and `key` go into `lists.row.hide` / `lists.order.set`); `/assistant/state/people` and `/projects` carry
  `list` (the list id their rows hide through; `people` / `projects` if missing) and rows with `key` + `name`; apps carry
  `user` when not the main profile (sent with `apps.*`); `checkin` keeps supplements under `supplements` and `money`
  purchases under `purchases` (each with `id`, `name`). Anything else in an area is shown as it is.
- **Result** `/assistant/results/<id>` = `{at, ok, error?, reason?, until?, permission?, message?, before?, after?,
  tombstone?}`. `error` codes as in the spec; `lockdown` may add `reason: "timed"` + `until` (ms) or
  `reason: "defensive"`; `permission` names the permission in plain words; `invalid` may add `message`. The PC
  keeps results in `~/.local/share/jlauncher-pa/changes.json`, so the phone's 30-day pruning doesn't lose them.
- **Undo** (PC builds it): `setting.set` → `setting.set {id, value: before}`; every other op → `restore {tombstone}`
  from its result. So **every undoable op except `setting.set` returns `tombstone`** (a snapshot of what it changed,
  not only for deletes). No tombstone = the PC says it can't be undone. A change still queued is cancelled instead
  (the PC deletes the command). Journal add and stats set (old queues) are undone through the same old queues;
  check-ins can't be undone.
- **Unlock.** A result `error: "unlock"` → `jlauncher.py unlock <n>` makes a lockdown plan; James's yes and the unlock;
  `lockdown confirm <plan>` sends the same op again (new id) with `unlocked: {plan, at, lockdownStamp}`.
  `lockdownStamp` = `/phone.lockStamp` (ms when the phone's lockdown state last changed: on/off, timer, break,
  challenge, rules), 0 when the phone doesn't publish it. The phone accepts `unlocked` only if it equals its current
  `lockStamp`. `unlocked` is also sent for `lockdown.places.remove` planned through `lockdown.py`.
- **Block list.** `lockdown.py plan block|unblock` + confirm posts `/mac/commands` `{id, at, type: "blockItem", key,
  item, from: "assistant", devices: 3, until: 0, ms: 0}`: `key` is the `/items` key, `item` the fields to merge
  (`ph/tph/hph`, `mc/tmc/hmc`, `tv/ttv/htv`; plus `k, n, p, m, t` when the item is new). The phone merges it into its
  block list and shares `/items` as after a phone edit, and marks the id in `applied`. It no longer PATCHes `/items`.
- **Lockdown places.** `lockdown.py plan place-add|place-remove <place>` → on confirm `/assistant/commands`
  `lockdown.places.add|remove {place: <id>}` with `expect` = the place's hash.
- **Old queues.** `/mac/journal`, `/mac/stats`, `/mac/checks` entries now carry `from: "assistant"`.
- **Schema settings, as the PC reads them.** `page` is a string or a list of page names (shown joined with ›);
  `choices` is a list of plain values or of `{value, label}`; `setting.set` sends the choice's `value`. `time` values
  are minutes after midnight (int); `list` values are arrays of strings; `int` honours `min`/`max`; `phoneOnly` is
  `true` or a plain reason. The PC matches James's words against `page`, `label`, `id` and the choices' labels.

- **Phone amendments (phone lane, 2026-12-21).** `/phone.lockStamp` is a number (ms the lockdown state last
  changed: on/off, why, timer running, break, challenge, schedules, triggers, breaks, places); the phone compares
  `unlocked.lockdownStamp` with it as text and accepts it for 10 minutes from `unlocked.at`. `/assistant/state/lockdown`
  = `{assistantOn, on, open, timedEnd, lockdownStamp, changingApps, hiddenApps, why}`. A write on an old queue
  (`/mac/journal|stats|checks|commands` with `from: "assistant"`) that arrives while the switch is off is removed and
  answered at `/assistant/results/<its id>` `{ok: false, error: "off"}`. `/assistant/schema` = `{version, versionName,
  ops, settings, at, hash}`. `blockItem` is merged into the phone's list with `BlockItems.withFields` (fields override).

### Build order (vertical slices)
1. Phone: audit and finalize `ops.json`; phone-sync (switch, decoupled sync, split state, command and
   result queue, conflict, lockdown checks, version/ops publishing, tombstones). PC: plumbing (queue,
   results, `changes`, `undo`, old-build gate, `from` tags, `lockdown.py` block list via commands).
2. Phone: registry + coverage tests. PC: `settings find|get|set`.
3. Ops in batches, phone and PC together: (a) Home, apps, limits and pauses, Defensive mode,
   lockdown places; (b) money, places, people, projects and lists; (c) stats, check-in, supplements,
   journal replace and delete, Tama (read only).
4. Docs, second opinion on the diff (Neon), one device pass, measurements, release.

## Tasks and owners
| id | task | owner | state |
|---|---|---|---|
| spec | this spec + second opinion (Neon) | orchestrator (PC) | |
| ops | `ops.json` + protocol | orchestrator | |
| phone-registry | settings registry + coverage test | Mac lane (Opus) | |
| phone-ops | data ops + lockdown rules + tests | Mac lane (Opus) | |
| phone-sync | schema/state publishing, commands, results, switch | Mac lane (Opus) | |
| pc-tool | jlauncher.py actions, undo, tests | PC lane (Opus subagent) | |
| docs | AGENTS.md Assistant section, whats_new | orchestrator | |
| review | second opinions on the diff (Neon) | orchestrator | |
| device | one device agent on the Mac emulator after merge | Mac | |
| measure | lag and battery before/after (`.dev/bin/measure`) | Mac | |
| release | fast build to Drive + PC self-update | Mac + PC | |

## Progress notes
- 2026-12-21: quiz done, spec written. Neon second opinion folded in (section above). ops.json is a DRAFT until the phone lane audits it.
- 2026-12-21 (phone lane): ops.json audited against the UI and final (version 2). Changes from the draft: no
  people rename/combine (people only hide, through `lists.row.hide`), no place merge/split (places have bubble size,
  Wi-Fi, tag, map spot: all `places.edit` changes), no `apps.rename` (only Home slots rename), no `home.pages.set`
  (Home pages and apps on Home are settings), Defensive mode's switches, habits and shopping apps are settings
  (rule `defensive`), added `places.add|night.set|suggestion.dismiss|history.delete`, `lists.row.hide|order.set`,
  `cards.hide`, `supplements.*`, `money.purchase.add|essential`, `money.group.essential`, `money.subscription.set|remove`,
  `money.icon.set`, `lockdown.places.add|remove`. `rules` explains each loosens id; `existing` lists actions that
  keep their own queues; `holdButtons` maps every HoldButtons id to ops or a phone-only reason. From now on the
  phone lane only adds to it.
- 2026-12-21 (PC lane): slice 1 plumbing done: `assistant_queue.py` (queue, results, gate, changes store, undo),
  `jlauncher.py changes | undo | unlock`, `from` tags on the old queues, block list as `blockItem` commands,
  `lockdown.py plan place-add|place-remove`. Shapes in "Protocol notes" above.
- 2026-12-21 (PC lane): slice 2 done: `settings find|get|set` over `/assistant/schema` (`phone_settings.py`).
- 2026-12-21 (PC lane): slices 3–4 done: one subcommand per area (`areas.py`, table keyed by ops.json op names; arg types
  come from ops.json), `phone`, reads from `/assistant/state/<area>` with the backup as fallback, tests incl. "every op
  in ops.json is reachable" (`test_areas.py`). Stats/check-in no longer need --yes (Decision 2).
- 2026-12-21 (PC lane): AGENTS.md `## Assistant` rewritten (actions, yes rules, phone-only list from ops.json) and the
  lockdown section updated (block list as `blockItem`, `place-add|place-remove`, the Assistant switch).

- 2026-12-21 (phone lane): slice phone-sync committed (switch, queue, results, lockdown checks, stamp, blockItem,
  journal/stats/checks gating, schema/state publishing frame, tombstones). Registry and op areas next.
- 2026-12-21 (phone lane): registry committed. Deviation: Settings rows aren't rewritten as `switch(Setting.X)`;
  instead `AssistantCoverageTest` scans every settings page's rows both ways (each row has a registry entry or an
  `elsewhere` reason; each registry entry is a real row), which keeps the pages and the registry in step without
  touching every page.
- 2026-12-21 (phone lane): ops batch (a) committed: `home.slot.*`, `apps.hide|unhide|combine|split`, `limits.set|remove`,
  `pauses.set`, `lockdown.places.add|remove`; state areas `home` (`pages[].apps[]`, 1-based `page`, `slot`, id `p1s2`,
  `empty: true` for empty slots), `apps` (`apps[]` {id = package, package, label, user?, hidden}, `groups[]` {name,
  combined}), `limits` (`limits[]` {id = package, label, minutes[7], opens[7] from Monday, gentle, paused, useFor}),
  `defensive` ({on, habits, shoppingApps, suggestion}). `apps` and `limits` are rebuilt at most every 10 minutes unless a
  command was just applied. Undo: settings-file changes keep a snapshot of the keys they changed (sets and JSON maps
  undo only their own items; a value changed since = `conflict`); limits keep the app's limit before/after. A restore
  checks the reverse change's own lockdown rule (undoing a tightening loosens).
- 2026-12-21 (phone lane): ops batch (b) committed: `lists.row.hide|order.set`, `cards.hide`, `places.*`, `money.*`.
  State areas: `lists` = `{lists: [{id, name, rows: [{key, name, hidden, hash}]}], cards: [{id, name, cards: [{key,
  name, hidden}]}]}`; list ids are the phone's own arrangement names (`statsList`, `list.places`, `list.projects`,
  `list.shops`, `list.categories`, `folder.<path>` for each project folder that has sub-folders); `lists.row.hide` and
  `lists.order.set` also take a list's name. `cards` lists each card page the phone has shown since this build (card
  keys are the cards' titles); `cards.hide` takes the page's id or name and the card's key or title. `people` =
  `{list: "list.people", people: [{key, name, hidden, hash}]}`, `projects` = `{list: "list.projects", projects: [...]}`,
  `places` = `{places: [{id, name, icon, colour, lat, lon, range, wifi, tag, lockdown?, hash}], suggestions, nights}`
  (nights for the last 60 days), `money` = `{purchases (last 90 days, at most 400): [{id = key@time, name, shop,
  merchant, category, cents, date, essential, manual, hash}], shops: [{name, merchants}], groups: [{name, essential}],
  subscriptions, weekLimitCents}`. `places.edit` changes: name, icon, colour, range, lat, lon, wifi, tag (home/work/none).
  `money.icon.set` kind: shop, category, project. Undo of a place delete puts it back with its id, colour, nights and
  visits; undo of `places.history.delete` merges the old visits back with any recorded since.
- 2026-12-21 (phone lane): ops batch (c) committed: `stats.create|edit|delete`, `supplements.add|edit|delete|day.set`,
  `journal.replace|delete`; every op in ops.json now has a phone handler (`AssistantCoverageTest` checks both ways).
  State areas: `stats` = `{stats: [{id, name, colour, daily, scale, question, labels, inverted, phrases, medicine,
  nextDay, hash}]}` with Mood and Screen time first (`builtIn: true`; only colour, question and inverted change);
  `checkin` = `{on, time, missedDay, missedUntil, asks, supplements: [{id, name, unit, colour, amount, schedule {kind:
  daily|days|weeks|weekdays, on, off, weekdays: [mon…]}, stopped, startsLater, hash}]}`; `tama` = `{lastSaved,
  snapshots}` every 30 minutes. No `journal` area: journal reads stay on the Drive backup. `stats.edit` and
  `supplements.edit` take `changes` (stats: name, colour, daily, question, labels, phrases, inverted, medicine, nextDay;
  supplements: name, unit, amount, schedule, stopped; amount and schedule changes start today, like the phone's
  dialog). Undo for these is a diff of the stats file (per day field, per stat and supplement by id), so undoing one
  change never reverts check-ins or notes written since; an entry changed since is a `conflict`.
- 2026-12-21 (phone lane): what's new line added. Not done by the phone lane: emulator check, measurements, release
  (orchestrator's tasks).
- 2026-12-21 (PC fix lane): review items done on the PC side: R2 (Home actions send the slot's hash as `expect`),
  R3 PC half (`Live.began`: a loosening assistant op is refused at plan and confirm with "Open the phone once, then try
  again." while a schedule's lockdown began after the last `/phone`), R5 PC half (`defensive suggest|clear` refuse with
  the switch off), G1 (`money icon … none` sends no icon), G2 (`essential|group-essential … auto` sends `null`), G3
  (`places night … nowhere` sends `-1`), G5 (list settings match and show choice labels), PC text and help. Tests added.
- 2026-12-21 (phone fix lane, resumed after the first one died): review items done on the phone side (00e76365): R1,
  R3 phone half (24 h, ±2 min skew, non-empty matching stamp), R4 (pull awaits its main-thread apply before the
  assistant sync, sync locked, results kept pending until sent, commands removed only after), R5 phone half (no
  Defensive suggestion with the switch off), R6, R7 (schema digest, `stateBuilt` only after a send,
  `/assistant/state/settings` dropped, per-op area rebuilds, place suggestions hourly), G4, G6, G7, phone texts, and
  `essential: null` (or "auto") = automatic. Unit tests added; testDebugUnitTest and assembleDebug pass. No emulator run.

## Waiting on James
(none)
