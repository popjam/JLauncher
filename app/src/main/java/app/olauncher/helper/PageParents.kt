package app.olauncher.helper

object PageParents {

    const val JLAUNCHER = "@jlauncher"

    /** The Settings list (every category) */
    const val SETTINGS_LIST = "@settings"

    /** The settings page key of Apps, and of its hidden apps page (as [app.olauncher.ui.SettingsFragment] has them) */
    private const val APPS = "apps"
    private const val HIDDEN_APPS = "hiddenApps"

    fun settings(page: String?, item: String?): String = when {
        page.isNullOrEmpty() -> JLAUNCHER
        !item.isNullOrEmpty() -> page
        page == HIDDEN_APPS -> APPS
        else -> SETTINGS_LIST
    }
}
