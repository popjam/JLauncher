package app.olauncher.ui

import android.content.Context
import androidx.fragment.app.Fragment
import app.olauncher.helper.RowLocks
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.FolderPaths
import app.olauncher.t3.T3Lock
import app.olauncher.helper.ListSearch

/**
 * One folder in a project's tree ([ProjectFolders]): its [name] (the last part of its [path], and the
 * key its row is kept under in its parent's order), [title] and pixel [icon] in [color] (null: the
 * project's), and what it is ([kind]):
 * - [Kind.Children]: a list of child folders (hand-ordered: hold-drag, Hide);
 * - [Kind.Data]: a list page of an existing [DataLists] source and key (natural order, search);
 * - [Kind.Page]: a card page (Takings, Your use);
 * - [Kind.Custom]: a page of its own swiped to among its list siblings (Tama's Play and Tools);
 * - [Kind.Link]: something done on a tap (open a site, the game).
 *
 * [hint] is the short live text on the right of its row ("Thu 2pm", "42"); it runs off the main
 * thread, so read only what's cached. [actions] are the rows pinned at the top of its list page
 * ("Add voucher", "Sign in"). [settings] are the folder's own settings rows on Settings › Projects ›
 * the folder (Clients' Sort); a [Kind.Data] folder always has a page there, with the Search row.
 *
 * [hintTarget], for a hint about one item (Updates "88%", Appointments "Thu 2pm"), says where
 * that item is ([HintTarget]): tapping the hint (the right part of the row) jumps there, through each
 * folder on the way, so Back unwinds it a level at a time. Like [hint] it runs off the main thread.
 * Hints that are only a count (Clients "42") have none, and their rows open the folder as usual.
 */
internal class Folder(
    val name: String,
    val title: (Context) -> String,
    val icon: String,
    val kind: Kind,
    val color: Int? = null,
    val hint: ((Context) -> String?)? = null,
    val actions: (Context) -> List<ListAction> = { emptyList() },
    val settings: ((SettingsFragment) -> SettingsBaseFragment.Rows)? = null,
    /** Cross-tree search rows for a folder whose search box is always shown (e.g. Tama Encyclopedia) */
    val searchRows: ((Context, String) -> List<DataRow>)? = null,
    val hintTarget: ((Context) -> HintTarget?)? = null,
    val projectSettings: Boolean = false,
    val shown: ((Context) -> Boolean)? = null,
    val settingsPage: String? = null,
    val onShown: ((Fragment) -> Unit)? = null,
    val lock: NavRoute? = null,
    val settingsTo: ((Fragment) -> NavRoute?)? = null,
) {
    sealed class Kind {
        class Children(val children: List<Folder>) : Kind()
        class Data(val sourceId: String, val key: String = "") : Kind()
        class Page(val route: (Fragment) -> NavRoute?) : Kind()
        class Link(val open: (Fragment) -> Unit) : Kind()
        /**
         * A page of its own in the siblings' pager: [make] builds it (its path is in its [DataLists.KEY] argument).
         * Its [children] (Tama's Tools pages) are pages below it, swiped between, that it lists itself.
         */
        class Custom(val make: () -> Fragment, val children: List<Folder> = emptyList()) : Kind()
    }

    /** Where it is: `massage/appointments/upcoming`; set when its project is registered */
    lateinit var path: String
        internal set

    /** Whether it's swiped to among its siblings (a list page or a custom page) rather than a card page or a link */
    val isList get() = kind is Kind.Children || kind is Kind.Data || kind is Kind.Custom

    val children: List<Folder> get() = when (kind) {
        is Kind.Children -> kind.children
        is Kind.Custom -> kind.children
        else -> emptyList()
    }
}

/**
 * Where a folder row's hint leads ([Folder.hintTarget]): [route] (the item's card page) if there is
 * one, else [open] run on the page the hint was tapped on (a sheet, an issue that may need downloading
 * first). With neither, folder [path]'s page itself is the item (Meowfia's Lab, Tama's Play). [path] is
 * where the item lives (anywhere below the row's own folder, or the folder itself).
 */
internal class HintTarget(val path: String, val route: NavRoute? = null, val open: ((Fragment) -> Unit)? = null)

