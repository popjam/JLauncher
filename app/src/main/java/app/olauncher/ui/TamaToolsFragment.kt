package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.tama.TamaNative
import app.olauncher.tama.TamaOptions
import app.olauncher.tama.TamaRules
import app.olauncher.tama.TamaSession
import app.olauncher.tama.TamaTheme
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

/**
 * A list page that keeps Tama running (Tools, one of Tama's top-level pages, and Stats): while it's the
 * page shown (resumed) it holds the pet ([TamaSession.start]) and a [TamaRunner] steps it with its sound,
 * as Play does, so the pet lives on while it's open.
 */
abstract class TamaLivePageFragment : ListPageFragment() {

    internal val runner = TamaRunner({ context }, { activity })

    /** A file is being picked (Export, Import): that time is paused time for the pet, as it always was */
    internal var pickingFile = false

    override val settingsRoute: NavRoute? get() = Routes.itemSettings(this, SettingsFragment.PROJECTS, ProjectRegistry.TAMA)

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
 * Tama's Tools, a top-level page between Play and the Encyclopedia: time skips, the screen's theme and
 * switches, the pet's stats, export, import and reset, and the game's own Settings. Its folder path is in
 * its [DataLists.KEY] argument.
 */
class TamaToolsFragment : TamaLivePageFragment() {

    companion object {
        const val PATH = "tama/tools"

        /** The list page's own space above the title (ListPageFragment) */
        private const val LIST_TOP_DP = 48

        private const val SKIP_10M = 10 * 60.0
        private const val SKIP_1H = 60 * 60.0
        private const val SKIP_1D = 24 * 60 * 60.0

        private fun icon(vararg rows: String) = rows.joinToString("\n")

        private val PALETTE = icon(
            "...XXXXX...",
            ".XX.....XX.",
            "X..XX.....X",
            "X..XX..XX.X",
            "X......XX.X",
            "X.XX......X",
            "X.XX...XXX.",
            "X.....X....",
            ".X....X....",
            "..XX...X...",
            "....XXX....",
        )
        private val EXPORT = icon(
            ".....X.....",
            "....XXX....",
            "...XXXXX...",
            ".....X.....",
            ".....X.....",
            ".....X.....",
            "X....X....X",
            "X.........X",
            "X.........X",
            "XXXXXXXXXXX",
            "...........",
        )
        private val IMPORT = icon(
            ".....X.....",
            ".....X.....",
            ".....X.....",
            "...XXXXX...",
            "....XXX....",
            ".....X.....",
            "X.........X",
            "X.........X",
            "X.........X",
            "XXXXXXXXXXX",
            "...........",
        )
    }

    private lateinit var viewModel: MainViewModel

    override val title get() = getString(R.string.tama_tools)
    override val titleIcon = FolderIcons.SLIDERS
    private val path get() = arguments?.getString(DataLists.KEY) ?: PATH
    override val parentRoute: NavRoute? get() = ProjectFolders.parentRoute(this, path)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[MainViewModel::class.java]
    }

    // --- The small live screen, shown when Tools was swiped to from Play ---

    private var mini: TamaMiniScreen? = null
    private val themeListener: (TamaTheme) -> Unit = { theme -> view?.post { mini?.screen?.theme = theme } }

