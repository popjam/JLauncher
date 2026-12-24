# Audit: look and wording

Read from code only, in `/home/james/jl-cardlists`. Paths below are under `app/src/main/java/app/olauncher`; string files are in `app/src/main/res/values`. No screenshots were relied on (the ones in `.dev` are old), no build was run and no repo file was changed.

## 1. Places examined

| Place | What happens there | File:line |
|---|---|---|
| List rows (every list page and folder) | 22 dp icon, 20 sp name, 24 dp sides, grey 15 sp text on the right at 55% | ui/StatListFragment.kt:232-269 |
| List page title | 26 sp with a 24 dp icon | ui/ListPageFragment.kt:279-295 |
| Settings rows | 15 sp, no icons, near-white value, inside cards | ui/SettingsList.kt:141, 205, 246 |
| Card page rows | 15 sp `settingRow` | ui/SettingRow.kt:37-101 |
| Other hand-built rows | Subreddit sheet, place page, Lockdown limits (their own paddings and sizes) | ui/NewsletterSubredditSheet.kt:181; ui/PlacePageFragment.kt:211; ui/LockdownPageFragment.kt:509 |
| Section labels | Four looks (finding 9) | ui/DataLists.kt:639; ui/HiddenFragment.kt:122; ui/StatPageLockdown.kt:109; ui/SettingsList.kt:141 |
| Empty and offline rows | Two looks (finding 10) | ui/ListPageRows.kt:20; ui/DataLists.kt:633 |
| Right-hand hints | Counts, dates, ages | ui/MassageFolders.kt:41-84; ui/ProjectTrees.kt:29-114; ui/T3Folders.kt:521-577 |
| Time, date, duration, money formats | Shared rules in one file, many places bypass it | helper/Formats.kt; helper/PeriodMath.kt:115-175 |
| Buttons | Four styles | ui/CardLook.kt:152; ui/VoiceNoteUi.kt:373; ui/SettingsBaseFragment.kt:387; ui/Sheet.kt:618 |
| Choice controls | Segment, tap-to-cycle, popup list | ui/SettingsFragment.kt:620-690; ui/T3InboxSettings.kt; ui/T3SettingsPages.kt:279-293; ui/T3PhoneSettings.kt:32-46 |
| Delete and Remove wording | Mixed | ui/StatListFragment.kt:185; ui/PlaceListFragment.kt:63; ui/ItemSettings.kt:169 |

## 2. Findings, most noticeable first

