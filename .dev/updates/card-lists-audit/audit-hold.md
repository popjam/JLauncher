# Audit: holding things

Checkout `jl-cardlists`. Code reading only: nothing was run or changed. Paths are under `app/src/main/java/app/olauncher/`.

## The looks in use

| Look | Where | Code |
|---|---|---|
| A. Button row laid over the held row (icon over a short word) | list pages and settings pages | `ui/HoldList.kt:163-181` |
| B. Bottom sheet listing the same choices | the same `HoldList` on card pages | `ui/HoldList.kt:183-188` |
| C. Home's own button row | a held Home app | `ui/HomeFragment.kt:345-417`, `res/layout/home_app_menu.xml` |
| D. App list's own button row | a held app in the long app list | `ui/AppDrawerAdapter.kt:402-497`, `res/layout/adapter_app_drawer_menu.xml` |
| E. Three-across grid of circles | T3 send arrow | `ui/t3ui/HoldMenu.kt` |
| F. Tile grid in a sheet | a held quiz question | `ui/t3quiz/QuizSheets.kt:89-125` |
| G. One-off sheets | reply pictures, suggested places, waiting chat message | see table 1 |

Button rows (A) sort themselves: Lock, Replace, Open, Rename/Edit, Remove, Icon/Hide/Unhide, Info, the page's own actions, Settings, Select, Delete/Uninstall (`helper/HoldRowOrder.kt:9-14`). Sheets (B) keep the order written in the code. Buttons with no listed icon get a plain dot (`ui/HoldRow.kt:91`). Button rows and the grid can be dragged into another order; each has its own reset.

## 1. Every place examined

### Matrix: list x options (in the order shown)

Drag = hold and move to reorder the list. Select = a "Select" choice that ticks several rows.

