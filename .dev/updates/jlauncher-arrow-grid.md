# Arrow menu grid (goosepipe `jlauncher-arrow-grid`)

Moderate update, PC, orchestrator Claude Opus 5.5 in thread "Compose bubbles in a grid".
Mockups the user chose: `.dev/updates/jlauncher-arrow-grid-mockups/` (circles grid, own colours on dark circles,
drag highlight "grow", mic beside arrow, screenshot thumbnail in the corner).

## Decisions (from the quiz, 20 Dec)

### g1 Grid look (`ui/t3ui/HoldMenu.kt`, every T3 arrow menu: quick sheet, New update, quiz pages, reply pages)
- Three across. Each action: a dark circle (today's `T3Colors.CIRCLE`, 1 dp faint ring) ~52 dp, the icon ~50% of it in the
  action's own colour, its word underneath (one line, wraps to two only when needed, centred).
- Colours (orchestrator's pick): Machine slate `#94A3B8`, Agent pink `#F472B6`, Size lime `#A3E635`, Skills red `#F87171`,
  Attach file blue `#60A5FA`, Take photo green `#34D399`, Attach image purple `#C084FC`, Screenshots cyan `#22D3EE`,
  Add screen orange `#FB923C`, Quiz me first yellow `#FACC15`, New message white, Copy all grey `#CBD5E1`; quiz actions keep
  theirs (Mock it up amber, Shuffle red, You decide white). A `HoldAction` without its own colour keeps amber.
- `on` actions (Quiz me first on) keep the amber 2 dp ring.
- Opening: circles pop out one after another starting with the one nearest the arrow (today's stagger/overshoot).
- The arrow stays bright on top of the dim (today's copy).

### g2 Drag to pick
- Hold the arrow → grid opens; without lifting, slide onto a circle; the circle under the finger grows (~1.2×) with a white
  2 dp ring and its word goes bold, a light haptic tick on entering each circle; lift on a circle = run it (keep-open
  actions redraw and stay open). Lift anywhere else (or back on the arrow) = the menu stays open for tapping.
- Dragging near the top edge of a scrolled grid scrolls hidden rows into view.

### g3 Order and reorder
- The first action (index 0 of the menu's list, after the saved order) sits in the bottom-right cell beside the arrow; the
  grid fills right-to-left along the bottom row, then the row above, and so on.
- Hold a circle (menu open, not during a drag-to-pick from the arrow) → it lifts and follows the finger; the others slide
  aside live; drop = the new order.
- One order shared by every menu: a global ranked list of action keys (prefs). A menu sorts its actions by that list;
  actions not in it keep their default place relative to the others. Dragging in one menu moves the key in the global
  list just before/after its new neighbour in that menu. Pure rule in a tested helper (`t3/HoldOrder.kt`).
- Every `HoldAction` gets a stable `key` (e.g. `attachFile`, `quizFirst`, `shuffle`).
- Settings › Projects › T3 gets a row "Reset menu order" (confirm sheet) that clears the list.

### g4 Many actions
- Circles stay full size; when the grid is taller than the room above the arrow it scrolls, rows nearest the arrow in view.
- Closing: a tap anywhere that isn't a circle (gaps and words included), a tap on the arrow, a swipe down on the dim, Back,
  Home, leaving the page.

### m1 Mic and recording (`ui/t3ui/ComposeBar.kt`, every T3 box; re-asked from scratch, 20 Dec)
- At rest: the small grey mic inside the box goes; a dark circle the size of the arrow with an orange mic sits just left
  of the arrow (mockup `mic.png`).
- While recording there is no pop-up (the Journal keeps its own recorder): the message line becomes a rounded strip with
  an orange edge and dark-orange fill holding a red blinking dot, the timer and moving level bars; the mic circle turns
  orange with a dark stop square; the red arrow stays (mockup `recording.png`).
- Red arrow = stop and send. Orange circle tap = stop, words into the box (to check, then send). Hold the orange circle =
  pause / resume (strip dims while paused). Tap the strip = throw the recording away and bring up the keyboard. Back =
  throw away (the sheet stays open). A tap beside the quick sheet does nothing while recording. Throwing away a recording
  longer than 10 s asks first (`Sheet.confirmDelete`, as the old popup did). Side key = stop and send (as today).

### s1 Recent screenshot
- When the newest screenshot is under 5 minutes old and not already added to this draft, a small thumbnail (~22×39 dp,
  amber 2 dp outline, amber + badge) sits at the top-right corner of the box (quick sheet card; on New update, quiz and reply
  pages just above the mic and arrow, right-aligned). Tap = add it to the draft (like the Screenshots page's Add). It goes
  once added or once older than 5 minutes.
- Photos access: the first time a T3 box opens without it, ask once (remember that it was asked; never ask again).

### q1 Full question (quiz pages)
- Tapping a cut question shows all of it: no scroll of its own, no half-page cap. If it is taller than the room, the whole
  page (question and options together) scrolls. Tap again folds it back to three lines.

### v1 Personal Assistant sheet opens recording
- The sheet no longer opens on unread replies or waiting quizzes: it always opens on a new message (an unfinished draft is
  kept) and, with Settings › Projects › T3 › Personal Assistant › "Record on open" (on by default), starts the mic at once.
- The settings for which replies and how many (Replies / Several) go away for now (the reply mode stays for "Ask about it",
  notifications and Stay open).

### v2 Tap the strip to throw away
- Covered in m1: tapping the recording strip throws the recording away and brings up the keyboard.

### v3 Send in background
- Setting "Send in background" (Personal Assistant settings), on by default. When on, stopping with the side key or a tap
  on the red arrow closes the sheet at once; the phone writes out the words and sends them through the queue
  (`T3Outbox`, like a sheet send) with the draft as it was (project, machine, files). If writing out fails: a notification
  ("Voice message not sent") and the recording is kept (the day's voice note file is not deleted). Headphone button keeps
  today's behaviour.

## Tasks
| id | what | owner | state |
|---|---|---|---|
| g1 | grid look + colours | Opus (orchestrator) | todo |
| g2 | drag to pick | Opus | todo |
| g3 | shared order + reorder + reset | Opus | todo |
| g4 | scroll + closing | Opus | todo |
| m1 | mic circle | Opus | todo |
| s1 | screenshot thumbnail | Opus | todo |
| q1 | full question | Opus | todo |
| v1 | record on open, always new message | Opus | todo |
| v2 | tap box throws away | Opus | todo |
| v3 | background send | Opus | todo |

Second opinion on this spec: Neon. Neon pass over the user-visible text at the end.
Testing: unit tests (HoldOrder, T3Quick opening/press rules), debug build, emulator check of the grid, drag-to-pick,
reorder, mic circle and the sheet (normal + small emulator), then the fast build to Drive and T3 Mod.

## Progress notes
- 20 Dec: quiz done, spec written. Mic re-asked from scratch (m1 above replaces the first mic answers).
- HoldMenu grid, drag-to-pick and reorder written (untested); `t3/HoldOrder.kt` + `HoldOrderTest`.
- v3 with Stay open on: the sheet keeps today's flow (waits for the words, then shows Working), since Stay open means the
  sheet stays.
