# Newsletter stories and the side button over JLauncher's pages

Owner: the Mac thread "e9d1ab65" (one thread, no lanes). Base: origin/master.

## What was wrong
1. The newsletter's contents file (toc.ncx) looked a story up by title and link, so a story that is also in r/popular pointed at popular's page.
   The story lists come from the JSON beside the issue, which has the right page. The reader builds its pages from toc.ncx, didn't find the page and showed the contents.
2. `MainActivity.onUserLeaveHint` closes the open page whenever anything is started over JLauncher, the side button's own see-through window included.
   Because of that a page was never under the box, so `SightRules` only ever allowed a picture of a bare Home.

## Decisions
- Reader: `Epub.book` puts entries that repeat an earlier page right by the spine. Only when the contents and the spine (without the intro pages) have the same number
  of pages and every other entry already agrees. The number and order of pages stay the same, so read marks and positions (kept by index) stay valid.
  Checked against every issue on Drive: the entries line up and only their paths are wrong.
- A story that still can't be found: a toast "Can't find this story" and back to the list, never the contents.
- The generator writes each subreddit's own pages (Reddit-Newsletter `epub-nav.js`, tested). The PC's copy makes the issues, so it is pulled there.
- Side button: on leaving a page MainActivity looks at its own tasks (`appTasks`): when the top of one is the box (or the voice note), the page stays.
  Everything else (Home, another app, screen) goes the old way at the old moment. If the look fails, the old way too.
  A recording in the page's own box ends into its draft first, as when leaving, so the side button's recording can start.
- Attaching from the box (file picker, camera) keeps the page too (`FilePicking.active`).
- Automatic picture: every page except those listed in `PrivatePages`: lockdown's pages and settings, hidden apps, request and quiz pages, and any page
  showing a password box, a request or an assistant card, or with a popup open. Unsure = no picture.
  The assistant asking for a picture by itself (`T3Screen`) stays refused on every page but a bare Home.

## Tasks
- [ ] Generator fix, on the PC too
- [ ] Reader
- [ ] Side button and picture
- [ ] Emulator: story from worldnews in the 29 Dec issue, box over a story (back, beside, send), picture there, no picture on private pages, Home, another app
- [ ] Phone build published
