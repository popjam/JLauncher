# Brief for every lane (stats, things, settings, projects, same)

You turn one part of JLauncher into the new lists. Work alone, start no subagents, and don't ask James anything: choose what fits his answers best and note it.

**Where.** Mac, `~/projects/JLauncher` (GitHub popjam/JLauncher, master). Other threads share that checkout: fetch, make your own worktree of origin/master outside
it, and never stash, reset, pull or switch branches in the shared one. The `.dev/bin` helpers live only in the shared checkout.

**Read first, whole.** AGENTS.md, `.dev/updates/card-lists.md` (James's own answers in "Decisions from the quiz" and "Lock on every row" win over everything),
`.dev/lists/API.md` (how to convert a page, and what not to do), `.dev/updates/card-lists-notes/base.md`, and the audit file for your part in
`.dev/updates/card-lists-audit/`. Names in brackets in the plan (`tap-rows`) are pictures: their source is in `.dev/updates/card-lists-mockups/quiz/r1.js` to `r7.js`.

**Rules that matter most.**
- With `Lists.on` false the app looks and behaves exactly as today. With Pages set to Cards the old cards still work.
- Edit only the files your row of "Lanes and files" gives you, plus new files of your own, one-line registrations, and call sites the compiler forces. If a shared part lacks
  something, write what you need in your report and work around it in your own file; if it is a plain bug in a shared part, fix it in its own small commit and say so.
- Same destinations, same `Arrangement` keys, numbers from functions shared with the cards. Rows are worked out off the main thread.
- Lockdown, limits and T3 locks keep every rule they have. Change drawing, never what is allowed.
- Fits 480x854 (about 320x570 dp). No code comments, no flavour text, no headings between rows, no explanation lines.
- Everything James can do in your pages keeps its assistant action; anything new gets an op, its `areas.py` row, help line and tests.
- Strings in `res/values/strings_lists_<lane>.xml`. What's new lines, AGENTS.md changes and things for the merge in `.dev/updates/card-lists-notes/<lane>.md` (`git add -f`).
- Made-up data only in tests and samples.

**Check.** `.dev/bin/gradle-locked <your worktree> assembleDebug testDebugUnitTest`, then `./gradlew --stop`. One build at a time runs on this Mac and six agents share it: build
when a good piece is finished, not after each file. Unit tests for new pure logic. Python tests if you touch `tools/`. No emulator: one device agent checks the app after
the merge.

**Land.** Push each finished, building piece straight to master (fetch, rebase, tests, push; no other branch), so little is lost if you stop. Commit messages say why and end with
`Co-Authored-By: Claude Code <noreply@anthropic.com>`. Remove your worktree at the end.

**Report, short.** Commits; every page of your part with converted / left as cards and why; what was tested and the result; what the device agent should look at first; what you need from
another file. Say plainly what isn't done.
If the T3 `updates` tool is there, tick your step: `start` now, `done` at the end.
