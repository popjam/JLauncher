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

Behaviours (keep them on every page):
- Swipe down from the top = back. Home button = Home (it also closes open sheets, except the check-in).
- Swipe left/right = next/previous thing (list pages in the carousel, sibling card pages in their pager, settings
  category pages). Opened by a
  swipe on Home, the lists run away from Home and swiping back past the first list returns Home.
- Tap a row = its page. Hold a row = its options sheet. Hold-drag = reorder (rows and cards).
- Hold a data point (a day, a stat, a place, a shop...) = its own page.
- Hold the header (card page band / list page title) = that page's settings page.
- Swipe up from the bottom (pull past the end once the page rests there) = the page's parent list.
- Pages declare `parentRoute` and `settingsRoute` (`NavRoute`s made by `Routes` in `ui/Nav.kt`) instead of wiring
  gestures themselves.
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
