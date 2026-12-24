# The assistant's drawing moves when James goes Home

Asked for 24 Dec 2026: "Instead of now and then, I'd like a new setting that animates when you go home or press home button."

## Decisions
- New value `home` of T3 Mod's `assistant.avatarMoves`, label "When you go Home". Off, Now and then (`sometimes`) and Always unchanged.
- The current mood's animation plays once per arrival on Home (another app, a launcher page, back, unlock) and per Home press on Home. No timer.
- "Moves every" shows only for Now and then: the settings catalogue gets `onlyWhen` (`{id, is}`), T3 Mod and the phone hide the row by it.
- Phone (`ui/t3ui/AvatarMotion.kt`):
  - `running` turning on (Home's resume) or `arrive()` (Home pressed, from `MainActivity.onNewIntent`) marks an arrival. Android pauses and
    resumes Home around a Home press, so one press can give both; they count once.
  - The start waits for one drawn frame, then 300 ms, posted on the view. Nothing is read or worked out for it.
  - An arrival while it plays changes nothing. A pause under 0.3 s in the middle carries on from the same frame, under 1.5 s when Home was pressed.
  - It stands still as before for battery saver (when its switch is off), no focus and touch. An arrival waits up to 3 s for those,
    counted from when Home last got focus, then lapses, so a popup closed on Home is followed by the play. Unlocking counts from focus, so it plays once unlocked.
  - A mood change in the middle starts the new mood's animation; one while it stands still doesn't.
- A value the phone doesn't know acts as Now and then (already so in older builds, now also for the reasons).
- An older T3 Mod can't read `home` in the shared settings, so the setting is changed only after both computers have the new version.

## Tasks
- [ ] T3 Mod: choice, help, `onlyWhen`, tests (this thread)
- [ ] Phone: motion, settings row, tests, What's new, AGENTS.md (this thread)
- [ ] Second opinion and wording (Neon)
- [ ] Mac: build, unit tests, emulator check, lag before and after
- [ ] T3 Mod installed on both computers, phone build published, setting switched
