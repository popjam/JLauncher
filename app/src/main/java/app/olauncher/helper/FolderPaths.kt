package app.olauncher.helper

/**
 * Pure rules for the project folders ([app.olauncher.ui.ProjectFolders]), over paths like `massage`,
 * `massage/appointments` and `massage/appointments/upcoming`: a path's parent, its project and name,
 * the folders swiped between beside it, and which settings page holding its title opens.
 */
object FolderPaths {

    /** `massage/appointments` → `massage`; a project (no `/`) has none */
    fun parent(path: String): String? = path.substringBeforeLast('/', "").ifEmpty { null }

    /** The project a path is in: its first part */
    fun project(path: String): String = path.substringBefore('/')

    /** A path's last part (the key its row is kept under in its parent's arrangement) */
    fun name(path: String): String = path.substringAfterLast('/')

    fun child(parent: String, name: String): String = "$parent/$name"

    /** Whether [path] is a project itself rather than a folder in one */
    fun isProject(path: String): Boolean = '/' !in path

    /**
     * The paths swiped between from [opened]: its parent's children that are lists ([lists], by name) in
     * [order] (the parent's arranged order, hidden ones included), without the [hidden] ones except
     * [opened] itself. For a project, [parent] is null and the names are the project ids.
     */
    fun siblings(parent: String?, order: List<String>, hidden: Set<String>, lists: Set<String>, opened: String): List<String> {
        val openedName = name(opened)
        return ListRows.pagerOrder(order.filter { it in lists }, hidden, openedName)
            .map { if (parent == null) it else child(parent, it) }
    }

    /**
     * The folder pages opened, in turn, to go from [from] down to [to] by hand: each path below [from]
     * down to [to] itself (from the Projects list, [from] null: from [to]'s project down). Empty when
     * [to] is [from]; when [to] isn't under [from], the whole way down from its project.
     */
    fun between(from: String?, to: String): List<String> {
        val parts = to.split('/')
        val all = parts.indices.map { parts.subList(0, it + 1).joinToString("/") }
        if (from == null || !(to == from || to.startsWith("$from/"))) return all
        return all.filter { it.length > from.length }
    }

    /** What a folder is, for [settingsOf] */
    enum class Kind { PROJECT, DATA, FOLDER }

    /**
     * The settings page (a path) holding [path]'s title opens: a project's and a data folder's own; a
     * folder of folders' own only when it has settings rows of its own ([ownRows]) or hidden children,
     * else its project's.
     */
    fun settingsOf(path: String, kind: Kind, ownRows: Boolean, hiddenChildren: Boolean): String = when (kind) {
        Kind.PROJECT, Kind.DATA -> path
        Kind.FOLDER -> if (ownRows || hiddenChildren) path else project(path)
    }
}
