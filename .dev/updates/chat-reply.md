# Chat reply fixes

James, 26 Dec, 5:31 pm: "Fix these ui problems" (two pictures of the assistant's chat on his Jelly Star, 480x854).
Orchestrator: PC thread 16d76146-7492-4fe6-a152-956d4ddab6f5 (Jomes, 84c24064-7c4f-40f7-9cc4-0bd05ee21960).

## Causes and decisions
1. **Buttons over a held message can't be read.** `HoldRow` is 25% see-through because everywhere else the held row is hidden under it. A message isn't hidden.
   Now opaque with a hairline above and below, still at the finger, kept inside the chat area. Other lists unchanged.
2. **Reply pasted `> quote` into the box.** Now `T3Draft.quote`, one line above the box with an X. Sent text has the same shape as before. In a sent message the quote is two lines at most.
   Quote alone can't be sent. It survives closing the page, a refused send, voice send and the outbox.
3. **Half lines in the box.** Font padding made the first line taller than the rest, and Android keeps half a neighbouring line in view when the cursor is mid-text. Now `WholeLineBox`, in every T3 box.
4. "1 added" stays words: AGENTS.md already says no squares above a box.
5. Action pills (James, 5:33 and 5:35 pm: "All, optional"): file, camera, picture, screenshots, copy chat, no names, always above the box, beside the thumbnail. One switch for the row, one per pill, two styles
   (Colour is the start, Outline is smaller). Mock-ups: `G:\My Drive\Personal Assistant\2026-12-26 Chat pills mock-up`. Off = the icons open as before. A sixth pill, Attach screen, only in the chat
   over another app: with the pills on the icons no longer open by themselves there, and it would have gone from one tap to a hold.

## Tasks
- [x] Code and unit tests written on the PC (not compiled there: no Gradle on the PC)
- [ ] Second opinions, wording
- [ ] Mac: compile, unit tests, emulator checks, screenshots
- [ ] Phone build, publish from the PC

## Notes
- master holds the speed update (98aa14b3), which its thread (15cb06e3) won't release until a freeze is ruled out, and the recents card thread (710a4bc5) releases too. A phone build of this includes
  whatever is on master, so publish only once the speed thread has cleared it.
