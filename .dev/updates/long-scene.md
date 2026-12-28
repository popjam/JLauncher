# The top of Home is a scene

Asked 28 Dec 2026, redesigned with James in ten quizzes the same day. Orchestrator: thread 092504dd (Mac). Lanes `lane/long-scene` in JLauncher
and t3-mod. Mock-ups, the visual reference: Drive `My Drive/Personal Assistant/2026-12-28 Whole top scene mock-ups/` (`scene-tree`, `scene-street`,
`scene-camp`, `scene-outback` first). Off must be today's Home exactly. The first plan (a small scene beside the clock) is dropped: no sliding ground, no
name, no coin jar, no building project, no Massage appointments, no edge hint.

## Scene data (optional `scene` on an avatar; saved, synced and kept in the Almanac with it)
The picture is 240x136 cells, 2 px a cell on the Jelly Star (width / 240 elsewhere, whole pixels, centred). Ground line at y = 124.
```
{ v: 1, place, inside?: true,
  colors: ["#rrggbb", ...]            up to 255
  back: Pic                           240x136 at 0,0; the place by day, nothing that changes, no digits
  clock: { paper, ink, nightPaper, nightInk, datePaper, dateInk }
  sky: { x, y }                       middle of the sun, moon or cloud, radius up to 13, clear of everything
  walk: { from, to, work }            the character's middle, cells
  money: Pic[3..6]                    full first, empty last
  screen: Pic[3..6]                   fresh first, run down last
  lock: { open: Pic, closed: Pic }    closed shows a padlock
  home: { awake: Pic, asleep: Pic, z: {x,y} }   where it sleeps; may cover the same place as lock
  work: Pic, workAlways?: true
  music: Pic, alarm: Pic, bulbs: [{x,y}] (8), candle: {x,y}
  creature: { work: Pic, nap: Pic, sad: Pic }   up to 16x14, facing right, x and y ignored
  gift: Pic                           up to 10x10
  lights: [{ x, y, r, color, with? }] with = "screen" | "lock" | "home": out when that is empty, closed or asleep
  special?: Pic                       decorations, only on a special day }
Pic = { x, y, w, h, data }            data = base64 of zlib-deflated bytes, one per cell, row by row; 0 = see-through, n = colors[n-1]
```
Fixed for every place: the clock's window is x 16-96, y 20-48 and the date's x 16-96, y 51-63; the phone paints both windows and the digits
(7-row pixel digits, three times for the time). The board around them belongs to `back`. Ink against its paper at least 4.5:1. `sceneProblem`
checks all of it; nothing that changes may touch the two windows.
The whole scene is at most 200 KB as JSON.

## The phone does
- Light: midday as drawn, golden toward sunset, night dark and blue with `lights` on and the night clock. Weather from the sky data already
  read: rain, snow (settles on every top edge), heat, wind, storm, fog. Never over the two windows. `inside` places only get the light.
- Still picture: one bitmap, made again only when something in it changes. A walk redraws the character's strip only. One thing moves at a time.
- Lockdown = `lock.closed`, lights out. Battery nearly empty = lights out and a candle. Charging = eight bulbs, lit by battery level.
- Taps: clock, date, money, screen as today. Sky = weather page. Lock = bubble "Lock for 1 hour?", second tap starts it. Character = as today.
  Home while asleep = wakes it. Creature = that update (nearest within reach). Gift = the finished update, and the gift goes.
- Holds: a part = its settings; the character = its bubble or animation as set; empty space = walk to that side, coming back in on the other.

## Lanes
- A, T3 Mod: contract, check, guide, saving, sync, Almanac, bring back for a day, `/numbers` creatures, settings rows, tool and CLI, tests.
- B, drawing kit: `tools/scene` (Python): the mock-ups' helpers, export to the JSON above, a preview, the four places as examples.
- C, phone core: reading a scene, light, weather, placing and hit areas (pure, tested against pictures).
- D, phone Home: view, touch, motion, bubble, states, creatures, visits, settings, assistant actions.
- E, device check and 3-minute processor measurements: off, still, each movement setting, by hand; then release.

