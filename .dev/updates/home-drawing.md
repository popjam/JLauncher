# Assistant's drawing on Home (moderate)

A pixel drawing by the Personal Assistant on JLauncher's Home, with the other pixel icons. It shows unread chat messages
and changes now and then. Everything about it can be changed by asking the assistant.

## James's decisions (quiz, 2026-12-22)
- The assistant's character is temporary: it can be anything. Nothing in the app may assume an elephant or any fixed name.
- Place: where the other pixel icons are, large (as tall as both rows: `home-drawing-mockups/z-tall.png`), movable.
- Unread: an orange dot by default. Customizable.
- Tap: the full chat.
- All of it customizable, and the assistant can change it when asked.
- Surprises: completely up to the assistant. It may add drawings by itself now and then, while already writing to James.
- "Low on usage" was skipped. Assumption: drawings are stored on the phone, so showing them costs no AI usage. No usage
  display is built.

## Behaviour
- View: its own small container in Home's main layout, not a piece of the two widget rows (their reflow stays untouched).
- Default place: beside the union of the visible widget rows, on their inner side, aligned to the top of the upper row (the under row
  is the upper one with the clock at the bottom). It never covers the clock, date or first app. If the space left is under 32dp, or the
  widgets have been moved, or Home is centred: the free top corner opposite the widgets, else directly under the widget rows on
  their outer side. No widgets showing: the corner they would use.
- Sizes: Small 32dp, Medium 44dp, Large 64dp (default; as tall as both rows), Extra large 80dp. Fixed, shrunk only when the default
  place is too narrow (12:40 on Jelly Star), at least 32dp. Cells are whole pixels, the drawing centred in what is left over.
- Moving: hold and drag puts it anywhere on Home, saved as fractions like `Arrangement.widgetsAt`, clamped on screen while dragged and
  after a rotation or size change. Its Hide zone is at the bottom centre, since the usual top one covers its default place. `DragSession`
  needs to give the drop point. Hold and let go = Settings › Home screen with its row highlighted.
