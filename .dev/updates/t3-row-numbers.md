# Usage and Stats ready when the T3 page opens

James, 24 Dec: the two numbers must already be current when the T3 page opens (checked before it opens), with little lag and battery.

## Findings
- Usage's row was only read by the Usage pages. After its 5-hour limit's reset time passed, the kept number was hidden, so the row went blank.
- Stats' row came from the full Stats read (PowerShell on the PC, the Mac asked), started whenever the T3 page was built, also as a neighbour.
- A folder page dropped a "data changed" that arrived while it was reading, so a new number could be missed.
- The Stats page opened from the T3 folder never updated by itself: `DataLists.Source.live` wasn't passed through the folder source.

## Decisions
- T3 Mod: `GET /numbers?maxAge=<seconds>` answers `{usage, stats}`. Stats come from the last measurement the server took (the Watchdog measures each machine every 5 min) and are measured again only when older than maxAge; the linked machine is asked the same way (`/stats?maxAge=`). Usage is what the server keeps; the main provider is checked again only when older than maxAge, waiting at most 6 s.
- Phone: `ui/T3RowNumbers.kt`. When Home is shown (this includes unlocking onto Home), if the last read is older than the setting: one request, off the main thread. The same check when the T3 page is on screen, then again each time the numbers get that old while it stays open. No alarm, no wake-up, nothing with the screen off or in another app.
- Setting `t3p.rowMinutes`, 5 min, 0 = off; at least 15 min in battery saver. Assistant action: the settings registry.
- A failed read waits the full time on Home; opening the T3 page tries again at once, then every minute while it is open.
- The last known number always stays (offline, past a reset, nothing measured).
- Folder pages change values in place; they redraw only when rows differ, never during a drag or an open hold row.
- The full Stats read runs from the T3 page only when the Stats page has nothing kept yet.

## Order
T3 Mod installed on the PC first (older servers answer 404: the phone keeps its last numbers), then the phone build.

## Tasks
- [ ] server, phone, unit tests (main thread)
- [ ] Neon: opinion on this plan and wording of the setting
- [ ] Mac agent: unit tests, builds, before/after on the emulator, phone build to Drive
- [ ] publish to the phone