/**
 * Projects as a file system: each project ([ProjectRegistry]) is a tree of [Folder]s, opened as list
 * pages of the [DataLists.FOLDER] source keyed by path. The Projects list opens a project's root
 * (`DataLists.route(context, DataLists.FOLDER, "massage")`); its rows are its children, and so on down
 * to the items, which open card pages.
 *
 * - Siblings (swiping left and right): the parent's list children ([Kind.Children], [Kind.Data]) in
 *   the parent's arranged order, without hidden ones; projects swipe through the Projects list's order.
 * - Parent (swiping up): the parent folder; a project's is the Projects list.
 * - Settings (holding the title): Settings › Projects › the path ([ProjectSettingsPage]), or the
 *   project's for a plain folder with nothing to set ([FolderPaths.settingsOf]).
 *
 * A project's tree is registered with [register] (the trees are built in each project's own file,
 * e.g. [massageFolders]). See `.dev/folders/API.md`.
 */
internal object ProjectFolders {

    private val roots = LinkedHashMap<String, Folder>()
    private val byPath = HashMap<String, Folder>()

    /** Adds (or replaces) a project's tree; [root]'s name is the project's id */
    fun register(root: Folder) {
        synchronized(this) {
            byPath.keys.filter { FolderPaths.project(it) == root.name }.forEach { byPath.remove(it) }
            roots[root.name] = root
            fun walk(folder: Folder, path: String) {
                folder.path = path
                byPath[path] = folder
                folder.children.forEach { walk(it, FolderPaths.child(path, it.name)) }
            }
            walk(root, root.name)
        }
    }

    private var registered = false

    /** The trees of the built-in projects, registered the first time any is asked for */
    private fun ensure() {
        if (registered) return
        synchronized(this) {
            if (registered) return
            registered = true
            listOf(statsFolders(), massageFolders(), newsletterFolders(), goosepipeFolders(), jlauncherFolders(), meowfiaFolders(), tamaFolders(), t3Folders()).forEach { register(it) }
        }
    }

    fun find(path: String?): Folder? {
        if (path == null) return null
        ensure()
        return byPath[path]
    }

    /** The project [path] is in */
    fun project(path: String): Project? = ProjectRegistry.upgraded.firstOrNull { it.id == FolderPaths.project(path) }

    /**
     * Jumps to [target] from [from] like any other jump ([Nav.open]): only the item is opened, so Back
     * returns to [from] and swiping up climbs the item's folders.
     */
    fun openHint(from: Fragment, target: HintTarget) {
        val context = from.context ?: return
        if (RowGate.refusesPath(context, target.path)) return
        when {
            target.route != null -> Nav.open(from, target.route)
            target.open != null -> target.open.invoke(from)
            else -> Nav.open(from, route(context, target.path))
        }
    }

    /** The page of folder [path] (a project's root too) */
    fun route(context: Context, path: String): NavRoute = DataLists.route(context, DataLists.FOLDER, path)

    /** Where a folder's order and hidden children are kept */
    fun arrangeName(path: String) = "folder.$path"

    fun color(path: String): Int = find(path)?.color ?: project(path)?.color ?: Style.Palette.GOLD

    /** [folder]'s children in their arranged order (hidden ones included) */
    fun ordered(context: Context, folder: Folder): List<Folder> {
        val byName = folder.children.associateBy { it.name }
        return Arrangement.order(context, arrangeName(folder.path), folder.children.map { it.name }).mapNotNull { byName[it] }
    }

    /** The names of [folder]'s hidden children */
    fun hidden(context: Context, folder: Folder): Set<String> =
        Arrangement.hidden(context, arrangeName(folder.path)).filterTo(HashSet()) { name -> folder.children.any { it.name == name } }

    /** The paths swiped between from [path] */
    fun siblings(context: Context, path: String): List<String> {
        val parentPath = FolderPaths.parent(path)
        if (parentPath == null) {
            val natural = ListSources.projects(context).map { it.project.id }
            return ListSources.pagerOrder(context, ListPages.PROJECTS, natural, path).filter { find(it) != null }.ifEmpty { listOf(path) }
        }
        val parent = find(parentPath) ?: return listOf(path)
        val order = Arrangement.order(context, arrangeName(parentPath), parent.children.map { it.name })
        val lists = parent.children.filter { it.isList }.mapTo(HashSet()) { it.name }
        val locked = parent.children.filter { it.path != path && lockedSurface(context, it) != null }.mapTo(HashSet()) { it.name }
        val names = parent.children.map { it.name }
        val gone = unreachable(parent.children, path, { it.shown?.invoke(context) != false }, { RowGate.until(context, it) != null })
        val closed = names - RowLocks.behindLock(parentPath, behindT3Lock(context, parentPath), names).toSet()
        return FolderPaths.siblings(parentPath, order, hidden(context, parent) + locked + closed + gone, lists, path)
    }

    fun unreachable(children: List<Folder>, path: String, shown: (Folder) -> Boolean, locked: (NavRoute) -> Boolean): Set<String> =
        children.filter { child ->
            child.path != path && (!shown(child) || child.kind is Folder.Kind.Children && child.lock?.let(locked) == true)
        }.mapTo(HashSet()) { it.name }