| Place | Options on hold | Look | Drag | Select (bar word) | File:line |
|---|---|---|---|---|---|
| Home app | Lock, Replace, Rename, Remove, Icon, Info, Uninstall | C | move, "Remove from home" zone | no | `ui/HomeFragment.kt:345-417` |
| App list app | Lock, Rename, Hide, Icon, Info, Uninstall (Show, Link, Delete variants) | D | no | no | `ui/AppDrawerAdapter.kt:381-497` |
| Stats: own stat | Remove, Hide, Settings, Select | A | yes | yes (Remove = deletes) | `ui/StatListFragment.kt:43-46,164-186` |
| Stats: built-in stat | Hide, Settings | A | yes | no | `ui/StatListFragment.kt:164-186` |
| Stats: Supplements row | Hide, Settings | A | yes | no | `ui/StatListFragment.kt:172-173` |
| Stats: Day, Journal, Battery, Lists rows | nothing | | | | `ui/StatListFragment.kt:142-158` |
| Shops | Hide, Merge, Select | A | yes | yes (Hide) | `ui/MoneyListFragments.kt:25-45` |
| Categories | Hide, Select | A | yes | yes (Hide) | `ui/MoneyListFragments.kt:67-85` |
| People | Hide, Select | A | yes | yes (Hide) | `ui/PeopleListFragment.kt:26-46` |
| Projects | Hide, Select | A | yes | yes (Hide) | `ui/ProjectListFragment.kt:68-90` |
| Places | Hide, Select, Delete | A | yes | yes (Hide) | `ui/PlaceListFragment.kt:35-64` |
| Project folder rows | own actions, Hide, Select | A | yes | yes (Hide) | `ui/DataLists.kt:435-438,673-677` |
| Days (with a note) | Open journal (dot icon) | A | no | no | `ui/DayListFragment.kt:45-46,77-79` |
| Days (no note) | nothing | | | | same |
| Newsletter issues | Delete | A | no | no | `ui/NewsletterIssueList.kt:46-49` |
| Newsletter subreddits | opens its settings sheet | G | some lists | no | `ui/NewsletterSubredditsFragment.kt:71,132-146`, `ui/ProjectTrees.kt:70-72` |
| Suggested places (list) | Clear | A | no | no | `ui/SuggestedPlaces.kt:72-75` |
| Suggested place (row on a card) | Make a place, Clear | G | no | no | `ui/StatPageSocial.kt:412-434` |
| Massage appointments (list) | nothing | | no | no | `ui/MassagePages.kt:879-895` |
| Massage free times (signed in) | Remove, New booking, Notice, Later notice, Remove later | A | no | no | `ui/MassagePages.kt:917-925` |
| Massage clients (signed in) | Delete | A | no | no | `ui/MassagePages.kt:942-945` |
| Massage vouchers | nothing | | no | no | `ui/MassagePages.kt:955-964` |
| T3 inbox card | Snooze (several lengths) or Unsnooze; Decline, Clear or Stop update; Cancel | A | no | no | `ui/T3Folders.kt:216-258` |
| T3 closed quiz | Remove | A | no | no | `ui/T3Folders.kt:260-280` |
| T3 waiting/not sent | Send again, Reply, Cancel, Switch | A | no | no | `ui/T3Queue.kt:47-71` |
| T3 old mail | Remove, To Inbox, Copy | A | no | no | `ui/T3Folders.kt:411-433` |
| T3 Added list | Remove, View | A | no | no | `ui/T3Compose.kt:453-461` |
| T3 Skills | nothing (drag only) | | yes | no | `ui/T3Compose.kt:466-473` |
| T3 ordered settings lists | Remove (not every list) | A | yes | no | `ui/T3SettingsPages.kt:256-258` |
| Tama sprites/clips | Rename, Duplicate, Move, Revert, Delete | A | no | no | `ui/TamaEditor.kt:207-232` |
| Tama sounds | Rename, Duplicate, Revert, Delete | A | no | no | same |
| Tama changes | Delete or Revert | A | no | no | same |
| Tama saves | Rename, Load, Delete | A (tap: sheet) | no | no | `ui/TamaToolPages.kt:465-483` |
| Tama stats and log | nothing | | no | no | `ui/TamaToolPages.kt:399,658` |
| Tama experiments / tools | About / own actions, Hide | A | tools: yes | tools: yes | `ui/TamaToolPages.kt:707`, `ui/TamaToolsFragment.kt:144-147` |
| Sprite layers | Rename, Delete | B | yes | no | `ui/TamaSpriteEditorFragment.kt:844,869-871` |
| Settings row | an explanation | sheet | no | no | `ui/SettingsList.kt:186,268-286` |
| Settings: Home parts, Lists order | nothing | | yes | no | `ui/HomeSettingsPage.kt:119-134`, `ui/SettingsFragment.kt:1303-1343` |
| Settings: Hidden apps | Open, Unhide, Select | A (tap too) | no | yes (Unhide) | `ui/SettingsFragment.kt:910,950-952` |
| Lockdown schedules, triggers, break-off times | Edit, Remove, Select | A (tap too) | no | yes | `ui/LockdownBaseFragment.kt:492-493,631-632,876-879` |
| Lockdown places | Remove, Select | A (tap too) | no | yes | `ui/LockdownBaseFragment.kt:508` |
| Lockdown limits | Edit, Remove, Select | A (tap too) | no | yes | `ui/LockdownPageFragment.kt:73,484-491` |
| Lockdown block buttons | turns "hardcore" on or off | toggle | no | no | `ui/BlockRow.kt:88-94` |
| Supplements "Taking" | Edit, Remove, Select | B | no | yes | `ui/SupplementsFragment.kt:66,234-237` |
| Money purchases | Open shop, Open category, essential choices, subscription choice, Delete | B (tap too) | no | no | `ui/MoneyCards.kt:111-140` |
| Subscriptions | Not a subscription, Change how often | B | no | no | `ui/StatPageMoney.kt:277-279` |
| Hidden cards | Restore | B (tap too) | no | no | `ui/HiddenFragment.kt:33,58-59` |
| Quick sheet project list | nothing (drag only) | | yes | no | `ui/QuickSheetFragment.kt:878` |

### Other things that can be held

