# projects lane

Everything below shows only while `Lists.on` (or `Lists.pages` for former card pages); off, the old code runs.

## Pages
| Page | Now |
|---|---|
| Massage appointment, client, voucher, takings | Rows, actions below the facts, the destructive one last. Voucher edited on its own page with Save |
| Massage lists | Hold actions on the rows. Removing a slot asks first |
| T3 update | Rows, steps first |
| T3 finished reply | Plain text, Show full / short as a row |
| T3 permission | Allow, Always allow, Deny as rows |
| T3 Computers (was Stats) | Rows; meters open their history; Agents row |
| Meowfia roles and flowers, Tama encyclopedia | Picture, words, rows |
| Newsletter run, schedule | Rows, a run's steps first |
| Your use | Chart, then the numbers as rows |
| Goosepipe update | Same rows as a T3 update |
| T3 Usage, newsletter issues | Already lists |
| New update, quizzes, passwords, yes/no, newsletter reader and custom run, Tama game and editors | Unchanged |

## Row lock
A locked T3 folder now shows only the way to the waiting requests (`RowLocks.behindLock`, tested).

## What's new
- Massage appointments, clients, vouchers and takings are now plain lists, with their buttons as rows.
- T3's Stats is now Computers. Tap a meter to see its history.
- An update's page starts with its steps, and a finished reply is plain text.
- Permission requests show Allow, Always allow and Deny as rows.
- Meowfia, the Tama encyclopedia, the newsletter's run and schedule, and Your use are lists too.

## AGENTS.md changes
- T3 project: the Stats page is called Computers; `ui/T3HistoryPage.kt` + `t3/T3History.kt` draw a meter's history from
  `GET /stats/history?env=&measure=&range=` (404 = needs a T3 update), loaded only when shown.
- Card pages turned into rows keep their destination: `ListHostFragment` (or a pager's `newPage`/`args`) opens the data list
  when the lists are on and the card page otherwise.

## For the merge
- `.dev/bin/t3-mock` in the Mac's shared checkout now serves `/stats/history` (`POST /_history {"mode": "ok|offline|outdated|404"}`).
  The PC's copy (WSL `~/JLauncher/.dev/bin`) doesn't have it yet.
- T3 Mod doesn't serve the history route yet, so Computers says it needs a T3 update until it does.
- `DataRow` has no name colour: destructive rows have a red icon only.
- One-thing Massage pages keep a fixed row order (hidden cards are still honoured, no new hand order).
- Massage notes are still saved from a Save popup; no Offline row on Massage pages.
- Computers history has no phone assistant action (T3 Mod's own tools cover the machines).

## Device checks, first
1. Massage appointment and voucher pages with made-up data: every action, and what asks first.
2. A locked T3 folder with a waiting password request.
3. Computers: tap a meter, tap the chart, switch range; heat over the limit.
4. Permission request rows; finished reply; update page.
5. Newsletter run and schedule, Your use (chart taps and holds), Tama sub-pages.
