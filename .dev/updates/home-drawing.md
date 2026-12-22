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
- Drawings: 12x12, up to 4 colours, the chat face's format (`AssistantFace`). A stored collection (at most 40), each:
  `{id, name, colors, rows, unread?: bool, from?: "HH:MM", to?: "HH:MM", days?: [mon..sun], dates?: ["12-25" or "2026-12-25"], weight?: 1-10}`.
  `from > to` crosses midnight; `dates` belong to the evening the window began.
- Which one shows (`helper/HomeDrawing.kt`, pure, tested):
  1. With unread messages, drawings marked `unread` that fit now, when there are any. Those never show otherwise.
  2. Else drawings with `dates` that fit now; else a weighted pick from all others that fit now, plus the chat's current face when
     `chatFace` is on (default on, weight 3).
  3. Nothing fits: the chat's current face, else `AssistantFace.DEFAULT`.
  The pick holds for `every`: `open` (each time Home is shown after leaving it), `hour` (default), `day`. It never repeats
  the last one when there is another choice. It never changes while being looked at, except when unread starts or ends.
- Unread sign: `dot` (default, amber 0xFFFFB300 square in the top corner, whole cells), `count` (number under it), `both`, `none`.
- Shown when the assistant is usable (`T3AssistantStore.usable` and chat enabled) and the switch is on (default on).
- Reads only what is already kept on the phone: no new network calls, timers or animation. Redrawn on Home's resume, on
  `T3AssistantStore` changes while Home shows (listener removed on pause) and on Home's existing tick.
- Tap: `Nav.open(AssistantPageFragment.route())`, through `T3Gate.refuses` as every entry. Lockdown and T3 lock rules are
  unchanged: with "Open in lockdown" and the T3 lock's assistant switch as James has them it opens; otherwise it refuses as today.
- Accessibility text: the assistant's name plus "N unread".

## Settings (Settings › Home screen › Assistant drawing)
On/off, Size, New messages (Dot / Number / Both / Off), Change (Every time / Hourly / Daily), Chat face (on/off), Reset place. Each has a
`SettingDef`. Kept in backups. Drawings themselves are managed by asking the assistant.

## Assistant actions
Ops in ops.json, handlers in `assistant/HomeDrawingOps.kt` with undo; none loosens lockdown:
- `homeDrawing.add` {drawing}, same id replaces; `homeDrawing.remove` {id}; `homeDrawing.clear`;
- `homeDrawing.place` {x, y} as 0-1 fractions, or none = back to the default place.
State is in the `home` area: settings, place, and each drawing with its grid, plus which one is showing.
CLI (`jlauncher.py`): `drawing` (show, with grids) | `add --file <json>` | `remove <name>` | `clear` | `place <x> <y>|reset` |
`size|sign|every|chat-face|on|off` (routed to settings). A drawing that isn't valid is refused before sending, naming the reason.

## Tasks
- phone: view, placing, dragging, settings, picker + tests (Mac lane)
- ops: ops.json, handler, state, CLI, tests, AGENTS.md (Mac lane)
- device: emulator at Jelly Star and normal size (Mac lane)
- notes: Personal Assistant repo knows it can add drawings (orchestrator)
- release: fast build on Drive and self-update (Mac builds, PC publishes)

## Overlap
"Personal Assistant can send pictures in its chat" (T3 Mod thread) may edit `AssistantPageFragment`, `T3Assistant.kt` and
`T3AssistantStore.kt`. This update leaves the first alone and changes the other two as little as possible.

## Progress
