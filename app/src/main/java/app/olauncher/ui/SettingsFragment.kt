package app.olauncher.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.bundleOf
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import app.olauncher.BuildConfig
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.data.BackupManager
import app.olauncher.data.Constants
import app.olauncher.data.MoodStore
import app.olauncher.data.Prefs
import app.olauncher.helper.AppUpdate
import app.olauncher.helper.Arrangement
import app.olauncher.helper.AutoStats
import app.olauncher.helper.Formats
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.Lists
import app.olauncher.helper.Lockdown
import app.olauncher.helper.People
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.Spending
import app.olauncher.helper.SwipeTargets
import app.olauncher.helper.WhereIWas
import app.olauncher.helper.Tracking
import app.olauncher.helper.Weather
import app.olauncher.helper.allStats
import app.olauncher.helper.appUsagePermissionGranted
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.isAccessServiceEnabled
import app.olauncher.helper.isOlauncherDefault
import app.olauncher.helper.isTablet
import app.olauncher.helper.openAppInfo
import app.olauncher.helper.showToast
import app.olauncher.listener.DeviceAdmin
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/**
 * Settings: a list of categories, each a page of its own ([PAGE]), with a search over every page's
 * settings (Lockdown's included) above it. Lockdown is the first category and opens its own page.
 *
 * On a page: on/off settings are switches, two or three short choices a segmented control, four or
 * five a value tapped through, and anything else opens a list or a box to type in. A setting that
 * depends on another is indented under it, and greyed while that one's off. Holding any row explains
 * it. A row lockdown is blocking says Locked. Red rows (Reset, Delete, Import) are last on their page
 * and ask first.
 */
class SettingsFragment : LockdownBaseFragment(), FolderPicked {

    override fun folderPicked() = render()


