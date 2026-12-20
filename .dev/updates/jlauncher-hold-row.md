# Hold menus as Home's icon row (goosepipe slug `jlauncher-hold-row`)

Size: moderate. Orchestrator: this thread (PC, Opus 5.5). Builds and the emulator run on the Mac (T3 Mod Machines: heavy = Mac).

## Decisions (quiz, 2026-12-20)
- Scope: only the hold menu of **list page rows** changes (everything that goes through `HoldList`'s menu card today:
  Stats, Places, People, Shops, Categories, Days, Projects, project folders (Massage, Newsletter, Goosepipe), T3 lists
  (Inbox, Old mail, waiting messages, Updates), Settings lists, Tama lists). Pickers, cards opened from buttons, tick
  lists, pictures in replies and the Personal Assistant sheet keep the `Sheet` card.
- Look: exactly like Home's held-app row (`home_app_menu.xml`): white line icons with a small word under each, on
  `primaryShadeDarkColor`, placed over the held row (the held row goes invisible), backdrop behind, same opening as Home.
- No title line (the old card's name + "about" line is dropped).
- More buttons than fit across the screen (~56 dp each): one line that scrolls sideways, the last cell cut at the edge.
- Delete keeps its existing warning card (whatever `run()` does today stays).
- Closes on: tap anywhere else, Back, holding another row (the row moves to that row). Scrolling does not close it.
- Held row near the bottom: the list scrolls up so the row shows.
- Select is a button in the row (as today, last before delete-like buttons); select mode and its bar stay as they are.
- Hold and let go opens the row; hold and move drags the row (unchanged `HoldToDrag`).
- Refused buttons: faded (alpha 0.4), tap does nothing. Applies to Home and the app list too (their refused taps
  currently show a message; now silent).
- Button order:
  - Hold a button in the row and drag it sideways to rearrange; saved at once. Settings › Lists gets a "Reset button order" row.
  - Each list has its own order (keyed per list), except **Home's row and the full app list's row share one order**.
  - Starting order is Home's: Lock, Replace, Open, Rename/Edit, Remove, Hide/Unhide, Info, the list's own buttons
    (in the order the code gives them), Settings, Select, then Delete/Uninstall last.
  - The app list's Close button goes (Back and tapping elsewhere close it). Its Delete reads Uninstall, like Home.
  - The T3 arrow grid keeps its own separate order.
- Icons and short words: as in `jlauncher-hold-row-mockups/buttons.png` (approved). Short words replace long labels
  in the row only (e.g. "Change minimum notice for this and later weeks" → "Later notice", "Remove this and later
  weeks" → "Remove later", "Open Coles" → "Open", "It's a subscription" → "Subscription", "Not a subscription" →
  "Not one", "Change how often" → "How often", "Snooze 1h" → "Snooze", "Stop update" → "Stop", "Back to Inbox" →
  "To Inbox", "Copy reply" → "Copy", "Switch machine" → "Switch", "Move to folder" → "Move", "Delete client" → "Delete").
- Reference: `jlauncher-hold-row-mockups/home-row-reference.jpg` (Home's row) and `buttons.png`.

## Plan
1. `HoldList.Action` gains `icon` (drawable), `id` (stable, for the order) and `enabled`; `DataLists` actions pass them.
2. New `ui/HoldRow.kt`: builds the row (Home's look; scrolls sideways when crowded), shows it over the held row with a
   backdrop (tap closes; a long press on the backdrop over another list row opens that row's menu), Back closes,
   scrolls the list when near the bottom, hold-drag of a cell reorders and saves via `t3/HoldOrder` under the list's key.
3. `HoldList.showMenu` uses `HoldRow` instead of `Sheet`.
4. Home (`HomeFragment.showHomeAppRow`) and the app list (`AppDrawerAdapter`) apply the shared "apps" order and get the
   same hold-drag rearranging; the app list loses Close; refused taps become silent.
5. Settings: "Reset button order" row (next to T3's Reset menu order).
6. Icons: vector drawables in Home's style (24 dp, white line) for each new button.
7. Unit tests for the pure order rules (default ranking, per-list keys). `whats_new.md` entry. AGENTS.md "Standard UI"
   line about the hold menu.

## Tasks
- t1 Row + list pages + order + Home/app list + reset + icons (orchestrator). Build/test on the Mac emulator (delegate).

## Progress
- 2026-12-20: built (c17ebe21, uncompiled); Neon review applied: HoldList on card pages (purchases, hidden cards, supplements, lockdown) keeps the card (row only when the host is a ListPageFragment or SettingsBaseFragment); cells 52 dp so 6 fit at 320 dp; reset row moved to Settings › Lists; full label as content description. Mac delegate building and testing.
- 2026-12-20: quiz done, spec written.
