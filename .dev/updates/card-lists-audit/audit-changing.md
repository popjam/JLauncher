# Audit: changing things and states

Checkout read: `/home/james/jl-cardlists`. Paths are under `app/src/main/java/app/olauncher/` unless shown otherwise. Read only: nothing built, run or changed. Screenshots were not used.

## 1. Places examined

| Place | What happens there | file:line |
|---|---|---|
| Popup delete helper | "Cancel" / "Delete" | ui/Sheet.kt:626-638 |
| Home app | Rename sheet with "OK"; "Remove" or drag to "Remove from home", immediate | ui/HomeFragment.kt:382-386, 436-465, 899, 926-929 |
| App list | Inline rename; website "Delete" immediate; app "Uninstall" (Android asks); hide immediate | ui/AppDrawerFragment.kt:142-195; ui/AppDrawerAdapter.kt:503-547 |
| Websites | "Add" / "Save" | ui/WebsiteDialogs.kt:35, 53 |
| Stats list and stat settings | "Remove" → "Delete X?"; "Delete stat"; "Clear" immediate; new stat "Add"; existing stat saves as you type | ui/StatListFragment.kt:66-77, 182-186; ui/StatSettingsPage.kt:134-137, 204-214, 303-308, 518-533 |
| Places | "Add place"; "Delete" → "Delete X?"; "Remove place"; Wi-Fi "Remove" immediate | ui/PlaceListFragment.kt:48-64; ui/PlaceEdit.kt:66-79, 122-129; ui/ItemSettings.kt:128-171 |
| Suggested places | "Clear", immediate | ui/SuggestedPlaces.kt:72-75, 169-172 |
| People, Money lists, Projects | "Hide" (Money also "Merge…") | ui/PeopleListFragment.kt:44-46; ui/MoneyListFragments.kt:43-44, 85; ui/ProjectListFragment.kt:87-90 |
| Purchases | "Delete" + undo bar; "Save" / "Add another" | ui/MoneyCards.kt:134-141, 160-206, 322-340 |
| Supplements | "Edit" / "Remove" → confirm; "Stop"/"Start again"; "+ Add supplement" at bottom | ui/SupplementsFragment.kt:168-177, 234-249; ui/SupplementDialog.kt:208-250 |
| Hidden things | "Unhide", "Restore", "Restore all", "Show in list", tick + "Save" | ui/SettingsFragment.kt:941-968; ui/HiddenFragment.kt:58-76; ui/CardPageFragment.kt:134-157; ui/ItemSettings.kt:110-117 |
| Limits and lockdown rules | "Edit" / "Remove"; add rows at bottom | ui/LockdownPageFragment.kt:487-490; ui/LockdownBaseFragment.kt:486-694, 876-879 |
| Other settings | location history "Delete"; week limit "Save"/"Turn off"; hold-order reset asks, then toast | ui/SettingsFragment.kt:1005-1070, 1125-1133 |
| Journal | note saves by itself; hold = opens the day; no delete action | ui/JournalEntryFragment.kt:125-129, 185-213; ui/JournalFragment.kt:77-102, 316 |
| Voice recordings | X → "Delete recording?" | ui/VoiceNoteUi.kt:195-199, 364-366 |
| Vouchers, clients, appointments, availability | confirm for voucher/client/appointment; availability "Remove" immediate; "Save", "Create voucher" | ui/MassagePages.kt:186-245, 370-427, 498-573, 702-721, 879-963 |
| T3 Inbox | "Clear", "Stop update", "Decline", "Snooze"/"Unsnooze", "Remove" | ui/T3Folders.kt:229-348 |
| T3 queued send | "Send again", "Send as reply", "Cancel", "Switch machine" | ui/T3Queue.kt:54-81 |
| Old mail | "Back to Inbox", "Copy", "Remove" → confirm | ui/T3Folders.kt:414-428 |
| T3 added files | "View"/"Remove", ✕, undo bar | ui/T3Compose.kt:424-460 |
| T3 settings lists, changes list | "Remove" immediate; "Save"; "Undo" | ui/T3SettingsPages.kt:245-257, 382-405; ui/AssistantChangesList.kt:62-76 |
| Newsletter | issue "Delete" confirm; subreddit "Remove" confirm; settings save by themselves | ui/NewsletterIssueList.kt:46-86; ui/NewsletterSubredditSheet.kt:116-156; ui/NewsletterPages.kt:441-452; ui/NewsletterSettingsFragment.kt:140-151, 345-357 |
| Tama | "Load"/"Rename"/"Delete"; sprite layer and editor deletes ask | ui/TamaToolPages.kt:472-545; ui/TamaEditor.kt:320-440; ui/TamaSpriteEditorFragment.kt:869-920 |