    companion object {
        /** Argument: the page to show, one of the keys below; none for the list of them */
        const val PAGE = "page"
        private const val INDEX_AFTER_MS = 300L
        private val indexer = java.util.concurrent.Executors.newSingleThreadExecutor { work ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
                work.run()
            }, "settings-search").apply { isDaemon = true }
        }

        /** Argument: as [PAGE], from pages that open Settings at their own settings ([MONEY], [TRACKING]) */
        const val OPEN = "open"

        const val LOCKDOWN = "lockdown"
        const val HOME = "home"
        const val GESTURES = "gestures"
        const val APPS = "apps"
        const val CHECK_IN = "checkIn"
        const val MONEY = "money"
        const val PLACES = "places"
        const val TRACKING = "tracking"
        const val STATS = "stats"
        const val NOTES = "notes"
        /** No longer a category: the Newsletter's settings are on its project page */
        const val NEWSLETTER = "newsletter"
        const val BACKUP = "backup"
        const val BATTERY = "battery"
        const val ABOUT = "about"
        const val LISTS = Routes.SETTINGS_LISTS
        const val PEOPLE = Routes.SETTINGS_PEOPLE
        const val PROJECTS = Routes.SETTINGS_PROJECTS
        /** How cards look on every page ([CardLook], [CardControls]) */
        const val CARDS = "cards"

        /** Apps' list of hidden apps */
        const val HIDDEN_APPS = "hiddenApps"

        /** In the Settings list's order, which is also the order swiping goes through them */
        val CATEGORIES = listOf(LOCKDOWN, HOME, GESTURES, APPS, CHECK_IN, LISTS, CARDS, STATS, PLACES, PEOPLE, PROJECTS, MONEY, TRACKING, NOTES, BACKUP, BATTERY, ABOUT)

        /** Which setting asked for the accessibility service, to turn on once it's allowed */
        const val ASKED_FOR_LOCK = "lock"
        const val ASKED_FOR_RECENTS = "recents"
        private const val SWIPE_APP = 3
    }

    private lateinit var viewModel: MainViewModel
    private val moodStore by lazy { MoodStore(requireContext()) }

    /** The page shown; null for the list of categories */
    private val page: String? get() = (arguments?.getString(PAGE) ?: arguments?.getString(OPEN))?.takeIf { it in CATEGORIES || it == HIDDEN_APPS }

    /** On Stats: the stat whose own page this is ([Routes.STAT]; [StatSettingsPage.NEW] for a new one), else null */
    private val statId: String? get() = arguments?.getString(Routes.STAT)?.takeIf { page == STATS && it.isNotEmpty() }

    /** A stat's own page, when [statId] is set */
    private val statPage by lazy { StatSettingsPage(this) }

    /** On Places, Money, People or Apps: the thing whose own page this is ([Routes.ITEM], [ItemSettingsPage]), else null */
    private val itemKey: String? get() = arguments?.getString(Routes.ITEM)?.takeIf { page in ItemSettingsPage.KINDS && it.isNotEmpty() }
    private val itemPage by lazy { ItemSettingsPage(this) }
    private val homeItem: String? get() = arguments?.getString(Routes.ITEM)?.takeIf { page == HOME && HomeSettingsPage.valid(it) }
    private val homePage by lazy { HomeSettingsPage(this) }

    /** On Projects: the project whose own page this is ([Routes.ITEM], its [Project.id]), else null */
    private val projectId: String? get() = arguments?.getString(Routes.ITEM)?.takeIf { page == PROJECTS && it.isNotEmpty() }

    /** On Lists: the data list whose own page this is (its [DataLists.searchId]: Settings › Lists › Clients), else null */
    private val listItem: String? get() = arguments?.getString(Routes.ITEM)?.takeIf { page == LISTS && it.isNotEmpty() }

    /** A data list's title, icon and colour, for its own page */
    private fun listSource(item: String) = DataLists.fromSearchId(item).let { (id, key) -> Triple(DataLists.source(id), id, key) }

    private fun listTitle(item: String): String {
        val (source, _, key) = listSource(item)
        return source?.title?.invoke(requireContext(), key)?.takeIf { it.isNotBlank() } ?: getString(R.string.list_settings_lists)
    }

    /** A project's own page, when [projectId] is set */
    private val projectPage by lazy { ProjectSettingsPage(this) }

    /** Settings › Projects › Newsletter's own rows (made with the fragment: it registers a folder picker) */
    private val newsletterPage = NewsletterSettingsPage(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Opened at a page by OPEN: kept as PAGE, so going back to it finds it ([Nav])
        arguments?.getString(OPEN)?.let { open ->
            arguments?.remove(OPEN)
            if (arguments?.getString(PAGE) == null) arguments?.putString(PAGE, open)
        }
    }

    private val reachChanged: () -> Unit = { render() }

    override fun onPause() {
        if (statId != null) statPage.flush()
        app.olauncher.helper.Reach.removeServerListener(requireContext(), reachChanged)
        super.onPause()
    }

    // --- Up a level, and to the real page: swiping between pages is done by the SettingsPagerFragment around this one ---

    /** The Settings list goes Home, a category to the Settings list, a stat's page to Settings › Stats ([SettingsLinks.parent]) */
    override val parentRoute: NavRoute get() = SettingsLinks.parent(this, page, arguments?.getString(Routes.ITEM)?.takeIf { page != null && it.isNotEmpty() })

    /** Holding the header: the page these are the settings of (Settings › Stats › Steps → Steps' page) */
    override val pageRoute: NavRoute? get() = SettingsLinks.page(this, page, arguments?.getString(Routes.ITEM)?.takeIf { it.isNotEmpty() })

    /** Shows the stat [id]'s own page here (a new stat once it's added) */
    internal fun showStat(id: String) {
        view?.findFocus()?.let { it.clearFocus(); it.hideKeyboard() }
        // In the pager, it swipes through the stats from here on
        settingsPager?.let { return it.show(STATS, id) }
        arguments?.putString(Routes.STAT, id)
        scrollView()?.scrollTo(0, 0)
        render()
    }

    /** The stat this page was about is gone: back to Stats' page (the one below, if that's where it came from) */
    internal fun statDeleted() {
        val nav = findNavController()
        val below = nav.previousBackStackEntry
        if (below?.destination?.id == R.id.settingsFragment && below.arguments?.getString(PAGE) == STATS && below.arguments?.getString(Routes.STAT) == null) {
            nav.popBackStack()
            return
        }
        settingsPager?.let { return it.show(STATS, null) }
        arguments?.remove(Routes.STAT)
        render()
    }

    /** The category list's grey icon for [key] */
    private fun categoryIcon(key: String) = when (key) {
        LOCKDOWN -> StatIcons.LOCK
        HOME -> StatIcons.HOME
        GESTURES -> SettingsIcons.GESTURES
        APPS -> SettingsIcons.APPS
        CHECK_IN -> SettingsIcons.CHECK_IN
        LISTS -> SettingsIcons.LISTS
        CARDS -> SettingsIcons.CARDS
        STATS -> StatIcons.MOOD
        PLACES -> SettingsIcons.PLACES
        PEOPLE -> SettingsIcons.PEOPLE
        PROJECTS -> StatIcons.FOLDER
        MONEY -> StatIcons.MONEY
        TRACKING -> SettingsIcons.TRACKING
        NOTES -> SettingsIcons.NOTES
        BACKUP -> SettingsIcons.BACKUP
        BATTERY -> StatIcons.BATTERY
        else -> SettingsIcons.ABOUT
    }

    override fun listTitle() = page == null

    override fun headerBand(): Int? = when {
        page == null || page == HIDDEN_APPS -> null
        statId != null -> statPage.color(statId!!) ?: SettingsIcons.band(darkPage)
        itemKey != null -> itemPage.color(page!!, itemKey!!) ?: SettingsIcons.band(darkPage)
        projectId != null -> projectPage.color(projectId!!)
        listItem != null -> listSource(listItem!!).let { (source, _, key) -> source?.iconColor?.invoke(requireContext(), key) } ?: SettingsIcons.band(darkPage)
        else -> SettingsIcons.band(darkPage)
    }

    // --- Things picked or allowed elsewhere ---

    private val skyLocationAsk = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) prefs.drawingSky = true
        else {
            requireContext().showToast(getString(R.string.weather_location_denied))
            if (!shouldShowRequestPermissionRationale(android.Manifest.permission.ACCESS_COARSE_LOCATION))
                openAppInfo(requireContext(), Process.myUserHandle(), BuildConfig.APPLICATION_ID)
        }
        render()
    }

    internal fun requestSkyLocation() {
        app.olauncher.helper.FilePicking.active = true
        skyLocationAsk.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    private val sceneCalendarAsk = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) prefs.sceneAppointment = true
        else {
            requireContext().showToast(getString(R.string.scene_calendar_denied))
            if (!shouldShowRequestPermissionRationale(android.Manifest.permission.READ_CALENDAR))
                openAppInfo(requireContext(), Process.myUserHandle(), BuildConfig.APPLICATION_ID)
        }
        render()
    }

    internal fun requestSceneCalendar() {
        app.olauncher.helper.FilePicking.active = true
        sceneCalendarAsk.launch(android.Manifest.permission.READ_CALENDAR)
    }

    private val requestLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            prefs.weatherOn = true
            viewModel.getWeather(force = true)
        } else {
            requireContext().showToast(getString(R.string.weather_location_denied))
            if (!shouldShowRequestPermissionRationale(android.Manifest.permission.ACCESS_COARSE_LOCATION))
                openAppInfo(requireContext(), Process.myUserHandle(), BuildConfig.APPLICATION_ID)
        }
        render()
    }

    private val askCallLog = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        val context = requireContext().applicationContext
        Thread { runCatching { People.refresh(context, force = true) } }.start()
        render()
    }

    private val exportBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        // Drive can be slow, so off the main thread
        val context = requireContext().applicationContext
        Thread {
            val exported = runCatching { BackupManager.export(context, uri) }.getOrDefault(false)
            main.post { context.showToast(context.getString(if (exported) R.string.backup_exported else R.string.export_failed)) }
        }.start()
    }

    private val importBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        val context = requireContext().applicationContext
        Thread {
            val backup = runCatching { BackupManager.read(context, uri) }.getOrNull()
            main.post {
                if (!isAdded) return@post
                if (backup == null) context.showToast(getString(R.string.import_failed)) else confirmImport(backup)
            }
        }.start()
    }

    private val pickBackupFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri ?: return@registerForActivityResult
        runCatching {
            requireContext().contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        val link = {
            BackupManager.setBackupFolder(requireContext(), uri)
            render()
            showRestoreSummary()
        }
        val context = requireContext().applicationContext
        Thread {
            val existing = runCatching { BackupManager.findBackupInFolder(context, uri)?.let { BackupManager.read(context, it) } }.getOrNull()
            main.post { if (isAdded) folderPicked(existing, link) }
        }.start()
    }

    /** A backup folder's been picked: use it, or first ask whether to restore the backup already in it */
    private fun folderPicked(existing: JSONObject?, link: () -> Unit) {
        if (existing == null) {
            link()
            return
        }
        // Don't silently overwrite either side: ask which to keep
        Sheet(requireContext())
            .setTitle(R.string.backup_folder)
            .setMessage(getString(R.string.backup_found_message) + savedAt(existing))
            .setCancelable(false)
            .setPositiveButton(R.string.restore) { _, _ -> restoreBackup(existing, link) }
            .setNegativeButton(R.string.keep_current) { _, _ -> link() }
            .show()
    }

    /** "Saved on 3 Nov 2026, 09:12", after a blank line, or nothing when the backup doesn't say */
    private fun savedAt(backup: JSONObject) = BackupManager.savedAt(backup)?.let {
        "\n\n" + getString(R.string.backup_saved_on, java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(it))
    }.orEmpty()

    private val createReport = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        uri ?: return@registerForActivityResult
        val context = requireContext().applicationContext
        val days = reportDays
        Thread {
            val ok = runCatching { Report.write(context, uri, days) }.isSuccess
            view?.post { if (isAdded) context.showToast(getString(if (ok) R.string.report_done else R.string.report_failed)) }
        }.start()
    }
    private var reportDays = 30

    // --- The page ---

    override fun title() = statId?.let { statPage.title(it) } ?: itemKey?.let { itemPage.title(page!!, it) }
        ?: homeItem?.let { homePage.title(it) } ?: projectId?.let { projectPage.title(it) } ?: listItem?.let { listTitle(it) } ?: page?.let { pageTitle(it) } ?: getString(R.string.settings)

    override fun icon() = when {
        page == null -> StatIcons.GEAR
        page == HIDDEN_APPS -> null
        statId != null -> statPage.icon(statId!!)
        itemKey != null -> itemPage.icon(page!!)
        homeItem != null -> homePage.icon(homeItem!!)
        projectId != null -> projectPage.icon(projectId!!)
        listItem != null -> listSource(listItem!!).let { (source, _, key) -> source?.icon?.invoke(requireContext(), key) } ?: SettingsIcons.LISTS
        else -> categoryIcon(page!!)
    }

    override fun top(): View? {
        if (page != null) return null
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(box(context, R.string.settings_search_hint, { query = it; searchFromIndex() }).apply {
                setText(query)
                input.setOnFocusChangeListener { _, has -> if (has) readIndex() }
            })
            if (!Lists.on(context)) addView(TextView(context, null, 0, R.style.TextSmall).apply {
                setText(R.string.settings_hold_hint)
                textSize = Style.TEXT_SMALL
                setTextColor(faint(115))
                setPadding(24.dpToPx(), 8.dpToPx(), 24.dpToPx(), 0)
            })
        }
    }

    override fun onCreateView(inflater: android.view.LayoutInflater, container: android.view.ViewGroup?, savedInstanceState: Bundle?): View {
        viewModel = ViewModelProvider(requireActivity())[MainViewModel::class.java]
        return super.onCreateView(inflater, container, savedInstanceState)
    }

    /** Only Apps and Hidden apps show the hidden apps */
    private val showsHiddenApps get() = page == HIDDEN_APPS || page == APPS

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (showsHiddenApps) viewModel.hiddenApps.observe(viewLifecycleOwner) {
            val apps = it.orEmpty()
            if (apps == hiddenAppModels) return@observe
            hiddenAppModels = apps
            render()
        }
        // About's row for the default launcher
        if (page == ABOUT) viewModel.isOlauncherDefault.observe(viewLifecycleOwner) { if (it != shownDefault) render() }
    }

    /** Whether About last showed JLauncher as the default launcher */
    private var shownDefault: Boolean? = null

    override fun onResume() {
        if (page == null || page == ABOUT) checkUpdate()
        if (showsHiddenApps) viewModel.getHiddenApps()
        // Permissions and services may have changed in the system's settings
        if (page == ABOUT) viewModel.isOlauncherDefault()
        finishAccessibilityAsk(requireContext(), Prefs(requireContext()))
        if ((projectId == ProjectRegistry.T3 || projectId == T3SettingsLists.groupPath("connect")) && app.olauncher.t3.T3Store(requireContext()).signedIn) {
            app.olauncher.helper.Reach.addServerListener(requireContext(), reachChanged)
            app.olauncher.t3.T3Sync.refreshSoon(requireContext())
        }
        super.onResume()
        showRestoreSummary()
    }

    override fun afterRender() {
        if (page == LOCKDOWN || (page == null && query.isNotBlank() && !typing)) super.afterRender()
    }

    override val holdLists: List<HoldList<*>> get() = super.holdLists + hiddenList + listOrder + homePage.order

    override fun build() {
        statId?.let { return present(statPage.rows(it)) }
        itemKey?.let { return present(itemPage.rows(page!!, it)) }
        homeItem?.let { return present(homePage.rows(it)) }
        projectId?.let { id ->
            val own = if (id == ProjectRegistry.NEWSLETTER) newsletterPage.rows() else SettingsBaseFragment.Rows()
            return present(own + projectPage.rows(id))
        }
        listItem?.let { return present(Rows(ProjectFolders.searchRow(this, it))) }
        when (val shown = page) {
            null -> if (query.isNotBlank()) showResults() else {
                if (!typing) indexState.changed()
                categoryList()
                if (!indexState.ready) main.postDelayed({ readIndex() }, INDEX_AFTER_MS)
            }
            CARDS -> {
                if (!Lists.pages(requireContext())) cardMockup()
                present(pageRows(shown))
            }
            else -> present(pageRows(shown))
        }
    }

    private fun pageTitle(key: String) = getString(when (key) {
        LOCKDOWN -> R.string.lockdown
        HOME -> R.string.home_screen
        GESTURES -> R.string.gestures
        APPS -> R.string.apps
        CHECK_IN -> R.string.check_in
        MONEY -> R.string.settings_spending
        PLACES -> R.string.places_title_short
        TRACKING -> R.string.tracking
        STATS -> R.string.stats_title
        NOTES -> R.string.settings_notes
        BACKUP -> R.string.backup
        BATTERY -> R.string.battery
        LISTS -> R.string.settings_lists
        CARDS -> R.string.settings_cards
        PEOPLE -> R.string.settings_people
        PROJECTS -> R.string.settings_projects
        HIDDEN_APPS -> R.string.hidden_apps
        else -> R.string.about
    })

    private fun pageAbout(key: String) = when (key) {
        LOCKDOWN -> R.string.info_lockdown
        HOME -> R.string.info_page_home
        GESTURES -> R.string.info_page_gestures
        APPS -> R.string.info_page_apps
        CHECK_IN -> R.string.info_page_check_in
        MONEY -> R.string.info_page_money
        PLACES -> R.string.info_page_places
        TRACKING -> R.string.info_page_tracking
        STATS -> R.string.info_page_stats
        NOTES -> R.string.info_page_notes
        BACKUP -> R.string.info_page_backup
        BATTERY -> R.string.info_page_battery
        LISTS -> R.string.info_page_lists
        CARDS -> R.string.info_page_cards
        PEOPLE -> R.string.info_page_people
        PROJECTS -> R.string.info_page_projects
        else -> R.string.info_page_about
    }

    private fun pageRows(key: String): Rows = when (key) {
        HOME -> homeRows()
        GESTURES -> gesturesRows()
        APPS -> appsRows()
        HIDDEN_APPS -> hiddenAppsRows()
        CHECK_IN -> checkInRows()
        MONEY -> moneyRows() + hiddenRows(ListPages.SHOPS, R.string.hidden_shops_list) + hiddenRows(ListPages.CATEGORIES, R.string.hidden_categories_list)
        PLACES -> placesRows() + hiddenRows(ListPages.PLACES, R.string.hidden_places)
        TRACKING -> trackingRows()
        STATS -> statsRows() + eachStatRows() + hiddenRows(ListPages.STATS, R.string.hidden_stats)
        NOTES -> notesRows()
        BACKUP -> backupRows()
        BATTERY -> batteryRows()
        LISTS -> listsRows()
        CARDS -> cardsRows()
        PEOPLE -> peopleRows() + hiddenRows(ListPages.PEOPLE, R.string.hidden_people)
        PROJECTS -> projectPage.eachProjectRows() + hiddenRows(ListPages.PROJECTS, R.string.hidden_projects)
        ABOUT -> aboutRows()
        else -> lockdownRows()
    }

    /** Each category as a list page's row: its grey icon, its name, a value where it says something; held to explain it */
    private fun categoryList() {
        val context = requireContext()
        val grey = SettingsIcons.grey(darkPage)
        cards.addView(View(context), LinearLayout.LayoutParams(1, 8.dpToPx()))
        val title = getString(R.string.text_size)
        cards.addView(StatListFragment.statRow(context, title, RowIcons.LETTER, grey, sizeName(prefs.textSizeScale)) {
            val sizes = textSizes()
            choose(title, sizes.map { sizeName(it) }, sizes.indexOfFirst { Math.abs(it - prefs.textSizeScale) < 0.05f }) { setTextSize(sizes[it]) }
        }.apply {
            setOnLongClickListener {
                explainSetting(this, title, getString(R.string.info_text_size))
                true
            }
        })
        CATEGORIES.forEach { key ->
            val thing = RowThing(RowLooks.settingsKey(key), original = pageTitle(key)).takeIf { Lists.on(context) }
            cards.addView(StatListFragment.statRow(context, pageTitle(key), categoryIcon(key), grey, categoryValue(key)) { openPage(key) }.apply {
                RowLooks.dress(this, thing)
                setOnLongClickListener {
                    val about = getString(pageAbout(key))
                    if (thing == null) explainSetting(this, pageTitle(key), about) else holdSetting(this, SettingRow(key, pageTitle(key), about), about, thing)
                    true
                }
            })
        }
    }

    /** What a category's row says on its right, where there's something short worth saying */
    private fun categoryValue(key: String): String? {
        val context = requireContext()
        return when (key) {
            TRACKING -> Tracking.problems(context).size.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.tracking_problems, it, it) }
            LISTS -> ListPages.order(context).size.toString()
            ABOUT -> BuildConfig.VERSION_NAME
            else -> null
        }
    }

    /** A category's page (Lockdown's too), lighting up the row [highlight] if given */
    private fun openPage(key: String, highlight: String? = null) {
        Nav.open(this, R.id.settingsFragment, bundleOf(PAGE to key, HIGHLIGHT to highlight))
    }

    /** Builds this page again from scratch, with the theme and text size as they are now, without leaving it */
    private fun rebuildPage() {
        val nav = findNavController()
        val id = nav.currentDestination?.id ?: return
        runCatching { nav.navigate(id, arguments, NavOptions.Builder().setPopUpTo(id, true).build()) }
    }

    internal fun systemPagesLocked(): Boolean {
        val context = requireContext()
        return Lockdown.isLocked(context, Lockdown.Lock.PROTECT, prefs) || Lockdown.isLocked(context, Lockdown.Lock.SYSTEM_SETTINGS, prefs)
    }

    // --- Search ---

    private var query = ""

    private class FoundPage(val path: String, val open: (String) -> Unit, val rows: () -> List<SettingRow>)

    private class Found(val row: SettingRow, val page: FoundPage, val text: String)

    private var searchIndex: Map<FoundPage, List<Found>> = emptyMap()
    private val indexState = app.olauncher.helper.SearchIndexState()
    private var touchedPage: FoundPage? = null
    private var typing = false
    private var results: List<Found> = emptyList()
    private var shownResults = 0

    private fun searchFromIndex() {
        typing = true
        try { render() } finally { typing = false }
    }

    private fun readIndex() {
        if (page != null || view == null) return
        val names = context?.applicationContext ?: return
        indexState.starts() ?: return
        val first = !indexState.ready
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        indexer.execute {
            if (!isAdded) return@execute main.post { indexRead(null) }.let {}
            val began = android.os.SystemClock.elapsedRealtime()
            var slowest = "" to 0L
            val read = runCatching {
                indexSettings {
                    searchPages().associateWith { page ->
                        val at = android.os.SystemClock.elapsedRealtime()
                        found(names, page).also {
                            if (first) main.post { indexPart(page, it) }
                            val took = android.os.SystemClock.elapsedRealtime() - at
                            if (took > slowest.second) slowest = page.path to took
                        }
                    }
                }
            }.onFailure { android.util.Log.w("SettingsSearch", "Couldn't read the settings", it) }.getOrNull()
            android.util.Log.i("SettingsSearch", "${read?.size} pages in ${android.os.SystemClock.elapsedRealtime() - began} ms, slowest ${slowest.second} ms")
            main.post { indexRead(read) }
        }
    }

    private fun matching(rows: List<Found>): List<Found> {
        val words = app.olauncher.helper.SettingsSearch.words(query)
        return rows.filter { app.olauncher.helper.SettingsSearch.matches(words, it.text) }
    }

    private fun indexPart(page: FoundPage, rows: List<Found>) {
        if (indexState.ready || !isAdded || view == null) return
        searchIndex = searchIndex + (page to rows)
        if (query.isBlank()) return
        val more = matching(rows)
        if (more.isEmpty()) return
        if (results.isEmpty()) return searchFromIndex()
        results = results + more
        fillResults()
    }

    private fun indexRead(read: Map<FoundPage, List<Found>>?) {
        val again = indexState.done(read != null && isAdded)
        if (read == null || !isAdded) return
        val kept = searchIndex.size == read.size && read.all { (page, rows) -> searchIndex[page] === rows }
        searchIndex = read
        if (view == null) return
        if (query.isNotBlank() && !(kept && results.isNotEmpty())) searchFromIndex()
        if (again && query.isNotBlank()) readIndex()
    }

    private fun found(names: Context, from: FoundPage): List<Found> = runCatching {
        from.rows().map { Found(it, from, app.olauncher.helper.SettingsSearch.text(it.title, RowLooks.name(names, it.thing, it.title), it.about, from.path)) }
    }.onFailure { android.util.Log.w("SettingsSearch", "Couldn't read ${from.path}", it) }.getOrDefault(emptyList())

    private fun refreshFound(from: FoundPage) {
        if (from !in searchIndex) return
        val names = requireContext().applicationContext
        searchIndex = searchIndex + (from to indexSettings { found(names, from) })
    }

    private fun searchPages(): List<FoundPage> {
        val context = requireContext()
        val pages = mutableListOf<FoundPage>()
        fun add(path: String, scope: String?, open: (String) -> Unit, rows: () -> Rows) {
            pages += FoundPage(path, open) {
                dressed(context, rows().items).filterIsInstance<SettingRow>().filter { !it.key.startsWith("group:") }
                    .map { it.copy(thing = RowLooks.setting(this, scope, it)) }
            }
        }
        fun name(scope: String?, own: String) = scope?.let { RowLooks.look(context, RowThing(it))?.name } ?: own
        val lockdown = getString(R.string.lockdown)
        add(lockdown, RowLooks.settingsKey(LOCKDOWN), { openPage(LOCKDOWN, it) }) { lockdownRows() }
        SECTIONS.forEach { section ->
            val scope = RowLooks.thing(context, R.id.lockdownFragment, bundleOf(LockdownFragment.SECTION to section))?.key
            add(lockdown + " › " + name(scope, sectionTitle(section)), scope, { openSection(section, it) }) { sectionRows(section) }
        }
        add(listOf(lockdown, getString(R.string.lockdown_app_limits)).joinToString(" › "),
            RowLooks.thing(context, R.id.lockdownPageFragment, bundleOf(LockdownPageFragment.PAGE to LockdownPageFragment.LIMITS, LockdownPageFragment.PKG to null))?.key,
            { open(LockdownPageFragment.LIMITS, highlight = it) }) { beforeOpeningRows() }
        CATEGORIES.filter { it != LOCKDOWN }.forEach { key ->
            add(name(RowLooks.settingsKey(key), pageTitle(key)), RowLooks.settingsKey(key), { openPage(key, it) }) { pageRows(key) }
        }
        (listOf(HomeSettingsPage.AVATAR, HomeSettingsPage.PARTS, HomeSettingsPage.APP_LIST) + HomeLooks.look(context).order.map { HomeSettingsPage.PART + it.id }
            .filterNot { it != HomeSettingsPage.AVATAR && AvatarSettings.isFace(it) }).forEach { item ->
            val path = listOfNotNull(pageTitle(HOME), getString(R.string.home_parts).takeIf { HomeSettingsPage.partOf(item) != null }, name(RowLooks.settingsKey(HOME, item), homePage.title(item)))
            add(path.joinToString(" › "), RowLooks.settingsKey(HOME, item), { key ->
                Nav.open(this, Routes.itemSettings(this, HOME, item).also { it.args.putString(HIGHLIGHT, key) })
            }) { homePage.rows(item) }
        }
        T3SettingsLists.kept(context)?.pages?.let { t3 ->
            t3.pages.filter { it.id != T3SettingsLists.AVATAR }.forEach { page ->
                add((listOf(getString(R.string.t3_name)) + t3.path(page.id)).joinToString(" › "), null, { key ->
                    Nav.open(this, T3SettingsLists.route(this, page.id).also { it.args.putString(HIGHLIGHT, key) })
                }) { T3SettingsPage.rows(this, page.id) }
            }
        }
        context.allStats(moodStore.load()).forEach { stat ->
            add(pageTitle(STATS) + " › " + stat.name, RowLooks.settingsKey(STATS, stat.id), { key ->
                Nav.open(this, Routes.statSettings(this, stat.id).also { it.args.putString(HIGHLIGHT, key) })
            }) { Rows(statPage.ownRows(stat)) }
        }
        return pages
    }

    private fun showResults() {
        if (!typing) {
            touchedPage?.let { refreshFound(it) }
            indexState.changed()
        }
        readIndex()
        val context = requireContext()
        val before = shownResults
        shownResults = 0
        results = emptyList()
        results = matching(searchIndex.values.flatten())
        if (results.isEmpty() && !indexState.ready) return present(Rows(SettingView(note(getString(R.string.lists_loading)).apply { gravity = Gravity.CENTER })))
        if (results.isEmpty()) return present(Rows(SettingView(note(getString(R.string.settings_search_none, query.trim())).apply { gravity = Gravity.CENTER })))
        val all = !Lists.on(context)
        do moreResults() while (shownResults < results.size && (all || !typing && shownResults < before))
        scrollView()?.setOnScrollChangeListener { _, _, _, _, _ -> fillResults() }
        view?.post { fillResults() }
    }

    private fun moreResults() {
        val next = app.olauncher.helper.SettingsSearch.next(shownResults, results.size) ?: return
        val batch = if (Lists.on(requireContext())) next else results.indices
        shownResults = batch.last + 1
        present(Rows(batch.map { resultRow(it, results[it]) }))
    }

    private fun fillResults() {
        val scroll = scrollView() ?: return
        if (query.isBlank() || shownResults >= results.size || !scroll.isLaidOut) return
        if (!app.olauncher.helper.SettingsSearch.wantsMore(scroll.getChildAt(0).height, scroll.scrollY, scroll.height)) return
        moreResults()
        scroll.post { fillResults() }
    }

    private fun flipFound(found: Found, on: Boolean) {
        touchedPage = found.page
        val now = indexSettings { runCatching { found.page.rows() }.getOrDefault(emptyList()) }.firstOrNull { it.key == found.row.key }
        val control = now?.control as? Control.Switch
        if (now == null || control == null || app.olauncher.helper.SettingsSearch.flip(!on, control.on, now.enabled, now.locked) == app.olauncher.helper.SettingsSearch.Flip.STALE)
            return render()
        control.onChange(on)
        if (control.inPlace) {
            refreshFound(found.page)
            indexState.changed()
        }
    }

    private fun resultRow(i: Int, found: Found): SettingItem {
        val row = found.row
        val control = row.control
        val base = row.copy(key = FOUND + i, level = 0, note = found.page.path, hold = emptyList())
        val open = { found.page.open(row.key) }
        val shown = when {
            control is Control.Switch && row.enabled -> base.copy(control = Control.Switch(control.on, control.inPlace) { flipFound(found, it) })
            control is Control.Switch -> base.copy(control = Control.Opens, value = onOff(control.on), onTap = open)
            control is Control.Segment -> base.copy(control = Control.Opens, value = control.options.getOrNull(control.selected), onTap = open)
            control is Control.Cycle -> base.copy(control = Control.Opens, value = control.options.getOrNull(control.selected), onTap = open)
            control is Control.Slider -> base.copy(control = Control.Opens, value = control.words(control.value), onTap = open)
            control is Control.Devices -> base.copy(control = Control.Opens, onTap = open)
            control is Control.Chips -> base.copy(control = Control.Opens, value = control.chips.getOrNull(control.selected)?.label, onTap = open)
            else -> base.copy(control = Control.Opens, enabled = true, onTap = open)
        }
        return if (Lists.on(requireContext())) shown.copy(value = app.olauncher.helper.SettingsSearch.shortValue(shown.value), noteFits = true) else shown
    }

    // --- Home screen ---

    private fun homeRows(): Rows {
        val context = requireContext()
        val alignments = listOf(Gravity.START, Gravity.CENTER, Gravity.END)
        val clock = listOf(Constants.DateTime.ON, Constants.DateTime.DATE_ONLY, Constants.DateTime.TIME_ONLY, Constants.DateTime.OFF)
        val themes = listOf(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        val weather = Weather.isEnabled(context)
        val sizes = textSizes()
        val size = sizes.indexOfFirst { Math.abs(it - prefs.textSizeScale) < 0.05f }
        val classic = HomeLooks.classic(context)
        return Rows(
            row("layout", getString(R.string.home_layout), R.string.info_home_layout,
                value = getString(HomeSettingsPage.LAYOUTS.first { it.first == HomeLooks.layout(context) }.second)).let { row ->
                picked(row, HomeSettingsPage.LAYOUTS.map { getString(it.second) }, HomeSettingsPage.LAYOUTS.indexOfFirst { it.first == HomeLooks.layout(context) }) {
                    HomeLooks.setLayout(context, HomeSettingsPage.LAYOUTS[it].first)
                    render()
                }
            },
            row("homeParts", getString(R.string.home_parts), R.string.info_home_parts, control = Control.Opens, level = 1, enabled = !classic) {
                Nav.open(this, Routes.itemSettings(this, HOME, HomeSettingsPage.PARTS))
            },
            row("homeAppList", getString(R.string.home_app_list), R.string.info_home_app_list, control = Control.Opens, level = 1, enabled = !classic) {
                Nav.open(this, Routes.itemSettings(this, HOME, HomeSettingsPage.APP_LIST))
            },
            numbered(row("appsOnHome", getString(R.string.apps_on_home_screen), R.string.info_home_apps, value = prefs.homeAppsNum.toString()) {
                choose(getString(R.string.apps_on_home_screen), (0..8).map { it.toString() }, prefs.homeAppsNum) { setHomeApps(it) }
            }, prefs.homeAppsNum, 0, 8) { setHomeApps(it) },
            numbered(cycle("homePages", getString(R.string.home_pages), R.string.info_home_pages, (1..Prefs.MAX_HOME_PAGES).map { it.toString() }, prefs.homePages - 1) { setHomePages(it + 1) },
                prefs.homePages, 1, Prefs.MAX_HOME_PAGES) { setHomePages(it) },
            cycle("clock", getString(R.string.clock), R.string.info_clock, listOf(R.string.on, R.string.date_only, R.string.time_only, R.string.off).map { getString(it) },
                clock.indexOf(prefs.dateTimeVisibility)) { setClock(clock[it]) },
            segment("alignment", getString(R.string.home_layout_alignment), R.string.info_alignment,
                listOf(R.string.left, R.string.center, R.string.right).map { getString(it) }, alignments.indexOf(prefs.homeAlignment)) {
                viewModel.updateHomeAlignment(alignments[it])
                render()
            },
            switch("bottom", getString(R.string.apps_at_bottom), R.string.info_bottom, prefs.homeBottomAlignment) {
                prefs.homeBottomAlignment = it
                viewModel.updateHomeAlignment(prefs.homeAlignment)
                render()
            },
            // Back to home, to drag them there
            row("moveWidgets", getString(R.string.move_widgets), R.string.info_move_widgets,
                value = if (Arrangement.widgetsAt(context) != null) getString(R.string.widgets_moved) else null, control = Control.Opens, enabled = classic) {
                viewModel.moveHomeWidgets = true
                runCatching { findNavController().popBackStack(R.id.mainFragment, false) }
            },
            row("homeAvatar", getString(R.string.assistant_drawing), R.string.info_home_avatar, control = Control.Opens) {
                Nav.open(this, AvatarSettings.route(this))
            },
            if (sizes.size <= 5) cycle("textSize", getString(R.string.text_size), R.string.info_text_size, sizes.map { sizeName(it) }, size) { setTextSize(sizes[it]) }
            else row("textSize", getString(R.string.text_size), R.string.info_text_size, value = sizeName(prefs.textSizeScale)) {
                choose(getString(R.string.text_size), sizes.map { sizeName(it) }, size) { setTextSize(sizes[it]) }
            }.let { row -> picked(row, sizes.map { sizeName(it) }, size) { setTextSize(sizes[it]) } },
            row("home.t3TextSize", getString(R.string.t3_text_size), R.string.info_t3_text_size, control = Control.Opens) {
                Nav.open(this, T3SettingsLists.route(this, "phonelists").also { it.args.putString(HIGHLIGHT, "phonelists/text-size") })
            },
            segment("theme", getString(R.string.theme_mode), R.string.info_theme, listOf(R.string.dark, R.string.light, R.string.system_default).map { getString(it) },
                themes.indexOf(prefs.appTheme)) { setTheme(themes[it]) },
            switch("statusBar", getString(R.string.notification_bar), R.string.info_status_bar, prefs.showStatusBar) {
                prefs.showStatusBar = it
                app.olauncher.helper.AppLook.statusBar(requireActivity().window, it)
                render()
            },
            screenTimeRow("screenTime", getString(R.string.screen_time)),
            switch("weather", getString(R.string.weather), R.string.info_weather, weather) { toggleWeather() },
            segment("temperature", getString(R.string.temperature), R.string.info_temperature, listOf(getString(R.string.units_auto_short), "°C", "°F"),
                Weather.unit(context), level = 1, enabled = weather) {
                Weather.setUnit(context, it)
                viewModel.getWeather(force = true)
                render()
            },
            // Hidden stats and cards, each restored on its own (or all at once)
            row("hidden", getString(if (Lists.on(context)) R.string.settings_hidden else R.string.hidden_title), if (Lists.on(context)) R.string.settings_info_hidden else R.string.info_hidden,
                value = HiddenFragment.count(context).takeIf { it > 0 }?.toString(),
                control = Control.Opens) {
                Nav.open(this, R.id.hiddenFragment)
            },
        ) + homePage.classicOpens()
    }

    private fun setHomeApps(count: Int) {
        prefs.homeAppsNum = count
        viewModel.refreshHome(true)
        render()
    }

    private fun setHomePages(count: Int) {
        prefs.homePages = count
        if (prefs.homePage >= prefs.homePages) prefs.homePage = prefs.homePages - 1
        viewModel.refreshHome(true)
        render()
    }

    internal fun setClock(visibility: Int) {
        prefs.dateTimeVisibility = visibility
        viewModel.toggleDateTime()
        render()
    }

    internal fun screenTimeRow(key: String, title: String, enabled: Boolean = true): SettingRow {
        val context = requireContext()
        val allowed = context.appUsagePermissionGranted()
        val shown = allowed && Arrangement.SCREEN_TIME !in Arrangement.hidden(context, Arrangement.HOME)
        return switch(key, title, R.string.info_screen_time, shown, enabled = enabled, locked = !allowed && systemPagesLocked()) { on ->
            if (!allowed) return@switch runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }.let {}
            val change = {
                val hidden = Arrangement.hidden(context, Arrangement.HOME)
                Arrangement.save(context, Arrangement.HOME, Arrangement.order(context, Arrangement.HOME, Arrangement.HOME_ITEMS),
                    if (on) hidden - Arrangement.SCREEN_TIME else hidden + Arrangement.SCREEN_TIME)
                render()
            }
            if (on) change() else gate.loosen(change)
        }
    }

    /** A text size by name, or its number when it's one of its own */
    private fun sizeName(scale: Float) = TEXT_SIZES.firstOrNull { Math.abs(it.first - scale) < 0.05f }?.let { getString(it.second) }
        ?: String.format(Locale.getDefault(), "%.1f", scale)

    private fun textSizes() = TEXT_SIZES.map { it.first } + if (isTablet(requireContext())) listOf(1.6f, 2.0f) else emptyList()

    private val TEXT_SIZES = listOf(0.8f to R.string.size_smallest, 0.9f to R.string.size_small, 1.0f to R.string.size_normal,
        1.15f to R.string.size_large, 1.3f to R.string.size_larger)

    /**
     * A new text size, without starting the app again: the activity's text scale changes in place and
     * this page is built again with it; pages opened after it (home too) are built with it as well.
     */
    private fun setTextSize(scale: Float) {
        if (Math.abs(scale - prefs.textSizeScale) < 0.05f) return
        prefs.textSizeScale = scale
        val resources = requireActivity().resources
        val config = Configuration(resources.configuration).apply { fontScale = scale }
        @Suppress("DEPRECATION")
        resources.updateConfiguration(config, resources.displayMetrics)
        rebuildPage()
    }

    /**
     * A new theme, without starting the app again: JLauncher's activity takes the change of night mode
     * itself (it handles uiMode), so its views are only built again: this page now, the rest as they open.
     */
    private fun setTheme(mode: Int) {
        if (prefs.appTheme == mode) return
        prefs.appTheme = mode
        AppCompatDelegate.setDefaultNightMode(mode)
        rebuildPage()
    }

    internal fun toggleWeather() {
        val context = requireContext()
        when {
            Weather.isEnabled(context) -> {
                prefs.weatherOn = false
                viewModel.getWeather()
            }
            Weather.hasLocationPermission(context) -> {
                prefs.weatherOn = true
                viewModel.getWeather(force = true)
            }
            else -> return requestLocation.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        render()
    }

    // --- Gestures ---

    private fun gesturesRows(): Rows {
        val context = requireContext()
        fun swipeName(left: Boolean): String {
            if (!(if (left) prefs.swipeLeftEnabled else prefs.swipeRightEnabled)) return getString(R.string.nothing)
            return when (SwipeTargets.get(context, left)) {
                SwipeTargets.Target.APP -> (if (left) prefs.appNameSwipeLeft else prefs.appNameSwipeRight).ifEmpty { getString(R.string.swipe_an_app) }
                SwipeTargets.Target.PROJECTS -> getString(R.string.projects)
                SwipeTargets.Target.STATS -> getString(R.string.stats_title)
                SwipeTargets.Target.STATS_HOME -> getString(R.string.swipe_stats_home)
            }
        }
        val downs = listOf(Constants.SwipeDownAction.NOTIFICATIONS, Constants.SwipeDownAction.SEARCH)
        val service = isAccessServiceEnabled(context)
        val needsService = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        // Shown on only while the service that does it is on too, so a tap on one that looks off always turns it on
        val lockOn = prefs.lockModeOn && (!needsService || service)
        return Rows(
            row("swipeLeft", getString(R.string.swipe_left), R.string.info_swipe_left, value = swipeName(true)) { pickSwipe(true) }.copy(valueThing = swipeThing(true)).let { swipeRow(it, true) },
            row("swipeRight", getString(R.string.swipe_right), R.string.info_swipe_right, value = swipeName(false)) { pickSwipe(false) }.copy(valueThing = swipeThing(false)).let { swipeRow(it, false) },
            segment("swipeDown", getString(R.string.swipe_down), R.string.info_swipe_down, listOf(getString(R.string.notifications), getString(R.string.search)),
                downs.indexOf(prefs.swipeDownAction)) {
                prefs.swipeDownAction = downs[it]
                render()
            },
            switch("doubleTap", getString(R.string.double_tap_to_lock_screen), R.string.info_double_tap, lockOn,
                locked = needsService && !service && systemPagesLocked()) { on -> setLockMode(on) },
            row("homeOnHome", getString(R.string.home_on_home), R.string.info_home_on_home, value = homeOnHomeName(service)) { pickHomeOnHome(service) }.let { row ->
                if (!service) row
                else picked(row, homeOnHomeNames(), homeOnHomeChoices.indexOf(homeOnHomeNow(service))) { setHomeOnHome(it, service) }
            },
            switch("recentsCard", getString(R.string.recents_card), R.string.info_recents_card, prefs.recentsCard) { on ->
                app.olauncher.helper.RecentsCard.set(context, on)
                render()
            },
        )
    }

    /** Home on Home's choices, in the order shown */
    private val homeOnHomeChoices = listOf(WhereIWas.Choice.NOTHING, WhereIWas.Choice.RECENTS, WhereIWas.Choice.WHERE_I_WAS)

    /** What Home on Home does now: Recent apps shows as Nothing while the accessibility service it needs is off */
    private fun homeOnHomeNow(service: Boolean): WhereIWas.Choice =
        prefs.homeOnHome.let { if (it == WhereIWas.Choice.RECENTS && !service) WhereIWas.Choice.NOTHING else it }

    private fun homeOnHomeName(service: Boolean) = getString(when (homeOnHomeNow(service)) {
        WhereIWas.Choice.NOTHING -> R.string.nothing
        WhereIWas.Choice.RECENTS -> R.string.home_on_home_recents
        WhereIWas.Choice.WHERE_I_WAS -> R.string.home_on_home_where
    })

    private fun pickHomeOnHome(service: Boolean) {
        choose(getString(R.string.home_on_home), homeOnHomeNames(), homeOnHomeChoices.indexOf(homeOnHomeNow(service))) { setHomeOnHome(it, service) }
    }

    private fun homeOnHomeNames() = listOf(getString(R.string.nothing), getString(R.string.home_on_home_recents), getString(R.string.home_on_home_where))

    private fun setHomeOnHome(which: Int, service: Boolean) {
        val choice = homeOnHomeChoices[which]
        if (choice == WhereIWas.Choice.RECENTS && !service) return askAccessibility(ASKED_FOR_RECENTS)
        prefs.homeOnHome = choice
        render()
    }

    private fun swipeThing(left: Boolean): RowThing? = when (swipeIndex(left)) {
        1 -> RowLooks.folder(ProjectRegistry.STATS)
        2 -> RowLooks.thing(requireContext(), R.id.statsHomeFragment, null)
        SWIPE_APP -> (if (left) prefs.appNameSwipeLeft else prefs.appNameSwipeRight).takeIf { it.isNotEmpty() }?.let { RowLooks.app(it) }
        else -> null
    }

    private fun swipeRow(row: SettingRow, left: Boolean): SettingRow {
        val context = requireContext()
        if (!Lists.on(context)) return row
        val at = swipeIndex(left)
        val names = swipeOptions().toMutableList()
        if (at == SWIPE_APP) (if (left) prefs.appNameSwipeLeft else prefs.appNameSwipeRight).takeIf { it.isNotEmpty() }?.let { names[SWIPE_APP] = it }
        val change = if (at == SWIPE_APP) listOf(HoldList.Action(getString(R.string.edit)) { setSwipe(left, SWIPE_APP) }) else emptyList()
        return picked(row, names, at) { setSwipe(left, it) }.copy(hold = change)
    }

    private fun swipeOptions() =
        listOf(getString(R.string.projects), getString(R.string.stats_title), getString(R.string.swipe_stats_home), getString(R.string.swipe_an_app), getString(R.string.nothing))

    private fun swipeIndex(left: Boolean): Int =
        if (!(if (left) prefs.swipeLeftEnabled else prefs.swipeRightEnabled)) 4 else when (SwipeTargets.get(requireContext(), left)) {
            SwipeTargets.Target.PROJECTS -> 0
            SwipeTargets.Target.STATS -> 1
            SwipeTargets.Target.STATS_HOME -> 2
            SwipeTargets.Target.APP -> SWIPE_APP
        }

    private fun pickSwipe(left: Boolean) =
        choose(getString(if (left) R.string.swipe_left_opens else R.string.swipe_right_opens), swipeOptions(), swipeIndex(left), suggested = true) { setSwipe(left, it) }

    private fun setSwipe(left: Boolean, which: Int) {
        val context = requireContext()
        if (left) prefs.swipeLeftEnabled = which != 4 else prefs.swipeRightEnabled = which != 4
        when (which) {
            0 -> SwipeTargets.set(context, left, SwipeTargets.Target.PROJECTS)
            1 -> SwipeTargets.set(context, left, SwipeTargets.Target.STATS)
            2 -> SwipeTargets.set(context, left, SwipeTargets.Target.STATS_HOME)
            SWIPE_APP -> {
                SwipeTargets.set(context, left, SwipeTargets.Target.APP)
                viewModel.getAppList(true)
                Nav.open(this, R.id.appListFragment,
                    bundleOf(Constants.Key.FLAG to if (left) Constants.FLAG_SET_SWIPE_LEFT_APP else Constants.FLAG_SET_SWIPE_RIGHT_APP))
            }
        }
        render()
    }

    /** Double tap to lock on or off: with the accessibility service from Android 9, a device admin before */
    private fun setLockMode(on: Boolean) {
        val context = requireContext()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (on && !isAccessServiceEnabled(context)) return askAccessibility(ASKED_FOR_LOCK)
            prefs.lockModeOn = on
        } else {
            val manager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admin = ComponentName(context, DeviceAdmin::class.java)
            if (!on) {
                if (manager.isAdminActive(admin)) runCatching { manager.removeActiveAdmin(admin) }
                prefs.lockModeOn = false
            } else if (manager.isAdminActive(admin)) prefs.lockModeOn = true
            else {
                @Suppress("DEPRECATION")
                requireActivity().startActivityForResult(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.admin_permission_message)), Constants.REQUEST_CODE_ENABLE_ADMIN)
            }
        }
        render()
    }

    /**
     * Double tap and home for recents need the accessibility service: asks for it, remembering [forWhat]
     * ([ASKED_FOR_LOCK] or [ASKED_FOR_RECENTS]) so that one, and only that one, turns on once it's allowed
     */
    private fun askAccessibility(forWhat: String) {
        Sheet(requireContext())
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.accessibility)
            .setMessage(R.string.accessibility_disclosure)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.enable) { _, _ ->
                prefs.accessibilityAskedFor = forWhat
                runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
            .show()
    }

    // --- Apps ---

    /** The hidden apps, once looked up ([MainViewModel.getHiddenApps]) */
    private var hiddenAppModels: List<app.olauncher.data.AppModel> = emptyList()

    /** The hidden apps' list: tap or hold one for Open / Unhide, or select several to unhide */
    private val hiddenList = HoldList<app.olauncher.data.AppModel>(onRemove = { unhide(it) }, tapOpensMenu = true, removeLabel = R.string.unhide)

    private fun hiddenApps() = hiddenAppModels.filterIsInstance<app.olauncher.data.AppModel.App>().sortedBy { it.appLabel.lowercase(Locale.getDefault()) }

    private fun appsRows(): Rows {
        val context = requireContext()
        // Until they're looked up, as many as are kept
        val count = hiddenApps().size.takeIf { it > 0 } ?: prefs.hiddenApps.size
        return Rows(
            row("hiddenApps", getString(R.string.hidden_apps), R.string.info_hidden_apps, value = if (count == 0) getString(R.string.none) else count.toString(),
                control = Control.Opens, locked = Lockdown.isLocked(context, Lockdown.Lock.HIDDEN_APPS, prefs)) { openPage(HIDDEN_APPS) },
            segment("listStyle", getString(R.string.app_list_style), R.string.info_app_list_style, listOf(getString(R.string.app_list_pixel), getString(R.string.app_list_text)),
                if (prefs.appListPixel) 0 else 1) {
                prefs.appListPixel = it == 0
                render()
            },
            switch("autoDraw", getString(R.string.auto_draw), R.string.info_auto_draw, prefs.autoDraw) {
                prefs.autoDraw = it
                render()
            },
            switch("keyboard", getString(R.string.auto_show_keyboard), R.string.info_keyboard, prefs.autoShowKeyboard) {
                prefs.autoShowKeyboard = it
                render()
            },
            switch("singleMatch", getString(R.string.open_single_match), R.string.info_open_single_match, prefs.openSingleMatch) {
                prefs.openSingleMatch = it
                render()
            },
        )
    }

    /** Apps' hidden apps, each opened or unhidden from its menu */
    private fun hiddenAppsRows(): Rows {
        val apps = hiddenApps()
        val rows = apps.map { it to row("app:" + it.appPackage + "|" + it.user, it.appLabel, R.string.info_hidden_app_item) }
        if (rows.isEmpty()) return Rows(empty("none", R.string.settings_no_hidden_apps))
        val looks = AppLooks.ListLook(requireContext())
        val drawn = rows.map { (app, row) ->
            val look = looks.row(requireContext(), app.appPackage, app.user.toString(), false, app.appLabel, false, null) {}
            row.copy(icon = look.icon, color = look.iconColor)
        }
        return Rows(drawn) { views ->
            views.listHolding(rows.first().second.key)?.let { hiddenList.attach(it, scrollView()) }
            rows.forEach { (app, row) ->
                val view = views[row.key] ?: return@forEach
                hiddenList.item(view, app, label = app.appLabel, about = row.about, actions = listOf(
                    HoldList.Action(getString(R.string.open_app)) { viewModel.selectedApp(app, Constants.FLAG_HIDDEN_APPS) },
                    HoldList.Action(getString(R.string.unhide)) { unhide(setOf(app)) },
                ) + aboutAction(view, row.title, row.about))
            }
        }
    }

    /** Puts [apps] back in the app list */
    private fun unhide(apps: Set<app.olauncher.data.AppModel>) {
        val context = requireContext()
        if (LockdownGate.stopIfLocked(context, Lockdown.Lock.HIDDEN_APPS)) return
        val keys = apps.flatMap { listOf(it.appPackage, it.appPackage + "|" + it.user.toString()) }.toSet()
        prefs.hiddenApps = prefs.hiddenApps.filter { it !in keys }.toMutableSet()
        hiddenAppModels = hiddenAppModels.filter { it !in apps }
        viewModel.getAppList()
        viewModel.getHiddenApps()
        render()
    }

    // --- Check-in ---

    private fun checkInRows(): Rows {
        val data = moodStore.load()
        val on = data.promptEnabled
        fun time(minutes: Int) = Formats.time(requireContext(), Formats.minutesOfDay(minutes))
        val asks = data.dailyStats.size + 1
        return Rows(
            switch("checkIn", getString(R.string.check_in_on), R.string.info_check_in, on) { enable ->
                moodStore.update {
                    it.promptEnabled = enable
                    it.promptSnoozedUntil = ""
                }
                render()
            },
            row("time", getString(R.string.prompt_time), R.string.info_check_in_time, value = time(data.promptMinutes), level = 1, enabled = on) {
                pickTime(getString(R.string.prompt_time), data.promptMinutes) { moodStore.setPromptTimes(promptMinutes = it) }
            },
            row("asks", getString(R.string.check_in_asks), R.string.info_check_in_asks, value = resources.getQuantityString(R.plurals.stat_count, asks, asks),
                level = 1, enabled = on) { pickCheckInStats() },
            switch("missed", getString(R.string.ask_missed_day), R.string.info_missed_day, data.catchUpEnabled, level = 1, enabled = on) {
                moodStore.setPromptTimes(catchUpEnabled = it)
                render()
            },
            row("until", getString(R.string.ask_missed_day_until), R.string.info_missed_until, value = time(data.catchUpMinutes), level = 2,
                enabled = on && data.catchUpEnabled) {
                pickTime(getString(R.string.ask_missed_day_until), data.catchUpMinutes) { moodStore.setPromptTimes(catchUpMinutes = it) }
            },
        )
    }

    /** The stats the check-in asks after the mood */
    private fun pickCheckInStats() {
        val stats = moodStore.load().stats.filter { it.id != MoodStore.USAGE }
        val asked = stats.map { it.daily }.toBooleanArray()
        Sheet(requireContext())
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.check_in_asks)
            .setMultiChoiceItems(stats.map { it.name }.toTypedArray(), asked) { _, i, on -> asked[i] = on }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                moodStore.setDaily(stats.filterIndexed { i, _ -> asked[i] }.map { it.id }.toSet())
                render()
            }
            .show()
    }

    private fun pickTime(title: String, minutes: Int, onPicked: (Int) -> Unit) {
        Sheet.pickTime(requireContext(), title, minutes) {
            onPicked(it)
            if (view != null) render()
        }
    }

    // --- Money ---

    /** The weekly limit and what goes with it are set only here; the Money page's limit opens this page */
    private fun moneyRows(): Rows {
        val context = requireContext()
        val limit = Spending.weekLimitCents(context)
        val on = limit > 0
        return Rows(
            row("limit", getString(R.string.week_limit), R.string.info_week_limit, value = if (on) moneyShort(limit) else getString(R.string.off)) { askWeekLimit() }.let { row ->
                if (!Lists.on(context)) row
                else row.copy(onTap = null, control = Control.Number(if (on) limit / 100.0 else null, 0.0, 100_000.0, 2, if (on) ({ turnOffWeekLimit() }) else null) { setWeekLimit(it) })
            },
            switch("carryOver", getString(R.string.settings_carry_over), R.string.info_carry_over, Spending.carryOver(context), level = 1, enabled = on) {
                // Not carrying over what's left lets a bad week be forgotten, so it loosens
                if (it) { Spending.setCarryOver(context, true); render() } else gate.loosen { Spending.setCarryOver(context, false); render() }
            },
            switch("onHome", getString(R.string.money_left_on_home), R.string.info_money_left, Spending.showOnHome(context), level = 1, enabled = on) {
                Spending.setShowOnHome(context, it)
                render()
            },
            row("essentials", getString(R.string.settings_essentials), R.string.info_essentials,
                value = Spending.groupRules(context).size.takeIf { it > 0 }?.toString() ?: getString(R.string.settings_automatic)) { askRules() },
        )
    }

    private fun setWeekLimit(dollars: Double?) {
        val context = requireContext()
        if (dollars != null && dollars > 0) Spending.setWeekLimitCents(context, Math.round(dollars * 100))
        if (isAdded) render()
    }

    private fun turnOffWeekLimit() {
        val context = requireContext()
        gate.loosen { Spending.setWeekLimitCents(context, 0); if (isAdded) render() }
    }

    private fun askWeekLimit() {
        val context = requireContext()
        val current = Spending.weekLimitCents(context)
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "$"
            if (current > 0) setText(if (current % 100 == 0L) (current / 100).toString() else String.format(Locale.US, "%.2f", current / 100.0))
            setSelection(text.length)
        }
        Sheet(context)
            .setTitle(R.string.week_limit)
            .setMascot(Mascot.SETTINGS)
            .setView(input)
            .showKeyboard()
            .setPositiveButton(R.string.save) { _, _ ->
                setWeekLimit(input.text.toString().replace("$", "").replace(",", "").trim().toDoubleOrNull())
            }
            .apply {
                if (current > 0) setNeutralButton(R.string.turn_off) { _, _ -> turnOffWeekLimit() }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Each category set by hand: change it or put it back to automatic */
    private fun askRules() {
        val context = requireContext()
        val rules = Spending.groupRules(context).entries.toList()
        if (rules.isEmpty()) {
            Sheet(context).setMascot(Mascot.SETTINGS).setMessage(R.string.settings_essentials_how).setPositiveButton(R.string.okay, null).show()
            return
        }
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.settings_essentials)
            .setItems(rules.map { (group, essential) -> group + " · " + getString(if (essential) R.string.essential else R.string.settings_not_essential) }.toTypedArray()) { _, i ->
                val (group, essential) = rules[i]
                Sheet(context)
                    .setMascot(Mascot.SETTINGS)
                    .setTitle(group)
                    .setItems(arrayOf(getString(if (essential) R.string.essential_not_group else R.string.essential_group, group),
                        getString(R.string.essential_reset_group, group))) { _, which ->
                        Spending.setGroupEssential(context, group, if (which == 0) !essential else null)
                        render()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // --- Places ---

    private fun placesRows(): Rows {
        val context = requireContext()
        val (checks, scans) = Places.todayCounts(context)
        val on = Places.enabled(context)
        return Rows(
            switch("find", getString(R.string.places_find), R.string.info_places, on) {
                // Not finding places any more loosens lockdown, which can turn on at them
                if (it) { Places.setEnabled(context, true); render() } else gate.loosen { Places.setEnabled(context, false); render() }
            },
            row("today", getString(R.string.places_today), R.string.info_places_today, level = 1, enabled = on,
                value = resources.getQuantityString(R.plurals.places_checks, checks, checks) + " · " + resources.getQuantityString(R.plurals.places_scans, scans, scans)),
            switch("routes", getString(R.string.routes_record), R.string.info_routes, app.olauncher.helper.Routes.recording(context), level = 1, enabled = on) {
                app.olauncher.helper.Routes.setRecording(context, it)
                render()
            },
            switch("dayPlaces", getString(R.string.routes_day_places), R.string.info_routes_day_places, app.olauncher.helper.Routes.placesOnDayMap(context),
                level = 2, enabled = on && app.olauncher.helper.Routes.recording(context)) {
                app.olauncher.helper.Routes.setPlacesOnDayMap(context, it)
                render()
            },
            row("delete", getString(R.string.places_delete), R.string.info_places_delete, level = 1, enabled = on, danger = true) {
                Sheet(context)
                    .setMascot(Mascot.WARNING).setDestructive()
                    .setTitle(R.string.places_delete_title)
                    .setMessage(R.string.places_delete_ask)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.action_delete) { _, _ -> Places.deleteHistory(context); app.olauncher.helper.Routes.delete(context); render() }
                    .show()
            },
            row("homes", getString(R.string.homes_and_work), R.string.info_homes, control = Control.Opens,
                value = Places.all(context).filter { it.tag != null }.joinToString(", ") { it.name }.ifEmpty { getString(R.string.none) }) {
                AutoStats.id(context, AutoStats.SOCIAL)?.let { id -> Nav.open(this, R.id.statFragment, bundleOf(StatFragment.STAT_ID to id)) }
            },
        )
    }

    // --- Tracking ---

    /** Each thing tracking needs, OK or to fix */
    private fun trackingRows(): Rows {
        val context = requireContext()
        return Rows(Tracking.items(context).mapIndexed { i, item ->
            SettingRow("item.$i", item.title, item.detail, onTap = item.fix?.let { fix -> { fix(context) } },
                value = getString(if (item.ok) R.string.tracking_ok else if (item.fix != null) R.string.tracking_fix else R.string.tracking_check),
                valueColor = if (item.ok) null else Style.WARNING)
        })
    }

    // --- People ---

    /** Counting calls (moved here from Tracking; it fills People's calls) */
    private fun peopleRows(): Rows {
        val context = requireContext()
        val calls = People.hasCallLog(context)
        return Rows(
            // On: tapping goes to app info to take the permission back, which lockdown may block
            switch("calls", getString(R.string.people_count_calls), R.string.info_calls, calls, locked = calls && systemPagesLocked()) {
                if (calls) openAppInfo(context, Process.myUserHandle(), BuildConfig.APPLICATION_ID)
                else askCallLog.launch(android.Manifest.permission.READ_CALL_LOG)
            },
        )
    }

    // --- Stats ---

    private fun statsRows(): Rows {
        val context = requireContext()
        val newOnHome = StatsHomeFragment.showsNewStats(context)
        val days = listOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.SUNDAY, java.time.DayOfWeek.SATURDAY)
        return Rows(
            segment("weekStarts", getString(R.string.week_starts), R.string.info_week_starts,
                days.map { it.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()) }, days.indexOf(app.olauncher.helper.Week.first)) {
                app.olauncher.helper.Week.set(context, days[it])
                render()
            },
            switch("newOnHome", getString(R.string.settings_new_on_home), R.string.info_new_on_home, newOnHome) {
                StatsHomeFragment.setShowsNewStats(context, it)
                render()
            },
            row("report", getString(R.string.report_make), R.string.info_report) { askReport() },
        )
    }

    private fun askReport() {
        val spans = listOf(30, 90, 180)
        Sheet(requireContext())
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.report_make)
            .setItems(spans.map { getString(R.string.last_days, it) }.toTypedArray()) { _, i ->
                reportDays = spans[i]
                // So the launcher stays here while the file is picked, instead of going home
                viewModel.isPickingFile = true
                createReport.launch(getString(R.string.report_file, LocalDate.now().toString()))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // --- Notes ---

    private fun notesRows(): Rows {
        val tidy = app.olauncher.helper.AiTidy.isOn(requireContext())
        val live = app.olauncher.helper.VoiceNotes.live(requireContext())
        val shown = app.olauncher.helper.VoiceNotes.liveWords(requireContext())
        return Rows(
            row("claudeKey", getString(R.string.voice_tidy), R.string.info_voice_tidy, value = onOff(tidy)) { setTidyKey() },
            row("summarise", getString(R.string.journal_summarise_all), R.string.info_journal_summarise_all, value = summarising, level = 1, enabled = tidy) { summariseAll() },
            T3PhoneSettingRows.row(this, app.olauncher.t3.T3PhoneKey.JOURNAL_WORDS, level = 1),
            row("dictationLanguage", getString(R.string.dictation_language), R.string.info_dictation_language, value = dictationLanguages()[dictationLanguageIndex()]).let { row ->
                picked(row, dictationLanguages(), dictationLanguageIndex()) { which ->
                    app.olauncher.helper.VoiceNotes.setLanguage(requireContext(), app.olauncher.helper.DictationAudio.LANGUAGES.getOrNull(which - 1))
                    render()
                }
            },
            row("voiceToText", getString(R.string.voice_to_text), R.string.info_voice_to_text, value = voiceToText()[if (live) 0 else 1]).let { row ->
                picked(row, voiceToText(), if (live) 0 else 1) { app.olauncher.helper.VoiceNotes.setLive(requireContext(), it == 0); render() }
            },
            row("liveWords", getString(R.string.live_words), R.string.info_live_words, value = liveWords()[if (shown) 1 else 0], level = 1, enabled = live).let { row ->
                picked(row, liveWords(), if (shown) 1 else 0) { app.olauncher.helper.VoiceNotes.setLiveWords(requireContext(), it == 1); render() }
            },
        )
    }

    private fun voiceToText() = listOf(getString(R.string.voice_to_text_live), getString(R.string.voice_to_text_after))

    private fun liveWords() = listOf(getString(R.string.live_words_end), getString(R.string.live_words_speaking))

    private fun dictationLanguages() = listOf(getString(R.string.dictation_language_phone), getString(R.string.dictation_language_au),
        getString(R.string.dictation_language_gb), getString(R.string.dictation_language_us))

    private fun dictationLanguageIndex() =
        app.olauncher.helper.DictationAudio.LANGUAGES.indexOf(app.olauncher.helper.VoiceNotes.language(requireContext())) + 1

    /** Shown beside "Summarise notes" while it's going */
    private var summarising: String? = null

    /** Summarises every long journal note again, after saying how many that is */
    private fun summariseAll() {
        if (summarising != null) return
        val context = requireContext().applicationContext
        val count = app.olauncher.helper.JournalSummaries.toRedo(context).size
        if (count == 0) return android.widget.Toast.makeText(context, R.string.journal_summarise_none, android.widget.Toast.LENGTH_SHORT).show()
        Sheet(requireContext())
            .setMessage(resources.getQuantityString(R.plurals.journal_summarise_ask, count, count))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.journal_summarise) { _, _ ->
                summarising = getString(R.string.journal_summarising)
                render()
                app.olauncher.helper.JournalSummaries.redoAll(context) { made, failed, why ->
                    summarising = null
                    if (isAdded) render()
                    if (failed == 0) return@redoAll android.widget.Toast.makeText(context,
                        context.resources.getQuantityString(R.plurals.journal_summarised, made, made), android.widget.Toast.LENGTH_LONG).show()
                    // A dialog, so the reason can be read in full
                    val text = context.resources.getQuantityString(R.plurals.journal_summarise_failed, failed, failed)
                    if (isAdded) Sheet(requireContext())
                        .setMascot(Mascot.WARNING)
                        .setTitle(text)
                        .setMessage(why ?: "")
                        .setPositiveButton(R.string.okay, null)
                        .show()
                    else android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    /** The Anthropic API key Clean up and summaries use; none turns them off */
    private fun setTidyKey() {
        val context = requireContext()
        val input = EditText(context).apply {
            hint = getString(R.string.voice_tidy_key)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(app.olauncher.helper.AiTidy.key(context).orEmpty())
        }
        val builder = Sheet(context)
            .setTitle(R.string.voice_tidy)
            .setMessage(R.string.info_voice_tidy)
            .setMascot(Mascot.SETTINGS)
            .setView(input)
            .showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                app.olauncher.helper.AiTidy.setKey(context, input.text?.toString())
                if (isAdded) render()
            }
        if (app.olauncher.helper.AiTidy.isOn(context)) builder.setNeutralButton(R.string.voice_tidy_off) { _, _ ->
            app.olauncher.helper.AiTidy.setKey(context, null)
            if (isAdded) render()
        }
        builder.show()
    }

    // --- Lists: the list pages' order and which are on; each list's hidden rows ---

    private val listOrder = HoldList<String>(onReorder = { order ->
        val context = requireContext()
        ListPages.save(context, order, ListPages.arranged(context).second)
        render()
    })

    private fun listsRows(): Rows {
        val context = requireContext()
        val (order, off) = ListPages.arranged(context)
        val rows = order.map { id ->
            val title = ListPages.title(id)?.let { getString(it) } ?: id
            id to switch("list.$id", title, R.string.info_list_entry, id !in off) { on ->
                ListPages.save(context, ListPages.arranged(context).first, if (on) off - id else off + id)
                render()
            }.copy(icon = ListPages.path(id)?.let { ProjectFolders.find(it)?.icon })
        }
        val auto = Rows(
            SettingLabel(getString(R.string.search)),
            switch("autoSearch", getString(R.string.auto_search), R.string.info_auto_search, app.olauncher.helper.ListSearch.autoOn(context)) { on ->
                app.olauncher.helper.ListSearch.setAutoOn(context, on)
                render()
            },
            if (!Lists.on(context)) null else switch("readAhead", getString(R.string.ahead_read), R.string.ahead_info_read, prefs.readAhead) { on ->
                prefs.readAhead = on
                render()
            },
            if (!Lists.on(context) || !prefs.readAhead) null else numbered(row("readAheadMinutes", getString(R.string.ahead_read_every), R.string.ahead_info_read_every,
                getString(R.string.ahead_minutes, prefs.readAheadMinutes)), prefs.readAheadMinutes, app.olauncher.helper.AheadRules.EVERY_MIN, app.olauncher.helper.AheadRules.EVERY_MAX) {
                prefs.readAheadMinutes = it
                render()
            },
            prefs.projectsSeconds.let { now ->
                numbered(row("projectsSeconds", getString(R.string.projects_update_every), R.string.info_projects_update_every,
                    if (now == 0) getString(R.string.off) else getString(R.string.t3p_unit_seconds, now)), now, 0, ProjectsLiveRules.EVERY_MAX) {
                    prefs.projectsSeconds = it
                    render()
                }
            },
            SettingLabel(getString(R.string.hold_buttons)),
            row("holdOrder", getString(R.string.hold_reset_order), R.string.info_hold_reset_order, control = Control.Opens) {
                Sheet(requireContext()).setMascot(Mascot.WARNING).setTitle(R.string.hold_reset_order)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.t3_reset) { _, _ ->
                        HoldRow.resetOrder(requireContext())
                        android.widget.Toast.makeText(requireContext(), R.string.hold_order_reset, android.widget.Toast.LENGTH_SHORT).show()
                    }
                    .show()
            },
        )
        return Rows(rows.map { it.second }) { views ->
            views.listHolding(rows.first().second.key)?.let { listOrder.attach(it, scrollView()) }
            rows.forEach { (id, row) ->
                val view = views[row.key] ?: return@forEach
                val control = row.control as? Control.Switch
                listOrder.item(view, id, label = row.title, selectable = false, about = row.about, actions = aboutAction(view, row.title, row.about),
                    onTap = { if (row.enabled) control?.onChange?.invoke(!control.on) })
            }
        } + auto
    }

    /** A list page's hidden rows, each switched back on here; None when there are none */
    private fun hiddenRows(listId: String, title: Int): Rows {
        val context = requireContext()
        val name = app.olauncher.helper.SettingsPages.listArrangement(listId)
        val hidden = Arrangement.hidden(context, name)
        // The stats list's in its order, without stats that are gone
        val keys = if (listId == ListPages.STATS) StatListFragment.rowIds(context).filter { it in hidden } else hidden.sorted()
        val on = Lists.on(context)
        if (on && keys.isEmpty()) return Rows()
        if (on) return Rows(listOf(SettingLabel(getString(title))) + grouped(keys.map { key ->
            SettingRow("hidden.$listId.$key", hiddenLabel(listId, key), getString(R.string.info_hidden_row), control = Control.Switch(false, inPlace = true) { shown ->
                val now = Arrangement.hidden(context, name)
                Arrangement.setHidden(context, name, if (shown) now - key else now + key)
            })
        }))
        return Rows(listOf(SettingLabel(getString(title))) + if (keys.isEmpty()) listOf(noneRow("hidden.$listId.none")) else keys.map { key ->
            switch("hidden.$listId.$key", hiddenLabel(listId, key), R.string.info_hidden_row, false) {
                Arrangement.setHidden(context, name, Arrangement.hidden(context, name) - key)
                render()
            }
        })
    }

    /** What a hidden row of list [listId] kept as [key] is called */
    private fun hiddenLabel(listId: String, key: String): String {
        val context = requireContext()
        return when (listId) {
            ListPages.STATS -> when (key) {
                MoodStore.SUPPLEMENTS -> getString(R.string.supplements)
                else -> context.allStats(moodStore.load()).firstOrNull { it.id == key }?.name ?: key
            }
            ListPages.PLACES -> Places.all(context).firstOrNull { it.id.toString() == key }?.name ?: key
            else -> ListSources.hiddenRows(context, listId).firstOrNull { it.first == key }?.second ?: key
        }
    }

    /** Each stat, opening its own page, and New stat */
    private fun eachStatRows(): Rows {
        val context = requireContext()
        val stats = context.allStats(moodStore.load())
        return Rows(listOf(SettingLabel(getString(R.string.settings_each_stat))) + StatFragment.pageIds(context).mapNotNull { id ->
            val name = if (id == MoodStore.SUPPLEMENTS) getString(R.string.supplements) else stats.firstOrNull { it.id == id }?.name ?: return@mapNotNull null
            val stat = stats.firstOrNull { it.id == id }
            row("stat.$id", name, R.string.info_each_stat, control = Control.Opens) { Nav.open(this, Routes.statSettings(this, id)) }
                .copy(icon = stat?.let { StatIcons.forStat(it) } ?: StatIcons.TABLET, color = stat?.color ?: MoodStore.SUPPLEMENTS_COLOR)
        }.let { rows ->
            val new = row("newStat", getString(R.string.new_stat), R.string.info_new_stat, faded = true) {
                Nav.open(this, Routes.statSettings(this, StatSettingsPage.NEW))
            }
            if (Lists.on(context)) listOf(new) + rows else rows + new
        })
    }

    // --- Backup ---

    private fun batteryRows(): Rows {
        val context = requireContext()
        val rules = app.olauncher.helper.PowerRules
        fun pick(key: String, title: Int, about: Int, labels: List<Int>, values: List<Int>, now: Int, set: (Int) -> Unit): SettingRow {
            val options = labels.map { getString(it) }
            val at = values.indexOf(now).coerceAtLeast(0)
            return picked(row(key, getString(title), about, value = options[at]), options, at) { set(values[it]); render() }
        }
        return Rows(
            switch("fewerScreenChanges", getString(R.string.fewer_screen_changes), R.string.info_fewer_screen_changes, prefs.fewerScreenChanges) {
                prefs.fewerScreenChanges = it
                app.olauncher.helper.MyAccessibilityService.refreshWatching()
                render()
            },
            pick("screenOffChecks", R.string.screen_off_checks, R.string.info_screen_off_checks,
                listOf(R.string.every_15_seconds, R.string.every_minute, R.string.every_5_minutes), rules.SCREEN_OFF_SECONDS, prefs.screenOffCheckSeconds) { prefs.screenOffCheckSeconds = it },
            pick("musicBackup", R.string.music_backup, R.string.info_music_backup,
                listOf(R.string.after_every_song, R.string.every_15_minutes, R.string.every_hour), rules.MUSIC_BACKUP_MINUTES, prefs.musicBackupMinutes) {
                prefs.musicBackupMinutes = it
                BackupManager.musicBackupChanged(context)
            },
            pick("newsEvery", R.string.news_every, R.string.info_news_every,
                listOf(R.string.every_minute, R.string.every_5_minutes, R.string.every_15_minutes), rules.NEWS_MINUTES, prefs.newsMinutes) { prefs.newsMinutes = it },
        )
    }

    private fun backupRows(): Rows {
        val context = requireContext()
        val folder = BackupManager.backupFolder(context)
        return Rows(
            row("folder", getString(R.string.backup_folder), R.string.info_backup_folder, value = when {
                folder.isEmpty() -> getString(if (BackupManager.hasStopped(context)) R.string.backup_stopped_short else R.string.off)
                BackupManager.isFolderFailing(context) -> getString(R.string.backup_not_saving)
                else -> folderName(folder)
            }) {
                if (folder.isEmpty()) return@row pickFolder()
                Sheet(context)
                    .setMascot(Mascot.SETTINGS)
                    .setTitle(R.string.backup_folder)
                    .setItems(arrayOf(getString(R.string.change_folder), getString(R.string.turn_off))) { _, which ->
                        if (which == 0) pickFolder() else {
                            BackupManager.setBackupFolder(context, null)
                            render()
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            },
            row("export", getString(R.string.export_backup), R.string.info_export) {
                viewModel.isPickingFile = true
                exportBackup.launch(BackupManager.BACKUP_FILE_NAME)
            },
            row("import", getString(R.string.import_backup), R.string.info_import, danger = true) {
                viewModel.isPickingFile = true
                importBackup.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
            },
        )
    }

    private fun pickFolder() {
        viewModel.isPickingFile = true
        pickBackupFolder.launch(null)
    }

    /**
     * The backup folder's name as its app gives it, looked up once off the main thread and kept. Until
     * then, or if it can't be, a guess from the link: Google Drive's ids are codes, not names.
     */
    private fun folderName(treeUri: String): String {
        val context = requireContext()
        val names = context.getSharedPreferences("settings_ui", Context.MODE_PRIVATE)
        names.getString("folderName:" + treeUri, null)?.let { return it }
        if (!indexingSettings && lookingUpFolder != treeUri) {
            lookingUpFolder = treeUri
            val app = context.applicationContext
            Thread {
                val name = runCatching {
                    val uri = Uri.parse(treeUri)
                    val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
                    app.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull()?.takeIf { it.isNotBlank() }
                if (name != null) {
                    names.edit().putString("folderName:" + treeUri, name).apply()
                    main.post { if (isAdded) render() }
                }
            }.start()
        }
        val uri = Uri.parse(treeUri)
        if (uri.authority.orEmpty().contains("google")) return getString(R.string.google_drive)
        return runCatching { DocumentsContract.getTreeDocumentId(uri).substringAfter(':').substringAfterLast('/') }.getOrNull()
            ?.takeIf { it.isNotEmpty() && '=' !in it && ';' !in it } ?: getString(R.string.on)
    }

    private var lookingUpFolder: String? = null

    /** A backup's been picked to import: it replaces everything, so that's asked first */
    private fun confirmImport(backup: JSONObject) {
        Sheet(requireContext())
            .setMascot(Mascot.WARNING).setDestructive()
            .setTitle(R.string.import_backup_ask)
            .setMessage(getString(R.string.import_backup_message) + savedAt(backup))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.restore) { _, _ -> restoreBackup(backup) }
            .show()
    }

    /**
     * Replaces everything with a backup. The app starts again after, as every setting and list it holds
     * has changed underneath it. During lockdown it still restores, without the unlock, but keeps every
     * setting the phone already has (lockdown, limits, blocks), so only stats, notes and histories come back.
     */
    private fun restoreBackup(backup: JSONObject, afterRestore: () -> Unit = {}) {
        val restore = { keepSettings: Boolean ->
            BackupManager.restore(requireContext(), backup, keepSettings)
            afterRestore()
            requireContext().showToast(getString(R.string.backup_restored))
            requireActivity().recreate()
        }
        if (Lockdown.isOpen(requireContext(), Prefs(requireContext()))) restore(false) else restore(true)
    }

    private fun showRestoreSummary() {
        val summary = BackupManager.takeRestoreSummary(requireContext()) ?: return
        Sheet(requireContext())
            .setMascot(Mascot.SUCCESS)
            .setTitle(R.string.backup_restored)
            .setMessage(summary + "\n\n" + getString(R.string.restored_note))
            .setPositiveButton(R.string.okay, null)
            .show()
    }

    // --- About ---

    /** Whether JLauncher is the default launcher: as last read off the main thread, else asked now */
    private fun isDefault(context: android.content.Context): Boolean =
        (viewModel.isOlauncherDefault.value ?: isOlauncherDefault(context)).also { if (!indexingSettings) shownDefault = it }

    private fun aboutRows(): Rows {
        val context = requireContext()
        return Rows(
            row("launcher", getString(if (isDefault(context)) R.string.change_default_launcher else R.string.set_as_default_launcher), R.string.info_default,
                locked = Lockdown.isLocked(context, Lockdown.Lock.LAUNCHER, prefs)) { viewModel.resetLauncherLiveData.call() },
            row("tutorial", getString(R.string.tutorial), R.string.info_tutorial) { Tutorial.show(requireActivity()) },
            row("appInfo", getString(R.string.app_info), R.string.info_app_info, locked = systemPagesLocked()) {
                openAppInfo(context, Process.myUserHandle(), BuildConfig.APPLICATION_ID)
            },
            row("version", getString(R.string.version), R.string.info_version, value = BuildConfig.VERSION_NAME),
            updateRow(),
            app.olauncher.helper.CrashLog.last(context)?.let { text ->
                row("lastError", getString(R.string.last_error), R.string.info_last_error, value = text.substringBefore(" · ").replace('T', ' ')) {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), getString(R.string.last_error)))
                }
            },
        )
    }

    // --- Updating from the build on Drive ---

    /** What the build on Drive is, once looked at; null while looking */
    private var update: AppUpdate.State? = null

    private var checking = false

    /** Looks at the build on Drive; [thenInstall] opens the installer straight away if it's newer */
    private fun checkUpdate(thenInstall: Boolean = false) {
        if (checking) return
        checking = true
        val context = requireContext().applicationContext
        Thread {
            val state = AppUpdate.check(context)
            main.post {
                checking = false
                update = state
                if (thenInstall) {
                    if (state is AppUpdate.State.Newer) runCatching { AppUpdate.install(context, state.uri) }
                    else context.showToast(updateValue(state))
                }
                if (isAdded) render()
            }
        }.start()
    }

    private fun updateValue(state: AppUpdate.State?): String = when (state) {
        null -> getString(R.string.app_update_checking)
        AppUpdate.State.NoFolder, AppUpdate.State.NotFound -> getString(R.string.app_update_not_found)
        is AppUpdate.State.Latest -> getString(R.string.app_update_latest, LockdownGate.time(requireContext(), state.modified))
        is AppUpdate.State.Newer -> getString(R.string.app_update_newer, LockdownGate.time(requireContext(), state.modified))
    }

    /** A newer build installs; otherwise a tap looks on Drive again */
    private fun updateRow(): SettingRow {
        val context = requireContext()
        val state = update.takeIf { !checking }
        return row("update", getString(R.string.app_update), R.string.info_app_update, value = updateValue(state)) {
            when (state) {
                null -> {}
                is AppUpdate.State.Newer -> runCatching { AppUpdate.install(context, state.uri) }
                else -> { checkUpdate(thenInstall = true); render() }
            }
        }
    }
}

