# Update order, queue and controls (large, 2026-12-30)

Drag running updates into the order he wants them finished; that order decides who gets the test phone (emulator) or a build
(Gradle slot) next. Pause, resume, start later and stop from the phone. Mock-ups: `~/projects/JLauncher/.dev/updates/update-order-mockups/` on the Mac
(`chosen`, `e-hold-buttons`, `g-confirm`, `h-later-list`). Code: T3 Mod (`~/t3-update-order`) and JLauncher (`~/jl-update-order`), Mac.

## Decided in the quiz
- One list, "Your order": working and waiting together in his order, no numbers. Percentage on the right, the queue line under the name.
  Paused and Done keep their own headings below.
- Controls only on the held row: Open, Pause (or Resume), Later, Stop. Hold and drag still moves. Not on the update's own page.
- Later: In 1 hour, Tonight, Tomorrow, Pick a time (wheels). Stop asks first: "Stop X?" "The work ends here. What is already saved stays."

## Rules
- Order: `mods.inbox.updateOrder` `{ids: ["<env>/<thread>"], at}`, synced whole between the machines like `projectOrder`. Listed ids first; anything new
  after them, oldest start first. T3 Mod sorts the views, the phone draws them as they come. Dragging sends all ids of the list.
- Next in line: running jobs are never interrupted. Among waiting jobs: "Next" pressed after the last drag wins, then the order, then who queued first. Work that belongs to no
  update in the order comes after it, by time.
- The server resolves each waiting job's thread to its update (workers, forks and delegates from the other machine included) and writes the ranks to
  `~/.t3/build-slots/order.json` (`{v, at, ranks: {<thread id>: n}}`, one rank a line). `build-slot` and `emu-lock` read it on every poll, so it works with T3 Mod closed too.
- `emu-lock` keeps a lease for the turn's holder, so "Using the test phone" shows and Pause or Stop can end the turn.
- Every view with a job in a line carries `queue: {work, place}` (0 = using it), also while the update works on something else.
- Words (built by T3 Mod, `queueText`, so phone and desktop agree): "Using the test phone", "Next for the test phone", "2nd for the test phone"; "Building", "Next for a build", "2nd for a build".
- Pause: `pausedAt` on the entry, the thread's and its workers' runs interrupted, open waits ended, waiting jobs taken out of the line, a held test phone given back. Later = the same plus
  `resumeAt`. Resume = both cleared and the thread told to go on. A restart must not restart a paused thread; the Watchdog leaves it alone.
- `resumeAt` is looked at once a minute on the machine that has the thread, and when it starts or wakes.
- Stop = like Stop update in the Inbox: runs interrupted, questions dismissed, thread settled, entry gone.
- Each action runs on the machine that has the thread, over the inbox link; that machine away = "Mac offline", nothing changes.
- Settings (Updates page): In an hour's length `updates.laterMinutes` (60), Tonight `updates.laterTonight` (20:00), Tomorrow `updates.laterTomorrow` (09:00).
- Assistant (T3 Mod's `assistant` tool): `update-order`, `update-pause`, `update-resume`, `update-later`, `update-stop` (his yes first).

## API (phone)
- `GET /updates` adds per view `queue {work, place}`, `queueText`, `resumeAt`; top level `later: [{id, at}]` for the three quick choices and `controls: true`. No `controls` = older T3 Mod: no drag and no buttons.
- `POST /updates/order` `{ids}`.
- `POST /updates/control?env=<env>` `{threadId, action: pause|resume|later|stop, at?}`; 409 finished or gone, 503 away.

## Notes

## Changed since (newest wins, James 30 Dec)
- Working and Waiting are both kept. One shared order runs across both; the small amber number is the shared rank. Paused and done have none.
- Controls are on the held row and on the update's own page.
- Load check: when the heavy work machine is busy, only the lowest updates' next heavy step waits. Limits are Machines settings. A step that is running is never frozen.
- Urgent (experiment, off): pauses the others, comes first, shorter turns and time limits, more agents; the others resume by themselves.

## Progress
- T3 Mod: written, one commit, under review by Neon. emu-lock: in place on the Mac, still to copy to the PC.
- JLauncher: written, being built. To do: text pass, device check, installs, release.