## 2. Findings (most noticeable first)

**1. The Inbox "Clear" button stops every waiting update without asking, but stopping one asks.**
- One row: "Stop update" → "Stop update?" / "Stop" (ui/T3Folders.kt:245-254).
- Header "Clear" (ui/T3Folders.kt:315-323, 345-348; t3/T3Sync.kt:110-137): no question. It cancels queued sends and dismisses every item except passwords, quizzes and approvals included, dropping their drafts.
- The phone sends the same dismiss call for both (t3/T3Api.kt:287-289).
- Common: asking. Deliberate: unclear; "Clear" reads as tidying.
- Rule: Clear removes only finished items at once; if anything is still waiting it asks and says how many updates will stop.

**2. The same stop action is also called "Clear" on a waiting row, and does not ask.**
- "Clear" on a Waiting row stops at once (ui/T3Folders.kt:242-244). "Stop update" asks (ui/T3Folders.kt:245-254). Both run the same code (ui/T3Folders.kt:282-289).
- Deliberate: unclear.
- Rule: one name, "Stop update", and it always asks.

**3. Some things you made are thrown away with no question and no undo, while smaller ones ask.**
- Immediate: availability "Remove" and "Remove this and later weeks" (ui/MassagePages.kt:199-204, 919-925); website "Delete" (ui/AppDrawerFragment.kt:145-153); stat face labels and summary sentences "Clear" (ui/StatSettingsPage.kt:204-214); lockdown "Remove" when changes are free (ui/LockdownBaseFragment.kt:549, 573-576, 686); Wi-Fi network "Remove" (ui/ItemSettings.kt:148-151); password "Decline" (ui/T3Folders.kt:239-241).
- Asks: subreddit "Remove r/x?" (ui/NewsletterSubredditSheet.kt:116-127), newsletter run (ui/NewsletterPages.kt:441-452), places, stats, supplements, vouchers.
- Common: asking. Deliberate: partly. The popup helper says it asks for things "whose history or typed text would be lost" (ui/Sheet.kt:626), but several immediate ones fit that.
- Rule: ask when typed work or history is lost; otherwise do it at once with Undo.

**4. Undo exists in only two places.**
- Undo bar: deleting a purchase (ui/MoneyCards.kt:134-141) and removing an added file (ui/T3Compose.kt:424-435).
- Everywhere else: a confirm popup, or nothing.
- Deliberate: no rule found.
- Rule: single quick removals use the undo bar; big or whole-group ones ask.

**5. "Remove" and "Delete" are mixed, sometimes within one action.**
- Hold "Remove" → "Delete X?" for stats (ui/StatListFragment.kt:66-77, 182-186) and supplements (ui/SupplementsFragment.kt:168-177, 234-237). "Remove place" → "Delete X?" (ui/ItemSettings.kt:169-171; ui/PlaceEdit.kt:122-129).
- Places list says "Delete" (ui/PlaceListFragment.kt:61-64). "Remove" also means only "take off this list" for a Home app (ui/HomeFragment.kt:382-386) and Old mail (ui/T3Folders.kt:414-428).
- Deliberate: no.
- Rule: "Delete" = gone for good; "Remove" = taken off a list, the thing still exists.

**6. "Cancel" sometimes means "do it".**
- Queued send: hold "Cancel" → "Cancel sending?" with "Keep" and a red "Cancel" (ui/T3Queue.kt:54-81).
- Elsewhere "Cancel" backs out (ui/Sheet.kt:626-638). The appointment popup uses "Back" to back out of "Cancel this appointment?" (ui/MassagePages.kt:370-383).
- Deliberate: the words fit the action, but the button flips meaning.
- Rule: "Cancel" always backs out; the queued send says "Don't send".