## Chosen by me (James left them open)
- Bringing an old character back: that morning's new one is drawn as usual and goes in the album. ("?" on the question.)
- Alarm: something that suits the place, shown from the evening before an alarm until it has rung.
- Bottom edge fades into black (`ed-fade`). No seasons, collected gifts are simply gone.
- Until a character with a scene exists, Home stays as today.

## Second opinions
One round on this plan (Neon, 28 Dec). Taken over:
- Padlock wins over asleep behind the same door; on a break the lock shows open. Asleep: first tap wakes, the lock bubble comes on a later tap (half a second
  guard). The bubble names the set length, "Add 1 hour?" while locked; holding the lock stays today's (break, end break, or the Lockdown page).
- Low battery = not charging and at most 10%: lights out and a candle, also with the padlock. Plugged in = bulbs, lights back.
- One bubble at a time: lock question, then speech, then sign. The clock and date are kept clear; speech may hang over the first app.
- Ground places are handed out so creatures, gifts, suitcase and boxes don't cover each other or the doors; taps go to the nearest within reach.
- Decoding and painting off the main thread, kept per state; a minute only repaints the two windows. Weather, notes and Zs are still pictures.
- Switched off = the first picture, still tappable. Nothing of the saved layout is written. Saved layout comes back when Scene is off.
- Calendar: no all-day, free or declined events, gone once it starts; tap = calendar. Alarm within 12 hours, or from 6 pm; tap = clock app.
- Every part, creature and gift is a spoken, focusable item for screen readers.
- First-seen time of a new character is kept; no boxes for one brought back. No valid scene = the last valid room, else today's Home.
- Holding walks across the whole width and settles inside `walk` when let go. Below the scene, holding is today's.
- Optional `sway: ["money", "screen"]`: hanging or growing things that lean in the wind.
Left out: a chooser for close creatures (nearest wins), size pictures per creature (one picture, three sizes, as chosen).

## What James decided
Decided in the quizzes:
- Same height as today, all eight apps stay. One fixed room, one screen wide, nothing slides.
- Clock and date with battery are part of the scene, always in the same place for every character, new design each day, same pixel digits.
- The four widgets are gone as widgets: no boards, no numbers, no loose icons ("Looks like shit", "forget the widgets"). What they said is told by
  things that belong to the place: money empties, screen time runs down, lockdown closes, weather changes.
- Approved look: `scene-tree`, `scene-street`, `scene-camp`, `scene-outback` (all four). How full depends on the place; empty = black.
- Lockdown: the place closes with a padlock and most lights go out (`close-dark`).
- Night: glowing clock digits, lights in the scene turn on.
- Character stays on the ground, walks in front of things. Bubble above its head, a bit bigger (3 px cells), growing with the text.
- One thing moves at a time. Moving by itself follows `assistant.avatarMoves` ("changes per setting"); its value stays Off.
- Taps as today, holds open the part's settings, no dragging while the scene is on. Hold to walk: any empty space in the scene.
- Only the face right layout. A part switched off goes plain in the same place. No scene for a new character: yesterday's room.
- Appointments: only the phone's calendar. Everything ships at once.

### Rounds four to six (mock-up names in brackets)
- Weather changes the whole place (`wx-full`), also heat, wind, thunderstorm without flashing, fog (`ex-*`). It never crosses the clock's numbers.
- Light follows the real time: midday, golden evening, dark night with glowing lights (`tod-real`).
- No building project. Each running update is a little animal of the place (`cr-place`), new with every character. What it does shows its state
  (`cs-state`): carries things = working, naps = waiting, question mark = needs James. Finished: it leaves a gift (acorns for a squirrel) and
  the character celebrates (`gift`). Tap a creature = that update. Tap a gift = the finished update, gift gone; untapped gifts go at midnight.
