# things lane

## What's new lines
- A day is now one list in time order: waking, places, what you bought, calls, long app stretches, music, walks, your mood and note, with the day's totals underneath.
- Places, people, apps, shops, categories and Money are rows too. A place keeps its map at the top, and Money starts with what's left of the week.

## For AGENTS.md
- The day, place, suggested place, person, app, shop, category and Money pages are `DataLists` sources (`DayList`, `PlaceList`, `SuggestedPlaceList`, `PersonList`, `AppList`, `MoneyLists`, `moneyRows`) behind `Lists.pages`; their destinations are unchanged. `AppPagerFragment` is a pager of one so `appPageFragment` can show either form.
- Row keys are the old card titles, so the `page.*` arrangements and the assistant's card actions carry over.
- `helper/DayTimeline.kt` (pure, tested) merges stays, app sessions, walks and music. `helper/DayTimes` keeps when a mood, stat or note was set on its own day (prefs `day_times`, not backed up); `helper/Walks` keeps a step count a minute (`noBackupFilesDir`). Both start with the first build that has them, and app sessions only reach as far back as Android keeps usage events.

## For the merge
- Not tried on a device.
- A shop or category page has no icon tap in list form; the icon is changed in its settings.
