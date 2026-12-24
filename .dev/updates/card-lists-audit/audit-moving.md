# Audit: moving around and page frames

Checkout `/home/james/jl-cardlists` (commit 557b0573). Read from code only; nothing was run, so nothing here is checked on a device. Paths are under `app/src/main/java/app/olauncher/` unless they start with `res/`.

## 1. Places examined

| Place | What happens there | File:line |
|---|---|---|
| Page jumps | A page already open is gone back to, else opened on top | ui/Nav.kt:85 |
| Swipe down / swipe up (all pages) | Down = back, up = parent page | ui/PullDismissLayout.kt:30, :143 |
| Back button | Goes back one page; on Home closes the held app row | MainActivity.kt:110 |
| Home button | Closes sheets and menus, goes Home | MainActivity.kt:225, :382 |
| List page header | Icon and name, no ‹; hold = settings; optional word at top right | ui/ListPageFragment.kt:279 |
| Settings header | ‹, icon, name; or coloured band; hold = back to the real page | ui/SettingsBaseFragment.kt:145, :179 |
| Item page header (place, shop, person, project) | ‹ plain or coloured band; hold = its settings | ui/DetailPageFragment.kt:167 |
| Stat page header | ‹ on a coloured band; hold = stat settings | ui/StatPageFragment.kt:110 |
| Plain ‹ header | Journal, Battery, Supplements, Overview, New update, Day | ui/SettingsFragment.kt:1584 |
| Map top bar | ‹ on a dark bar | ui/MapFragment.kt:162 |
| Item pagers (place, shop, category, person, Massage items, updates, replies) | Swipe sideways to the next one | ui/DetailPagerFragment.kt:59 |
| Stat pages, Day pages, settings pages | Swipe sideways | ui/StatFragment.kt, ui/DayFragment.kt:32, ui/SettingsPagerFragment.kt:52 |
| App page | Single page | res/navigation/nav_graph.xml:111 |
| Folder rows | Tap = page; hint tap = the item the hint is about | ui/ProjectFolders.kt:274, :295 |
| Projects list rows | Same | ui/ProjectListFragment.kt:88 |
| Folder names vs page titles | A list folder's title is the folder's name; no mismatch found | ui/ProjectFolders.kt:219 |
| Show more | Usually a full list page | ui/CardPageFragment.kt:878, :929 |
| Period control | ‹ Week › (tap the word to change) | ui/PeriodNav.kt:81 |
| Trend cards | Week / Month / Year toggle | ui/StatPageFragment.kt:777, ui/StatsHomeFragment.kt:467 |
| Added list, Screenshots | Overlay over the quiz or sheet, list page elsewhere (documented) | ui/t3ui/ScreenshotsPage.kt:109 |
| Full-screen pictures | Reply pictures: system dialog. Quiz/assistant pictures: overlay | ui/t3ui/ReplyMedia.kt:568, ui/AssistantPageFragment.kt:812 |

## 2. Findings (most noticeable first)

### 1. On the lists behind a card's "Show more", swiping up makes the page vanish and come back
- **One side:** lists opened by "Show more" on the screen time apps, music, messages, calls, person chat and money cards have no parent (`ui/DataLists.kt:171-176`). The list page still arms the swipe up (`ui/ListPageFragment.kt:185`, `ui/PullDismissLayout.kt:52-54`, `:146`), so the page slides up, fades, opens nothing and reappears.
- **Other side:** every other list goes to its parent; client, voucher and place lists go back to their item (`ui/MassagePages.kt:970`, `ui/PlaceLists.kt:54`). This is the common case.
- **Deliberate?** The note on `DataLists.Source` says "null pulls up to nothing", but not that it should animate. Looks like a bug.
- **Rule:** swipe up on a "Show more" list goes back to the card it came from.

### 2. "Show more" sometimes opens a full page and sometimes makes the card longer
- **Grows in place:** "Show more" on a shop's and a category's "Purchases" card (`ui/MoneyCards.kt:454`, used at `ui/MoneyPages.kt:43`, `:86`), and on the Money stat's today-spending card (`ui/StatPageMoney.kt:138`).
- **Opens a list page:** Places, Suggested places, visits, purchases at a place, music, calls, messages, apps, Massage client and voucher history (`ui/CardPageFragment.kt:892`, `ui/StatPageSocial.kt:392`, `ui/PlacePageFragment.kt:179`, `:297`). Far more common.
- **Deliberate?** AGENTS.md says "cards never expand"; the code calls the growing kind "old cards not converted yet" (`ui/CardPageFragment.kt:923`). Leftover.
- **Rule:** "Show more" always opens a list page.