| Place | What happens | File:line |
|---|---|---|
| Home empty space | Settings | `ui/HomeFragment.kt:2190-2198` |
| Home clock, date, screen time | pick which app it opens | `ui/HomeFragment.kt:291-316,1711-1720` |
| Home mood face | Mood stat page | same |
| Home "set default" hint | hides the hint | same |
| Home weather, money widgets | nothing (drag only) | `ui/HomeFragment.kt:1718` |
| Home lockdown widget | starts or ends a break; longer hold opens Lockdown | `ui/HomeFragment.kt:649-680` |
| Home assistant face | Home screen settings | `ui/HomeDrawing.kt:48` |
| Card title | nothing (drag moves it, "Hide" zone) | `ui/CardPageFragment.kt:667,173` |
| Chart bar or day | a day, stat, app, place, shop or person page; some bars nothing | `ui/CardPageFragment.kt:692`, `ui/StatPageScreen.kt:303` |
| Map bubble | place page | `ui/JMap.kt:216-231` |
| Overview rows and chips | stat page; day note starts recording | `ui/StatsHomeFragment.kt:400-403,1402-1461,1619-1622` |
| Journal page: today, past entries | day page | `ui/JournalFragment.kt:217-223,316` |
| Day page: note / stat row | records a voice note / stat page | `ui/DayPageFragment.kt:215-218,278-281` |
| Money headline | "add entry" sheet | `ui/StatPageMoney.kt:116-119` |
| Social card people and place rows | place page | `ui/StatPageSocial.kt:75-84,110-142` |
| Page header | usually that thing's settings | `ui/ListPageFragment.kt:322-329` and others |
| Assistant chat message | copies the whole text at once | `ui/AssistantPageFragment.kt:1120-1124` |
| Assistant waiting message | a cancel question | `ui/AssistantPageFragment.kt:1128-1151` |
| Reply picture or file | Save to phone, Share, Copy, Ask about it (sheet) | `ui/t3ui/ReplyMedia.kt:195-208` |
| Screenshots picker | full screen | `ui/t3ui/ScreenshotsPage.kt:265-269` |
| Quiz option | draw on its picture; without a picture, nothing | `ui/t3quiz/QuizPages.kt:187-194` |
| Quiz question | tile grid: the options, Own answer, You decide, Skip, Shuffle and more | `ui/t3quiz/QuizPages.kt:410-414`, `QuizSheets.kt:89-125` |
| Send arrow | grid: reply page, New update, quick sheet, Assistant, quiz, each with its own set | `ui/T3Pages.kt:609-650`, `ui/T3NewUpdateFragment.kt:234-265`, `ui/QuickSheetFragment.kt:899-935`, `ui/AssistantPageFragment.kt:1186-1199`, `ui/t3quiz/QuizPages.kt:569-585` |
| Mic / arrow while recording | pause / the caller's own action | `ui/t3ui/ComposeBar.kt:201-206,283-285` |

## 2. Findings (most noticeable first)

**1. Home and the app list show different menus for the same app.**
- Home: "Lock, Replace, Rename, Remove, Icon, Info, Uninstall" (`res/layout/home_app_menu.xml`, `ui/HomeFragment.kt:345-417`). "Uninstall" is missing for built-in apps.
- App list: "Lock, Rename, Hide, Icon, Info, Uninstall" (`ui/AppDrawerAdapter.kt:402-497`). "Uninstall" is faded for built-in apps (`:405-410`).
- "Rename" opens a sheet on Home (`ui/HomeFragment.kt:437-466`) and a text box in the row in the app list.
- Common: one each. Deliberate: "Replace/Remove" versus "Hide" is; the fading and Rename differences look accidental.
- Rule: same buttons in the same order, differing only where the place needs it; faded, never hidden; one way to rename.

**2. The same kind of hold is a button row on some pages and a bottom list on others.**
- Row: lists and settings, e.g. Lockdown limits "Edit, Remove, Select" (`ui/LockdownPageFragment.kt:484-491`).
- Bottom list: Supplements "Edit, Remove, Select" (`ui/SupplementsFragment.kt:234-237`), purchases (`ui/MoneyCards.kt:111-140`), subscriptions, Hidden cards, sprite layers, reply pictures.
- Common: button row. Deliberate: yes, written into the shared code (`ui/HoldList.kt:174-181`) and the project rules, but it is visible.
- Rule: button row everywhere.