    fun gates(path: String): List<NavRoute> {
        val parts = path.split('/')
        return parts.indices.mapNotNull { find(parts.take(it + 1).joinToString("/")) }.filter { it.kind is Folder.Kind.Children }.mapNotNull { it.lock }
    }

    /** Where pulling up from [path] goes: its parent folder, or for a project the Projects list */
    fun parentRoute(from: Fragment, path: String): NavRoute? {
        val context = from.context ?: return null
        // The experimental activity has only Tama's own pages: nothing above them (pulling down finishes it)
        if (!app.olauncher.tama.TamaCore.isMain && FolderPaths.isProject(FolderPaths.parent(path) ?: return null)) return null
        return FolderPaths.parent(path)?.let { route(context, it) } ?: Routes.list(from, ListPages.PROJECTS) ?: Routes.home()
    }

    /** The settings page (a path) for [path]: its own, or its project's ([FolderPaths.settingsOf]) */
    fun settingsPath(context: Context, path: String): String {
        val folder = find(path) ?: return FolderPaths.project(path)
        if (folder.projectSettings || folder.settingsTo != null) return FolderPaths.project(path)
        val kind = when {
            FolderPaths.isProject(path) -> FolderPaths.Kind.PROJECT
            folder.kind is Folder.Kind.Data -> FolderPaths.Kind.DATA
            else -> FolderPaths.Kind.FOLDER
        }
        return FolderPaths.settingsOf(path, kind, folder.settings != null, folder.children.isNotEmpty() && hidden(context, folder).isNotEmpty())
    }

    fun settingsRoute(from: Fragment, path: String): NavRoute? {
        val context = from.context ?: return null
        find(path)?.settingsTo?.let { return it(from) }
        find(path)?.settingsPage?.let { return Routes.settings(from, it) }
        return Routes.itemSettings(from, SettingsFragment.PROJECTS, settingsPath(context, path))
    }

    /** Whether [path] has a settings page of its own (rather than its project's) */
    fun hasOwnSettings(context: Context, path: String) = settingsPath(context, path) == path

    /** The list a [Kind.Data] folder shows, as a source and key */
    private fun data(path: String): Folder.Kind.Data? = find(path)?.kind as? Folder.Kind.Data

    /** The search setting's list for [path]: the real list it shows (so a list reached two ways shares it) */
    fun searchId(path: String): String? = data(path)?.let { DataLists.searchId(it.sourceId, it.key) }

    /** The [DataLists.FOLDER] source: a folder's rows are its children; a data folder's, its list's */
    fun source() = DataLists.Source(
        title = { context, path -> find(path)?.title?.invoke(context) ?: project(path)?.name.orEmpty() },
        icon = { _, path -> find(path)?.icon ?: project(path)?.icon ?: StatIcons.FOLDER },
        iconColor = { _, path -> color(path) },
        siblings = { context, path -> siblings(context, path) },
        parent = { f, path -> parentRoute(f, path) },
        settings = { f, path -> settingsRoute(f, path) },
        arrangeName = { path -> find(path)?.takeIf { it.kind is Folder.Kind.Children }?.let { arrangeName(path) } },
        actions = { context, path ->
            val folder = find(path)
            val own = if (behindT3Lock(context, path)) emptyList() else folder?.actions?.invoke(context).orEmpty()
            val list = data(path)?.let { d -> DataLists.source(d.sourceId)?.actions?.invoke(context, d.key) }.orEmpty()
            own + list
        },
        headerAction = { context, path -> data(path)?.let { d -> DataLists.source(d.sourceId)?.headerAction?.invoke(context, d.key) } },
        searchable = { path -> find(path)?.searchRows != null || (data(path)?.let { d -> DataLists.source(d.sourceId)?.searchable?.invoke(d.key) } ?: false) },
        searchAlways = { path -> find(path)?.searchRows != null },
        searchRows = { context, path, query -> find(path)?.searchRows?.invoke(context, query) },
        searchId = { path -> searchId(path) },
        loadsWhenShown = { path -> data(path)?.let { d -> DataLists.source(d.sourceId)?.loadsWhenShown?.invoke(d.key) } ?: false },
        kept = { context, path -> data(path)?.let { d -> DataLists.source(d.sourceId)?.kept?.invoke(context, d.key) } },
        shown = { f, path ->
            find(path)?.onShown?.invoke(f)
            data(path)?.let { d -> DataLists.source(d.sourceId)?.shown?.invoke(f, d.key) }
        },
        reorder = { context, path, keys -> data(path)?.let { d -> DataLists.source(d.sourceId)?.reorder?.invoke(context, d.key, keys) } },
        moved = { context, path, keys, moved ->
            data(path)?.let { d -> DataLists.source(d.sourceId)?.moved?.invoke(context, d.key, keys, moved) }
        },
        reorders = { path -> data(path)?.let { d -> DataLists.source(d.sourceId)?.reorders?.invoke(d.key) } ?: false },
        load = { context, path ->
            val folder = find(path)
            when (val kind = folder?.kind) {
                is Folder.Kind.Data -> DataLists.source(kind.sourceId)?.load?.invoke(context, kind.key).orEmpty()
                is Folder.Kind.Children -> childRows(context, path, kind).also { if (!behindT3Lock(context, path)) preloadShown(context, kind.children) }
                else -> emptyList()
            }
        },
    )