**7. Getting hidden things back works and reads differently on each page.**
- Hidden apps: "Unhide" (ui/SettingsFragment.kt:941-968). Hidden cards page: "Restore" and "Restore all", which restores everything without asking (ui/HiddenFragment.kt:58-76). Card page footer "N hidden": tick then "Save" (ui/CardPageFragment.kt:134-157). Item settings: "Show in list" switch (ui/ItemSettings.kt:110-117). List and folder settings: switches under a hidden heading (ui/SettingsFragment.kt:1343-1355; ui/ProjectSettingsPage.kt:122-134).
- Common: switches in the page's settings. Deliberate: no.
- Rule: one word ("Unhide") and one way (tap it in a "Hidden" list).

**8. The same hide or delete looks different in multi-select.**
- Hand-ordered lists: select bar says "Hide" (ui/DataLists.kt:435-439). Stats, supplements and lockdown rules: "Remove", which deletes (ui/StatListFragment.kt:66-77; ui/SupplementsFragment.kt:66; ui/LockdownBaseFragment.kt:82-85). Hidden apps: "Unhide" (ui/SettingsFragment.kt:910).
- Vouchers, clients, issues, availability, Inbox, Old mail and Tama snapshots have no select at all (ui/HoldList.kt:165; ui/DataLists.kt:425).
- Deliberate: partly (data lists have none).
- Rule: the select button uses the same word as the single action; offer select wherever rows can be deleted.

**9. Holding a row gives different things, or nothing.**
- A row of icon buttons on list and settings pages; a popup list of words on card pages, such as supplements and subscriptions (ui/HoldList.kt:174-181; ui/StatPageMoney.kt:278-279).
- Vouchers and appointments have no hold options (ui/MassagePages.kt:879-887, 958-963); clients offer only "Delete client" (ui/MassagePages.kt:942-945); holding a journal day just opens it (ui/JournalFragment.kt:316).
- Deliberate: the card-page difference is (AGENTS.md "Standard UI"); the missing options are not explained.
- Rule: holding any thing you can change shows its actions.

**10. Renaming differs between Home and the app list.**
- Home: popup "Rename" with "OK"; an empty name does nothing (ui/HomeFragment.kt:436-465).
- App list: typing in place; an empty name with the save button restores the original, with the keyboard's Done it does nothing (ui/AppDrawerAdapter.kt:521-542).
- Others say "Save" (ui/PlaceEdit.kt:66-79).
- Deliberate: no.
- Rule: a popup with "Save"; empty restores the original name.

**11. Some typing saves itself; some needs a button.**
- By itself: journal note (ui/JournalEntryFragment.kt:185-213), existing stat text (ui/StatSettingsPage.kt:134-137), newsletter settings (ui/NewsletterSettingsFragment.kt:140-151).
- Button: appointment notes (ui/MassagePages.kt:231-245), supplements (ui/SupplementDialog.kt:250), T3 typed values (ui/T3SettingsPages.kt:382-405), some newsletter popups (ui/NewsletterSettingsFragment.kt:345-357).
- Deliberate: partly (pages save, popups have a button).
- Rule: text on a page saves itself; a popup has "Save".

**12. Failures are reported in different ways.**
- Toasts: "Couldn't save.", "Couldn't do that. Try again." (ui/MassagePages.kt:133-135, 240); Tama name errors after the popup has closed (ui/TamaToolPages.kt:56-70).
- Red text where you typed: voucher form (ui/MassagePages.kt:702-708); Tama editor (ui/TamaEditor.kt:366-397).
- Deliberate: no.
- Rule: a problem with what you typed shows under the box and keeps the popup open; other failures are a toast.

**13. Being offline is worded many ways, and the Inbox says nothing.**
- "Offline" (ui/T3Folders.kt:403, 467), "<machine> offline" (ui/T3Folders.kt:400-402), "Can't reach T3", "Couldn’t reach the server", "Couldn't reach the site." (ui/MassagePages.kt:110-111), "Couldn't get the forecast · tap to try again" (only this offers a retry).
- A failed Inbox refresh shows the old list with no note (ui/T3Folders.kt:350-384); Old mail shows "Offline" (ui/T3Folders.kt:403).
- Deliberate: the Inbox silence may be.
- Rule: a dim "Offline" row above the old data, tap to retry.

