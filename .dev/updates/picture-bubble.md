# Picture bubble (version 2 of the avatar's speech bubble)

Thread: `mcp:launch:24ec3a895f26e99031a0e3c35924aca894bd5f54076159b1a4be498e85b85b07` on Jomes. Repos: JLauncher (`~/jl-pic`), T3 Mod (`~/t3mod-pic`).
James's words: "Nah use whatever word it pulls, just name words below image (e.g Avocado + Nutrition). Also should last at least 10m unless
something replaces it." Mock-ups he saw: `G:\My Drive\Personal Assistant\Avatar drawing\2026-12-25 Picture bubble mock-up`.

House rules for every line and picture: its own fresh session, no earlier output in the prompt, nothing about one particular character in the
instructions, no guesses about James, no line says what its speaker is, no source text shown.

## Round 1: what the first version left
- **Where it sits** (James's screenshot at 3:33 pm, "Why's it here": tall and narrow between the clock and the avatar). It starts right under the name (under the
  avatar without one), as wide as the room beside the app names allows, and may cover part of the widget row for a moment. Beside the avatar is the last resort. The tail
  goes up on either side of the name, wherever it covers least. An avatar low on the page gets it above. Clock, date and app names stay clear.
- **Long words.** A word wider than its row is split with a hyphen. A width that needs no split wins over one that does.
- **Checks on the test phone (Mac, emulator):** the other avatars' bubbles and an avatar without a frame; Classic and Face-in-middle; the Avatar page,
  sliders, Disable all, Make all equal; "Nothing new yet"; a puzzle; once-a-day kinds; the reply after a this-or-that pick; dragging the avatar;
  scroll smoothness; quiet with a message unread; "speak now"; a timed block of the assistant; Home closing the bubble.
- The PC's `.dev/bin/t3-mock` gets the Mac's newest `/_bubble`.

## Round 2: the picture
### T3 Mod
- New kind `picture`, label "Picture mixes", so it has its own slider and share like every kind.
- The noun is drawn by the secure random source from all of `commonNouns.json`: no filter, never drawn again. The other word is `nounOf(avatar)`.
  `text` is "Avocado + Nutrition" (first letters capital).
- One lean session (`writeLine`, `models.avatarLines`) gets the drawing rules, the two words and the avatar's own normal drawing as data (without it the mix
  can't look like the avatar). It answers with small parts and frames that place them, like the daily character's kit (a body, parts, poses). Code puts
  them together into the same `{colors, rows, hold}` a saved avatar has. No model code is ever run.
- Checks in code: `drawingProblem` (24x24, filled enough, seen on black) and nothing loose: whatever doesn't touch the figure is removed, and a picture
  with a big loose piece is refused. A refused one is drawn once more with the same noun in a new session, then the kind is left out.
- **Never keeps James waiting:** a picture takes a minute or more. When a draw picks `picture`, it is drawn in the background and that ask is answered with
  another kind; the next ask for that avatar gets the finished picture. Its chance is corrected so its share stays what the slider says (up to half).
  With every other kind off the ask waits for it. Nothing runs on a timer, and one is made only when a draw picked it.
- A line gets `picture: AvatarDrawing`. Only a phone that sends `pictures: true` in its ask is given the kind, so older builds never see it.
- Setting `assistant.bubblePictureMinutes`, "Mix stays for", 1 to 720 minutes, 10 by default, in the `avatar` group (phone and T3 Mod).
- Tokens are logged as "Avatar line written" with kind `picture`.

### Phone
- The bubble shows the picture at about the avatar's own size, the two words under it, typed as usual.
- A tap (anywhere, like trivia) closes the bubble and turns the avatar on Home into the mix, with the scattered-cells change of the mock-up (none when
  animations are off). Back and Home close it without changing anything. Holding the avatar plays the mix's animation.
- It stays for the setting's minutes, then changes back. Replaced earlier by: another picture, another avatar, or a mood that wasn't on at the tap
  (`level-*` and normal are the everyday look and don't count). So it also works during a lockdown, whose own mood was already on.
- Only Home shows the mix; the chat keeps the avatar. Kept in a file, so a restart of the launcher doesn't lose it.

### Assistant
- `drawing mix` (what it is turned into and until when), `drawing mix off` (change back now), `drawing mix on` (turn into the last picture shown).
- The setting and the slider come through T3 Mod's own settings.

### Texts
- What's new, help texts of the setting and of Kinds of line, AGENTS.md of both repos.

## Results
- Server: T3 Mod main a5d417ea4a, driven end to end on a scratch server: made in the background, handed out until seen, only to a phone that asks for pictures, the wait only when
  every other kind is off. About 14,300 tokens in (13,000 cached), 4,500 to 7,200 written (6,200 on average), 48 to 67 s, $0.10 to 0.26 a picture.
- Bubble changing while read and too small (James, 3:54 pm): one answer per hold, size by the screen's width, Bubble size setting. Goes out first, as its own version.

## Second check on the test phone (check2)
`t3-mock` `/_bubble` with `app/src/test/resources/t3/bubble-pictures.json`, in this order:
1. Hold the avatar: picture and words appear, nothing cut off, at Small, Medium and Large. Tap: the avatar changes in scattered steps and stays; holding it plays the mix's movement.
2. It stays after Home, the launcher restarting and screen off; it changes back by itself when the time is over (set Mix stays for to 1 minute), also while Home stays open.
3. A mood that starts after the tap (thinking, new message) replaces it for good; one already on (lockdown, offline) doesn't. Another picture replaces it. Back and Home close the bubble without changing anything.
4. The chat still shows the avatar. Slider "Picture mixes" and "Mix stays for" on the Avatar page.
5. Animations off: changes at once.

## Steps
- [ ] fit (this thread) · [ ] check1 (Mac) · [ ] server (this thread) · [ ] phone (this thread) · [ ] assistant · [ ] text (Neon) · [ ] check2 (Mac) · [ ] release

## Notes
- James's lockdown runs until Sun 27 Dec, 10:15 am: nothing changes it. Only the emulator is used for tests.
- From the first version's thread, waiting on James there: his "save the bubbles" for the four avatars.
