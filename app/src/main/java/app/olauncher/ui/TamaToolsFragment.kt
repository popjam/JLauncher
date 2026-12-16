package app.olauncher.ui

import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.tama.TamaCore
import app.olauncher.tama.TamaExperiments
import app.olauncher.tama.TamaLog
import app.olauncher.tama.TamaNative
import app.olauncher.tama.TamaOptions
import app.olauncher.tama.TamaRules
import app.olauncher.tama.TamaSession
import app.olauncher.tama.TamaSnapshots
import app.olauncher.tama.TamaTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A list page that keeps Tama running (Tools and its pages): while it's the page shown (resumed) it holds the
 * pet ([TamaSession.start]) and a [TamaRunner] steps it with its sound, as Play does, so the pet lives on while
 * it's open.
 */
abstract class TamaLivePageFragment : ListPageFragment() {

    internal val runner = TamaRunner({ context }, { activity })

    /** A file is being picked (Export, Import): that time is paused time for the pet, as it always was */
    internal var pickingFile = false

    // The experimental activity has no Settings pages: holding the title does nothing there
    override val settingsRoute: NavRoute? get() = if (TamaCore.isMain) Routes.itemSettings(this, SettingsFragment.PROJECTS, ProjectRegistry.TAMA) else null

    override fun onStart() {
        // The pet is loaded before the rows read it, even for a page built beside the one shown
        TamaSession.prepare(requireContext())
        super.onStart()
    }

    override fun onResume() {
        super.onResume()
        TamaSession.start(requireContext(), feedAway = !pickingFile)
        pickingFile = false
        rebuild()
        runner.start()
    }

    override fun onPause() {
        runner.stop()
        TamaSession.stop(requireContext())
        DataLists.changed()
        super.onPause()
    }

    override fun onStop() {
        runner.release()
        super.onStop()
    }

    /** A new or loaded pet: the rows show it, and it runs */
    internal fun afterNewPet() {
        if (TamaSession.blocked == null && isResumed) runner.start()
        runner.redraw()
        rebuild()
        DataLists.changed()
    }

    /** The pet's info fields (TamaNative's INFO_), zeros while blocked */
    internal fun info(): DoubleArray {
        val info = DoubleArray(TamaNative.infoCount())
        if (TamaSession.blocked == null) TamaNative.info(info, IntArray(TamaNative.recordCount()))
        return info
    }
}

/**
 * Tools and each of its pages (Time, Actions, Stats, Internals, Saves, Display, Log): a folder of Tama's tree
 * ([tamaToolFolders]) whose path is in its [DataLists.KEY] argument, with the small game screen floating over
 * it ([TamaMiniScreen]) while Floating screen is on, until it's dropped on the ✕ (back at the next visit).
 *
 * A fixed list ([items]) is drawn with [HoldList] in its arranged order, and its hints follow the pet in place
 * every few frames ([tick]); a row's hint can flash "Done" ([flash]).
 */
abstract class TamaToolPage : TamaLivePageFragment() {

    /** One row of a fixed list: [hint] on the right; a row that's not [enabled] is greyed with its reason as the hint */
    internal class Item(
        val key: String,
        val name: String,
        val icon: String,
        val hint: String? = null,
        val enabled: Boolean = true,
        val actions: List<HoldList.Action> = emptyList(),
        val onTap: (() -> Unit)? = null,
    )

    internal abstract val defaultPath: String
    internal val path get() = arguments?.getString(DataLists.KEY) ?: defaultPath
    private val folder get() = ProjectFolders.find(path)

    override val title: String get() = folder?.title?.invoke(requireContext()).orEmpty()
    override val titleIcon: String get() = folder?.icon ?: FolderIcons.SLIDERS
    override val parentRoute: NavRoute? get() = ProjectFolders.parentRoute(this, path)
    override val arrangeName: String? get() = ProjectFolders.arrangeName(path)

    /** The rows, for a fixed-list page (others draw [render] themselves) */
    internal open fun items(): List<Item> = emptyList()

    /** Hides a row (Tools only: its rows come back in Settings) */
    internal open val canHide = false

    protected val ink get() = requireContext().getColorFromAttr(R.attr.primaryColor)

    private val hold = holdList<String>(onReorder = { keys -> saveOrder(keys, items().map { it.key }) },
        onRemove = { keys: Set<String> -> keys.forEach { hideItem(it) } }.takeIf { canHide }, removeLabel = R.string.hide)

    /** The rows drawn and their hint views, by key, to change in place */
    private val drawn = LinkedHashMap<String, Pair<View, TextView?>>()
    private var drawnState = emptyMap<String, Boolean>()

    /** Rows whose hint shows "Done" until a time (elapsed ms) */
    private val flashes = HashMap<String, Long>()