### 3. Swiping sideways moves to the next place, shop or person, but not the next app
- **Swipes:** place, shop, category, person, suggested place, Massage items, Meowfia cards, updates, replies (`ui/DetailPagerFragment.kt:82` on; `res/navigation/nav_graph.xml:99`, `:146`).
- **Doesn't:** the app page (`res/navigation/nav_graph.xml:111`, a single page).
- **Deliberate?** No reason visible.
- **Rule:** every item page swipes to its neighbours.

### 4. Charts choose "Week / Month / Year" in two different ways that mean different things
- **‹ Week › control:** tap the word to cycle "Week, Month, Year, All", arrows step back; it chooses how far back you look (last 7, 30, 365 days). Most charts (`ui/PeriodNav.kt:81`; `res/values/strings.xml:430-434`).
- **Three-button toggle "Week Month Year":** on the stat "Trend" card and the Overview trends card it chooses how days are grouped into points (`ui/StatPageFragment.kt:778`, `ui/StatsHomeFragment.kt:467`; `res/values/strings.xml:242-244`, `:723-725`).
- **Deliberate?** Partly, since the meaning differs, but the words are identical.
- **Rule:** keep ‹ › for how far back; give the grouping toggle different words, such as "Weekly / Monthly / Yearly".

### 5. Some charts start on Week, others on Month
- **Week:** Money stat cards (`ui/StatPageMoney.kt:465`, `:486`), social time (`ui/StatPageSocial.kt:270`), messages and calls (`ui/StatPageWeatherPeople.kt:213`), JLauncher "Your use" (`ui/ProjectCardPages.kt:56`), Lockdown cards (`ui/StatPageLockdown.kt:280`, `:340`). One Lockdown card starts on All (`:244`), screen time on Day (`ui/StatPageScreen.kt:286`).
- **Month:** place page (`ui/PlacePageFragment.kt:94`), app page (`ui/AppPageFragment.kt:90`), shop and category cards (`ui/MoneyCards.kt:359`, `:488`, `:511`), Massage Takings (`ui/MassagePages.kt:785`).
- **Deliberate?** Takings by month makes sense; the rest looks page by page. Your own choice is remembered once you change it.
- **Rule:** every chart starts on the same period (Week), or Month where the data is sparse (money).

### 6. Holding a page's title opens its settings on most pages and does nothing on others
- **Works:** lists, stat pages, place/shop/person/project pages, settings, Supplements (`ui/DetailPageFragment.kt:173`, `ui/StatPageFragment.kt:112`, `ui/SupplementsFragment.kt:86`).
- **Nothing:** Battery (`ui/BatteryFragment.kt:47`), Overview (`ui/StatsHomeFragment.kt:267`), Journal (`ui/JournalFragment.kt:109`), a journal entry (`ui/JournalEntryFragment.kt:134`), a Day (`ui/DayPageFragment.kt:71`), New update (`ui/T3NewUpdateFragment.kt:143`), newsletter reader (`ui/NewsletterReaderFragment.kt:180`), Hidden cards (`ui/HiddenFragment.kt:26`, no settings page set).
- **Deliberate?** Probably these have no settings page of their own.
- **Rule:** holding a title always opens the nearest settings for that page.

### 7. Holding the title of a "Show more" list gives different settings depending on the list
- **The thing's settings:** a place's visits and purchases lists open that place's settings (`ui/PlaceLists.kt:55`, `:77`).
- **Only a search switch:** a Massage client's or voucher's history and the card lists open Settings › Lists (`ui/MassagePages.kt:966-979`, `ui/DataLists.kt:403`).
- **Deliberate?** It is the fallback when a list names no settings.
- **Rule:** hold = the settings of the thing the list belongs to.

### 8. Tapping and holding rows inside cards does different things
- **Tap = page, hold = the same page:** Massage appointment rows (`ui/MassagePages.kt:305-306`).
- **Tap = map, hold = page:** place rows on the "Places" card (`ui/StatPageSocial.kt:136-141`).
- **Tap = page, hold = a bottom sheet of choices:** suggested place rows (`ui/StatPageSocial.kt:424-440`).
- **Tap = open the note, hold = start recording:** journal notes on a Day (`ui/DayPageFragment.kt:211-217`).
- **Tap = one thing, hold = the stat page:** Overview insight rows (`ui/StatsHomeFragment.kt:1401-1409`).
- **Deliberate?** Each is coded on purpose, but no shared rule. AGENTS.md says tap = page, hold = button row.
- **Rule:** tap a row in a card = its page; hold = the same button row as lists.

