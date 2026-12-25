# The avatar's speech bubble on Home

James (25 Dec 2026): a character now and then says something in a pixel speech bubble coming out of it; a tap anywhere closes it. Look F
(made of what the character is made of). "I like weird and not particularly forced jokes. But I like a bit of variation." Mock-ups and drawing
code: Drive `Personal Assistant/Avatar drawing/2026-12-25 Speech bubble mock-up`. Moderate size. Main thread: "Pixel speech bubble for the
assistant's avatar on Home" (PC). Code in `~/jl-wt/bubble` (JLauncher) and `~/t3-mod-bubble` (T3 Mod).

## Data (T3 Mod, on each saved avatar, both optional)
- `lines`: up to 40 lines, each 1 to 100 characters of the pixel font (letters, digits, common punctuation; curly quotes and dashes are straightened).
- `bubble`: `{text, fill, tail, frame?}`.
  - `text`, `fill`: colours; text on fill needs 4.5:1.
  - `tail`: 1 to 4 colours from the outside in; the last fills the rest of the tail.
  - `frame`: `{colors, rows, across: [first, last], down: [first, last]}`, a small drawing (up to 40x40) of the whole bubble. Columns `across` and rows
    `down` repeat to make it any size, everything before and after is a corner or edge and stays as drawn; where both repeat it is `fill`. `.` is see-through.
    So leaves, rivets, lights and snow are part of the drawing. No frame = a plain bubble with the `tail` colours as its edge.
- No `bubble` = a plain bubble in colours worked out from the avatar's own (look E). No `lines` = it says nothing.
- `avatar` takes `lines` and `bubble` with or without drawings; sent alone they replace the old ones and leave the drawings; `null` removes them. A
  `drawingsFile` may be `{moods, lines, bubble}`. A plan's turn may send them for the avatar it saves in that turn. `avatars` explains both, with the
  tone; `chat-avatar-save` takes them too.
- Both computers need the new T3 Mod before lines are saved: an older one drops unknown fields but keeps `changedAt`, so it would never fetch them again.

## Settings (T3 Mod, Assistant › Speech bubble; the phone and the assistant's tools get them by themselves)
| Setting | Start |
|---|---|
| `assistant.bubble` Speaks on Home | on |
| `assistant.bubblesPerWeek` Times a week, about (1 to 50) | 2 |
| `assistant.bubblesPerDay` Most a day (1 to 10) | 1 |
| `assistant.bubbleQuietFrom` / `bubbleQuietTo` Quiet from / until | 23:00 / 07:00 |

## When (phone, pure rules, tested)
- After each bubble the next is due after a random 0.5 to 1.5 times (7 days / times a week). It then shows on the next arrival on Home where nothing is in the
  way, about a second after Home is still. No alarm, timer or polling: it is looked at only when Home resumes. No model call.
- Not shown: quiet hours, the phone's Bedtime mode, any lockdown or T3 lock, a call, an alarm ringing or due within 20 minutes, an unread assistant message or one being
  answered, anything waiting for him in the Inbox, the check-in, What's new, Defensive mode or an update notice on Home, an open sheet or row, a finger on the
  screen, no face on Home. It stays due and tries again next time.
- Closes on any touch (the whole gesture is swallowed), Back, Home, leaving Home, or when anything above turns up.
- A line isn't repeated until the avatar's others have been said.

## Drawing (phone)
- One overlay view over Home; the bubble is a small bitmap at one pixel per cell, drawn enlarged (about 2 dp a cell), letters added one at a time.
- Placing is pure and tested: searches widths and spots for the bubble around the face that cover no app name, clock, date, widget or the name, nearest
  the face and closest to the mock-up's shape; if nothing is free, the spot covering the least. The tail runs from the bubble to the edge of the face.
- It knows only the face's box, so a sky behind it, or another shape of round bubble, changes nothing.

## Assistant
- Settings: T3 Mod's `settings`. JLauncher tool: `drawing speak` = it speaks the next time James goes Home (same rules for what is in the way); `drawing` shows
  when it last spoke.

## Tests
Unit tests both sides; emulator at normal and Jelly Star size: Classic and both list layouts, short and long lines, tap over an app name, Back, Home, no lines,
no frame, something waiting.