    override fun onCreateView(inflater: android.view.LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = super.onCreateView(inflater, container, savedInstanceState)
        val page = (root as ViewGroup).getChildAt(0) as android.widget.FrameLayout
        val mini = TamaMiniScreen(requireContext()).also { this.mini = it }
        mini.visibility = View.GONE
        page.addView(mini, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        mini.onTap = { toPlay() }
        mini.onPlaced = { fitRows() }
        return root
    }

    override fun onStart() {
        super.onStart()
        TamaTheme.watch(themeListener)
        mini?.screen?.theme = TamaTheme.current(requireContext())
    }

    override fun onResume() {
        super.onResume()
        // After the pager has noted the swipe that brought this page in
        view?.post { if (isResumed) showMini() }
    }

    override fun onStop() {
        TamaTheme.unwatch(themeListener)
        super.onStop()
    }

    override fun onDestroyView() {
        runner.screen = null
        mini = null
        super.onDestroyView()
    }

    /** The small screen shows only when this visit came by a swipe from Play */
    private fun showMini() {
        val mini = mini ?: return
        val fromPlay = (parentFragment as? DataListFragment)?.cameFrom == TamaPlayFragment.PATH
        val on = fromPlay && TamaOptions.mini(requireContext()) && TamaSession.blocked == null
        mini.visibility = if (on) View.VISIBLE else View.GONE
        runner.screen = if (on) mini.screen else null
        if (on) runner.redraw()
        fitRows()
    }

    /**
     * Room for the small screen: under the last row when it's at the bottom (so the rows scroll clear of
     * it), above the title when it's at the top
     */
    private fun fitRows() {
        val list = view?.let { rows } ?: return
        val content = list.parent as? ViewGroup ?: return
        val mini = mini?.takeIf { it.visibility == View.VISIBLE }
        val top = mini != null && mini.corner and TamaOptions.CORNER_BOTTOM == 0
        val contentTop = if (top) maxOf(LIST_TOP_DP.dpToPx(), mini!!.bottomEdge + 8.dpToPx()) else LIST_TOP_DP.dpToPx()
        if (content.paddingTop != contentTop) content.setPadding(content.paddingLeft, contentTop, content.paddingRight, content.paddingBottom)
        val bottom = if (mini != null && !top) mini.height + 12.dpToPx() else 0
        if (list.paddingBottom != bottom) list.setPadding(0, 0, 0, bottom)
    }


    /** Back to Play, beside this page */
    private fun toPlay() {
        if ((parentFragment as? DataListFragment)?.show(TamaPlayFragment.PATH) != true) Nav.open(this, ProjectFolders.route(requireContext(), TamaPlayFragment.PATH))
    }

    private val exportFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val context = context?.applicationContext ?: return@registerForActivityResult
        uri ?: return@registerForActivityResult
        val bytes = TamaSession.export()
        val written = bytes != null && runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null
        }.getOrDefault(false)
        if (!written) context.showToast(getString(R.string.tama_export_failed))
    }

    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val context = context ?: return@registerForActivityResult
        uri ?: return@registerForActivityResult
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        val result = if (bytes == null) TamaSession.Result.NOT_A_SAVE else TamaSession.import(context, bytes)
        if (result == TamaSession.Result.NOT_A_SAVE) {
            context.showToast(getString(R.string.tama_import_failed))
            return@registerForActivityResult
        }
        if (result == TamaSession.Result.NOT_SAVED) context.showToast(getString(R.string.tama_save_failed))
        afterNewPet()
    }

    /**
     * Time skip and Settings need the pet at home: not during an activity, the identity setup or a block;
     * Settings also not once the life has ended. Export needs a readable pet.
     */
    override fun render() {
        val context = requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val info = info()
        val blocked = TamaSession.blocked != null
        val busy = blocked || info[TamaNative.INFO_ACTIVITY] != 0.0 || info[TamaNative.INFO_SETUP] != 0.0
        val ended = info[TamaNative.INFO_ENDED] != 0.0
        fun add(name: Int, icon: String, value: String? = null, enabled: Boolean = true, onTap: () -> Unit) {
            rows.addView(row(getString(name), icon, ink, value, faded = !enabled) { if (enabled) onTap() })
        }
        add(R.string.tama_skip_10m, FolderIcons.CLOCK, enabled = !busy) { skip(SKIP_10M) }
        add(R.string.tama_skip_1h, FolderIcons.CLOCK, enabled = !busy) { skip(SKIP_1H) }
        add(R.string.tama_skip_1d, FolderIcons.CALENDAR, enabled = !busy) { skip(SKIP_1D) }
        add(R.string.tama_theme, PALETTE, TamaTheme.current(context).label) { pickTheme() }
        add(R.string.tama_detailed, StatIcons.SCREEN, onOff(TamaOptions.detailed(context))) {
            TamaOptions.setDetailed(context, !TamaOptions.detailed(context))
            runner.redraw()
            rebuild()
        }
        add(R.string.tama_vibrate, StatIcons.PHONE_SMALL, onOff(TamaOptions.vibrate(context))) {
            TamaOptions.setVibrate(context, !TamaOptions.vibrate(context))
            rebuild()
        }
        add(R.string.tama_mini, StatIcons.TV, onOff(TamaOptions.mini(context))) {
            TamaOptions.setMini(context, !TamaOptions.mini(context))
            showMini()
            rebuild()
        }
        add(R.string.tama_stats, FolderIcons.CHART, enabled = !blocked) { Nav.open(this, TamaStatsFragment.route(context)) }
        add(R.string.tama_export, EXPORT, enabled = !blocked) { export() }
        add(R.string.tama_import, IMPORT) { import() }
        add(R.string.tama_reset, StatIcons.LOOP) { confirmReset() }
        add(R.string.tama_settings, StatIcons.GEAR, enabled = !busy && !ended) { openGameSettings() }
    }

    private fun onOff(on: Boolean) = getString(if (on) R.string.on else R.string.off)

    /** Skips the pet's clock on; the small screen shows the result at once */
    private fun skip(seconds: Double) {
        val context = requireContext()
        if (TamaNative.advance(seconds, true)) TamaSession.save(context)
        // The small screen shows the result at once
        runner.redraw()
        rebuild()
    }

    private fun pickTheme() {
        val context = requireContext()
        val themes = TamaTheme.entries
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.tama_theme)
            .setSingleChoiceItems(themes.map { it.label }.toTypedArray(), themes.indexOf(TamaTheme.current(context))) { dialog, i ->
                TamaTheme.choose(context, themes[i])
                dialog.dismiss()
                if (view != null) rebuild()
            }
            .show()
    }

    /** The game's own Settings menu, shown on Play (swiped to beside this page) */
    private fun openGameSettings() {
        TamaNative.openSettings()
        TamaSession.save(requireContext())
        toPlay()
    }

    private fun export() {
        viewModel.isPickingFile = true
        pickingFile = true
        exportFile.launch("tama-${LocalDate.now()}.tama")
    }

    private fun import() {
        viewModel.isPickingFile = true
        pickingFile = true
        importFile.launch(arrayOf("*/*"))
    }

    private fun confirmReset() {
        val context = requireContext()
        Sheet(context)
            .setMascot(Mascot.WARNING)
            .setTitle(R.string.tama_reset_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.tama_reset) { _, _ ->
                if (TamaSession.reset(context) == TamaSession.Result.NOT_SAVED) context.showToast(context.getString(R.string.tama_save_failed))
                if (view != null) afterNewPet()
            }
            .setDestructive()
            .show()
    }
}

