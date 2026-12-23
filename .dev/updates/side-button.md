# Side button opens the assistant's chat

Orchestrator: PC thread 3c3a7190-6738-4a59-b527-4510f54c4a3e (Jomes, 84c24064-7c4f-40f7-9cc4-0bd05ee21960).

## What James asked for
1. The side button opens the assistant's chat (the page a tap on the face opens), not the card over the screen.
2. Recording starts by itself, as the card does. A second press while listening stops and sends.
3. The attach icons are open by themselves. The red button still stops and sends in one tap while they are.
4. The icons sit closer together with no words under them (names stay for screen readers). Assistant's chat only.
5. An icon that attaches the screen he was on when he pressed the button. Only when tapped, never by itself.
6. What the side button does is a choice: today's card, the new chat, or other variations.
7. With the keyboard up, the name label must not cover the assistant's face (Jelly Star 480x854). Never cover it, also with
   larger text, longer names and labels on the edge, below or beside.
Keep: locked phone, lockdown, T3 lock, Share, signed out, drafts, late words, background sending, both ways the key is set, Back = the app he was in.

## Design
- `QuickSheetActivity` stays the one entry (launcher entry and key catch), see-through over the app he was in. It hosts either the
  card (`QuickSheetFragment`) or the chat (`AssistantPageFragment` with `OVER_APP`). Back, a pull down or a send then just end
  the activity, so the app under it is there again; no usage access or relaunch needed.
- Chat only when: the choice is Chat, no share, the chat is usable (signed in, server has it, switched on) and no T3 lock hides the
  assistant's replies. Otherwise the card, as today. Voice note opens `VoiceNoteActivity`; a press while it records finishes it.
- A press while the chat is already on screen in JLauncher itself goes to that page (`AssistantPageFragment.front`), no second copy.
- Pages opened from it (settings, an answer, the T3 folder) open in JLauncher: `Nav.open` hands them to `MainActivity`.
- Icons: `HoldMenu.pin` puts the same grid in the page's layout above the box, not in an overlay, so the red button, mic,
  recording strip and chat are never under it. No Back step of its own. The keyboard opening closes it.
- Attach screen: the page hides for a moment and the accessibility service takes the picture of the app under it, as the card's Add
  screen. Nothing is taken at the press, so opening and recording can't be delayed and nothing has to be thrown away.
  A black picture counts as protected.
- An attachment picked while recording: the recording pauses while the picker or camera is in front and goes on after it, so it is
  one message. Ended (words kept in the box) when he doesn't come back within 5 minutes.
- A send waits for attachments still being copied. A recording with no words in it still sends what was attached.
- After sending (Close / Stay open) applies to the chat as well: Close goes back to the app, as the card does today.
- Unfinished text in the card for the assistant moves into the chat's box the first time the chat opens.

## Settings (Settings > Projects > T3 > Quick sheet; each with an assistant setting)
| Setting | Choices | Starts on |
|---|---|---|
| Side button opens `pa.sideButton` | Chat / Card / Voice note | Chat |
| Record on open `pa.recordOnOpen` (exists) | on/off | on |
| Attach icons open `pa.iconsOpen` | on/off | on |
| Names under icons `pa.iconNames` | on/off | off |
| After sending `pa.afterSending` (exists) | Close / Stay open | Close |
| Open in lockdown `pa.openInLockdown` (exists) | on/off | on |

## Name over the face
Header at half size (keyboard up, or a request card needs the room): the label goes, unless it sits beside the avatar or no avatar is
shown. At full size an edge label may only cover the bubble's rim below the face (`T3AssistantLooks.labelOverlap`), and beside it
is cut to the room left.

## Device test
Every choice, switching between them, second press, red button in one tap with the icons open, each attach kind while recording,
Back, lockdown, T3 lock, share, signed out, protected app, accessibility off, the header states. Jelly Star first, then normal size.

## Notes