- Layout params are written only when they change (Home's main layout animates layout changes).
- What it shows: the assistant's current face, the same one as in the chat. There is ONE collection, on T3 Mod's server (thread
  "Assistant's face changes by itself every hour", e06fd1b1), which also owns the rotation, how often, "Keep this face" and the
  actions to add or remove drawings. The phone has no collection and no picker of its own.
- `faceSchedule: [{at: ISO, face}]` (ascending, about 24 h, first = current) comes in `GET /assistant` and the `/inbox` `assistant`
  block. The phone shows the last entry whose `at` has passed, from the fresher of the two copies (see Unread); after the end, the last one. Missing
  or empty = `face`, else `AssistantFace.DEFAULT`. Invalid entries are skipped. Pure rule in `T3Assistant` (tested), used by
  `T3AssistantStore.face`, so the quick sheet, the chat page's current face and Home agree. Faces on old messages stay as they were.
- Push `kind: "assistant-face"`: silent, no notification, reads `/assistant` again. It is not held or shown by a T3 lock.
- Unread badge: Dot (default, amber 0xFFFFB300 square in the top corner), Number (in the same corner, readable at every size, "9+" above
  nine), Both, Off. It stays inside the drawing's box, so it never reaches the first app.
- Unread: `T3AssistantStore.unread` prefers the inbox copy even when the chat copy is newer, so the badge would stick after reading and
  miss pushes. Fix: the fresher of `chatAt` and the inbox's time wins, for unread and face alike; reading in the chat counts as fresher.
  `inboxRow` is kept parsed per JSON text, as `T3Sync.lastMeta` is.
- Shown when the assistant is usable (`T3AssistantStore.usable` and chat enabled) and the switch is on (default on).
- No timers or animation. Drawn on Home's resume and, while Home is resumed, on `T3AssistantStore` and `T3Sync` changes. One network read,
  off the main thread, on resume when the kept copy is over an hour old. Not hooked to the lockdown or app lock ticks.
- Tap: the full chat.
- All of it customizable, and the assistant can change it when asked.
- Surprises: completely up to the assistant. It may add drawings by itself now and then, while already writing to James.
- "Low on usage" was skipped. Assumption: drawings are stored on the phone, so showing them costs no AI usage. No usage
  display is built.

## Behaviour
- View: its own small container in Home's main layout, not a piece of the two widget rows (their reflow stays untouched).
- Default place: beside the union of the visible widget rows, on their inner side, aligned to the top of the upper row (the under row
  is the upper one with the clock at the bottom). It never covers the clock, date or first app. If the space left is under 32dp, or the
  widgets have been moved, or Home is centred: the free top corner opposite the widgets, else directly under the widget rows on
  their outer side. No widgets showing: the corner they would use.
- Sizes: Small 32dp, Medium 44dp, Large 64dp (default; as tall as both rows), Extra large 80dp. Fixed, shrunk only when the default
  place is too narrow (12:40 on Jelly Star), at least 32dp. Cells are whole pixels, the drawing centred in what is left over.
- Moving: hold and drag puts it anywhere on Home, saved as fractions like `Arrangement.widgetsAt`, clamped on screen while dragged and
  after a rotation or size change. Its Hide zone is at the bottom centre, since the usual top one covers its default place. `DragSession`
  needs to give the drop point. Hold and let go = Settings › Home screen with its row highlighted.
- Layout params are written only when they change (Home's main layout animates layout changes).
- What it shows: the assistant's current face, the same one as in the chat. There is ONE collection, on T3 Mod's server (thread
  "Assistant's face changes by itself every hour", e06fd1b1), which also owns the rotation, how often, "Keep this face" and the
  actions to add or remove drawings. The phone has no collection and no picker of its own.
- `faceSchedule: [{at: ISO, face}]` (ascending, about 24 h, first = current) comes in `GET /assistant` and the `/inbox` `assistant`
  block. The phone shows the last entry whose `at` has passed, from the fresher of the two copies (see Unread); after the end, the last one. Missing
  or empty = `face`, else `AssistantFace.DEFAULT`. Invalid entries are skipped. Pure rule in `T3Assistant` (tested), used by
  `T3AssistantStore.face`, so the quick sheet, the chat page's current face and Home agree. Faces on old messages stay as they were.
- Push `kind: "assistant-face"`: silent, no notification, reads `/assistant` again. It is not held or shown by a T3 lock.
- Unread sign: `dot` (default, amber 0xFFFFB300 square in the top corner, whole cells), `count` (number under it), `both`, `none`.
- Shown when the assistant is usable (`T3AssistantStore.usable` and chat enabled) and the switch is on (default on).
- Reads what is already kept on the phone: no timers or animation. One network read, off the main thread, when Home shows and the kept
  copy is over an hour old. Redrawn on Home's resume, on
  `T3AssistantStore` changes while Home shows (listener removed on pause) and on Home's existing tick.
- Tap: `Nav.open(AssistantPageFragment.route())`, through `T3Gate.refuses` as every entry. Lockdown and T3 lock rules are
  unchanged: with "Open in lockdown" and the T3 lock's assistant switch as James has them it opens; otherwise it refuses as today.
- Accessibility text: the assistant's name plus "N unread".

## Settings (rows on Settings › Home screen, under their switch)
Assistant drawing (on/off), Size (Small / Medium / Large / Extra large), Unread badge (Dot / Number / Both / Off), Reset position. No new
page. Each has a `SettingDef` (or an `elsewhere` reason for Reset position: the op). Settings and place are in the backup.

## Assistant actions
- Op `home.drawing.place` {x, y} as 0-1 fractions, or none = back to the default place; handler with undo; doesn't loosen lockdown.
- The `home` state area gets only the drawing's place (settings are in the schema; which face shows is left out, or it would upload hourly).
- CLI (`jlauncher.py`): `drawing` (show) | `place <x> <y>|reset` | `size` | `sign` | `on|off` (routed to settings). The drawings
  themselves are T3 Mod's assistant tool; `help` and AGENTS.md say so.

## Tasks
- phone: view, placing, dragging, settings, face schedule + tests (Mac lane)
- ops: ops.json, handler, state, CLI, tests, AGENTS.md (Mac lane)
- device: emulator at Jelly Star and normal size (Mac lane)
- notes: Personal Assistant repo knows how to change size, sign and place (orchestrator)
- release: fast build on Drive and self-update (Mac builds, PC publishes)

## Overlap
"Personal Assistant can send pictures in its chat" (T3 Mod thread) may edit `AssistantPageFragment`, `T3Assistant.kt` and
`T3AssistantStore.kt`. This update leaves the first alone and changes the other two as little as possible.

## Progress
- 2026-12-22: spec reviewed by Neon, merged above. T3 Mod thread e06fd1b1 agreed to the `faceSchedule` shape.
- Later, not in this update: T3 Mod thread 6af39c84 adds optional `states` and `looks` (animated faces per state). Send that thread
  one line when this work is on origin/master.
