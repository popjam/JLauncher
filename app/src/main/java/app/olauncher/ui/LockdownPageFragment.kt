package app.olauncher.ui

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import app.olauncher.helper.Formats
import app.olauncher.R
import app.olauncher.assistant.AssistantSync
import app.olauncher.data.AppModel
import app.olauncher.helper.AppPause
import app.olauncher.helper.AssistantLockdown
import app.olauncher.t3.T3AssistantStore
import app.olauncher.helper.BlockItems
import app.olauncher.helper.Limits
import app.olauncher.helper.Lists
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownSync
import app.olauncher.helper.Favicons
import app.olauncher.helper.NewApps
import app.olauncher.helper.appUsagePermissionGranted
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getAppsList
import app.olauncher.helper.isAccessServiceEnabled
import app.olauncher.helper.InstalledApps
import androidx.core.view.isVisible
import app.olauncher.helper.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Lockdown's long lists, each a page of its own, by [PAGE]: the apps and websites, blocked first and the
 * rest by a week's screen time, with a button for each device on each (tap to block, hold for hardcore:
 * blocked even on breaks); and Limits, each app's limits ([APP] opens one app's straight away).
 *
 * Anything that makes lockdown stricter is done straight away, and anything that loosens it goes through
 * the unlock (while lockdown is on). Things blocked here by mistake can be unblocked again while the page
 * is open.
 */
class LockdownPageFragment : LockdownBaseFragment() {

