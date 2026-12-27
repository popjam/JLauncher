# Pictures on finished updates

James, 27 Dec 2026: "Can you make sure finished updates get images? It's hard to get context when forgetting about them. If it's not obvious
you can circle the changed part in red or something." Moderate. Orchestrator: thread "Pictures on finished updates" on the Mac.

## Today
- The summary page draws a reply's pictures after the short text already, each up to full width and 62% of the screen tall, before the
  "Needs you" part and Show full. One phone screenshot pushes the question off a 480x854 screen.
- A follow-up reply without pictures ("installed, all done") hides the ones the reply before it had.
- An update's own page has no pictures. Nothing helps agents circle a part.

## Result
1. **Summary page, short view**: text, the question or Needs you, then one row of pictures with the same height (all of them, scrolls sideways when they
   don't fit), then files, then Show full. Tap = the full screen viewer, hold = the usual options. Show full keeps pictures where the reply puts them;
   ones the text doesn't place use the row too. Same row for lists and old cards.
2. **Row height**: phone setting `t3p.pictureHeight`, percent of the screen's height, 35 by default, 0 = no row (Show full still has them).
3. **Earlier pictures** (T3 Mod): a finished or stopped item whose reply shows no picture, GIF or video carries `earlier {turnId, media}`: the newest
   earlier reply of the same update that has some whose files still exist. Same update = the thread has an entry in Updates and the reply
   came after the entry began. The found run is remembered for Old mail, which outlives the entry. Pictures only, no files.
   The phone asks `/media` with that reply's own `turnId`, so `/media` and its checks don't change. A phone or peer without the field shows what it did.
   Setting `earlierPictures` (T3 Mod's catalogue, Inbox), on by default.
4. **Update's own page**: a finished update's page shows the same row under the progress bar. `GET /updates/pictures?env=&thread=` gives
   `{turnId, media}` of its newest reply with pictures (link route `updates/pictures` for another machine), read only when that page is shown; 404 = no row.
5. **Circle tool**: `My Drive/Agents/tools/circle.mjs` (plain Node, no installs, PNG): `node circle.mjs <in.png> <out.png> <left> <top> <width>
   <height>` in percent of the picture, repeatable, draws a rounded outline just outside the box. Colour from the T3 setting
   `circleColor` (red). The global rule names it.
6. Assistant: both settings come through the registries; nothing else to do by hand.

## Checks
Unit tests both repos; T3 Mod on a scratch home; Mac emulator with t3-mock at normal and 480x854: one, two and five pictures, a wide one, earlier ones, a missing
file, question reachable, swiping the row doesn't change page, tap and back, update page.

## Progress
