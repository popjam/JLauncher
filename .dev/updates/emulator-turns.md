# Emulator turns: a limit that holds by itself

James, 2026-12-23: small low-risk changes are checked together, and "limit turns to 15 min". The rules are in AGENTS.md
("Emulator"). This file is the plan for the script, the queue sort and the shared turn. Orchestrator: PC thread 949fffd2.

## Lock script (`.dev/bin/emu-lock`, `os.sh`, `emu-idle`, `adb`; local on both machines)
- Limit L = T3 setting `jobs.deviceDeadlineMinutes`, read by `tools/machines/machines.py turnMinutes` from T3 Mod's
  `mods-settings.json` (`mods.inbox.choices`; stored only once it was changed from T3 Mod's default). Read again at every
  look, so a change counts at once. The last value read is kept in `/tmp/jl-emu.turn-minutes`; used when the file can't be
  read or has no value. With neither, no turn is ended and `emu-lock` says so. No number of minutes in any script.
- W = L/5 (3 min at 15). Warning at L-W. End when BOTH hold: held for L, and warned at least W ago. So a holder from before
  this change, a lowered setting, or a Mac that slept always gets a warning and W to wrap up.
- An install, a reset, an emulator start or `measure` running at the end gets up to W more. Then it ends anyway.
- Who looks: every waiter (each 2 s) and `emu-idle` (each minute, so also with nobody waiting). All changes to a lock (take,
  give, warn, end) happen under one `flock`, re-reading holder and start inside it, so a lock just taken can't be taken away.
- How the holder hears it: `take` prints the end time and asks for `emu-lock watch <name>` in the background, which returns
  at the warning (and, called again, at the end), waking the agent. The `adb` wrapper says it once on stderr too.
- At the end: scripts and adb clients the turn left running are stopped (only when no other emulator is held), the thread
  is noted as ended (T3CODE_THREAD_ID), the `adb` wrapper refuses it until it takes the lock again, and the lock is freed. The
  next in line gets it. The ended job queues again as a new turn at the back.
- Several emulators share one limit, but had separate queues racing for it. Now the oldest ticket over all queues goes first.
- Tickets keep their format and files, so everyone already queued keeps their place across the switch. The new files are
  moved into place (new inode); running waiters keep the old code until they are restarted.

## Tests (no emulator)
Short limits through a test settings file and test lock folder: warn then end, busy grace, just-taken lock safe, 10 waiters
racing, order across queues, place kept, setting changed mid-turn, settings unreadable, missing `since`, ended thread refused.

## State
Lock live on the Mac and the PC since 2026-12-23 19:20 (local); 18 tests pass on both. All waiting threads told.

## Queue
Own turns, in this order: swipe-test (holds it), one-notification, lock-icon, stats-project2 (lockdown and Home swipes; its
measurements are a later turn), applist (about 3 turns), moods (about 3), assistant-block, notifs-test (about 3), recents-card,
paswitch, pwkeep (2), sidekey. Reasons: touches launching, Home, lockdown or the side button, or isn't on master yet.

Shared turn (`shared-turn`, Mac delegate, on money-test's place, between paswitch and pwkeep): money in and transfers; pictures
James sends in the chat (21ad2075, results to PC threads 3b3c8d37 and d9534304); Stats items 3 to 6. A second shared turn takes
what is left. d9534304 waits for the results to publish one release, and wants the changes since 5a8f87c7 that are unchecked.