    companion object {
        const val PAGE = "page"
        const val PKG = "pkg"
        const val BLOCKS = "blocks"
        const val LIMITS = "limits"
        const val APP = "app"

        /** Rows made when the page opens, and how many more each frame after */
        private const val FIRST_ROWS = 14
        private const val ROWS_PER_FRAME = 8

        /** Phone apps' icons, read off the main thread once and kept while JLauncher runs */
        private val iconCache = java.util.concurrent.ConcurrentHashMap<String, android.graphics.drawable.Drawable.ConstantState>()
        private val noIcon: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        private val iconLoader = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "app-icons").apply { isDaemon = true } }
    }

    /** An icon with no state of its own to copy: the same drawable each time */
    private class SingleIcon(private val drawable: android.graphics.drawable.Drawable) : android.graphics.drawable.Drawable.ConstantState() {
        override fun newDrawable() = drawable
        override fun getChangingConfigurations() = 0
    }

    private val page get() = arguments?.getString(PAGE)?.takeIf { it in listOf(BLOCKS, LIMITS, APP) } ?: BLOCKS
    private val pkg get() = arguments?.getString(PKG).orEmpty()

    /** Every app, once read */
    private var apps: List<AppModel.App>? = null
    private var query = ""

    private val limitList = HoldList<String>(onRemove = { removeLimits(it) })
    override val holdLists: List<HoldList<*>> get() = listOf(limitList)

    override fun title(): String = when (page) {
        BLOCKS -> getString(R.string.lockdown_apps_and_sites)
        LIMITS -> getString(R.string.limits)
        else -> appLabel(pkg)
    }

    override fun icon() = when {
        page == LIMITS -> StatIcons.LOCK
        !Lists.on(requireContext()) -> null
        page == BLOCKS -> SettingsIcons.APPS
        else -> StatIcons.LOCK
    }

    override val parentRoute: NavRoute?
        get() = if (page == APP && context?.let(Lists::on) == true) NavRoute(R.id.lockdownPageFragment,
            androidx.core.os.bundleOf(PAGE to LIMITS, PKG to null), getString(R.string.limits)) else super.parentRoute

    override fun top(): View? = when (page) {
        BLOCKS -> box(requireContext(), R.string.lockdown_search_or_add, { query = it; searchChanged() }) { addSite(it) }
        LIMITS -> box(requireContext(), R.string.lockdown_search_apps, { query = it; render() })
        else -> null
    }

    override fun onViewCreated(view: View, savedInstanceState: android.os.Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            apps = getAppsList(requireContext(), prefs, includeRegularApps = true, includeHiddenApps = true)
                .filterIsInstance<AppModel.App>().distinctBy { it.appPackage }
            if (page == BLOCKS) {
                val app = requireContext().applicationContext
                weekUse = withContext(Dispatchers.IO) {
                    InstalledApps.packages(app)
                    Limits.averageUse(app)
                }
            }
            render()
        }
        if (page == APP || page == LIMITS) Limits.refresh(requireContext()) { main.post { render() } }
        if (page == APP && savedInstanceState == null && !Lists.on(requireContext())) main.post { if (isAdded) appSheet(pkg) }
    }

    private fun appLabel(pkg: String): String = apps?.firstOrNull { it.appPackage == pkg }?.appLabel ?: runCatching {
        val pm = requireContext().packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    override fun build() {
        when (page) {
            BLOCKS -> blocksPage()
            LIMITS, APP -> when {
                !Lists.on(requireContext()) -> limitsPage()
                page == APP -> present(appLimitRows(pkg))
                else -> limitRows()
            }
        }
    }

    private fun matchesQuery(text: String) = query.isBlank() || text.lowercase(Locale.getDefault()).contains(query.trim().lowercase(Locale.getDefault()))

    // --- Apps and websites ---

    /** An app or site on the page: where it is, and its item in the list if it has one */
    private data class Entry(val kind: BlockItems.Kind, val name: String, val pkg: String?, val bundle: String?, val tvName: String?, val item: BlockItems.Item?) {
        /** Worked out once: it's looked up for every row on every pass */
        val id = BlockItems.idFor(kind, name)
    }

    private fun label(entry: Entry) = if (entry.id == AssistantLockdown.ID) getString(R.string.lockdown_assistant) else entry.name

    /** What was blocked anywhere when the page opened, which goes first; kept so rows don't move while they're changed */
    private var blockedAtOpen: Set<String>? = null

    /** Sites shown since the page opened, so one turned off everywhere stays until the page is left */
    private val sitesShown = mutableSetOf<String>()

    /** Each phone app's average use a day over the last week (ms); null until read */
    private var weekUse: Map<String, Long>? = null

    /** The list, with apps found on the Mac and the TV by name */
    private fun knownItems() = requireContext().let { BlockItems.known(prefs.lockdownItems, LockdownSync.macInstalled(it), LockdownSync.tvInstalled(it)) }

    /** Every site on the list, and every app on the phone, the Mac and the TV, one per name */
    private fun entries(items: Map<String, BlockItems.Item>): List<Entry> {
        val context = requireContext()
        val byId = linkedMapOf<String, Entry>()
        fun add(kind: BlockItems.Kind, name: String, pkg: String? = null, bundle: String? = null, tvName: String? = null) {
            val id = BlockItems.idFor(kind, name)
            val old = byId[id]
            byId[id] = old?.copy(pkg = old.pkg ?: pkg, bundle = old.bundle ?: bundle, tvName = old.tvName ?: tvName)
                ?: Entry(kind, items[id]?.name ?: name, pkg, bundle, tvName, items[id])
        }
        items.values.filter { it.kind == BlockItems.Kind.SITE && (it.shown || it.id in sitesShown) }.forEach { add(it.kind, it.name) }
        apps.orEmpty().filter { Lockdown.canBlock(context, it.appPackage) }.forEach { add(BlockItems.Kind.APP, it.appLabel, pkg = it.appPackage) }
        if (Lockdown.macPaired(context)) LockdownSync.macInstalled(context).forEach { (bundle, name) -> add(BlockItems.Kind.APP, name, bundle = bundle) }
        if (Lockdown.tvPaired(context)) LockdownSync.tvInstalled(context).forEach { add(BlockItems.Kind.APP, it, tvName = it) }
        if (T3AssistantStore.usable(context)) add(BlockItems.Kind.APP, AssistantLockdown.NAME, pkg = AssistantLockdown.PKG)
        // Apps blocked somewhere but not listed by any device now (a Mac app while the Mac isn't paired) still show
        items.values.filter { it.kind == BlockItems.Kind.APP && it.shown && it.id !in byId }.forEach { add(it.kind, it.name, it.pkg, it.bundle, it.tvName) }
        return byId.values.map { e -> e.copy(pkg = e.pkg ?: e.item?.pkg, bundle = e.bundle ?: e.item?.bundle, tvName = e.tvName ?: e.item?.tvName) }
    }

    /** The phone's launchable apps, read once for each time the page is built */
    private var installed: Set<String> = emptySet()

    /** Which devices each entry can be blocked on, worked out once for each time the page is built (by id, a bit per device) */
    private val canCache = HashMap<String, Int>()

    /**
     * Whether [entry] can be blocked on [device]: sites on the phone and the Mac, apps where they are. A
     * phone app with a website (Instagram) can be blocked on the Mac too, which blocks its website there.
     */
    private fun canBlockOn(entry: Entry, device: Lockdown.Device): Boolean {
        val bits = canCache.getOrPut(entry.id) {
            val context = requireContext()
            val site = entry.kind == BlockItems.Kind.SITE
            val pkg = entry.pkg
            val phone = site || (pkg != null && (pkg == AssistantLockdown.PKG || pkg in installed && Lockdown.canBlock(context, pkg)))
            val mac = site || entry.bundle != null || Limits.appSites(pkg).isNotEmpty() || entry.id == AssistantLockdown.ID
            val tv = !site && entry.tvName != null && entry.id != AssistantLockdown.ID
            (if (phone) 1 else 0) or (if (mac) 2 else 0) or (if (tv) 4 else 0)
        }
        return bits and when (device) {
            Lockdown.Device.PHONE -> 1
            Lockdown.Device.MAC -> 2
            Lockdown.Device.TV -> 4
        } != 0
    }

    private fun stateOn(entry: Entry, device: Lockdown.Device) = BlockItems.state(entry.item, device)

    /** Whether [entry] is blocked on any device it can be */
    private fun blocked(entry: Entry) = Lockdown.Device.values().any { canBlockOn(entry, it) && stateOn(entry, it) != BlockItems.State.OFF }

    /** The rows on the page by entry id, built or still to come, and which section each is in */
    private val rowsById = HashMap<String, View>()
    private val entriesById = LinkedHashMap<String, Entry>()
    private var blockedSection: List<Entry> = emptyList()
    private var restSection: List<Entry> = emptyList()
    private var shownPaired: Set<Lockdown.Device> = emptySet()
    /** Each section's "None" row, shown when nothing in it matches the search */
    private var blockedNone: View? = null
    private var restNone: View? = null
    /** The blocked section's title as shown, so its count can change in place */
    private var blockedTitle: String? = null
    /** The site typed into search that can be blocked from here, as last shown */
    private var typedShown: String? = null
    /** Rows still to build, a few each frame, so opening the page only builds a screenful */
    private val toBuild = ArrayDeque<Pair<Entry, View?>>()
    /** Changes each time the page is built, so rows queued for an older one are dropped */
    private var generation = 0

    private fun blocksPage() {
        val context = requireContext()
        if (apps == null) return
        NewApps.checkAll(context, prefs)
        generation++
        toBuild.clear()
        rowsById.clear()
        entriesById.clear()
        canCache.clear()
        installed = InstalledApps.packages(context)
        val items = knownItems()
        val paired = Lockdown.deviceList(context).toSet()
        shownPaired = paired
        val all = entries(items)
        val first = blockedAtOpen ?: all.filter { blocked(it) }.map { it.id }.toSet().also { blockedAtOpen = it }
        sitesShown += all.filter { it.kind == BlockItems.Kind.SITE }.map { it.id }
        val use = weekUse.orEmpty()
        val byUse = context.appUsagePermissionGranted()
        fun used(e: Entry) = e.pkg?.let { use[it] } ?: 0L
        // Most used first; apps with no phone use (Mac and TV ones) after, by name
        val order = compareBy<Entry>({ if (byUse) -used(it) else 0L }, { if (byUse && it.pkg == null) 1 else 0 }, { label(it).lowercase(Locale.getDefault()) })
        // Every row is made, those not matching the search hidden, so typing only shows and hides them
        val listed = all.filter { Lockdown.Device.values().any { d -> canBlockOn(it, d) } }
        listed.forEach { entriesById[it.id] = it }

        // A site typed into search can be blocked from here
        val typed = typedSite(all)
        typedShown = typed
        look = if (Lists.on(context)) AppLooks.ListLook(context) else null
        if (typed != null) present(row("addSite", getString(R.string.lockdown_block_site, typed), R.string.info_lockdown_block_site) { addSite(typed) })

        val blockedSites = listed.filter { it.id in first && it.kind == BlockItems.Kind.SITE }.sortedBy { it.name }
        val blockedApps = listed.filter { it.id in first && it.kind == BlockItems.Kind.APP }.sortedWith(order)
        blockedSection = blockedSites + blockedApps
        restSection = listed.filter { it.id !in first }.sortedWith(compareBy<Entry> { if (it.kind == BlockItems.Kind.SITE) 0 else 1 }.then(order))

        // A screenful made now (all of them when coming back to a scrolled place), the rest just after
        var budget = if (restoringScroll) Int.MAX_VALUE else FIRST_ROWS
        // In order (hidden ones too), so rows made later go after them and clearing the search keeps the order
        fun rowsFor(section: List<Entry>): List<SettingItem> {
            val out = mutableListOf<SettingItem>()
            for (e in section) {
                if (budget <= 0) break
                val visible = matchesQuery(label(e))
                if (visible) budget--
                out += SettingView(entryRow(e).also { it.isVisible = visible; rowsById[e.id] = it }, "item:" + e.id)
            }
            return out
        }
        val blockedRows = rowsFor(blockedSection)
        val restRows = rowsFor(restSection)

        blockedTitle = blockedTitleText()
        present(Rows(listOfNotNull(SettingLabel(blockedTitle!!), if (look == null) SettingView(blockColumnsHeader(), "columns") else null) +
            blockedRows + empty("noBlocked", R.string.settings_nothing_blocked)) { views ->
            blockedNone = views["noBlocked"]
        }, headings = true)
        present(Rows(listOf(SettingLabel(getString(R.string.lockdown_not_blocked))) +
            listOfNotNull(if (!byUse) row("usageAccess", getString(R.string.lockdown_allow_usage_access), R.string.info_lockdown_usage_order) {
                runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            } else null) +
            restRows + empty("noApps", R.string.settings_no_apps)) { views ->
            restNone = views["noApps"]
        }, headings = true)
        showNoneRows()

        // The rest, in order, each placed after the one before it in its section
        listOf(blockedSection to blockedNone, restSection to restNone).forEach { (section, none) ->
            section.filter { it.id !in rowsById }.forEach { toBuild.addLast(it to none) }
        }
        if (toBuild.isNotEmpty()) buildMoreLater(generation)
    }

    /** Builds a few more of the queued rows each frame */
    private fun buildMoreLater(gen: Int) {
        android.view.Choreographer.getInstance().postFrameCallback {
            if (gen != generation || view == null || !isAdded) return@postFrameCallback
            repeat(ROWS_PER_FRAME) {
                val (entry, none) = toBuild.removeFirstOrNull() ?: return@postFrameCallback
                val into = none?.parent as? ViewGroup ?: return@repeat
                val row = entryRow(entry).also { it.isVisible = matchesQuery(label(entry)) }
                into.addView(row, into.indexOfChild(none))
                rowsById[entry.id] = row
            }
            if (toBuild.isNotEmpty()) buildMoreLater(gen)
        }
    }

    private fun typedSite(all: Collection<Entry>) =
        Limits.cleanSite(query)?.takeIf { query.contains('.') && all.none { e -> e.kind == BlockItems.Kind.SITE && e.name == it } }

    private fun blockedTitleText() = getString(R.string.lockdown_blocked_section, blockedSection.filter { matchesQuery(label(it)) }.count { blocked(it) })

    /** "None" under a section with nothing matching the search */
    private fun showNoneRows() {
        blockedNone?.isVisible = blockedSection.none { matchesQuery(label(it)) }
        restNone?.isVisible = restSection.none { matchesQuery(label(it)) }
    }

    /** Puts the blocked section's title right after a change, without building the page again */
    private fun updateBlockedTitle() {
        val old = blockedTitle ?: return
        val new = blockedTitleText()
        if (new == old) return
        findText(cards, old)?.text = new
        blockedTitle = new
    }

    private fun findText(group: ViewGroup, text: String): android.widget.TextView? {
        for (i in 0 until group.childCount) {
            when (val child = group.getChildAt(i)) {
                is android.widget.TextView -> if (child.text?.toString() == text) return child
                is ViewGroup -> findText(child, text)?.let { return it }
            }
        }
        return null
    }

    /** Typing in search: rows already made are shown or hidden, unless a site to block comes or goes */
    private fun searchChanged() {
        if (page != BLOCKS || entriesById.isEmpty() || typedSite(entriesById.values) != typedShown) return render()
        rowsById.forEach { (id, row) -> row.isVisible = entriesById[id]?.let { matchesQuery(label(it)) } ?: true }
        showNoneRows()
        updateBlockedTitle()
    }

    /** [id]'s row made again after it was switched, in its place; the rest of the page stays */
    private fun updateRow(id: String) {
        val old = entriesById[id] ?: return render()
        val item = knownItems()[id]
        val entry = old.copy(item = item, pkg = old.pkg ?: item?.pkg, bundle = old.bundle ?: item?.bundle, tvName = old.tvName ?: item?.tvName)
        entriesById[id] = entry
        blockedSection = blockedSection.map { if (it.id == id) entry else it }
        restSection = restSection.map { if (it.id == id) entry else it }
        canCache.remove(id)
        val view = rowsById[id]
        val parent = view?.parent as? ViewGroup
        if (view != null && parent != null) {
            val index = parent.indexOfChild(view)
            val row = entryRow(entry).also { it.visibility = view.visibility }
            parent.removeViewAt(index)
            parent.addView(row, index, view.layoutParams)
            rowsById[id] = row
        } else for (i in toBuild.indices) if (toBuild[i].first.id == id) toBuild[i] = entry to toBuild[i].second
        updateBlockedTitle()
        afterRender()
    }

    /** An app or site: its icon, name and use (an app's websites, blocked with it), and a button for each device */
    private fun entryRow(entry: Entry): View {
        val context = requireContext()
        val paired = shownPaired
        val use = weekUse.orEmpty()
        val buttons = Lockdown.Device.values().map { device ->
            BlockButton(device, if (canBlockOn(entry, device)) stateOn(entry, device) else BlockItems.State.OFF,
                usable = canBlockOn(entry, device) && device in paired,
                onTap = { tap(entry.id, device) }, onHold = { hold(entry.id, device) })
        }
        val sites = Limits.appSites(entry.pkg).takeIf { entry.kind == BlockItems.Kind.APP }.orEmpty()
        val time = entry.pkg?.let { use[it] }?.takeIf { it >= 60_000L }?.let { getString(R.string.lockdown_a_day, Formats.duration(it)) }
        val where = if (entry.kind == BlockItems.Kind.APP && entry.pkg == null)
            listOfNotNull(getString(R.string.lockdown_device_mac).takeIf { entry.bundle != null }, getString(R.string.lockdown_device_tv).takeIf { entry.tvName != null }).joinToString(", ")
                .takeIf { it.isNotEmpty() } else null
        val note = listOfNotNull(time, where, sites.joinToString(", ").ifEmpty { null }).joinToString(" · ").ifEmpty { null }
        look?.let { return blockIconRow(iconGrid(entry), iconColor(entry, it), label(entry), note, buttons) }
        return blockRow(iconFor(entry), label(entry), note, buttons)
    }

    private var look: AppLooks.ListLook? = null

    private fun iconGrid(entry: Entry): String = when {
        entry.kind == BlockItems.Kind.SITE -> FolderIcons.GLOBE
        entry.pkg == AssistantLockdown.PKG -> StatIcons.CHAT
        entry.pkg == null -> AppIcons.letter(entry.name)
        else -> look?.row(requireContext(), entry.pkg, userOf(entry.pkg), false, entry.name, false, null) {}?.icon ?: AppIcons.letter(entry.name)
    }

    private fun userOf(pkg: String) = (apps?.firstOrNull { it.appPackage == pkg }?.user ?: android.os.Process.myUserHandle()).toString()

    private fun iconColor(entry: Entry, look: AppLooks.ListLook): Int {
        val pkg = entry.pkg?.takeIf { it != AssistantLockdown.PKG } ?: return cardColor()
        val id = entry.id
        return look.row(requireContext(), pkg, userOf(pkg), false, entry.name, false, null) {
            val now = entriesById[id]
            val row = rowsById[id]
            if (view != null && isAdded && now != null && row != null && this.look === look)
                setRowIcon(row, StatIcons.drawable(iconGrid(now), iconColor(now, look), StatListFragment.ROW_ICON_DP.dpToPx()))
        }.iconColor
    }

    /** An entry's icon: kept ones straight away; an app's read off the main thread and a site's fetched, each put in its row when ready */
    private fun iconFor(entry: Entry): RowIcon {
        val context = requireContext()
        val letter = RowIcon.Letter(entry.name.firstOrNull()?.uppercase() ?: "?")
        if (entry.kind == BlockItems.Kind.SITE) {
            val id = entry.id
            val bitmap = Favicons.get(context, entry.name) {
                // Only that row's icon, not the page
                if (view == null) return@get
                val fetched = Favicons.get(context, entry.name) {} ?: return@get
                rowsById[id]?.let { setRowIcon(it, android.graphics.drawable.BitmapDrawable(resources, fetched)) }
            } ?: return letter
            return RowIcon.Image(android.graphics.drawable.BitmapDrawable(resources, bitmap))
        }
        val pkg = entry.pkg ?: return letter
        if (pkg in noIcon) return letter
        iconCache[pkg]?.let { return RowIcon.Image(it.newDrawable(resources)) }
        val id = entry.id
        val pm = context.applicationContext.packageManager
        val gen = generation
        iconLoader.execute {
            val state = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()?.let { icon ->
                icon.constantState ?: SingleIcon(icon)
            }
            if (state == null) noIcon += pkg else iconCache[pkg] = state
            main.post {
                if (view == null || !isAdded) return@post
                val row = rowsById[id] ?: return@post
                if (state != null) setRowIcon(row, state.newDrawable(resources))
                // As before: a tile with the name's first letter when the app has no icon
                else if (gen == generation) updateRow(id)
            }
        }
        return RowIcon.Blank
    }

    /** A tap: blocks it on [device], or unblocks it */
    private fun tap(id: String, device: Lockdown.Device) {
        val entry = entriesById[id] ?: return
        val old = stateOn(entry, device)
        setState(entry, device, if (old == BlockItems.State.OFF) BlockItems.State.ON else BlockItems.State.OFF)
    }

    /** A hold: makes it hardcore on [device] (blocked even on breaks), or back to only blocked */
    private fun hold(id: String, device: Lockdown.Device) {
        val entry = entriesById[id] ?: return
        val old = stateOn(entry, device)
        setState(entry, device, if (old == BlockItems.State.HARD) BlockItems.State.ON else BlockItems.State.HARD)
    }

    /**
     * Sets [entry] on [device] to [state]: anything stricter is done straight away; anything looser needs
     * the unlock, unless it was made that strict here
     */
    private fun setState(entry: Entry, device: Lockdown.Device, state: BlockItems.State) {
        val context = requireContext()
        val old = stateOn(entry, device)
        val key = entry.id + ":" + device.name
        if (AssistantLockdown.refusesChange(entry.id, old, state, AssistantSync.held(context, prefs)))
            return context.showToast(LockdownGate.heldMessage(context))
        val change = {
            prefs.lockdownItems = BlockItems.setState(prefs.lockdownItems, entry.kind, entry.name, device, state, System.currentTimeMillis(),
                pkg = entry.pkg, bundle = entry.bundle, tvName = entry.tvName)
            if (old == BlockItems.State.OFF && state != BlockItems.State.OFF) addedHere += key
            if (state == BlockItems.State.HARD && old != BlockItems.State.HARD) addedHere += "$key:hard"
            if (state == BlockItems.State.OFF) { addedHere -= key; addedHere -= "$key:hard" }
            if (state == BlockItems.State.ON) addedHere -= "$key:hard"
            LockdownSync.push(context)
            // Only this row changes: the rest of the page stays as it is
            if (isAdded && view != null) updateRow(entry.id)
            if (state != BlockItems.State.OFF && device == Lockdown.Device.PHONE && !isAccessServiceEnabled(context))
                runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val freeHere = when (state) {
            BlockItems.State.OFF -> key in addedHere
            BlockItems.State.ON -> "$key:hard" in addedHere
            BlockItems.State.HARD -> true
        }
        if (!BlockItems.loosens(old, state) || freeHere) change() else gate.loosen(change)
    }

    /** A site typed in: blocked on every device that blocks sites */
    private fun addSite(text: String) {
        val site = Limits.cleanSite(text) ?: return requireContext().showToast(getString(R.string.lockdown_not_a_site))
        prefs.lockdownItems = BlockItems.block(prefs.lockdownItems, BlockItems.Kind.SITE, site, true, System.currentTimeMillis())
        Lockdown.Device.values().forEach { addedHere += BlockItems.idFor(BlockItems.Kind.SITE, site) + ":" + it.name }
        blockedAtOpen = blockedAtOpen.orEmpty() + BlockItems.idFor(BlockItems.Kind.SITE, site)
        LockdownSync.push(requireContext())
        (view?.findFocus() as? android.widget.EditText)?.setText("")
        query = ""
        render()
    }

    // --- Limits ---

    private fun limitsPage() {
        val context = requireContext()
        val all = apps ?: return
        AppPause.migrateIfNeeded(prefs)
        val withRules = all.filter { summary(it.appPackage).isNotEmpty() }
        // Now: today's screen time and the apps at their limit
        val over = withRules.count { app ->
            val rule = Limits.rule(prefs, app.appPackage)
            !rule.isEmpty && Limits.over(rule, Limits.usedToday(context, app.appPackage), Limits.opensToday(context, app.appPackage), false) != null
        }
        show(row("today", getString(R.string.lockdown_used_today, Formats.duration(Limits.totalToday(context))), R.string.info_limits_today,
            note = listOfNotNull(resources.getQuantityString(R.plurals.lockdown_apps_count, withRules.size, withRules.size).takeIf { withRules.isNotEmpty() },
                getString(R.string.limits_at_limit, over).takeIf { over > 0 }).joinToString(" · ").ifEmpty { getString(R.string.limits_none_yet) }))

        val shown = withRules.filter { matchesQuery(it.appLabel) }
        val rows = shown.map { it to limitRow(it.appPackage, it.appLabel) }
        show(Rows(listOf(SettingLabel(getString(R.string.lockdown_with_limits))) + rows.map { SettingView(it.second, "limit:" + it.first.appPackage) } +
            listOfNotNull(if (withRules.isEmpty()) noneRow("none") else null)) { views ->
            rows.firstOrNull()?.let { (it.second.parent as? LinearLayout) }?.let { limitList.attach(it, scrollView()) }
            rows.forEach { (app, view) ->
                limitList.item(view, app.appPackage, label = app.appLabel, about = getString(R.string.info_lockdown_limit_item), onTap = { appSheet(app.appPackage) },
                    actions = listOf(
                        HoldList.Action(getString(R.string.edit)) { appSheet(app.appPackage) },
                        HoldList.Action(getString(R.string.remove)) { removeLimits(setOf(app.appPackage)) },
                    ))
            }
        })

        show(beforeOpeningRows())

        show(Rows(listOf(SettingLabel(getString(R.string.limits_add))) + all.filter { it !in withRules && Lockdown.canBlock(context, it.appPackage) && matchesQuery(it.appLabel) }
            .map { app -> row("add:" + app.appPackage, app.appLabel, R.string.info_lockdown_limit_app) { appSheet(app.appPackage) } }))
    }

    private fun appRow(key: String, app: AppModel.App, value: String?, about: Int, look: AppLooks.ListLook): SettingRow {
        val drawn = look.row(requireContext(), app.appPackage, app.user.toString(), false, app.appLabel, false, null) {}
        return SettingRow(key + app.appPackage, app.appLabel, getString(about), value, icon = drawn.icon, color = drawn.iconColor) { open(APP, app.appPackage) }
    }

    private fun limitRows() {
        val context = requireContext()
        val all = apps ?: return
        AppPause.migrateIfNeeded(prefs)
        val look = AppLooks.ListLook(context)
        val (with, without) = all.partition { summary(it.appPackage).isNotEmpty() }
        val limited = with.filter { matchesQuery(it.appLabel) }.map { it to appRow("limit:", it, summary(it.appPackage), R.string.info_lockdown_limit_item, look) }
        val rest = without.filter { Lockdown.canBlock(context, it.appPackage) && matchesQuery(it.appLabel) }.map { appRow("add:", it, null, R.string.info_lockdown_limit_app, look) }
        val today = row("today", getString(R.string.lockdown_today), R.string.info_limits_today, value = Formats.duration(Limits.totalToday(context)))
        val top = if (query.isBlank()) Rows(today) + beforeOpeningRows() else Rows()
        present(top + Rows(limited.map { it.second } + rest) { views ->
            (views.values.firstOrNull()?.parent as? LinearLayout)?.let { limitList.attach(it, scrollView()) }
            limited.forEach { (app, row) ->
                val view = views[row.key] ?: return@forEach
                limitList.item(view, app.appPackage, label = row.title, about = row.about, onTap = row.onTap,
                    actions = listOf(HoldList.Action(getString(R.string.remove)) { removeLimits(setOf(app.appPackage)) }) + aboutAction(view, row.title, row.about))
            }
        })
        if (limited.isEmpty() && rest.isEmpty()) present(empty("noApps", R.string.settings_no_apps))
    }

    private fun appLimitRows(pkg: String): Rows {
        val context = requireContext()
        AppPause.migrateIfNeeded(prefs)
        val rule = Limits.rule(prefs, pkg)
        val redraw = { render() }
        fun set(change: (Limits.Rule) -> Limits.Rule) = Limits.rule(prefs, pkg).let { now -> setRule(pkg, now, change(now), redraw) }
        fun byDay(title: Int, values: List<Int>, choices: List<Int>, name: (Int) -> String, change: (Limits.Rule, java.time.DayOfWeek?, Int) -> Limits.Rule) =
            listOf(HoldList.Action(getString(R.string.settings_each_day), R.drawable.ic_hold_clock, "each-day") {
                pickDays(getString(title), values, choices, name) { day, value -> set { change(it, day, value) } }
            })
        val paused = pkg in prefs.pausedApps
        val useFor = pkg in prefs.useForApps
        val inLockdown = pkg in prefs.lockdownBlockedApps
        return Rows(
            row("today", getString(R.string.today), R.string.info_limits_today, value = Formats.duration(Limits.usedToday(context, pkg))),
            numbered(row("limitTime", getString(R.string.lockdown_daily_time), R.string.settings_info_limit_time, value = daysName(rule.minutes) { minutesName(it) }),
                rule.minutes.distinct().singleOrNull(), 0, maxOf(Limits.MINUTE_CHOICES.max(), rule.minutes.max()), { set { it.withMinutes(null, 0) } }) { v -> set { it.withMinutes(null, v) } }
                .copy(hold = byDay(R.string.lockdown_daily_time, rule.minutes, Limits.MINUTE_CHOICES, { minutesName(it) }) { r, day, v -> r.withMinutes(day, v) }),
            numbered(row("limitOpens", getString(R.string.lockdown_opens_per_day), R.string.settings_info_limit_opens, value = daysName(rule.opens) { opensName(it) }),
                rule.opens.distinct().singleOrNull(), 0, maxOf(Limits.OPEN_CHOICES.max(), rule.opens.max()), { set { it.withOpens(null, 0) } }) { v -> set { it.withOpens(null, v) } }
                .copy(hold = byDay(R.string.lockdown_opens_per_day, rule.opens, Limits.OPEN_CHOICES, { opensName(it) }) { r, day, v -> r.withOpens(day, v) }),
            segment("limitMode", getString(R.string.limit_when_reached), R.string.settings_info_limit_mode,
                listOf(getString(R.string.limit_strict), getString(R.string.limit_gentle)), if (rule.gentle) 1 else 0) { i -> set { it.copy(gentle = i == 1) } },
            switch("limitPause", getString(R.string.lockdown_pause), R.string.settings_info_limit_pause, paused) {
                if (pkg in prefs.pausedApps) gate.loosen { prefs.pausedApps = prefs.pausedApps - pkg; render() }
                else { prefs.pausedApps = prefs.pausedApps + pkg; render() }
            },
            switch("limitUseFor", getString(R.string.use_for_a_set_time), R.string.settings_info_limit_use_for, useFor) {
                if (pkg in prefs.useForApps) gate.loosen { prefs.useForApps = prefs.useForApps - pkg; render() }
                else {
                    prefs.useForApps = prefs.useForApps + pkg
                    render()
                    if (!isAccessServiceEnabled(context)) runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }
            },
            switch("limitLockdown", getString(R.string.lockdown_blocked_in), R.string.settings_info_limit_lockdown, inLockdown) {
                if (pkg in prefs.lockdownBlockedApps) gate.loosen { prefs.lockdownBlockedApps = prefs.lockdownBlockedApps - pkg; render() }
                else { prefs.lockdownBlockedApps = prefs.lockdownBlockedApps + pkg; render() }
            },
        )
    }

    /** Takes every limit, the pause and use for a set time off the apps in [pkgs]; that loosens */
    private fun removeLimits(pkgs: Set<String>) = gate.loosen {
        pkgs.forEach { Limits.setRule(prefs, it, Limits.Rule()) }
        prefs.pausedApps = prefs.pausedApps - pkgs
        prefs.useForApps = prefs.useForApps - pkgs
        render()
    }

    /** An app with limits: its name and rules, today's use under it, and a bar against its time limit */
    private fun limitRow(pkg: String, label: String): View {
        val context = requireContext()
        val rule = Limits.rule(prefs, pkg)
        val used = Limits.usedToday(context, pkg)
        val today = java.time.LocalDate.now().dayOfWeek
        fun text(size: Float, alpha: Int) = android.widget.TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = size
            setTextColor(faint(alpha))
        }
        // Across, so a tick mark can go before it when picking several
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(4.dpToPx(), 10.dpToPx(), 4.dpToPx(), 10.dpToPx())
            setBackgroundResource(android.R.drawable.list_selector_background)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(text(Style.TEXT_BODY, 255).apply {
                        text = label
                        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(text(Style.TEXT_BODY, 200).apply { text = summary(pkg) })
                })
                addView(text(Style.TEXT_SMALL, 150).apply {
                    text = listOfNotNull(getString(R.string.lockdown_used_today, Formats.duration(used)),
                        resources.getQuantityString(R.plurals.lockdown_opens, Limits.opensToday(context, pkg), Limits.opensToday(context, pkg)).takeIf { rule.opensOn(today) > 0 }
                    ).joinToString(" · ")
                    updatePadding(top = 2.dpToPx())
                })
                if (rule.minutesOn(today) > 0) addView(LimitBar(context, listOf(rule.minutesOn(today)), used, ink),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 22.dpToPx()))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** An app's rules in a few words, with today's limits: "30m · 3 opens · gentle · pause" */
    private fun summary(pkg: String): String {
        val rule = Limits.rule(prefs, pkg)
        val today = java.time.LocalDate.now().dayOfWeek
        AppPause.migrateIfNeeded(prefs)
        return listOfNotNull(
            rule.minutesOn(today).takeIf { it > 0 }?.let { minutesName(it) },
            rule.opensOn(today).takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.lockdown_opens, it, it) },
            getString(R.string.limit_gentle).lowercase(Locale.getDefault()).takeIf { rule.gentle && !rule.isEmpty },
            getString(R.string.lockdown_pause_short).takeIf { pkg in prefs.pausedApps },
            getString(R.string.lockdown_use_for_short).takeIf { pkg in prefs.useForApps },
        ).joinToString(" · ").replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

    /** A day-by-day value in a few words: the one value when every day is the same, otherwise "Varies" */
    private fun daysName(values: List<Int>, name: (Int) -> String) =
        if (values.distinct().size == 1) name(values[0]) else getString(R.string.limit_varies)

    private fun opensName(n: Int) = if (n <= 0) getString(R.string.off) else n.toString()

    /**
     * A limit day by day: "Every day" sets all seven, each day sets its own; [values] is Monday first,
     * [choices] what can be picked, [onPick] gets the day (null for every day) and the value
     */
    private fun pickDays(title: String, values: List<Int>, choices: List<Int>, name: (Int) -> String, onPick: (java.time.DayOfWeek?, Int) -> Unit) {
        val days = java.time.DayOfWeek.values()
        val rows = listOf(getString(R.string.lockdown_every_day) + " · " + daysName(values, name)) +
            days.map { it.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()) + " · " + name(values[it.value - 1]) }
        Sheet(requireContext())
            .setMascot(Mascot.SETTINGS)
            .setTitle(title)
            .setItems(rows.toTypedArray()) { _, which ->
                val day = if (which == 0) null else days[which - 1]
                val current = if (day == null) values.distinct().singleOrNull() ?: -1 else values[day.value - 1]
                choose(rows[which].substringBefore(" · "), choices.map(name), choices.indexOf(current)) { onPick(day, choices[it]) }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** One app's rules, in a sheet over the Limits page: each tapped to change, the sheet coming back after */
    private fun appSheet(pkg: String) {
        val context = requireContext()
        AppPause.migrateIfNeeded(prefs)
        val rule = Limits.rule(prefs, pkg)
        val inLockdown = pkg in prefs.lockdownBlockedApps
        val options = listOf(
            getString(R.string.lockdown_daily_time) + " · " + daysName(rule.minutes) { minutesName(it) },
            getString(R.string.lockdown_opens_per_day) + " · " + daysName(rule.opens) { opensName(it) },
            getString(R.string.limit_when_reached) + " · " + getString(if (rule.gentle) R.string.limit_gentle else R.string.limit_strict),
            getString(R.string.lockdown_pause) + " · " + onOff(pkg in prefs.pausedApps),
            getString(R.string.use_for_a_set_time) + " · " + onOff(pkg in prefs.useForApps),
            getString(R.string.lockdown_blocked_in) + " · " + getString(if (inLockdown) R.string.yes else R.string.no),
        )
        val again = { if (isAdded) { render(); appSheet(pkg) } }
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(appLabel(pkg) + " · " + Formats.duration(Limits.usedToday(context, pkg)))
            .setItems(options.toTypedArray()) { _, which ->
                when (which) {
                    0 -> pickDays(getString(R.string.lockdown_daily_time), rule.minutes, Limits.MINUTE_CHOICES, { minutesName(it) }) { day, value ->
                        setRule(pkg, rule, rule.withMinutes(day, value), again)
                    }
                    1 -> pickDays(getString(R.string.lockdown_opens_per_day), rule.opens, Limits.OPEN_CHOICES, { opensName(it) }) { day, value ->
                        setRule(pkg, rule, rule.withOpens(day, value), again)
                    }
                    2 -> {
                        val modes = listOf(getString(R.string.limit_strict), getString(R.string.limit_gentle))
                        choose(getString(R.string.limit_when_reached), modes, if (rule.gentle) 1 else 0) {
                            setRule(pkg, rule, rule.copy(gentle = it == 1), again)
                        }
                    }
                    3 -> if (pkg in prefs.pausedApps) gate.loosen { prefs.pausedApps = prefs.pausedApps - pkg; again() }
                        else { prefs.pausedApps = prefs.pausedApps + pkg; again() }
                    4 -> if (pkg in prefs.useForApps) gate.loosen { prefs.useForApps = prefs.useForApps - pkg; again() }
                        else {
                            prefs.useForApps = prefs.useForApps + pkg
                            again()
                            if (!isAccessServiceEnabled(context)) runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        }
                    5 -> if (inLockdown) gate.loosen { prefs.lockdownBlockedApps = prefs.lockdownBlockedApps - pkg; again() }
                        else { prefs.lockdownBlockedApps = prefs.lockdownBlockedApps + pkg; again() }
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    /** Lowering or adding a limit, or making it strict, is stricter; raising or taking one off, or making it gentle, loosens */
    private fun setRule(pkg: String, old: Limits.Rule, new: Limits.Rule, then: () -> Unit) {
        val change = { Limits.setRule(prefs, pkg, new); then() }
        if (Limits.loosens(old, new)) gate.loosen(change) else change()
    }
}
