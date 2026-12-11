package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.tama.TamaNative
import app.olauncher.tama.TamaOptions
import app.olauncher.tama.TamaRules
import app.olauncher.tama.TamaSession
import app.olauncher.tama.TamaTheme

// Tama's folder tree ([ProjectFolders]): Play (the game), Tools, the Editor ([TamaEditor]) and the Encyclopedia ([TamaEncyclopedia]), swiped
// between side by side, plus Settings › Projects › Tama.
// Play's hint is also Tama's on the Projects list.

/** Play's hint for the pet as last saved: life ended, sick, the most neglected need, sleeping, paused, egg, else its life stage */
internal fun tamaHint(context: Context): String? {
    val snapshot = TamaSession.snapshot(context) ?: return null
    val hint = snapshot.hint
    if (hint == TamaRules.Hint.STAGE) return TamaRules.label(TamaNative.stageName(snapshot.stage))
    return context.getString(when (hint) {
        TamaRules.Hint.ENDED -> R.string.tama_hint_ended
        TamaRules.Hint.SICK -> R.string.tama_hint_sick
        TamaRules.Hint.DIRTY -> R.string.tama_hint_dirty
        TamaRules.Hint.HUNGRY -> R.string.tama_hint_hungry
        TamaRules.Hint.UNHAPPY -> R.string.tama_hint_unhappy
        TamaRules.Hint.TIRED -> R.string.tama_hint_tired
        TamaRules.Hint.SLEEPING -> R.string.tama_hint_sleeping
        TamaRules.Hint.PAUSED -> R.string.tama_hint_paused
        TamaRules.Hint.EGG -> R.string.tama_hint_egg
        TamaRules.Hint.STAGE -> return null
    })
}

internal fun tamaFolders(): Folder = with(ProjectFolders) {
    DataLists.register(TamaEditor.SOURCE, TamaEditor.source())
    // The encyclopedia's game pages show the phone pet's unlocks and best scores
    TamaEncyclopedia.gameRecordProvider = { context, bit ->
        TamaSession.snapshot(context)?.let { TamaEncyclopedia.GameRecord(it.unlocked(bit), it.best(bit)) }
    }
    root(ProjectRegistry.TAMA, hint = ::tamaProjectHint, hintTarget = { HintTarget("tama/play") }, children = listOf(
        custom("play", R.string.tama_play, FolderIcons.PLAY, hint = ::tamaHint) { TamaPlayFragment() },
        custom("tools", R.string.tama_tools, FolderIcons.SLIDERS, children = tamaToolFolders()) { TamaToolsFragment() },
        TamaEditor.folder(),
        TamaEncyclopedia.folder(),
    ))
}

/** Settings › Projects › Tama: the screen's theme, vibration and detailed icons (also in the Play page's drawer) */
internal fun tamaSettingsRows(page: SettingsFragment): SettingsBaseFragment.Rows {
    val context = page.requireContext()
    val themes = TamaTheme.entries
    return SettingsBaseFragment.Rows(
        SettingLabel(context.getString(R.string.tama_project)),
        page.cycle("tama.theme", context.getString(R.string.tama_theme), R.string.info_tama_theme, themes.map { it.label },
            themes.indexOf(TamaTheme.current(context))) { i ->
            TamaTheme.choose(context, themes[i])
            page.render()
        },
        page.switch("tama.vibrate", context.getString(R.string.tama_vibrate), R.string.info_tama_vibrate, TamaOptions.vibrate(context)) { on ->
            TamaOptions.setVibrate(context, on)
            page.render()
        },
        page.switch("tama.detailed", context.getString(R.string.tama_detailed), R.string.info_tama_detailed, TamaOptions.detailed(context)) { on ->
            TamaOptions.setDetailed(context, on)
            page.render()
        },
        page.switch("tama.mini", context.getString(R.string.tama_mini), R.string.info_tama_mini, TamaOptions.mini(context)) { on ->
            TamaOptions.setMini(context, on)
            page.render()
        },
    )
}
