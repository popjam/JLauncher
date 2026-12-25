# stats

## What's new
The merge owns the wording for the whole update; this lane's part:
- Stat pages, Overview, medicines, Battery and the weather forecast are lists of rows, and each chart opens on its own page.

## AGENTS.md
- `ui/OverviewFigures.kt` is the one place Overview's numbers are worked out (insights, comparing, this week, which stats
  show); the cards (`StatsHomeFragment`) and the list (`ui/OverviewRows.kt`) both use it.
- A card-page destination shows its list through `ui/ListHost.kt`.

## For the merge and the device agent
- `DayList.tapAwayCloses` is no longer private (Overview's mood faces use it).
- Check first: Overview from a sideways swipe on Home (swiping back returns Home), its mood faces (open, pick, tap away),
  the forecast and Battery (back and swipe up), a Mac/TV "Connect" row's folder picker, Supplements from a stat page.
- `ui/BatteryRows.kt` repeats BatteryFragment's part names and shares; worth folding together.