    fun live(path: String): DataLists.Live? = data(path)?.let { DataLists.source(it.sourceId)?.live }

    private fun behindT3Lock(context: Context, path: String): Boolean =
        path == ProjectRegistry.T3 && RowGate.folderLocked(context, path)

    private fun childRows(context: Context, path: String, kind: Folder.Kind.Children): List<DataRow> {
        val shown = kind.children.filter { it.shown?.invoke(context) != false }
        val open = RowLocks.behindLock(path, behindT3Lock(context, path), shown.map { it.name }).toSet()
        return shown.filter { it.name in open }.map { child -> if (behindT3Lock(context, path)) requestsRow(context, child) else childRow(context, child) }
    }

    private fun requestsRow(context: Context, inbox: Folder): DataRow = DataRow(inbox.name, inbox.title(context), inbox.icon, color(inbox.path), T3FolderHints.requests(context),
        open = DataLists.route(context, T3Lists.INBOX, T3Lists.REQUESTS))

    fun redoRows(context: Context, path: String) {
        val kind = find(path)?.kind as? Folder.Kind.Children ?: return
        DataLists.redo(DataLists.FOLDER, path) { childRows(context, path, kind) }
    }

    private fun preloadShown(context: Context, children: List<Folder>) = children.forEach { child ->
        val d = child.kind as? Folder.Kind.Data ?: return@forEach
        val source = DataLists.source(d.sourceId) ?: return@forEach
        if (source.preloads && source.loadsWhenShown(d.key)) DataLists.preload(context, DataLists.FOLDER, child.path, source.preloadFreshMs)
    }

    /** A child's row: its icon in its colour, its title and its hint; tapped, its page (or what it does) */
    private fun lockedSurface(context: Context, folder: Folder): T3Lock.Surface? =
        T3Gate.folderSurface(folder.path)?.takeIf { T3Lock.lockedFor(context, it) != null }

    private fun childRow(context: Context, child: Folder): DataRow {
        val hint = child.hint?.let { h -> runCatching { h(context) }.getOrNull() }
        val color = color(child.path)
        val title = child.title(context)
        lockedSurface(context, child)?.let { surface ->
            val route = route(context, child.path)
            return DataRow(child.name, title, child.icon, color, hint, locked = true,
                onTap = { f -> if (f.context?.let { T3Gate.refusesSurface(it, surface) } == false) Nav.open(f, route) })
        }
        val hintTap = hintTap(context, child, hint)
        val gate = child.lock
        if (gate != null && child.kind is Folder.Kind.Children) {
            val route = route(context, child.path)
            return DataRow(child.name, title, child.icon, color, hint,
                onTap = { f -> f.context?.let { Nav.open(f, if (RowGate.until(it, gate) != null) gate else route) } },
                hintTap = hintTap.takeIf { RowGate.until(context, gate) == null }, lock = { gate })
        }
        return when (val kind = child.kind) {
            is Folder.Kind.Children, is Folder.Kind.Data, is Folder.Kind.Custom -> DataRow(child.name, title, child.icon, color, hint, open = route(context, child.path), hintTap = hintTap)
            is Folder.Kind.Page -> DataRow(child.name, title, child.icon, color, hint, onTap = { f -> Nav.open(f, kind.route(f)) }, hintTap = hintTap, lock = { f -> kind.route(f) })
            is Folder.Kind.Link -> DataRow(child.name, title, child.icon, color, hint, onTap = { f -> kind.open(f) }, hintTap = hintTap)
        }
    }

    /**
     * What tapping [folder]'s [hint] does, from the page of its parent: jump to its [Folder.hintTarget].
     * Null (the row's own tap) without a hint shown or a target. Reads cached data: call off the main thread.
     */
    fun hintTap(context: Context, folder: Folder, hint: String?): ((Fragment) -> Unit)? {
        if (hint == null) return null
        val target = folder.hintTarget?.let { t -> runCatching { t(context) }.getOrNull() } ?: return null
        return { f -> openHint(f, target) }
    }