    override fun render() {
        val all = items()
        if (all.isEmpty()) return
        val byKey = all.associateBy { it.key }
        drawn.clear()
        hold.attach(rows, scroll)
        ordered(all.map { it.key }).mapNotNull { byKey[it] }.forEach { item ->
            val row = row(item.name, item.icon, ink, hintOf(item) ?: "", faded = !item.enabled)
            rows.addView(row)
            val hint = (row as? ViewGroup)?.let { it.getChildAt(it.childCount - 1) as? TextView }
            drawn[item.key] = row to hint
            val actions = item.actions + listOfNotNull(if (canHide) HoldList.Action(getString(R.string.hide)) { hideItem(item.key) } else null)
            hold.item(row, item.key, label = item.name, actions = actions, selectable = canHide,
                onHold = if (actions.isEmpty()) ({}) else null,
                onTap = { tap(item.key) })
        }
        drawnState = all.associate { it.key to it.enabled }
    }

    /** The row's tap, read afresh (its state may have changed since it was drawn) */
    private fun tap(key: String) {
        val item = items().firstOrNull { it.key == key } ?: return
        if (item.enabled) item.onTap?.invoke()
    }

    private fun hintOf(item: Item): String? =
        if ((flashes[item.key] ?: 0L) > SystemClock.elapsedRealtime()) getString(R.string.tama_done) else item.hint

    /** Shows "Done" in place of [key]'s hint for a second */
    internal fun flash(key: String) {
        flashes[key] = SystemClock.elapsedRealtime() + FLASH_MS
        tick()
        view?.postDelayed({ if (view != null) tick() }, FLASH_MS + 50)
    }

    /** The hints and greying again, in place; drawn again when the rows themselves changed */
    internal open fun tick() {
        if (view == null) return
        val all = items()
        if (all.map { it.key }.toSet() != drawnState.keys) return rebuild()
        all.forEach { item ->
            val (row, hint) = drawn[item.key] ?: return@forEach
            val text = hintOf(item) ?: ""
            if (hint != null && hint.text.toString() != text) hint.text = text
            val alpha = if (item.enabled) 1f else FADED
            if (row.alpha != alpha) row.alpha = alpha
        }
        drawnState = all.associate { it.key to it.enabled }
    }

    // --- Following the pet ---

    private var frames = 0

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        runner.onFrame = {
            if (++frames >= REFRESH_FRAMES) {
                frames = 0
                tick()
            }
        }
    }

    /** Something was done to the pet here: saved, shown on the small screen, the rows follow */
    internal fun changed() {
        TamaSession.save(requireContext())
        runner.redraw()
        tick()
    }

    // --- The small live screen ---

    private var mini: TamaMiniScreen? = null
    private val themeListener: (TamaTheme) -> Unit = { theme -> view?.post { mini?.screen?.theme = theme } }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = super.onCreateView(inflater, container, savedInstanceState)
        val page = (root as ViewGroup).getChildAt(0) as FrameLayout
        val mini = TamaMiniScreen(requireContext()).also { this.mini = it }
        mini.visibility = View.GONE
        page.addView(mini, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        mini.onTap = { toPlay() }
        mini.onPlaced = { fitRows() }
        mini.onDismiss = {
            miniDismissed = true
            showMini()
        }
        return root
    }

    override fun onStart() {
        super.onStart()
        TamaTheme.watch(themeListener)
        mini?.screen?.theme = TamaTheme.current(requireContext())
    }

    override fun onResume() {
        // Back after a while with no Tama page running the pet: a new visit, so the small screen is back
        if (TamaSession.idleMs() > NEW_VISIT_MS) miniDismissed = false
        super.onResume()
        showMini()
    }

    override fun onStop() {
        TamaTheme.unwatch(themeListener)
        super.onStop()
    }

    override fun onDestroyView() {
        runner.screen = null
        runner.onFrame = null
        mini = null
        drawn.clear()
        super.onDestroyView()
    }

    /** The small screen shows while Floating screen is on and it hasn't been dropped on the ✕ this visit */
    internal fun showMini() {
        val mini = mini ?: return
        val on = TamaOptions.mini(requireContext()) && !miniDismissed && TamaSession.blocked == null
        mini.visibility = if (on) View.VISIBLE else View.GONE
        runner.screen = if (on) mini.screen else null
        if (on) runner.redraw()
        fitRows()
    }

    /** Holds the small screen at the top while a sheet covers the bottom */
    internal fun liftMini(on: Boolean) = mini?.lift(on)

    /** The small screen floats over the page and moves nothing; in a bottom corner the rows get room to scroll clear of it */
    private fun fitRows() {
        val list = view?.let { rows } ?: return
        val mini = mini?.takeIf { it.visibility == View.VISIBLE }
        val bottom = if (mini != null && mini.corner and TamaOptions.CORNER_BOTTOM != 0) mini.height + 12.dpToPx() else 0
        if (list.paddingBottom != bottom) list.setPadding(0, 0, 0, bottom)
    }

    /** Play: beside Tools, or jumped to from deeper */
    internal fun toPlay() {
        // The swipe pager holds this page's siblings: Play is one of them only on the Tools page itself
        val play = TamaCore.current.playPath
        val sibling = path.substringBeforeLast('/') == play.substringBeforeLast('/')
        if (!sibling || (parentFragment as? DataListFragment)?.show(play) != true) Nav.open(this, ProjectFolders.route(requireContext(), play))
    }

    /** Opens one of the folders below this page */
    internal fun openChild(name: String) = Nav.open(this, ProjectFolders.route(requireContext(), "$path/$name"))

    internal fun onOff(on: Boolean) = getString(if (on) R.string.on else R.string.off)

    /** The pet's state as a greyed row's reason, when it's one every row shares (no pet, setup, an activity) */
    internal fun busyReason(endedToo: Boolean = false): String? {
        if (TamaSession.blocked != null) return getString(R.string.tama_why_save_error)
        val info = info()
        return when {
            info[TamaNative.INFO_SETUP] != 0.0 -> getString(R.string.tama_why_setup)
            info[TamaNative.INFO_ACTIVITY] != 0.0 -> getString(R.string.tama_why_busy)
            endedToo && info[TamaNative.INFO_ENDED] != 0.0 -> getString(R.string.tama_why_ended)
            else -> null
        }
    }

    internal companion object {
        /** How often the rows follow the pet (frames) */
        const val REFRESH_FRAMES = 15
        const val FLASH_MS = 1000L
        const val FADED = 0.6f

        /** No Tama page ran the pet for this long: the next Tools page is a new visit */
        const val NEW_VISIT_MS = 2000L

        /** Dropped on the ✕: hidden until the next visit */
        var miniDismissed = false

        private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
        private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
        private val DAY_TIME = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.UK)

        /** "14:02" today, else "11 Dec" (or "11 Dec 14:02" with [withTime]) */
        fun whenText(ms: Long, withTime: Boolean): String {
            val at = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
            return when {
                at.toLocalDate() == LocalDate.now() -> TIME.format(at)
                withTime -> DAY_TIME.format(at)
                else -> DAY.format(at)
            }
        }
    }
}