/**
 * The setting that asked for the accessibility service turns on once it's allowed: double tap to lock
 * or home for recents, only the one that asked. Called when JLauncher or Settings comes back.
 */
internal fun finishAccessibilityAsk(context: Context, prefs: Prefs) {
    val asked = prefs.accessibilityAskedFor
    if (asked.isEmpty() || !isAccessServiceEnabled(context)) return
    prefs.accessibilityAskedFor = ""
    when (asked) {
        SettingsFragment.ASKED_FOR_LOCK -> prefs.lockModeOn = true
        SettingsFragment.ASKED_FOR_RECENTS -> prefs.homeOnHome = app.olauncher.helper.WhereIWas.Choice.RECENTS
    }
}

internal fun pageHeader(context: android.content.Context, icon: String?, title: String, look: RowLook? = null, onBack: () -> Unit): View {
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(12.dpToPx(), 0, 20.dpToPx(), 16.dpToPx())
        addView(TextView(context, null, 0, R.style.TextLarge).apply {
            text = "‹"
            textSize = Style.TEXT_LARGE
            setTextColor(ink)
            setPadding(8.dpToPx(), 0, 14.dpToPx(), 0)
            contentDescription = context.getString(R.string.close)
            setOnClickListener { onBack() }
        })
        if (icon != null) addView(View(context).apply { background = StatIcons.drawable(look?.grid ?: icon, ink, 24.dpToPx()) },
            LinearLayout.LayoutParams(24.dpToPx(), 24.dpToPx()).apply { marginEnd = 12.dpToPx() })
        addView(TitleText(context, null, 0, R.style.TextLarge).apply {
            text = look?.name ?: title
            textSize = Style.TEXT_LARGE
            setTextColor(ink)
        }, LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
}