**14. Empty pages use different words.**
- "Nothing here" / "No matches" (ui/DataLists.kt:632-634); "No places", "No people", "No projects", "No purchases" (ui/PlaceListFragment.kt:56; ui/PeopleListFragment.kt:39; ui/ProjectListFragment.kt:81; ui/MoneyListFragments.kt:38, 80); "None" (ui/SettingsBaseFragment.kt:352); "No data"; "No appointments." and "No notes." with full stops (ui/MassagePages.kt:315, 468); "Nothing hidden", "Nothing blocked yet".
- Common: "No <things>". Deliberate: no. Specific wording exists for vouchers, clients, Inbox and issues but appears unused.
- Rule: "No <things>", no full stop.

**15. Loading looks different or shows nothing.**
- Data lists are blank under the title until loaded (ui/DataLists.kt:579-581).
- "Loading…" (ui/MassagePages.kt:780; ui/ProjectCardPages.kt:136), "Loading" (ui/T3InboxSettings.kt:110), "Checking…" (ui/T3UsagePages.kt:199), "Getting the forecast…" (ui/WeatherFragment.kt:199).
- Common: "Loading…". Deliberate: no.
- Rule: a "Loading…" row everywhere.

**16. Search boxes come in several looks.**
- Standard line-under box with pixel magnifier: data lists, settings, lockdown, Tama list (ui/SearchBox.kt:30-77).
- Filled rounded box with no icon: journal "Search notes" (ui/JournalFragment.kt:77-102) and newsletter "Search or add subreddit" (ui/NewsletterCustomRunFragment.kt:222-250). Plain system field: Tama editor picker (ui/TamaEditor.kt:448-452). App list has its own.
- Deliberate: AGENTS.md asks for the standard one; the app list's may be on purpose.
- Rule: the standard box everywhere.

**17. "Add" buttons sit at the top on some lists and the bottom on others.**
- Top: "Add place" (ui/PlaceListFragment.kt:48), as AGENTS.md says for list pages.
- Bottom: "+ Add supplement" (ui/SupplementsFragment.kt:238-249), lockdown rules (ui/LockdownBaseFragment.kt:486, 503, 625), T3 settings lists (ui/T3SettingsPages.kt:245).
- Deliberate: T3 settings lists yes (AGENTS.md); supplements is a card page.
- Rule: Add at the top.

**18. The button that finishes adding has different names.**
- "Add" for a new website or stat (ui/WebsiteDialogs.kt:35; ui/StatSettingsPage.kt:518-525); "Save" for a new subreddit, supplement or lockdown rule (ui/NewsletterSubredditSheet.kt:144-156; ui/SupplementDialog.kt:250; ui/LockdownBaseFragment.kt:601-608); "Create voucher" (ui/MassagePages.kt:710-721).
- Common: "Save". Deliberate: no.
- Rule: "Add" for new things, "Save" for edits.

**19. A failed list load shows the program's raw error text.**
- "Couldn't load: …" plus the technical message (ui/DataLists.kt:270-285; ui/T3Folders.kt:383).
- Other places use a fixed sentence (ui/MassagePages.kt:110-111).
- Rule: fixed words only, "Couldn't load", tap to retry.

**20. Journal notes have no delete.**
- A note goes only by erasing its text (ui/JournalEntryFragment.kt:206-212). Recordings have "Delete recording?" (ui/VoiceNoteUi.kt:364-366). Strings for deleting a note exist but appear unused.
- Deliberate: unclear.
- Rule: offer "Delete" on holding a day.

## 3. Unsure / left out

- Screenshots were not checked, and nothing was run, so looks come from code only.
- "Appears unused" means a search of the Kotlin and layout files found no reference.
- Whether typed text comes back after pressing "Cancel" on a popup: the code keeps popup text until a button is pressed (ui/Sheet.kt:200-279, 579); not traced further.
- Signed-out states of the Massage lists were not traced.
- The app list's "Show" label for hidden apps: found no path that opens the app list in that mode, so left out.
- Tama's play pages and discard behaviour inside quizzes were not fully examined.
- Reordering: hand-ordered lists drag, data lists don't. This matches AGENTS.md, so it is not listed as a finding.
