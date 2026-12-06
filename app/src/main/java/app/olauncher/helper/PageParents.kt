package app.olauncher.helper

/**
 * Where a settings page swipes up to, as plain keys so it can be tested: the Settings list goes Home,
 * a category goes to the Settings list, one thing's page (Settings › Stats › Steps) goes to its
 * category, and Apps' list of hidden apps goes to Apps. The rest of the parents are in NOTES.md and on
 * each page ([app.olauncher.ui.Routes]).
 */
object PageParents {

    /** Home */
    const val HOME = "@home"

    /** The Settings list (every category) */
    const val SETTINGS_LIST = "@settings"

    /** The settings page key of Apps, and of its hidden apps page (as [app.olauncher.ui.SettingsFragment] has them) */
    private const val APPS = "apps"
    private const val HIDDEN_APPS = "hiddenApps"

    /** Where Settings › [page] (› [item]) goes up to: [HOME], [SETTINGS_LIST] or a category's key */
    fun settings(page: String?, item: String?): String = when {
        page.isNullOrEmpty() -> HOME
        !item.isNullOrEmpty() -> page
        page == HIDDEN_APPS -> APPS
        else -> SETTINGS_LIST
    }
}
