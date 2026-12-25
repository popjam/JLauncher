# For the merge, from the main thread

- Weather sky behind the avatar (another thread, `refs/wip/avatar-sky`, goes to master after its own test phone check): adds `drawingSky`, `skyHot`, `skyFrosty`, `skyWindy`
  to `SettingsFragment.homeRows` under Assistant face, with `SettingDef`s. Keep all four, as `Control.Number` while `Lists.on` (20 to 50 °C, -20 to 10 °C, 20 to 100 km/h).
  Whichever lands last carries the other's rows. The settings lane knows.
- "Opens" in Home settings (`same.md`): given to the settings lane; check that it is there.
- Left over from the twelve repairs (`same.md`): 2, 3, 5, 9, 11, 12.
- From `things`: a place deleted while its page is open must close the page, not leave an empty list. An app's page still sits in a pager of one: swipe sideways
  to the next app (repair 2). Holding a journal note on the day uses the Journal's menu (repair 5).
- From `projects`: `DataRow` needs a colour for its name, so Cancel, Delete and the like are red words, not only a red icon. Massage's notes save themselves and say Saved,
  as longer text does everywhere. Massage's pages get the Offline row. The newsletter's custom run: James left only the reading page as it is, so its last step becomes rows.
- From `stats`: Overview's Trends lost the other stats' lines. Tapping a stat's row under the chart shows that stat's line, so nothing he could see before is gone.
  `BatteryRows` repeats part of `BatteryFragment`: one set of functions for both.