**3. Taking something away has several words.**
- "Delete": places, newsletter issues, purchases, Tama items, massage clients.
- "Remove": own stats, which are permanently deleted (`ui/StatListFragment.kt:66-77`), supplements, also deleted (`ui/SupplementsFragment.kt:169-178`), limits, old mail, closed quizzes, free times.
- "Clear": suggested places (`ui/SuggestedPlaces.kt:72-75`), inbox waiting items (`ui/T3Folders.kt:216-258`).
- Common: "Remove". Deliberate: partly ("Clear" and "Decline" mean something different); deleting under "Remove" looks accidental.
- Rule: "Delete" = gone for good, "Remove" = taken out of this list only, "Hide" = can be brought back.

**4. Deleting sometimes asks first, sometimes offers Undo, sometimes just does it.**
- Asks: places (`ui/PlaceEdit.kt:124`), stats (`ui/StatListFragment.kt:74`), supplements (`ui/SupplementsFragment.kt:174`), newsletter issues (`ui/NewsletterIssueList.kt:74`), Tama.
- Undo bar: purchases (`ui/MoneyCards.kt:137`), T3 added files (`ui/T3Compose.kt:429`).
- Neither: massage free times "Remove" and "Remove later" (`ui/MassagePages.kt:923-924`), lockdown limits when lockdown's unlock is not needed (`ui/LockdownPageFragment.kt:501-506`).
- Common: asks. Deliberate: Undo for small things looks deliberate; free times, which change the public booking site, do not.
- Rule: ask before anything others can see or that cannot be redone; Undo for the rest.

**5. Holding a settings row usually explains it, but not always.**
- Explains: ordinary rows (`ui/SettingsList.kt:268-286`).
- Nothing: Home screen parts and Lists order (`ui/HomeSettingsPage.kt:119-134`, `ui/SettingsFragment.kt:1303-1343`), whose explanation is written but never shown.
- Buttons instead: Hidden apps, lockdown schedules, places, limits.
- Common: explains. Deliberate: no for the order rows (`ui/HoldList.kt:121,166`).
- Rule: every settings row explains itself on hold; rows with buttons get an explanation button.

**6. Some rows do nothing when held, while similar rows offer a menu.**
- Nothing: massage appointments and vouchers (`ui/MassagePages.kt:879-895,955-964`), days without a note, built-in Day/Journal/Battery rows, Tama log, weather and money widgets, card titles.
- Menu: clients, free times, other stat rows, clock and date on Home.
- Common: something happens. Deliberate: mostly just no actions were given.
- Rule: every data row offers at least "Open" (and its settings if it has any).

**7. "Select" is on some lists and not others.**
- Has it: stats (own only), shops, categories, people, projects, places, folders, hidden apps, lockdown lists, supplements.
- Lacks it: T3 inbox, old mail, newsletter issues, massage lists, Tama lists, purchases, subscriptions, Hidden cards.
- Common: has it. Deliberate: code-made data lists were built without it (`ui/DataLists.kt:425`).
- Rule: any list where several rows can be removed, hidden or restored gets Select.

**8. Holding a journal note does different things on different pages.**
- Day page and Overview: starts recording a voice note (`ui/DayPageFragment.kt:215-218`, `ui/StatsHomeFragment.kt:400-403`).
- Journal page: opens the day (`ui/JournalFragment.kt:217-223,316`).
- Days list: shows a button "Open journal" (`ui/DayListFragment.kt:77-79`).
- Common: record. Deliberate: unclear.
- Rule: hold a note = record; tap = open.

**9. Holding a row can mean "show buttons" or "go somewhere now".**
- Buttons: list rows.
- Straight to a page or sheet: newsletter subreddits, social card rows, map bubbles, chart bars, journal rows.
- Common: buttons on lists, page on charts. Deliberate: charts and maps yes (project rule "hold a data point = its page"); subreddits, where tap and hold do the same, no.
- Rule: rows show buttons; charts and map points open their page.

**10. Holding a message or picture in T3 behaves differently.**
- Assistant message: copies everything with no menu (`ui/AssistantPageFragment.kt:1120-1124`).
- Reply picture: a menu "Save to phone, Share, Copy, Ask about it" (`ui/t3ui/ReplyMedia.kt:195-208`).
- Reply page words: ordinary text selection (`ui/T3Pages.kt:206,265`).
- Common: none. Deliberate: looks separate work.
- Rule: hold a message = a button row "Copy, Ask about it".

