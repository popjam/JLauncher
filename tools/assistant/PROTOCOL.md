# Assistant protocol (phone and PC)

How the phone (`app/src/main/java/app/olauncher/assistant/`) and the PC tools (`tools/assistant`,
`tools/lockdown-pa/assistant_queue.py`) talk, under the lockdown database `/lockdown/<key>/`. The list of actions is
`app/src/main/assets/assistant/ops.json`; both sides' tests read it.

## Messages
- **Switch.** `/phone` carries `assistantOn` (beside `macOn`, `tvOn`). When it is `false` the PC refuses every write
  before sending (the "off" message); missing = on (older builds). A command the phone ignores because the switch is
  off: result `{ok: false, error: "off"}`, then the command is deleted.
- **Old builds.** The PC reads only `/assistant/schema/ops` (array of op names) before queuing; no schema or op not
  listed = "The phone needs a newer JLauncher build for this action."
- **Command** `/assistant/commands/<pushId>` = `{id, at, op, args, from: "assistant", expect?, unlocked?}`. `id` is an
  upper-case UUID, `at` ms. Args carry ids, never names: the PC resolves James's words against the state.
- **expiresAt.** A command may carry `expiresAt` (ms). Past it the phone doesn't run it and answers
  `{ok: false, error: "expired"}`; with it, the phone's own 24 h limit on old commands only applies once it has passed.
  The PC sets it for phone actions and their undo: now + 2 minutes, `alarm.set` the time the alarm would next ring.
- **Push.** FCM data `{kind: "assistant-sync", pushId?}`: nothing is shown and no receipt is sent; the phone runs only
  the assistant's part of its sync (commands, results, state), past the one-minute limit.