### 9. Three title styles, and only some pages have a ‹ back arrow
- **No ‹:** all list and folder pages and the Settings list (`ui/ListPageFragment.kt:279`, `ui/SettingsBaseFragment.kt:158`).
- **Plain ‹:** Journal, Battery, Supplements, Overview, Day, New update, app page, most settings (`ui/SettingsFragment.kt:1584`).
- **Coloured band with ‹:** stat, place, shop, person, project pages (`ui/DetailPageFragment.kt:178`).
- **Deliberate?** Yes for lists. Plain versus band on item pages is mixed: the app page is plain, the person page coloured (`ui/PersonPageFragment.kt:37`).
- **Rule:** lists have no arrow; every page about one thing has the coloured band.

### 10. A full-screen reply picture isn't closed by the Home button
- **Stays:** reply pictures open in a system dialog (`ui/t3ui/ReplyMedia.kt:568-595`); Home only closes sheets and hold menus (`MainActivity.kt:239-242`, `ui/Sheet.kt:578`) and nothing else dismisses the dialog.
- **Closes:** quiz and assistant pictures are overlays that go when their page goes (`ui/t3ui/ScreenshotsPage.kt:136-137`, `ui/AssistantPageFragment.kt:812`).
- **Deliberate?** No. Read from code, not tried on a device.
- **Rule:** Home closes every full-screen picture.

### 11. The Inbox has "Clear" in its title bar; other list actions are rows at the top
- **Title bar:** "Clear" at the top right of the Inbox (`ui/T3Folders.kt:345-348`), the only list that does this.
- **Pinned rows:** "New update", "Sign in", "Add place", "Add voucher", "Refresh" (`ui/T3Folders.kt:512`, `ui/SuggestedPlaces.kt:66`, `ui/T3StatsPages.kt:186`).
- **Deliberate?** Possibly, to keep a destructive action out of the way.
- **Rule:** actions are pinned rows.

### 12. "Stats" names two unrelated things
- The "Stats" project (your mood and habit stats, `res/values/strings.xml:312`) and T3 › "Stats" (the computers' load and heat, `res/values/strings_t3.xml:18`); Tama's tools also have "Stats" (`res/values/strings_tama_play.xml:18`).
- **Rule:** rename T3's to "Computers".

### 13. The newsletter reader is the one reading page with no swipe up
- It has swipe down only (`ui/NewsletterReaderFragment.kt:189`); its neighbours, subreddit and newsletter settings pages, go up to a parent (`ui/NewsletterSettingsFragment.kt:87`).
- **Deliberate?** Likely, so scrolling past the end of an article doesn't leave it.
- **Rule:** either add it, or note reading pages as the exception.

### 14. "Add" opens a different kind of thing each time
- **Bottom sheet:** add supplement (`ui/SupplementDialog.kt:245`), add subreddit (`ui/ProjectTrees.kt:56-58`), "Add times" (a chain of date, time and notice sheets, `ui/MassagePages.kt:164`).
- **Full page:** "Add voucher" (`ui/MassagePages.kt:44`), "Add place" on a map (`ui/PlaceMapFragment.kt:44`).
- **Deliberate?** Mostly: the map and the voucher form need room.
- **Rule:** one or two fields = sheet; a form or map = page.

## 3. Unsure / left out
- Weekly limit uses a calendar week while other "Week" charts mean the last 7 days (`ui/StatPageMoney.kt:174`); documented as deliberate, left out.
- Hints: rows with a count have no hint tap, rows about one item do. This matches AGENTS.md; no break found in folder trees.
- Projects list title opens the whole Settings list (`ui/ProjectListFragment.kt:34`), Days opens Settings › Lists (`ui/DayListFragment.kt:25`), Places opens Places settings. Probably deliberate.
- The "‹" is read out as "Close" on plain headers and "Back" on band headers (`ui/SettingsFragment.kt:1595`, `ui/DetailPageFragment.kt`); invisible, left out.
- Lockdown, Tama editor, quiz and assistant headers were only partly read; no finding drawn from them.
- Whether finding 1's animation is noticeable enough on the phone needs a device check.
