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
- View: one `AssistantFaceView` in Home's main layout, not a piece of the two widget rows (their reflow stays untouched).
  Default place: just inside the widget rows (left of them; right of them when Home is aligned to the end), top aligned to
  the first row's icons. With no widgets showing: the corner the widgets would use. It never covers the clock or date: when
  "tall" doesn't fit between the clock and the widgets (12:40 on Jelly Star), it is drawn at the largest whole-pixel size
  that fits, at least the icon size.
- Sizes: `icon` (32dp), `medium` (44dp), `tall` (both rows, about 64dp, default), `large` (80dp). Cells are whole pixels.
- Moving: hold and drag puts it anywhere on Home, saved as fractions of the screen like `Arrangement.widgetsAt`; the Hide zone
  works as for the widgets. Settings › Home screen › Move widgets' Reset doesn't affect it; its own Reset place row does. Hold and
  let go = its settings page. The clamp keeps it on screen after a rotation or size change.
- What it shows: the assistant's current face, the same one as in the chat. There is ONE collection, on T3 Mod's server (thread
  "Assistant's face changes by itself every hour", e06fd1b1), which also owns the rotation, how often, "Keep this face" and the
  actions to add or remove drawings. The phone has no collection and no picker of its own.
- `faceSchedule: [{at: ISO, face}]` (ascending, about 24 h, first = current) comes in `GET /assistant` and the `/inbox` `assistant`
  block. The phone shows the last entry whose `at` has passed, from the newer of the two copies; after the end, the last one. Missing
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

## Settings (Settings › Home screen › Assistant drawing)
On/off, Size, New messages (Dot / Number / Both / Off), Reset place. Each has a `SettingDef`. Kept in backups.

## Assistant actions
- Op `home.drawing.place` {x, y} as 0-1 fractions, or none = back to the default place; handler with undo; doesn't loosen lockdown.
- The `home` state area gets the drawing's settings and place.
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
