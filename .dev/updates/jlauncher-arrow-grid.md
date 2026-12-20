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
- All tasks written and pushed in 96ed9f11, **not compiled yet** (JLauncher builds moved to the Mac).
- 20 Dec (Mac build lane): compiles; unit tests pass (e9c59a84 fixed the one compile error in T3Push).
- Review fixes applied: 1 (callers ordered nearest-the-arrow first, explicit keys), 2, 3, 4, 5 (gaps 8 dp, LevelBars bar count from width),
  6, 7, 8, 10, 11, and the q1 note (no snapping while the question is unfolded). Partly applied: 9. Sign-in and project are checked first,
  the added files' timestamps are refreshed so `sweep` can't take them, and the Journal note shows only when the file was kept. Not done:
  keeping `DictationService` alive until the words are queued. JLauncher is the home app, so its process rarely dies, and a recording
  that fails is kept. Doing it needs a separate "writing out" service state and notification, which is a bigger change than this lane.
- 20 Dec emulator check (Pixel, then Small 480x854; shots in `jlauncher-arrow-grid-mockups/shots/`):
  a. grid passed: three across, own colours, Quiz me first beside the arrow, fits at Jelly Star size. Drag-to-pick grows the
     circle with a white ring and bold word; lifting runs it (Size stays open). Lifting on the arrow keeps the menu open; a tap
     off, a tap on the arrow, a tap on a gap and Back each close it.
  b. passed: holding Skills and dragging it to the corner moves it; the reply page's menu shows the same order; Reset menu order
     restores it and shows the toast.
  c. passed at both sizes: the strip (dot, timer, bars) and the orange stop circle; tapping the strip throws the recording away
     and raises the keyboard; Back throws it away and the page stays; tapping the mic stops it. "Words into the box" wasn't
     checked: the emulators run with `-no-audio`, so no words come back.
  d. passed: the sheet opens on a new message and records with no keyboard; while recording, holding the arrow and holding the
     project name do nothing; the arrow closes the sheet at once. With no words, the "Voice message not sent" notification shows
     and the recording is kept. The successful send into the queue wasn't checked, for the same no-audio reason.
  e. passed: tapping a cut question unfolds all of it, and the page scrolls freely with no snapping; while recording, the quiz
     pager doesn't swipe.
  f. fixed, then passed: the touch delegate lost taps to the clickable amber line beside it. The view now pads itself to 48 dp;
     a tap 13 dp left of the picture adds it ("1 added") and the thumbnail goes. The one-time photos ask showed once.
- Phone build from master fd8d8f97 is on Drive (JLauncher-debug.apk).

## Fixes from Neon's spec/code review (orchestrator's picks; the Mac build agent applies them)
1. Order: index 0 of each caller's list lands bottom-right beside the arrow. Check every caller (`QuickSheetFragment`,
   `T3NewUpdateFragment`, `T3Pages`, `QuizPages`) lists nearest-the-arrow first: quiz actions (Mock it up, Shuffle, You
   decide) nearest on quiz pages, then the add actions; New update: Quiz me first and the add actions nearest, Machine /
   Agent / Size / Skills above. Give every caller's `HoldAction` an explicit `key` (no icon-hash fallback in practice).
2. `Grid` animations: `pop()` sets start delay and overshoot on each cell's `animate()`, which later `place`/`startHold`/
   `dropHeld` animations inherit. Reset `.setStartDelay(0).setInterpolator(null)` (or a plain decelerate) there. When
   `track()` lights a cell still popping, cancel its pop and snap alpha/scale to 1.
3. `track()`: hit-test only inside the ScrollView's visible rect (a clipped, scrolled-away cell can't be picked); use
   `circleHit` (circle + small slop), not the whole cell, so gaps and words stay "lift = menu stays open"; add a
   `cancel` flag so ACTION_CANCEL never runs an action. `creep` scrolls both ways near the top/bottom edges and re-tests
   the cell under the still finger. Reorder drag (`dragHeld`) auto-scrolls near the edges too.
4. Swipe down on the grid area (not only the dim) closes the menu when nothing is held and the scroll is at its top.
   `place()` keeps the rows nearest the arrow in view when the keyboard changes the room.
5. Jelly Star width (320 dp): `ComposeBar` gaps tight enough that the box keeps ≥ ~120 dp; the recording strip's
   `LevelBars` must not get a negative bar width: bar count from the measured width (or a minimum bar width).
6. Mic permission from a T3 box sets `FilePicking.active` while the system dialog shows (so the quick sheet doesn't finish
   under it); a denied mic permission is not re-asked on every open (Record on open skips when denied). The one-time photos
   ask (`ScreenshotAccess.askOnce`) waits while the mic permission is being asked or a recording runs, marks "asked" only
   when its dialog actually shows, and shows no denial toast.
7. `Dictation` already running for someone else (the Journal): a T3 box doesn't take it over (toast, no strip). Quiz pages:
   `showField(false)` also hides the mic circle; while recording, the quiz pager's swipes and the pull-to-close are blocked
   (or leaving the page throws the recording away cleanly so `DictationService` never keeps recording). The arrow while
   recording on a quiz page = stop, words into the current box/note, then the usual arrow step. While words are being
   written out after the arrow, a second arrow tap does nothing.
8. Quick sheet while recording: holding the arrow and holding the project name do nothing. Record on open runs only on a
   fresh new-message open (not Share, not Stay open's reply view) and then doesn't raise the keyboard. Throwing away past
   10 s pauses first and stays paused on Cancel.
9. v3 safety: check sign-in and project before closing the sheet (else today's flow); keep `DictationService` (or a short
   foreground notification) alive until the words are written out and queued, so the process isn't killed with the sheet
   gone; make sure `T3Files.sweep` can't delete the draft's added files while they wait in memory (queue them first or
   skip sweep for them). "Voice message not sent" detail mentions Journal only when the recording file was really kept.
10. Recent screenshot thumbnail: touch area ≥ 44 dp around the small picture; hidden when the draft is full (`MAX_FILES`);
    hides itself when its 5 minutes run out while the page stays open.
11. Strings: `info_t3s_settings` / `info_t3s_open_settings` no longer mention which replies it opens on; delete the unused
    `t3s_replies*` / `t3s_several*` strings. Rename "Send in background" → "Send voice in background". Reset menu order
    shows a "Menu order reset" toast.
Not taken: moving the folded question into the scroll (q1 keeps the folded question fixed; only the unfolded one moves into
the scroll) — but check: an unfolded question taller than the screen on a mockup quiz must still scroll through its middle
(`SnapScrollView` stops: add a free zone from 0 to the first option, or don't snap while unfolded).
