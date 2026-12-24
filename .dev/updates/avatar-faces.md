# Popups and mood faces show the assistant's avatar

James, 25 Dec 2026: "The pixel face here an elsewhere should instead use the avatars faces" (the red face on a "Blocked until" popup).
Size: moderate. Orchestrator: PC thread "Popups and other pixel faces show the assistant's avatar". Code from `origin/master` 7d03f123.

## Decisions
- One view does both: `PixelFaceView` gets `drawing: AvatarDrawing?`. Set = the avatar, still, at a whole number of pixels per cell; null = the old
  pixel face as today. Every place keeps its view, so nothing else about the pages changes.
- `ui/Faces.kt` decides what to draw, only from drawings already on the phone (`T3Avatars`, memory then file; no network, no signals
  reported). Read once on a background thread when the accessibility service starts, so the first block popup doesn't wait for the file.
- The popup's subject picks the drawing, never the assistant's mood now (pure rule, tested):
  RESTRICTIVE = `locked`; WARNING = `needs-you`; QUESTION = `needs-you` when it asks (two or more buttons, no list), else `normal`;
  SETTINGS = `normal`; SUCCESS = `landed`; check-in = the `level-` drawing of the face picked. Missing drawing = `normal`; no `normal` = pixel face.
- Meaning colours: with an avatar the popup's border is red for blocked and refused, amber for warnings, the accent for done; the rest keep the
  grey border. Mood and screen time drawings have a thin line under them in the mood colour (green to red).
- Mood rows need all five levels (`T3Moods.levels`; level 3 falls back to normal). With any other level missing the row keeps pixel faces:
  five equal drawings couldn't be told apart.
- Sizes: popups about 52dp (72px on James's phone, was 32dp), pick rows about 52dp, single moods (journal, On this day, stat labels, Classic Home) 36dp.
- Stays a pixel face, because 24px drawings don't show which mood it is (checked with his 19 avatars): rows of the Days list, the 13dp
  scale samples in Stats settings, and the small screen time icon in Home's new header (Classic Home's bigger one changes).
- Counted stats (medicines, coffee, money) and Sleep keep pixel faces: their shade is the meaning. Mood and other happy-to-sad stats change.
- Defensive mode's card shows the avatar (`needs-you`) beside the assistant's name.
- Lock Personal Assistant doesn't hide the face on Home today, it only locks opening the chat. Popups ask the same question Home does
  (`HomeDrawing.available`), so the two always agree.
- Setting: Settings › Home screen › "Faces" (`home.faces`): Assistant (default) or Plain. PC tool: `drawing faces assistant|plain`, undoable.

## Steps
- [x] Second opinion on this plan (Neon)
- [x] Popups, block screen, pause screen
- [x] Mood and screen time faces
- [x] Setting and assistant action, AGENTS.md, What's new
- [x] Wording (Neon)
- [ ] Mac: unit tests, emulator at normal and Jelly Star size, popup open time before and after, phone build
- [ ] PC: publish

## Notes
- Neon's opinion: questions could stay on `normal`; kept `needs-you`, as James's brief asks. On a counted stat the check-in's header shows the
  `normal` drawing. The quick sheet's project list keeps its own icon (a project icon, not a mood). The line sits outside the drawing's square.
