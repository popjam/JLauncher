# Old mail (goosepipe slug `jlauncher-old-mail`)

Moderate update. Orchestrator: Opus 5.5 (T3 thread on the PC). JLauncher work happens in the worktree
`~/jl-oldmail` (another thread has uncommitted work in `~/JLauncher`); T3 Mod work in `C:\Users\james\t3-mod`.

## Decisions (quiz, 2026-12-20)
- Old mail holds finished and stopped replies that were already read, on the phone or either computer.
  Not answered quizzes or approvals, not snoozed or unread items.
- One row per thread: the thread's latest reply. A thread whose latest reply is unread is in the Inbox, not here.
  A thread with a run going is in neither.
- Keeps the last 30 days (by when the reply finished).
- Its own row on the T3 page, right under Inbox: New update, Inbox, Old mail, Updates, Stats. Swiping sideways from
  the Inbox reaches it (siblings).
- Icon: archive box (`.dev/updates/jlauncher-old-mail-mockups/t3-page-archive-box.png`):
  ```
  ...........
  XXXXXXXXXXX
  X.........X
  XXXXXXXXXXX
  .X.......X.
  .X..XXX..X.
  .X.......X.
  .X.......X.
  .XXXXXXXXX.
  ...........
  ...........
  ```
- T3 page hint: the count of Old mail rows (from the last fetch; none before the first fetch or when 0).
- Old mail rows: project's icon (same resolving as the Inbox), thread title, hint "Done" or "Stopped" (the Inbox's
  words). Newest first (natural order, no drag). Search box follows the usual data-list rule (on above ~20 rows).
- Tap a row = the reply's summary page, the same page the Inbox opens. Swiping left/right there goes through the other
  Old mail replies in list order. Opening does not change anything (it is already read).
- The summary page's reply bar works as usual: replying starts a new run, so the thread leaves Old mail; its next
  reply lands in the Inbox unread.
- Hold a row = options sheet: Back to Inbox, Copy reply, Remove from Old mail.
  - Back to Inbox: marks that reply unread on its machine (every device), unsettles the thread, and does not alert
    again (no push, no desktop alert). The row leaves Old mail and shows in the Inbox.
  - Copy reply: copies the reply's full text (`message`), toast "Copied".
  - Remove from Old mail: a confirm sheet first (`Sheet.confirmDelete` look, WARNING mascot), then hidden from Old mail
    on every device for good. The thread itself is untouched. A newer reply in that thread shows again later.
- Small gaps settled by the orchestrator: archived and deleted threads are left out; subagent threads and other
  threads the Inbox leaves out are left out here too; a machine that is offline or runs an older T3 Mod without Old
  mail adds a plain dim row "<machine> offline" at the top (not tappable), as the Inbox hint does.

## Wire (T3 Mod, `jlauncher-quiz` + `inbox` mods)
- `GET /api/mods/jlauncher-quiz/inbox/old` → `{ items, machines, icons, unavailable }`. `items` are `FinishedItem`s
  (kind `done`/`stopped`, same fields as in `GET /inbox`: key, threadId, turnId, environmentId, machine, title,
  message, shortMessage (cached only, never requested), media, at...) from every linked machine, newest first, at most
  the last 30 days, capped at 200. `unavailable` = names of machines that couldn't answer (offline, or 404 from an
  older peer).
- `POST /api/mods/jlauncher-quiz/old/unread/<thread>?env=` body `{ turnId }` → owner machine: removes that run from
  the read lists (InboxStore and PhoneStore), unsettles the thread (`thread.unsettle`), and keeps its alert decision as
  already alerted so it doesn't push or alert again. 409 when that run is no longer the thread's latest.
- `POST /api/mods/jlauncher-quiz/old/remove/<thread>?env=` body `{ turnId }` → owner machine stores the run as
  hidden from Old mail (in `inbox.json`, bounded like reads).
- Peer link: `GET /api/mods/inbox/link/old`, `POST .../link/old/unread`, `POST .../link/old/remove`. A peer that answers
  404 or is unreachable counts as unavailable (for the list) or 503 (for actions).
- Building the list on the owner: threads touched in the last 30 days (shell rows), inbox threads only, not deleted
  or archived, no active run, latest run finished or stopped and read (either store), not hidden, `completedAt`
  within 30 days. Sort by `completedAt` first and build full items only for the top 200. Never part of `snapshot`
  (it's on demand only).

### From the spec review (Neon), adopted
- No re-alert after Back to Inbox: the owner keeps a bounded set of suppressed `(threadId, runId)` and the item carries
  `noAlert: true`; `RouterCore.upsert` on every server tracks such an item as `{ phone: false, desktop: false }` without
  alerting, escalating or adding it to the digest. Reading it again clears the suppression.
- One eligibility helper shared by `finishedFor` and Old mail (own work only: no subagents, no `delegatedFrom`, no
  background-wake/held runs, no usage-limit stops, no scheduled-task starters), differing only in read vs unread+not
  hidden and the time window. `old/unread` checks the same eligibility (409 otherwise).
- Owner builds the list only from thread ids in `InboxStore.reads ∪ PhoneStore.reads`, not every shell.
- `old/unread` refreshes the local inbox at once (not debounced), whichever store held the read.
- Peer calls go through `PhoneMachines`' peer call (404 = not updated), check the reply is JSON with an `items` array,
  ~8 s timeout; peers the hub already knows are offline go straight to unavailable.
- `unavailable` entries are `{ name, reason: "offline" | "outdated" }`; phone shows "<machine> offline" or
  "<machine> needs an update".
- Inbox mod disabled on the paired server: serve the local list, as `GET /inbox` does.
- Phone: Old mail JSON lives in its own file (`filesDir/t3-old-mail.json`), not SharedPreferences; the reply page
  falls back to the Old mail cache for its item; Copy reply uses the stopped reason when the message is empty; hold
  menu label is "Remove"; the confirm sheet: "Remove from Old mail?" / "The thread stays in T3." / Remove.

## Phone (JLauncher)
- `T3Api.oldMail()`, `T3Api.oldUnread(thread, turn, env)`, `T3Api.oldRemove(thread, turn, env)`.
- Cache the last Old mail response in `T3Store` (`oldMailJson`) so the T3 page hint and the summary pager can read it;
  the list loads off the main thread (`loadsOffMain`), refreshing from the server each time it opens.
- New list `T3Lists.OLD` (`t3.old`), folder `old` in `t3Folders()` after `inbox`, icon `T3Icons.ARCHIVE`.
- `T3SummaryPagerFragment` takes its sibling list from the list it was opened from (Inbox or Old mail).
- Strings: "Old mail", "Back to Inbox", "Copy reply", "Remove from Old mail", confirm sheet text, "Copied".
- Unit tests: the pure parts (old mail parsing, hint count, offline rows) in `app/src/test`.

## Tasks
| id | what | owner | state |
|---|---|---|---|
| t1 | T3 Mod: old mail list, unread, remove, link routes, tests; build and install on PC and Mac | Opus subagent (server code), orchestrator (installs), Mac agent | open |
| t2 | JLauncher: Old mail row, list, hold sheet, pager, tests | orchestrator | open |
| t3 | Test on the emulator against t3-mock (extended with old mail), Neon text pass, phone build to Drive | orchestrator | open |

## Progress notes
- 2026-12-20: quiz done, spec written.