### 1. Times of day are written three ways
- **"9 pm" / "9:30 pm"** (the shared rule, most places): helper/Formats.kt:28.
- **"2pm" / "2:30pm"**, no space: the Massage next-appointment hint, ui/MassagePages.kt:51-63. Opening that appointment shows "2 pm". The music chart also strips the space, ui/StatPageSocial.kt:549.
- **"9:00 pm"** (Android's own format): assistant change times ui/AssistantChangesList.kt:58, 70; update timeline ui/UpdateTimeline.kt:201; T3 update waits ui/ProjectTrees.kt:181; assistant chat ui/AssistantPageFragment.kt:951.
- **"21:00" even on a 12-hour phone:** T3 quiet-hours and watchdog times, ui/T3InboxSettings.kt:170-172, 276-278. Tama tool pages do the same, ui/TamaToolsFragment.kt:309.
- Deliberate? The space-less one is written in its own comment. The rest look accidental. The Home clock and lockdown widget are meant to differ.
- **Rule:** every time goes through the shared format: "9 pm", "9:30 pm" (or 24-hour if the phone says so).

### 2. "How long ago" is written four ways, sometimes in one list
- "3 days ago": ui/ListSources.kt:113 (People, Changes, Newsletter Issues hint).
- "3d ago": the Newsletter's hint in the Projects list and its Run row (ui/ProjectTrees.kt:35, ui/ProjectListFragment.kt:58-66); T3 usage ui/T3UsagePages.kt:186 ("5m ago"). The JLauncher hint in that same Projects list uses "3 days ago" (ui/ProjectTrees.kt:241).
- "5 min ago" / "3 h ago": update timeline ui/UpdateTimeline.kt:194.
- "5m ago": update project cards ui/ProjectCardPages.kt:307.
- Tracking: "Updated 1h 5m ago", helper/Tracking.kt:54.
- In the Newsletter folder, the Issues hint says "3 days ago" (ui/ProjectTrees.kt:83-87) while the Run hint says "3d ago" (ui/ProjectTrees.kt:112-113).
- Deliberate? Partly (short for hints), but the same folder mixes them.
- **Rule:** short everywhere ("5m ago", "3h ago", "3d ago", then the date).

### 3. The hold button says "Remove" where the next popup says "Delete"
- Stats list: hold button **"Remove"** (ui/StatListFragment.kt:185), then "Delete X?" with a **"Delete"** button. Supplements: same (ui/SupplementsFragment.kt:236).
- Places list: hold button **"Delete"** (ui/PlaceListFragment.kt:63), but the same place's settings row says **"Remove place"** (ui/ItemSettings.kt:169).
- "Delete" is also used for money entries, newsletter issues and massage clients. "Remove" is used for lockdown entries, Old mail and free times, where the thing itself isn't destroyed.
- Deliberate? No, for stats, supplements and places.
- **Rule:** "Delete" when the thing and its history are gone; "Remove" when it only leaves a list.

### 4. The same kind of choice uses three different controls
- Side-by-side buttons for 2–3 options: app settings, e.g. Theme (ui/SettingsFragment.kt:676).
- Tap to cycle for 4–5 options: Clock (ui/SettingsFragment.kt:626), Unread badge (:654).
- Popup list: T3 alert rules with 4 options (ui/T3InboxSettings.kt:139), T3 minutes (:155), every T3 server choice whatever the count (ui/T3SettingsPages.kt:285), T3 phone settings (ui/T3PhoneSettings.kt:39), lockdown screen-time amount (ui/LockdownBaseFragment.kt:663).
- Deliberate? The app settings and newsletter settings follow a count rule; the T3 pages don't.
- **Rule:** 2–3 = side by side, 4–5 = tap to cycle, 6 or more = popup list, everywhere.

### 5. Buttons come in four styles
- Filled or outlined card button (the AGENTS.md standard): ui/CardLook.kt:152.
- Small thin-outlined pill: "Show more" on cards (ui/CardPageFragment.kt:879), "Add place" on a stat card (ui/StatPageSocial.kt:381), Journal buttons, Record (ui/VoiceNoteUi.kt:373).
- Grey filled pill: Lockdown setup Back / Next, stat editor (ui/SettingsBaseFragment.kt:387).
- Popup-style button placed on a page: "Add" for a new stat, icon Draw / Stop (ui/Sheet.kt:618).
- Deliberate? The rule says cards use the standard button, so the pills on cards are a gap.
- **Rule:** card button on cards and pages; popup buttons only in popups.

### 6. Delete buttons are red in some places and not others
- Red: settings rows (ui/SettingsList.kt:205), confirm popups, supplement editor (ui/SupplementDialog.kt:219).
- Page colour, outlined: massage "Delete" client (ui/MassagePages.kt:501) and "Delete" voucher (:567).
- Deliberate? Unlikely.
- **Rule:** every Delete button is red.

### 7. Money is written four ways
- "$12.50" / "$1,240.00": cards and lists (ui/ListSources.kt:74).
- "$120" from $100 up: ui/CardPageFragment.kt:342.
- "$12" with cents cut off (not rounded) and no comma: rows behind a money card's "Show more" (ui/MoneyCards.kt:467). The Shops list shows cents for the same shop.
- Massage: "$120", "$97.50", "$1240" without the comma (helper/MassageData.kt:240).
- Deliberate? Short forms on cards are; the cut-off cents and missing comma look accidental.
- **Rule:** always a thousands comma; rows show cents, only headline figures drop them.

### 8. The right-hand count is bare in some rows and worded in others, and zero shows or hides
- Bare "9": massage folders, newsletter folders, T3 Inbox, Old mail, Assistant, Settings › Lists (ui/SettingsFragment.kt:491).
- Worded "3 visits", "2 passwords", "2 problems", "8 stats".
- Zero shows "0" for massage and newsletter folders (ui/MassageFolders.kt:58-76, ui/ProjectTrees.kt:118-120); T3 and Meowfia show nothing (ui/T3Folders.kt:561-577).
- Deliberate? Words inside lists look deliberate; the zero handling doesn't.
- **Rule:** folders show a bare number and nothing for zero; item rows say the unit.

### 9. Section labels have four looks
- Small bold grey text: list pages (ui/DataLists.kt:639), Tama tools (ui/TamaToolPages.kt:403).
- Small non-bold grey with an icon: Hidden cards page (ui/HiddenFragment.kt:122).
- Spaced capitals "WHAT IT BLOCKS": lockdown stat card (ui/StatPageLockdown.kt:109).
- Card titles (size and style set in Settings › Cards): all settings pages (ui/SettingsList.kt:141).
- Deliberate? Settings cards are. The capitals and the non-bold one look like one-offs.
- **Rule:** cards on settings and card pages; small bold grey on lists; no capitals.

### 10. "Empty" and "Offline" look different
- Body-size faint line: "Nothing here", "No places", "No people" (ui/ListPageRows.kt:20).
- Small bold section heading: "Offline", "No projects", "<machine> offline", "No skills", load errors (ui/T3Folders.kt:403, 467; ui/DataLists.kt:639).
- Also generic "Nothing here" on data lists (ui/DataLists.kt:633) against named "No places" on others.
- Massage cards end with a full stop ("No appointments."), everything else doesn't (strings_massage.xml:8-14, 100).
- Deliberate? No.
- **Rule:** one faint line, naming the thing ("No vouchers"), no full stop; same look for offline.

### 11. Dates use two- or four-digit years
- "3 Nov 2025": lists, massage, project hints (ui/ListSources.kt:114).
- "3 Nov 25": period titles, place and detail cards (helper/PeriodMath.kt:123, 149, 153; ui/DetailCards.kt:161; ui/StatPageSocial.kt:370).
- The weekday is also sometimes in ("Thu 3 Nov": place visits, massage, supplements popup) and sometimes not ("3 Nov": supplements page, ui/SupplementsFragment.kt:271). The Days list puts the weekday on the right instead (ui/DayListFragment.kt:75).
- Deliberate? Short years fit charts and period controls; elsewhere it's drift.
- **Rule:** "3 Nov", with "2025" only for another year; weekday on day rows; two-digit year only inside date ranges.

### 12. Minutes are "30 min" in T3 and "30m" elsewhere
- "%d min": T3 inbox and phone settings (strings_t3.xml:192, strings_t3_big.xml:53).
- "30m" / "1h 30m": everywhere else (helper/Formats.kt:61).
- **Rule:** "30m", "1h 30m".

### 13. "Show in list" has three wordings
- "Show in Stats" (ui/StatSettingsPage.kt:273), "Show in list" for places and shops (ui/ItemSettings.kt:113), "Show in Projects list" (ui/ProjectSettingsPage.kt:113).
- **Rule:** "Show in list" everywhere.

### 14. One picker marks the current choice with a tick in the text
- Massage notice period appends "✓" to the words (ui/MassagePages.kt:151).
- Every other picker uses the popup's selected marker (e.g. ui/T3PhoneSettings.kt:39).
- Deliberate? No.
- **Rule:** the standard selected marker.

### 15. One title is in Title Case
- "Experimental Tools" (strings_tama_tools.xml:143, used at ui/TamaTree.kt:54, 73). Other titles are sentence case ("Old mail", "Hidden cards").
- **Rule:** "Experimental tools".

## 3. Unsure / left out
- Settings rows are smaller and have no icons compared with list rows. This looks deliberate (one settings style), though the top Settings page uses the big list rows with grey icons.
- Grey hint strength differs (list rows 55%, settings values near white). Probably follows from the above.
- T3 server settings values and times are worded by the server, so their format wasn't checked.
- Chart axes use "1.5h" for space (ui/DetailCards.kt:53); left as deliberate.
- "Medicine" (a kind of stat) and "Supplements" (a separate feature) are two different things in the code, so not counted as two names for one.
- "Stats" (the list) and "Overview" (the graphs page) are separate pages, not two names.
- Card header colours and icon choices across pages weren't compared one by one; side margins inside cards weren't measured on a device.