    // --- Building trees ---

    fun folder(name: String, title: Int, icon: String, children: List<Folder>, hint: ((Context) -> String?)? = null,
               actions: (Context) -> List<ListAction> = { emptyList() }, settings: ((SettingsFragment) -> SettingsBaseFragment.Rows)? = null,
               searchRows: ((Context, String) -> List<DataRow>)? = null, hintTarget: ((Context) -> HintTarget?)? = null) =
        Folder(name, { it.getString(title) }, icon, Folder.Kind.Children(children), hint = hint, actions = actions, settings = settings, searchRows = searchRows,
            hintTarget = hintTarget)

    fun data(name: String, title: Int, icon: String, sourceId: String, key: String = "", hint: ((Context) -> String?)? = null,
             actions: (Context) -> List<ListAction> = { emptyList() }, settings: ((SettingsFragment) -> SettingsBaseFragment.Rows)? = null,
             hintTarget: ((Context) -> HintTarget?)? = null, projectSettings: Boolean = false) =
        Folder(name, { it.getString(title) }, icon, Folder.Kind.Data(sourceId, key), hint = hint, actions = actions, settings = settings, hintTarget = hintTarget,
            projectSettings = projectSettings)

    fun page(name: String, title: Int, icon: String, hint: ((Context) -> String?)? = null, hintTarget: ((Context) -> HintTarget?)? = null,
             route: (Fragment) -> NavRoute?) =
        Folder(name, { it.getString(title) }, icon, Folder.Kind.Page(route), hint = hint, hintTarget = hintTarget)

    /** A page of its own ([make]), swiped to among its list siblings */
    fun custom(name: String, title: Int, icon: String, hint: ((Context) -> String?)? = null, hintTarget: ((Context) -> HintTarget?)? = null,
               children: List<Folder> = emptyList(), color: Int? = null, make: () -> Fragment) =
        Folder(name, { it.getString(title) }, icon, Folder.Kind.Custom(make, children), color = color, hint = hint, hintTarget = hintTarget)

    /** The custom page for folder [path] in a siblings' pager, if it is one */
    fun customPage(path: String): Fragment? = (find(path)?.kind as? Folder.Kind.Custom)?.make?.invoke()?.apply {
        arguments = (arguments ?: android.os.Bundle()).apply { putString(DataLists.KEY, path) }
    }

    fun link(name: String, title: Int, icon: String, hint: ((Context) -> String?)? = null, hintTarget: ((Context) -> HintTarget?)? = null,
             color: Int? = null, open: (Fragment) -> Unit) =
        Folder(name, { it.getString(title) }, icon, Folder.Kind.Link(open), color = color, hint = hint, hintTarget = hintTarget)

    /** A project's root: its name and icon from the registry. Its [hint] and [hintTarget] are the Projects list row's. */
    fun root(projectId: String, children: List<Folder>, hint: ((Context) -> String?)? = null, actions: (Context) -> List<ListAction> = { emptyList() },
             settings: ((SettingsFragment) -> SettingsBaseFragment.Rows)? = null, hintTarget: ((Context) -> HintTarget?)? = null, onShown: ((Fragment) -> Unit)? = null): Folder {
        val project = ProjectRegistry.upgraded.first { it.id == projectId }
        return Folder(projectId, { project.name }, project.icon, Folder.Kind.Children(children), hint = hint, actions = actions, settings = settings,
            hintTarget = hintTarget, onShown = onShown)
    }

    /** A website row: opens [url] in the browser */
    fun website(url: String, title: Int = R.string.folder_website) = link("website", title, FolderIcons.GLOBE) { f -> f.openLink(url) }

    /** Search › Auto / On / Off for the list [searchId], on a settings page */
    fun searchRow(page: SettingsBaseFragment, searchId: String): SettingItem {
        val context = page.requireContext()
        val modes = listOf(ListSearch.Mode.AUTO, ListSearch.Mode.ON, ListSearch.Mode.OFF)
        val labels = listOf(R.string.search_auto, R.string.on, R.string.off).map { context.getString(it) }
        return page.segment("search.$searchId", context.getString(R.string.search), R.string.info_list_search, labels,
            modes.indexOf(ListSearch.mode(context, searchId))) { i ->
            ListSearch.setMode(context, searchId, modes[i])
            page.render()
        }
    }
}

/** Opens [url] in the browser */
internal fun Fragment.openLink(url: String) {
    runCatching {
        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
