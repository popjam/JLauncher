package app.olauncher.helper

/**
 * Which project a vibecoding name belongs to, as pure rules for the project registry
 * ([app.olauncher.ui.ProjectRegistry]): names are matched ignoring case against each project's id,
 * name, aliases and vibecoding names; names that are only working folders are left out.
 */
object ProjectNames {

    /** Folder names that are never a project of their own */
    val EXCLUDED = setOf("scratch", "other", "temp", "tmp")

    /**
     * Older vibecoding names (before the collector named projects after their git repository) and the
     * repos' own names, by the project they mean. Sub-folders a session ran in (`ui`, `values`, a sim
     * run's `sessions`) were recorded as projects of their own; these put them back together.
     */
    val ALIASES: Map<String, List<String>> = mapOf(
        "Newsletter" to listOf("Reddit-Newsletter", "reddit_newsletter"),
        "Goosepipe" to listOf("goosepipe"),
        "JLauncher" to listOf("olauncher", "mac", "ui", "values", "main", "src", "app"),
        "Meowfia" to listOf("Mafia", "meowfia", "sessions", "site", "sim"),
        "Massage" to listOf("james-massage", "James Massage"),
        "Tama" to listOf("tama", "Tamagotchi"),
        "T3" to listOf("t3-mod", "t3code", "T3 Mod"),
    )

    private val byAlias: Map<String, String> =
        ALIASES.flatMap { (name, aliases) -> (aliases + name).map { norm(it) to name } }.toMap()

    /** The name [name] is recorded under from now on: the project an alias means, else [name] as it is */
    fun canonical(name: String): String = byAlias[norm(name)] ?: name.trim()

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

}