/** The pet's stats (from the core), its stage, age and whether it's paused; they follow the running pet */
class TamaStatsFragment : TamaLivePageFragment() {

    companion object {
        fun route(context: Context): NavRoute = NavRoute(R.id.tamaStatsFragment, Bundle(), context.getString(R.string.tama_stats))

        /** How often the values are read again (frames) */
        private const val REFRESH_FRAMES = 15
    }

    override val title get() = getString(R.string.tama_stats)
    override val titleIcon = FolderIcons.CHART
    override val parentRoute: NavRoute? get() = ProjectFolders.route(requireContext(), TamaToolsFragment.PATH)

    private val values = ArrayList<android.widget.TextView?>()
    private var frames = 0

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        runner.onFrame = {
            if (++frames >= REFRESH_FRAMES) {
                frames = 0
                refresh()
            }
        }
    }

    private fun lines(): List<Pair<String, String>> {
        if (TamaSession.blocked != null) return emptyList()
        val info = info()
        val out = ArrayList<Pair<String, String>>()
        for (i in 0 until TamaNative.statCount()) out += TamaRules.label(TamaNative.statLabel(i)) to number(TamaNative.statValue(i))
        out += getString(R.string.tama_stage) to TamaRules.label(TamaNative.stage())
        out += getString(R.string.tama_age) to age(TamaNative.ageSeconds())
        out += getString(R.string.tama_paused) to getString(if (info[TamaNative.INFO_PAUSED] != 0.0) R.string.tama_yes else R.string.tama_no)
        return out
    }

    override fun render() {
        val ink = requireContext().getColorFromAttr(R.attr.primaryColor)
        values.clear()
        lines().forEach { (label, value) ->
            val row = row(label, FolderIcons.CHART, ink, value)
            rows.addView(row)
            values += ((row as? ViewGroup)?.let { it.getChildAt(it.childCount - 1) } as? android.widget.TextView)
        }
    }

    /** The values again, in place */
    private fun refresh() {
        if (view == null) return
        val now = lines()
        if (now.size != values.size) return rebuild()
        now.forEachIndexed { i, (_, value) -> values[i]?.let { if (it.text != value) it.text = value } }
    }

    private fun number(value: Double): String =
        if (value == Math.floor(value) && abs(value) < 1e9) value.toLong().toString() else String.format(Locale.getDefault(), "%.1f", value)

    private fun age(seconds: Double): String {
        val total = seconds.toLong()
        val days = total / 86_400
        val hours = (total % 86_400) / 3600
        val minutes = (total % 3600) / 60
        return if (days > 0) "${days}d ${hours}h" else "${hours}h ${minutes}m"
    }
}
