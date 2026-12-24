# Notes from `base` and `lock`

## For `merge`
- Turn it on: `READY = true` in `helper/Lists.kt`. Then `Lists.on` is always true: the trial switch and `ListsTestReceiver`'s `on` can go
  (keep `style` and `unlock` for testing).
- What's new lines:
  - Pages with cards are now lists: one number a row, tap for its chart or calendar. Settings › Cards › Pages brings the cards back.
  - Hold any row and press Lock to lock its page, for the same time as an app. Press again for longer.
  - Settings: choices change with a tap or open under their row, numbers are typed in the row, and colours are sixteen dots plus any colour.
- AGENTS.md, Standard UI: list pages, row pages, chart parts and the settings controls (short version of `.dev/lists/API.md`), plus:
  - Lock on every row: `ui/RowGate.kt` is the one gate, `helper/RowLocks.kt` the rules (tested) and store (`row_locks`, not in the backup). Same length as
    apps, adds up, no early unlock. Never on Settings, Lockdown, Massage, what's inside them or what leads to them (Projects, JLauncher). Requests always open.
    A T3 page already open keeps its own grace minute. `Nav.open` asks it; a direct `navigate` must ask it itself.
  - Assistant: `lists lock <list> <row> [minutes]`, no undo, no unlock action.
  - The phone-only list: the Personal Assistant chat's own lock (only by James).
- `Settings › Cards` still has the card look's settings; hide them while Pages is Lists if the settings lane hasn't.

## Decided here
- The chart shows calendar weeks, months and years, as in the pictures, not the last 7 days.
- The Pages switch covers pages that had cards. Settings always use the new rows once the update is on.
- A row lock from the assistant is done at once on James's request, like hiding a row: it only makes things stricter. 5 minutes to 24 hours.
- The assistant can lock rows it can name in a list; a folder row that opens a page of its own (T3 › New update) is locked on the phone.
- The T3 folder and the Inbox still open while a request waits, even when locked. The T3 folder then shows everything in it.
- A choice opened under its row stays open after a pick, until its row or another one is tapped.
- Tapping another row while typing a number saves the number first; when that redraws the page, the other row needs a second tap.
- A page's title on settings has no ‹ and no coloured band, like other lists.
- Section labels in settings are still drawn when a page has them ("Blocked", "Not blocked"); the settings lane removes the ones it doesn't need.

## Not checked
- No emulator in this step: built, unit tests and Python tests only. For the device agent: number typing with the keyboard (Done, Back, tap beside), the slider
  and wheel inside the settings pager, chart taps and holds, a lock starting while its page is open, and all of it at 480x854.
