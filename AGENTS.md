# JLauncher

## Releasing builds
After every change, build the phone build (`./gradlew assembleFast`) and copy
`app/build/outputs/apk/fast/app-fast.apk` to `JLauncher/JLauncher-debug.apk` in
Google Drive (My Drive), replacing the old one. I install builds on my phone from there.

- The `fast` build is the debug app (same package and key, so it installs over it and keeps
  its data) but optimised and not debuggable, so it runs much faster. Use `assembleDebug` for
  the emulator when you need `run-as` to load test data.
- Windows PC: `G:\My Drive\JLauncher\JLauncher-debug.apk`. WSL can't see `G:`, so copy
  with PowerShell.
- Make sure the APK was built after the last source edit.
- Say in your reply that the new build is on Drive.

## Tests
Unit tests for the logic that doesn't need a phone (reading purchases, the weekly limit's
carry-over, work days, Compare's grouping, finding places from locations, lockdown's schedules, timers, limits and stages) live in `app/src/test`. Run them with
`./gradlew testDebugUnitTest` before releasing a build.

## Standard UI
Every page is one of two building blocks; build new pages from them, not by hand.
- **List page**: `ui/ListPageFragment` (the Stats list, `StatListFragment`, is one). Title header with the list's pixel
  icon, rows from `StatListFragment.statRow` (pixel icon, name, value on the right), `HoldList` for hold-drag reorder,
  the hold menu (Hide, Delete, Select) and select mode; order and hidden rows in `Arrangement` (`arrangeName`). The
  list pages sit side by side in `ListCarouselFragment` (nav id `statListFragment`); register one in `ui/ListPages.kt`.
- **Card page**: `ui/CardPageFragment` (stat pages; `DetailPageFragment` pages: place, shop, category, project, app,
  person):
  coloured band header, bubble cards (`Card`), hold-drag a card's title to move or hide it.
- **Settings page**: `ui/SettingsBaseFragment` (categories and one thing's settings, side by side in
  `SettingsPagerFragment`, the nav graph's `settingsFragment`).

Behaviours (keep them on every page):
- Swipe down from the top = back. Home button = Home (it also closes open sheets, except the check-in).
- Swipe left/right = next/previous thing, always a `ViewPager2` of the siblings (list carousel, card page pagers,
  settings categories, one thing's settings pages): the page follows the finger and the neighbour shows. The pages
  either side are built ahead (`offscreenPageLimit = 1`; draw on start, not on resume; slow reads off the main thread,
  e.g. `ListPageFragment.loadsOffMain` + `load`), so nothing pops in. A pager built in code gets
  `id = R.id.siblingPager` so its pages are reused coming back. Opened by a swipe on Home, the lists run away from
  Home and swiping back past the first list returns Home.
- Tap a row = its page. Hold a row = its options sheet. Hold-drag = reorder (rows and cards).
- Hold a data point (a day, a stat, a place, a shop...) = its own page.
- Hold the header (card page band / list page title) = the settings page of exactly that thing (this place, this
  stat), not its parent's; hold that settings page's header = back to the thing's page (popped if it's underneath).
  A thing's own settings live in Settings, not as cards on its page. Pairs are wired in `ui/SettingsLinks.kt`.
- Swipe up from the bottom = the page's parent, the mirror of swipe down: the gesture that scrolls to the end carries
  straight on into the pull, same distance, flings count (but not a flick that only just reached the end). No label,
  only motion. Every page has a parent (Home when nothing else fits; card pages → their list, day pages → the Days list,
  settings → their category / the Settings list).
- Pages declare `parentRoute`, `settingsRoute` and, for settings pages, `pageRoute` (`NavRoute`s made by `Routes` in
  `ui/Nav.kt`) instead of wiring gestures themselves; `PullDismissLayout` does the pulls.
- Every jump goes through `Nav.open` (`openPage`, `openStat` and `openDay` use it). Rule: if the page asked for (same
  destination + same key: which place, which stat, which list) is on the back stack, go back to it; else push it. So
  swipe-up to a parent list directly below is the same as Back; a list not on the stack is pushed, and swiping down from
  it returns to the card page. Loops (place → shop → place) never pile up. Pure rule: `helper/NavStack.kt` (tested).
- Every popup is a `ui/Sheet` (bottom card with the mascot; tap outside or Back closes it; `setCancelable(false)` only
  for things that must be finished). Its API is like `AlertDialog.Builder`, plus `Sheet.confirmDelete`,
  `Sheet.pickTime`, `Sheet.pickDate` (wheel pickers). Don't add `AppDialog`, `AlertDialog`, `PopupWindow`, `PopupMenu`
  or system pickers. Toasts and the undo bar are not popups.
- The mascot (`ui/Mascot.kt`, drawn by `PixelFaceView`): `RESTRICTIVE` (red: lockdown blocks, limits, refusals),
  `WARNING` (amber: warnings, deletes), `SETTINGS` (grey: setting explanations and pickers), `QUESTION` (white: plain
  choices; the default), `SUCCESS` (accent: done, the tutorial), `CHECK_IN` (the face chosen in the check-in).
- Cards keep their size when their toggles change (held at the tallest state; shorter states fill the space). Card
  look (title style and size, toggle style) comes from Settings › Cards through `Card`/`CardControls`; no page draws
  its own titles or toggles. Buttons on cards are the standard card button: filled in the page's colour (outlined for
  secondary actions), never text-like rows.
- "Show more" opens a list page with all the data (a data list page keyed for `Nav.open`); cards never expand.
- Maps show places as translucent bubbles; hold a bubble = that place's page.