- Next calendar appointment: a packed suitcase from an hour before (setting), no time shown (`ap-bag`).
- Sleeps inside its home, out of sight, only snoring letters (`rs-hid`). Tap its home = it wakes and comes out; back to sleep after ten quiet minutes (setting).
- Works with its hands at a spot that suits the place, or something else that suits the character (`wk-place`).
- Signs sit in a small bubble, the same bubble its speech uses (`sg-bub`). No name in the scene.
- Money low: only the object shows it (`lw-object`).
- Visits: stand and talk, peek out, bring a present (`vs-*`). Places are where the character would live, none repeated within a month.
- Own switches: weather, day and night, creatures and gifts, visits, money, screen time, lockdown, appointments, signs, hold to walk.

### Round seven
- Tap the thing that locks: a bubble says for how long, a second tap starts it (`lk-ask`). While the character sleeps behind that same door, the first tap wakes it.
- A sun, moon or cloud is always in the sky; tapping it opens the weather page (`sk-sun`).
- A new character is moving in: boxes on the first visit, gone an hour later (`ar-boxes`). Special days decorate the place and dress the character (`pt-all`).
- Album: characters are kept with their places and can be brought back for a day. The first scene goes to a new character, not Millet.

### Round eight
- Music: a radio or the like with notes (`ph-music`). Battery nearly empty: lights out and a candle (`ph-low`). Charging: something to do with electricity, look still open.
- Dark for lockdown always has a padlock, dark for the battery always a candle.
- Every running update gets a creature, all of them are shown (`mn-all`). Creature and gift are bigger for bigger jobs.
- A failed update's creature sits sadly under a red exclamation mark until tapped, and leaves no gift.

### Round nine
- Charging: a string of bulbs shows how full the battery is (`cg-bulbs`). Creatures: one animal per place in three sizes (`sz-same`), gifts in three sizes (`sz-gift`).
- Creatures move by the same animation setting as the character. A new spot each time Home opens, no visible movement needed.
- Walking off one side comes back in on the other. Lines about its place are one more kind of hold line, with the same chance as the rest.

### Round ten
- The bottom fades out, no seasons, collected gifts are gone, the alarm shows in the scene. Wrapped up: build it all at once.

## Progress (Tue 29 Dec 2026, resumed 2:29 am; James: "Unpause all of the threads.")
- Both lanes are rebased on the latest default branches, the Almanac included. T3 Mod part is on main (17532bf628); thread a8d7fa3c installs it on both computers with its own build.
- Other updates share the Mac: one emulator, one Gradle build, few helpers; the experimental Tama build goes first.
- The PC's copy of `t3-mock` still needs `creatures` in `/_numbers` and `POST /assistant/avatar/back`.
- Second opinion done, all 12 findings fixed. All unit tests pass (debug build of 1ef44ace, on master 88546209).
- Emulator script: scratchpad `e.sh` (mock on port 8797, avatars Milo, Toaster, Frog, Koala with places, Almanac folder).

### Words for the morning plan "Draw today's character" (add at its end)
> Then draw the place it lives in, the scene at the top of the phone's Home. Read the rules with `avatars` and one example, `~/jl-tools/tools/scene/places/tree.py` in WSL (the kit is `pixels.py`
> and `scene.py` beside that folder). Pick the place this character would live in, not one `almanac` shows for the last month. Write a Python script like the example, beside today's drawing script,
> with that folder's `tools/scene` on its path: background, clock board, money (full to empty), screen time (fresh to run down), what closes for lockdown, where it sleeps, where it works, music,
> alarm, one animal (working, asleep, sad), gift, bulbs, candle and lights. Run it with an output file and a preview picture, look at the preview once and fix what can't be recognised at that size.
> Save it with `avatar`: the character's `name` and `sceneFile`. If it still can't be saved after two tries, leave it out: the phone keeps yesterday's place.

Token cost, from the first place (Roger's airfield, 9.3 KB script, right at the first preview): about 7k output tokens (script 5k, the rest checks and saving) and about 15k new input tokens (rules, one example, the kit, one preview picture).
