package app.olauncher.helper

/**
 * The pure rules of the stats' own settings pages (Settings › Stats › a stat): which settings that belong
 * to one stat are kept on its page, and which stats' pages are swiped through. The Lockdown stat's settings
 * are Lockdown's own (Settings › Lockdown), so it has no stat settings page and isn't swiped to.
 */
object StatSettings {

    /** The step goal, on the page of the stat that shows steps (Exercise's) */
    const val STEP_GOAL = "stepGoal"

    /** Whether the Mac's VLC time counts as porn, on Libido's page (its Porn usage card) */
    const val PORN_FROM_MAC = "pornFromMac"

    /**
     * The settings of one stat kept on the page of a stat of [kind], in order: the step goal where steps are
     * shown ([steps]: the phone counts them, or some were counted), the Mac's VLC time where the Mac's time
     * comes in ([mac])
     */
    fun ownKeys(kind: StatKind, steps: Boolean, mac: Boolean): List<String> = when (kind) {
        StatKind.EXERCISE -> listOfNotNull(STEP_GOAL.takeIf { steps })
        StatKind.LIBIDO -> listOfNotNull(PORN_FROM_MAC.takeIf { mac })
        else -> emptyList()
    }

    /** Whether stat [id]'s settings are Lockdown's ([lockdownId]: the Lockdown stat's id, if there is one) */
    fun isLockdown(id: String?, lockdownId: String?): Boolean = id != null && lockdownId != null && id == lockdownId

    /** The stats whose settings pages are swiped through, of [ids] (in their pages' order): all but Lockdown's */
    fun swiped(ids: List<String>, lockdownId: String?): List<String> = ids.filterNot { isLockdown(it, lockdownId) }
}