**11. A message waiting to send offers different choices in two places.**
- Chat bubble: only a cancel question (`ui/AssistantPageFragment.kt:1128-1151`).
- Inbox row: "Send again, Reply, Cancel, Switch" (`ui/T3Queue.kt:47-71`).
- Common: n/a. Deliberate: partly (chat has one machine).
- Rule: same buttons for the same stuck message, leaving out ones that cannot apply.

**12. The delete button sits after "Select", the remove button before it.**
- Places: "Hide, Select, Delete" (`ui/PlaceListFragment.kt:35-64`).
- Stats: "Remove, Hide, Settings, Select".
- Old mail: "Remove" comes first, so it is the easiest to hit (`ui/T3Folders.kt:411-433`, `helper/HoldRowOrder.kt:9-14`).
- Common: varies. Deliberate: the order table treats the two words differently.
- Rule: whatever takes something away goes last.

**13. Some buttons have no icon of their own.**
- Plain dot: "Open journal" (Days), "View" (T3 Added) (`ui/HoldRow.kt:83-92`).
- Icons: most other buttons.
- Common: icons. Deliberate: no, a fallback.
- Rule: every button has an icon.

**14. Holding a quiz question and holding the send arrow offer different sets.**
- Question: a tile grid with the options, "Own answer", "You decide", "Skip", "Shuffle" (`ui/t3quiz/QuizSheets.kt:89-125`).
- Arrow: circles with "Mock it up", "Shuffle", "You decide", attach choices (`ui/t3quiz/QuizPages.kt:569-585`).
- Common: the arrow grid is T3's usual look. Deliberate: yes (one answers, one acts), though the overlap may confuse.
- Rule: one menu, or no repeated actions between the two.

**15. Holding a Home widget does a different kind of thing each time.**
- Pick an app: clock, date, screen time. Open settings: assistant face, empty space. Open a page: mood. Act at once: lockdown break. Nothing: weather, money.
- Deliberate: each was chosen separately (`ui/HomeFragment.kt:291-316,649-680,1718`).
- Rule: hold a widget = that widget's settings.

**16. Holding a page title does not always open settings.**
- Opens: list pages, settings pages, stat pages, detail pages, Supplements, newsletter settings, Assistant.
- No hold found: Battery (`ui/BatteryFragment.kt:47`), Journal (`ui/JournalFragment.kt:109`), Journal entry, Overview (`ui/StatsHomeFragment.kt:267`), Day page (`ui/DayPageFragment.kt:71`), New update, newsletter reader.
- Common: opens. Deliberate: perhaps where there are no settings.
- Rule: every page title opens its settings, or the project's.

**17. The "Hide" drop area moves around.**
- Top: Home apps ("Remove from home"), cards, most widgets (`ui/HomeFragment.kt:899`, `ui/CardPageFragment.kt:173`).
- Bottom: assistant drawing (`ui/HomeDrawing.kt:142`). Middle: the clock area (`ui/HomeTop.kt:263`).
- Common: top. Deliberate: probably to stay clear of the thing being dragged.
- Rule: always the top, moving to the bottom only when the thing starts at the top.

**18. Two separate "reset order" settings for hold menus.**
- "Reset button order" for button rows (`ui/SettingsFragment.kt:1330`); "Reset menu order" for the arrow grid (`ui/T3Folders.kt:717`).
- Deliberate: two separate systems.
- Rule: one reset that does both.

## 3. Unsure / left out

- Assistant chat bubbles have selectable text (`ui/AssistantPageFragment.kt:1040-1047`), so holding on the words may select them instead of copying the whole message. Needs a phone to check.
- What holding the drawing canvas in the sprite editor does (`ui/TamaSpriteEditorFragment.kt:226`) was not read.
- The "Not a place" list on a stat page (`ui/StatPageFragment.kt:165`) may be on screen in another form; only its declaration was read.
- Finding 16: only direct header wiring was searched; a header hold set up elsewhere could exist.
- Finding 4: whether free times ask first somewhere inside the server call was not traced; no sheet appears in the button's own code.
- Android's recent apps screen is not JLauncher's, and the recent screenshot thumbnail has no hold.
- Old screenshots in `.dev` were not used as evidence.