- **Alarms** (JLauncher's own). `alarm.set {time: "HH:MM", days?: ["mon"…], label?}` → `after {alarm: "yyyy-MM-dd HH:mm", confirmed, id}`;
  `alarm.edit {alarm, changes}`, `alarm.turn {alarm, on}`, `alarm.skip {alarm, skip?}`, `alarm.delete {alarm}`, `alarm.lock {alarm, minutes?}` (no undo).
  A locked, ringing or checked alarm answers `lockdown`. State area `alarms` = `{ringing, alarms: [{id, time, on, days, next, skipsNext, name, tasks,
  surprise, steps, shakes, sums, sumsLevel, codeSaved, photoSaved, tagSaved, snoozes, snoozeMinutes, check, volume, louder, vibrate, screen, lockedUntil}]}`.
- **Workout.** `workout.edit {workout, exercise, changes}` (changes: name, muscles, sets, reps, seconds, weight (`""` or `none` = no weight), measure
  `weight|reps|time`), `workout.add {workout, name, changes?}`, `workout.remove {workout, exercise}`, `workout.move {workout, exercise, position}`,
  `workout.done {workout?, date?}` (none = the next workout, today; no future date) → `after {workout, date, session, next}`, `workout.sessionDelete {session}`,
  `workout.sessionDate {session, date}`, `workout.logDelete {change}`, `workout.workoutAdd {name}`, `workout.workoutRename {workout, name}`,
  `workout.workoutRemove {workout}`, `workout.workoutMove {workout, position}`. `workout`, `exercise`, `session` and `change` are the state's ids as text,
  `position` starts at 1. All undo; an entry changed since answers `conflict`, a locked workout or exercise `lockdown`. State area `workout` =
  `{current, workouts: [{id, name, done, exercises: [{id, name, muscles, sets, reps, seconds, measure, weight, text, hash}], hash}],
  sessions: [{id, workout, name, date}] newest first, changes: [{id, workout, exercise, date, measure, value, start}]}`.
- **Phone actions.** `timer.set {seconds, label?}` → `after {seconds}`; `sound.mode {mode: normal|vibrate|silent}`,
  `volume.set {stream: media|ring|alarm, percent}` (`before`/`after` are the percent the phone really has),
  `brightness.set {percent: "0".."100"|"auto"}`, `torch.set {on}`, `dnd.set {on}`. Missing rights answer `permission`
  with "accessibility", "Modify system settings" or "Do Not Disturb access". State area `clock` =
  `{nextAlarm: "yyyy-MM-dd HH:mm"|"none"}`.
- **Almanac.** `almanac.open {number?, moods?}` opens Almanac, a character or their moods → `after {opened, moods}`; no undo, `lockdown` while that page is
  locked, `permission` without the accessibility service. State area `almanac` = `{bytes, characters: [{number, name, what, date, moods, sounds, onPhone}]}`.
- **Defensive answers.** `defensive.answer {id, pick: "<option id>"|"not-now"|"tomorrow"}` or `{id, fix}` (`fix` as
  in a suggestion's options) → `after {label}`; no undo. The phone reads `/defensive` first when it doesn't hold that
  suggestion. `expiresAt`: 10 minutes for a change that starts at once (never past the suggestion), else the
  suggestion's `expires`. An unanswered one stays queued. The suggestion itself carries `in` (`both|chat|home`; `chat`
  = no card) and each option an `id`. `/defensiveAnswers/<id>` = `{pick, label, at, where: card|chat}`; `pick` is the
  option's index, -1 Not now, -2 Tomorrow, -3 another fix.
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
- **No loosening while a lock is on (2026-12-29).** Held = lockdown on (breaks included), an app lock or a T3 lock. While held the PC
  plans, confirms, queues and cancels nothing that loosens (`unlock <n>`, `settings set`, `undo` of a waiting stricter change), and the phone
  answers a loosening op `error: "lockdown"` whatever `unlocked` says. A `/mac/commands` entry from the assistant that loosens is dropped by the phone.
- **Block list.** `lockdown.py plan block|unblock` + confirm posts `/mac/commands` `{id, at, type: "blockItem", key,
  item, from: "assistant", devices: 3, until: 0, ms: 0}`: `key` is the `/items` key, `item` the fields to merge
  (`ph/tph/hph`, `mc/tmc/hmc`, `tv/ttv/htv`; plus `k, n, p, m, t` when the item is new). The phone merges it into its
  block list and shares `/items` as after a phone edit, and marks the id in `applied`. It no longer PATCHes `/items`.
- **Lockdown places.** `lockdown.py plan place-add|place-remove <place>` → on confirm `/assistant/commands`
  `lockdown.places.add|remove {place: <id>}` with `expect` = the place's hash.
- **Old queues.** `/mac/journal`, `/mac/stats`, `/mac/checks` entries now carry `from: "assistant"`.
- **Schema settings, as the PC reads them.** `page` is a string or a list of page names (shown joined with ›);
  `choices` is a list of plain values or of `{value, label}`; `setting.set` sends the choice's `value`. `time` values
  are minutes after midnight (int); `color` is `auto`, a colour name or `#RRGGBB`; `unavailable` is why a setting can't be changed now; `list` values are arrays of strings; `int` honours `min`/`max`; `phoneOnly` is
  `true` or a plain reason. The PC matches James's words against `page`, `label`, `id` and the choices' labels.

- **Phone amendments (phone lane, 2026-12-21).** `/phone.lockStamp` is a number (ms the lockdown state last
  changed: on/off, why, timer running, break, challenge, schedules, triggers, breaks, places); the phone compares
  `unlocked.lockdownStamp` with it as text and accepts it for 24 hours from `unlocked.at`, allowing 2 minutes of clock skew either way, and only with a non-empty stamp. `/assistant/state/lockdown`
  = `{assistantOn, on, open, timedEnd, lockdownStamp, changingApps, hiddenApps, why}`. A write on an old queue
  (`/mac/journal|stats|checks|commands` with `from: "assistant"`) that arrives while the switch is off is removed and
  answered at `/assistant/results/<its id>` `{ok: false, error: "off"}`. `/assistant/schema` = `{version, versionName,
  ops, settings, at, hash}`. `blockItem` is merged into the phone's list with `BlockItems.withFields` (fields override).
- **Review fixes (2026-12-21).** The switch off still publishes state and schema and answers queued commands `off`
  (reads keep working with Mac and TV off). Results that fail to send stay pending and the commands stay queued until
  they're sent. `null` in `changes` clears a field; `essential: null` (or "auto") means automatic.
  `/assistant/state/settings` doesn't exist (the PC reads the schema). Home actions send the slot's hash as `expect`.

## Screen picture
Not on this queue: T3 Mod pushes FCM data `{kind: "assistant-screen", id}` (30 s to live) and the phone answers once
with `POST /api/mods/jlauncher-quiz/screen/<id>`: a JPEG (`image/jpeg`, long side at most 1600 px, under 2 MB) or
`application/json` `{"refused": "off"|"screen-off"|"locked"|"lockdown"|"protected"|"private"|"unavailable"}`. A push
over 30 s past its sent time, or an id already used, is ignored; 404/410 = too late, the picture is dropped.

## Notifications
`/assistant/notifications` = `{meta: {at, on, access, days, leftOut, since}, items: {<id>: {pkg, app, at, state, title?, text?, hidden?, updated?, goneAt?}}}`.
`state`: `showing`, `opened`, `dismissed`, `snoozed`, `gone`. `hidden: true` has no title or text. The phone PATCHes changed items (`items/<id>`, null = deleted)
with `meta`, and PUTs the whole after it was turned off or the pairing changed. `meta.at` = when the phone last shared. The PC deletes items older than `meta.days`.

## Texts
Text messages are read only when asked, outside the command queue, so nothing is kept in either side's change log.
- `/assistant/texts/ask/<id>` (PC writes) = `{id, at, expiresAt, since?, with?, limit?}`, then the `assistant-sync` push (`phone-wake`). The phone only reads it
  on that push. Past `expiresAt` (2 minutes' grace) it is deleted unanswered.
- `/assistant/texts/answer/<id>` (phone writes, and removes the ask in the same PATCH) = `{at, ok, error?}` with `error` `assistant-off|off|permission|failed`, or
  `{at, ok: true, mode, since, names, more?, conversations?, conversation?, messages?}`. `mode` `list`: `conversations[]` `{people: [{number, name?}], count, unread, last}`;
  `thread`: `conversation`, `messages[]` oldest first `{at, mine, text? | hidden, picture?, unread?, from?}`; `several` and `none`: the conversations that fit `with`.
- The PC deletes the answer and the ask as soon as it has read them or given up, and sweeps old ones before asking. The phone deletes an unread answer after
  3 minutes (an inexact alarm, later in Doze; tried again with the next sync), and everything under `/assistant/texts` when the switch goes off.
- `/assistant/schema/reads` = `["texts"]` says the build can answer; without it no answer means an old build.
- It is not encrypted beyond HTTPS: while it is there, anyone with the database address and pairing key, and the Firebase project's owner, can read it, and the
  pairing key alone is enough to ask while the switch is on.

## State areas
- Rebuilt at most every 10 minutes (apps, limits, lists, places, people, money), Tama every 30, place suggestions
  hourly; the areas an applied command touches are rebuilt at once. The schema is rebuilt only when a digest of the
  setting values changes.
- Home, apps, limits, Defensive mode: `home.slot.*`, `apps.hide|unhide|combine|split`, `limits.set|remove`, `pauses.set`, `lockdown.places.add|remove`; state areas `home` (`pages[].apps[]`, 1-based `page`, `slot`, id `p1s2`, `empty: true` for empty slots), `apps` (`apps[]` {id = package, package, label, user?, hidden}, `groups[]` {name, combined}), `limits` (`limits[]` {id = package, label, minutes[7], opens[7] from Monday, gentle, paused, useFor}), `defensive` ({on, habits, shoppingApps, suggestion}). `apps` and `limits` are rebuilt at most every 10 minutes unless a command was just applied. Undo: settings-file changes keep a snapshot of the keys they changed (sets and JSON maps undo only their own items; a value changed since = `conflict`); limits keep the app's limit before/after. A restore checks the reverse change's own lockdown rule (undoing a tightening loosens).
- The avatar's speech bubble: `home.drawing.speak {}` has it say a line the next time Home is in front with nothing in the way (no undo; refused when the avatar or its bubble is off). State area `home` gains `bubble` = `{ready, spokeAt, asked, lockdown, rest}`, never the words: `lockdown` = `{on, earns, minutes, left?, nextAt?}` (lines earned off the phone; `left` and `nextAt`, when the next comes if the phone is put down now, only in a lockdown that limits them) and `rest` = `{on, minutes}` (the avatar gets happier off the phone). In lockdown `speak` is refused with no lines left.
- Picture mixes: `home.drawing.mix {on}` turns the avatar on Home into the last picture mix its bubble showed, for the usual minutes, or back into itself (no undo; refused when this avatar has shown none). State area `home` gains `mix` = `{on?, until?, last?}` (the two words, never the picture).
- How Home looks: `home.look.set {layout?, order?: [part], parts?: {part: {place?, size?, color?}}, apps?: {icons?, iconSize?, iconColors?, iconColor?, textSize?, textColor?, rowTap?}}` (all or nothing, one undo; the parts and apps apply to `layout` when given), `home.look.reset {part?}`, `home.app.look {package, user?, icon?, grid?, color?, count?, back?}` (none given = back to its own; `grid` = 11 lines of 11 characters, kept with the app's last 6 drawings; `back: true` alone = the drawing before, or the built-in icon). State area `home` gains `look` = `{layout, changed, battery, counts, widgetDetails, parts: [{part, label, shows, place, size, color, changed}] in order, apps, appIcons: [{package, label, user?, icon, grid?, color, count, changed?}], iconNames, colorNames}`. Classic refuses all but `layout`; `home.drawing.place` is refused in the other layouts.
- App icons: state area `apps` gains `icons` = `{machine, apps: [{package, label, user?, icon: drawn|picked|own|letter, picked?, grid?, drawings?, request?: sending|waiting|drawing|failed, askedAt?, error?}]}`, only the apps whose icon isn't the built-in one or that have a request. The phone asks for a drawing at `/assistant/icons/requests/<id>` `{id, at, package, label, words?, was?, takenAt?}` (needs the pairing, not the Assistant switch); `tools/app-icons/worker.py` on the PC stamps `takenAt` (a request taken over 5 minutes ago is taken again), writes `/assistant/icons/results/<id>` `{at, ok, grid?, color?, error?}`, then deletes the request, and keeps `/assistant/icons/worker` `{name, at}`. The phone deletes the result; results over 30 days old are swept. `kind` says what is drawn: missing or `app` = an app's icon, as above; `row` = a list row's icon: `label` is the description James typed (never the row's name), `package` is `row.` and a salted hash, and the answer may leave out `color` (the phone tints the drawing). A kind the worker doesn't know, or a request without a readable label, is answered `ok: false` and doesn't count towards the daily limit. A worker from before `kind` draws a row's request as if the description were an app's name.
- Lists, cards, people, projects, places, money: `lists.row.hide|lock|order.set`, `cards.hide`, `places.*`, `money.*`. `lists.row.lock {list, key, minutes?}` locks what the row opens (5 to 1440 minutes, none = the phone's own lock length; adds to a running lock; no undo and no unlock op; refused for Settings, Lockdown, Massage, what leads to them and the assistant's chat); `lists.row.rename {list, key, name?}` (none = its own name again; a place, a stat of his own and the like change their own name instead) and `lists.row.icon {list, key, grid?}` (none = its own icon again), both with undo; a renamed row has `name` (the new one) and `was` (its own), and either finds it; a locked row can't be hidden, deleted or renamed, and state area `lists` gains `locks` = `[{name, page, until}]`. State areas: `lists` = `{lists: [{id, name, rows: [{key, name, hidden, hash}]}], cards: [{id, name, cards: [{key, name, hidden}]}]}`; list ids are the phone's own arrangement names (`statsList`, `list.places`, `list.projects`, `list.shops`, `list.categories`, `folder.<path>` for each project folder that has sub-folders); `lists.row.hide` and `lists.order.set` also take a list's name. `cards` lists each card page the phone has shown since this build (card keys are the cards' titles); `cards.hide` takes the page's id or name and the card's key or title. `people` = `{list: "list.people", people: [{key, name, hidden, hash}]}`, `projects` = `{list: "list.projects", projects: [...]}`, `places` = `{places: [{id, name, icon, colour, lat, lon, range, wifi, tag, lockdown?, hash}], suggestions, nights}` (nights for the last 60 days), `money` = `{purchases (last 90 days, at most 400): [{id = key@time, name, shop, merchant, category, cents, date, essential, manual, hash}], shops: [{name, merchants}], groups: [{name, essential}], subscriptions, weekLimitCents, moves (last 90 days, at most 300): [{id, name, direction: in|sent|own, kind, who, cents, date, time, manual, corrected, hash}], unrecognised: [the same with direction unknown and text]}`. `money.move.edit` changes: direction, cents, who, kind (empty clears who or kind). `places.edit` changes: name, icon, colour, range, lat, lon, wifi, tag (home/work/none). `money.icon.set` kind: shop, category, project. Undo of a place delete puts it back with its id, colour, nights and visits; undo of `places.history.delete` merges the old visits back with any recorded since.
- Stats, check-in, supplements, journal, Tama: `stats.create|edit|delete`, `supplements.add|edit|delete|day.set`, `journal.replace|delete`; every op in ops.json now has a phone handler (`AssistantCoverageTest` checks both ways). State areas: `stats` = `{stats: [{id, name, colour, daily, scale, question, labels, inverted, phrases, medicine, nextDay, hash}]}` with Mood and Screen time first (`builtIn: true`; only colour, question and inverted change); `checkin` = `{on, time, missedDay, missedUntil, asks, supplements: [{id, name, unit, colour, amount, schedule {kind: daily|days|weeks|weekdays, on, off, weekdays: [mon…]}, stopped, startsLater, hash}]}`; `tama` = `{lastSaved, snapshots}` every 30 minutes. No `journal` area: journal reads stay on the Drive backup. `stats.edit` and `supplements.edit` take `changes` (stats: name, colour, daily, question, labels, phrases, inverted, medicine, nextDay; supplements: name, unit, amount, schedule, stopped; amount and schedule changes start today, like the phone's dialog). Undo for these is a diff of the stats file (per day field, per stat and supplement by id), so undoing one change never reverts check-ins or notes written since; an entry changed since is a `conflict`.
