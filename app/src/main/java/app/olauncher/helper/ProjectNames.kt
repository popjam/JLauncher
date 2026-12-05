package app.olauncher.helper

/**
 * Which project a vibecoding name belongs to, as pure rules for the project registry
 * ([app.olauncher.ui.ProjectRegistry]): names are matched ignoring case against each project's id,
 * name, aliases and vibecoding names; names that are only working folders are left out.
 */
object ProjectNames {

    /** A project gets a page of its own (the generic one) from this much vibecoding time in all */
    const val MIN_GENERIC_MS = 2 * 60 * 60 * 1000L

    /** Folder names that are never a project of their own */
    val EXCLUDED = setOf("scratch", "other", "temp", "tmp")

    /** The names a project answers to, for [match] */
    class Names(val id: String, val names: Set<String>)

    private fun norm(name: String) = name.trim().lowercase()

    /** The id of the project in [projects] that [name] is one of the names of, or null */
    fun match(name: String, projects: List<Names>): String? {
        val n = norm(name)
        if (n.isEmpty()) return null
        return projects.firstOrNull { p -> norm(p.id) == n || p.names.any { norm(it) == n } }?.id
    }

    /** Whether [name] is a working folder rather than a project */
    fun excluded(name: String) = norm(name) in EXCLUDED || norm(name).isEmpty()

    /** Whether a project that isn't one of the registry's gets the generic page: not excluded, and [totalMs] of time at least */
    fun generic(name: String, totalMs: Long) = !excluded(name) && totalMs >= MIN_GENERIC_MS
}
