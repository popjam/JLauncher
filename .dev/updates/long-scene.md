# Character's long scene on Home

Asked 28 Dec 2026. James: "Yeah sure. Must be optional tho." Orchestrator: thread 092504dd (Mac). Lanes `lane/long-scene` in
JLauncher and t3-mod. Mock-ups (read only): Drive `My Drive/Personal Assistant/2026-12-28 Visitors, weather and extras`.

## Decisions
- One switch, `home.scene` (on in the finished build). Off = today's code path untouched: bubble, sky, glass, name, badge.
- The scene replaces the round face in the layouts Face right and Face middle while the face is in a top zone and an avatar has
  drawings. Classic, the lower zones and the plain face stay as today.
- Cell = 2 px on the Jelly Star (1.333 dp, whole pixels), so the character is 48 px. The face's size doesn't change it.
- The scene takes the free width beside the clock (about 116 cells) and up to 93 cells of height; when the header is short of room it
  loses rows at the top, never its scale. Black behind it.
- No name under it (mock-ups had none); `home.sceneName` brings it back, off.
- Under the ground a black strip of about 16 dp plus the gap to the next row also counts for walking by hand.

## Scene data (saved with the avatar, `scene`)
`{width, colors, ground, props, spots, extras?, lights?, building?}`
- `width` 160-360 cells. `colors` up to 62, letters as in a drawing.
- `ground`: 3-8 rows, 4-48 wide, repeated along the whole width; its first row is what it stands on.
- `props`: up to 14 `{x, up?, rows, front?}`; x = left cell, `up` = cells above the ground; at most 64 wide, 80 high; `front` = before the character.
- `spots` `{rest, work}`: the character's middle. `extras` `{appointment, building, jar}`: the middle of each, else free places are worked out.
- `lights`: letters that keep their colour at night. `building`: one drawing (up to 40x56) of the finished thing.
- `sceneProblem` checks it, `sceneGuide` tells the assistant the rules. Without a scene: a plain ground drawn by the phone.

## Behaviour
- Signs over its head: question mark (orange, only here) first, then failed job (red "!"), then envelopes: 1-3 drawn, 4 or more = one
  envelope and a large number beside it (white on dark blue, 7 cells high, "9+"). Hidden while the speech bubble is open.
  Failed = an unread stopped job in the inbox. During a T3 lock only what gets through the lock.
- Mood: bedtime, battery-low, usage-low -> rest; thinking -> work; others where it stands. It moves there when the mood changes, by
  walking when Home is on screen, else it is there next time.
- `assistant.avatarMoves` and `avatarEverySeconds` keep their meaning, the walk replaces the plain drawing's animation; a special mood
  plays its own animation in place instead of walking. Same rules for battery saver, touch and focus (`AvatarMotion`).
- By hand: hold beside the character (left of it = left) from 220 ms until the finger lifts. A tap or swipe there goes to Home as if
  the scene weren't there. On the character: today's tap, hold and drag.
- Appointment sign: next Massage appointment, and with `home.sceneCalendar` (off, asks for calendar access) the phone's calendar, within
  `home.sceneAppointmentHours` (12). Only the time is drawn; nothing is logged or sent.
- Building: the finished drawing appears from the ground up with the percent of the update nearest to done (T3 Mod `/numbers`, no new
  request); the rest is a dim outline, so an early start can be seen. Finished in the last hours = whole.
- Edge hint: a small dark tab with an arrow and a clock or a tick, when the appointment is under 2 hours away or the building is done, off screen.
- Weather from `Skies.now`: night dims all but `lights`; rain = wet ground, puddles, still drops; wind bends tall props, leaves; heat = big
  sun with rays pinned in the corner, bleached warm ground, wavering lower props; high UV = the sun without the haze; snow and frost =
  white on the ground and prop tops; fog = pale bands. Still pictures: nothing is redrawn for weather.
- Visitors: Almanac's kept characters (`AlmanacStore`), about every `home.sceneVisitDays` (7) days, on arriving at Home. Not in lockdown, a T3
  lock, bedtime, battery saver, with a sign waiting or the bubble open. Walk in, hello, leave (about 10 s).
- Coin jar (last): `Spending.thisWeek`, how much is left of the week's limit. No figure is drawn.

## Settings (phone, page Avatar, group "Scene"; T3 Mod rows of kind phone; assistant through `settings` and `drawing scene ...`)
home.scene, sceneSigns, sceneWeather, sceneWalk, sceneHints, sceneAppointment, sceneAppointmentHours, sceneCalendar, sceneBuilding,
sceneVisitors, sceneVisitDays, sceneJar, sceneName. All on but sceneCalendar and sceneName.

## Cost
The scene is one small bitmap, made again only when something in it changes. A step moves it and draws the character: ten steps a
second, own view only. No timers while it stands still. Measured on the emulator over 3 minutes: off, still, each movement, by hand,
against today's 0.4-0.6 s / 0.8 s / 6.4 s.

## Tasks
- [ ] T3 Mod: scene contract, check, guide, tool, CLI (save, check, picture), `/numbers` building, Avatar rows, tests, AGENTS.md
- [ ] Phone: scene model, painter, motion, touch, signs, weather, extras, visitors, settings, actions, tests
- [ ] Millet's scene, saved on the PC after the T3 Mod install
- [ ] Neon: text pass; second opinions on spec, then on diff and pictures
- [ ] Emulator normal and small, measurements, release

## Other threads
Almanac (5f21fc58) lands first; its store is the visitors' only source. Sounds (11d6f04e), floating update button (e9616583, only adds a
`floating` view to HomeTop), chat cards (d22c8857) touch neighbouring files: rebase on each.

## Second opinions

## New direction (James, 28 Dec 2026): the whole top of Home is the scene
This replaces every conflicting point above. Building is paused until he picks Wrap up.
Mock-ups: Drive `My Drive/Personal Assistant/2026-12-28 Whole top scene mock-ups/` (scripts in `script/`).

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

Still open (skipped): the name, how weather passes the clock, the building project, how an appointment shows without numbers.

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