/**
 * Tama's Tools, a top-level page between Play and the Editor: Time, Actions, Stats, Saves, Display, Game settings
 * and Log, its folders ([tamaToolFolders]), in the order dragged to.
 */
open class TamaToolsFragment : TamaToolPage() {

    companion object {
        const val PATH = "tama/tools"
    }

    override val defaultPath = PATH
    // Hidden rows come back in Settings, which the experimental activity doesn't have
    override val canHide get() = TamaCore.isMain

    override fun items(): List<Item> {
        val context = requireContext()
        val folder = ProjectFolders.find(path) ?: return emptyList()
        val blocked = TamaSession.blocked != null
        val fields = DoubleArray(TamaNative.petFieldCount())
        if (!blocked) TamaNative.petFields(fields)
        return folder.children.map { child ->
            val name = child.title(context)
            when (child.name) {
                "time" -> Item(child.name, name, child.icon, timeHint()) { openChild(child.name) }
                "stats" -> Item(child.name, name, child.icon, if (blocked) null else stageHint(fields), enabled = !blocked,
                    actions = listOf(HoldList.Action(getString(R.string.tama_internals)) { openChild("stats/internals") })) { openChild(child.name) }
                "saves" -> Item(child.name, name, child.icon, TamaSnapshots.list(context).size.takeIf { it > 0 }?.toString()) { openChild(child.name) }
                "display" -> Item(child.name, name, child.icon, TamaTheme.current(context).label) { openChild(child.name) }
                "game" -> {
                    val why = busyReason(endedToo = true)
                    Item(child.name, name, child.icon, why, enabled = why == null) { openGameSettings() }
                }
                "log" -> Item(child.name, name, child.icon, TamaLog.events(context).lastOrNull()?.let { whenText(it.wallMs, withTime = false) }) { openChild(child.name) }
                "actions" -> Item(child.name, name, child.icon, enabled = !blocked) { openChild(child.name) }
                "experiments" -> Item(child.name, name, child.icon, if (blocked) null else TamaExperiments.list(context).count { it.on }.takeIf { it > 0 }?.toString(),
                    enabled = !blocked) { openChild(child.name) }
                else -> Item(child.name, name, child.icon) { openChild(child.name) }
            }
        }
    }

    private fun timeHint(): String {
        if (TamaSession.blocked == null && TamaNative.paused()) return getString(R.string.tama_hint_paused)
        return getString(R.string.tama_speed_value, TamaOptions.speed(requireContext()))
    }

    private fun stageHint(fields: DoubleArray): String =
        if (fields[TamaNative.PET_ENDED] != 0.0) getString(R.string.tama_hint_ended)
        else TamaRules.label(TamaNative.stageName(fields[TamaNative.PET_STAGE].toInt()))

    /** The game's own Settings menu, shown on Play (swiped to beside this page) */
    internal fun openGameSettings() {
        TamaNative.openSettings()
        TamaSession.save(requireContext())
        toPlay()
    }
}
