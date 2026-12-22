package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.tama.TamaEditData
import app.olauncher.tama.TamaEditData.Box
import app.olauncher.tama.TamaEditData.Clip
import app.olauncher.tama.TamaEditData.Frame
import app.olauncher.tama.TamaEditData.Sprite
import app.olauncher.tama.TamaEdits
import app.olauncher.tama.TamaEdits.Kind
import app.olauncher.tama.TamaOptions
import app.olauncher.tama.TamaTheme
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tama › Editor › a sprite or animation (stacked: header, canvas, tabs). The header has the name and ↶ ↷
 * (64 steps a visit); holding the name opens the editor's settings. The canvas ([TamaSpriteCanvas]) is in
 * the pet's LCD colours with a real-size inset that loops the animation. Under it, swipeable tabs: Draw
 * (ten tools), Frames (thumbnails and the clip's rows) and Layers. A selection swaps the tabs for its own
 * bar. Saved about half a second after each change ([TamaEdits], so the live pet shows it at once).
 *
 * A standalone page (no sibling pager): the canvas and strips keep their drags; pulling down from the
 * header (or Back) leaves.
 */
class TamaSpriteEditorFragment : Fragment(), TamaSpriteCanvas.Listener {

    companion object {
        private const val KIND = "tamaEdKind"
        private const val NAME = "tamaEdName"
        private const val UNDO_STEPS = 64
        private const val SAVE_DELAY_MS = 500L
        private const val MAX_FRAME_MS = 60_000

        fun route(kind: Kind, name: String) = NavRoute(R.id.tamaSpriteEditorFragment, bundleOf(KIND to kind.key, NAME to name), name)

        // Tools (the Draw grid's order)
        const val PENCIL = 0
        const val WHITE = 1
        const val ERASE = 2
        const val FILL = 3
        const val SELECT = 4
        const val FLIP_H = 5
        const val FLIP_V = 6
        const val ANCHOR = 7
        const val ONION = 8
        const val PLAY = 9
    }

    // ---------------------------------------------------------------- the document

    /** A plain sprite ([clip] null, one frame: [name]) or an animation clip [name] with a sprite per frame */
    private var clip: Clip? = null
    private var name = ""
    private val sprites = LinkedHashMap<String, Sprite>()
    private var frame = 0
    private var layer = 0
    private var tool = PENCIL
    private var ink = TamaEditData.DARK
    private var onion = true

    private class Snapshot(val clip: String?, val name: String, val sprites: Map<String, String>, val frame: Int, val layer: Int)
    private val undos = ArrayDeque<Snapshot>()
    private val redos = ArrayDeque<Snapshot>()
    /** What's saved, by sprite name and for the clip, to save only what changed */
    private val saved = HashMap<String, String>()
    private var savedClip: String? = null

    private val frameNames: List<String> get() = clip?.frames?.map { it.sprite } ?: listOf(name)
    private val current: Sprite? get() = sprites[frameNames.getOrNull(frame)]

    private val prefs get() = requireContext().getSharedPreferences("tama_editor", Context.MODE_PRIVATE)
    private val quickColour get() = prefs.getInt("quick", 0)    // 0 off, 1 tap toggles, 2 hold = eyedropper
    private val gridLines get() = prefs.getInt("grid", 0)      // 0 auto, 1 always, 2 never
    private val onionNext get() = prefs.getInt("onion", 1) == 1 // prev only / prev + next
    private val insetCorner get() = prefs.getInt("inset", 0)    // top right, top left, bottom left, bottom right, off

    // ---------------------------------------------------------------- views

    private var canvas: TamaSpriteCanvas? = null
    private var inset: TamaRealSizeInset? = null
    private var titleView: TextView? = null
    private var undoView: View? = null
    private var redoView: View? = null
    private var tabsBar: LinearLayout? = null
    private var pager: ViewPager2? = null
    private var normalPanel: View? = null
    private var selectionBar: View? = null
    private val pages = arrayOfNulls<FrameLayout>(3)
    private val main = Handler(Looper.getMainLooper())
    private val saveNow = Runnable { save() }
    private var playing = false
    private val playTick = object : Runnable {
        override fun run() {
            if (!playing) return
            val c = clip ?: return stopPlay()
            val total = c.totalMs().coerceAtLeast(1)
            var ms = ((android.os.SystemClock.uptimeMillis() - playStart) % total).toInt()
            var shown = c.frames.first()
            for (f in c.frames) { if (ms < f.ms) { shown = f; break }; ms -= f.ms }
            canvas?.playing = sprites[shown.sprite]
            canvas?.invalidate()
            main.postDelayed(this, (shown.ms - ms).coerceIn(16, 1000).toLong())
        }
    }
    private var playStart = 0L

    // Selection
    private var selection: Box? = null
    private var floating: Array<CharArray>? = null
    private var floatX = 0
    private var floatY = 0
    private var clipboard: Array<CharArray>? = null
    private var moveFrom: IntArray? = null
    private var selStart: IntArray? = null

    // A stroke
    private var strokeBefore: Snapshot? = null
    private var lastX = 0
    private var lastY = 0
    private var strokeValue = TamaEditData.DARK

    private fun theme() = TamaTheme.current(requireContext())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = requireContext()
        val kind = Kind.entries.firstOrNull { it.key == requireArguments().getString(KIND) } ?: Kind.SPRITE
        name = requireArguments().getString(NAME).orEmpty()
        load(c, kind, name)
    }

    private fun load(c: Context, kind: Kind, n: String) {
        sprites.clear()
        clip = null
        name = n
        if (kind == Kind.CLIP) {
            clip = TamaEdits.clip(c, n) ?: Clip(mutableListOf(), "loop")
            for (f in clip!!.frames) if (f.sprite !in sprites) sprites[f.sprite] = TamaEdits.sprite(c, f.sprite) ?: Sprite.blank()
            if (clip!!.frames.isEmpty()) {
                val first = "$n.1"
                clip!!.frames += Frame(first, 200)
                sprites[first] = TamaEdits.sprite(c, first) ?: Sprite.blank()
            }
        } else sprites[n] = TamaEdits.sprite(c, n) ?: Sprite.blank()
        frame = 0
        layer = (current?.layers?.size ?: 1) - 1
        for ((k, s) in sprites) saved[k] = s.toJson().toString()
        savedClip = clip?.toJson()?.toString()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val c = requireContext()
        val ink = c.getColorFromAttr(R.attr.primaryColor)
        val column = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
        }
        column.addView(header(c, ink))
        val canvasBox = FrameLayout(c)
        val cv = TamaSpriteCanvas(c) { theme() }.also { canvas = it; it.listener = this }
        canvasBox.addView(cv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val iv = TamaRealSizeInset(c) { theme() }.also { inset = it }
        iv.scale = c.resources.displayMetrics.widthPixels / app.olauncher.tama.TamaNative.width().toFloat().coerceAtLeast(1f)
        canvasBox.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(canvasBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val bottomBox = FrameLayout(c)
        val normal = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(tabs(c, ink).also { tabsBar = it })
            val vp = ViewPager2(c).also { pager = it }
            vp.catchQuickSwipes()
            vp.adapter = PagesAdapter()
            vp.offscreenPageLimit = 2
            vp.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) = highlightTab(position)
            })
            addView(vp, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bottomHeight(c)))
        }.also { normalPanel = it }
        bottomBox.addView(normal, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(bottomBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return PullDismissLayout(c).apply {
            addView(column)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            pullUpTo(this@TamaSpriteEditorFragment) { parentRoute(c) }
        }
    }

    /** The tool grid's and the tab pages' room: what's left under a canvas as wide as the screen, at least 150 dp */
    private fun bottomHeight(c: Context): Int {
        val dm = c.resources.displayMetrics
        val free = dm.heightPixels - dm.widthPixels - 48.dpToPx() * 2 - 24.dpToPx()
        return free.coerceIn(150.dpToPx(), 260.dpToPx())
    }

    private fun parentRoute(c: Context): NavRoute = when {
        clip != null -> DataLists.route(c, TamaEditor.SOURCE, "a:")
        '.' in name -> DataLists.route(c, TamaEditor.SOURCE, "s:" + name.substringBeforeLast('.'))
        else -> ProjectFolders.route(c, "${TamaEditor.PATH}/sprites")
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        refresh()
    }

    override fun onPause() {
        stopPlay()
        main.removeCallbacks(saveNow)
        save()
        super.onPause()
    }

    override fun onDestroyView() {
        main.removeCallbacksAndMessages(null)
        canvas = null; inset = null; titleView = null; undoView = null; redoView = null; tabsBar = null; pager = null; normalPanel = null; selectionBar = null
        pages.fill(null)
        super.onDestroyView()
    }

    // ---------------------------------------------------------------- header

    private fun header(c: Context, ink: Int): View = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(24.dpToPx(), 36.dpToPx(), 12.dpToPx(), 4.dpToPx())
        addView(TextView(c, null, 0, R.style.TextLarge).apply {
            textSize = Style.TEXT_LARGE
            setTextColor(ink)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.START
            titleView = this
            setOnLongClickListener { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); settings(); true }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(iconButton(c, TamaEditorIcons.UNDO, ink, getString(R.string.tama_ed_undo)) { undo() }.also { undoView = it })
        addView(iconButton(c, TamaEditorIcons.REDO, ink, getString(R.string.tama_ed_redo)) { redo() }.also { redoView = it })
    }

    private fun iconButton(c: Context, icon: String, color: Int, label: String, size: Int = 44, onTap: () -> Unit): View = FrameLayout(c).apply {
        contentDescription = label
        val ripple = android.util.TypedValue().also { c.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }.resourceId
        setBackgroundResource(ripple)
        addView(View(c).apply { background = StatIcons.drawable(icon, color, 22.dpToPx()) },
            FrameLayout.LayoutParams(22.dpToPx(), 22.dpToPx(), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(size.dpToPx(), size.dpToPx())
        setOnClickListener { onTap() }
    }

    // ---------------------------------------------------------------- tabs

    private val tabLabels = listOf(R.string.tama_ed_draw, R.string.tama_ed_frames_tab, R.string.tama_ed_layers)
    private val tabIcons get() = listOf(TamaEditorIcons.TAB_DRAW, TamaEditorIcons.TAB_FRAMES, TamaEditorIcons.TAB_LAYERS)

    private fun tabs(c: Context, ink: Int): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        for (i in 0 until 3) addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = 44.dpToPx()
            addView(View(c).apply { background = StatIcons.drawable(tabIcons[i], ink, 16.dpToPx()) },
                LinearLayout.LayoutParams(16.dpToPx(), 16.dpToPx()).apply { marginEnd = 6.dpToPx() })
            addView(TextView(c, null, 0, R.style.TextSmall).apply { text = getString(tabLabels[i]); textSize = Style.TEXT_BODY; setTextColor(ink) })
            setOnClickListener { pager?.currentItem = i }
        }, LinearLayout.LayoutParams(0, 44.dpToPx(), 1f))
    }

    private fun highlightTab(position: Int) {
        val bar = tabsBar ?: return
        for (i in 0 until bar.childCount) bar.getChildAt(i).alpha = if (i == position) 1f else 0.45f
    }

    private inner class PagesAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = 3
        override fun getItemViewType(position: Int) = position
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val page = FrameLayout(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            pages[viewType] = page
            return object : RecyclerView.ViewHolder(page) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = drawPage(position)
    }

    private fun drawPage(i: Int) {
        val page = pages[i] ?: return
        page.removeAllViews()
        when (i) {
            0 -> page.addView(drawGrid(page.context))
            1 -> page.addView(framesPage(page.context))
            else -> page.addView(layersPage(page.context))
        }
    }

    // ---------------------------------------------------------------- Draw

    private val toolLabels = listOf(R.string.tama_ed_pencil, R.string.tama_ed_white, R.string.tama_ed_erase, R.string.tama_ed_fill, R.string.tama_ed_select,
        R.string.tama_ed_flip_h, R.string.tama_ed_flip_v, R.string.tama_ed_anchor, R.string.tama_ed_onion, R.string.tama_ed_play)
    private fun toolIcon(i: Int) = when (i) {
        PENCIL -> TamaEditorIcons.PENCIL; WHITE -> TamaEditorIcons.WHITE; ERASE -> TamaEditorIcons.ERASE; FILL -> TamaEditorIcons.FILL
        SELECT -> TamaEditorIcons.SELECT; FLIP_H -> TamaEditorIcons.FLIP_H; FLIP_V -> TamaEditorIcons.FLIP_V; ANCHOR -> TamaEditorIcons.ANCHOR
        ONION -> TamaEditorIcons.ONION; else -> if (playing) TamaEditorIcons.STOP else TamaEditorIcons.PLAY
    }

    private fun drawGrid(c: Context): View {
        val ink = c.getColorFromAttr(R.attr.primaryColor)
        val single = frameNames.size <= 1
        val grid = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(8.dpToPx(), 4.dpToPx(), 8.dpToPx(), 0) }
        for (r in 0 until 2) {
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in 0 until 5) {
                val i = r * 5 + k
                val chosen = i == tool || (i == ONION && onion && !single) || (i == PLAY && playing)
                val dim = single && (i == ONION || i == PLAY)
                row.addView(toolButton(c, toolIcon(i), getString(if (i == PLAY && playing) R.string.tama_ed_stop else toolLabels[i]), ink, chosen, dim) { pick(i) },
                    LinearLayout.LayoutParams(0, 60.dpToPx(), 1f))
            }
            grid.addView(row)
        }
        return grid
    }

    private fun toolButton(c: Context, icon: String, label: String, ink: Int, chosen: Boolean, dim: Boolean = false, onTap: () -> Unit): View =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            contentDescription = label
            alpha = if (dim) 0.3f else 1f
            if (chosen) background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 10f * resources.displayMetrics.density
                setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 40))
            }
            addView(View(c).apply { background = StatIcons.drawable(icon, ink, 22.dpToPx()) }, LinearLayout.LayoutParams(22.dpToPx(), 22.dpToPx()))
            addView(TextView(c, null, 0, R.style.TextSmall).apply {
                text = label; textSize = 11f; setTextColor(ink); isSingleLine = true; gravity = Gravity.CENTER
                setPadding(0, 3.dpToPx(), 0, 0)
            })
            setOnClickListener { if (!dim) onTap() }
        }

    private fun pick(i: Int) {
        when (i) {
            FLIP_H, FLIP_V -> {
                val s = current ?: return
                checkpoint()
                s.flip(i == FLIP_H)
                changed()
            }
            ONION -> { onion = !onion; refresh() }
            PLAY -> if (playing) stopPlay() else startPlay()
            else -> {
                if (selection != null && i != SELECT) commitSelection()
                tool = i
                if (i == PENCIL) ink = TamaEditData.DARK
                if (i == WHITE) ink = TamaEditData.LIGHT
                refresh()
            }
        }
    }

    private fun startPlay() {
        if (frameNames.size <= 1) return
        commitSelection()
        playing = true
        playStart = android.os.SystemClock.uptimeMillis()
        main.post(playTick)
        drawPage(0)
    }

    private fun stopPlay() {
        if (!playing) return
        playing = false
        main.removeCallbacks(playTick)
        canvas?.playing = null
        canvas?.invalidate()
        drawPage(0)
    }

    override fun tapWhilePlaying() = stopPlay()

    // ---------------------------------------------------------------- strokes

    override fun strokeStart(x: Int, y: Int) {
        val s = current ?: return
        strokeBefore = snapshot()
        lastX = x; lastY = y
        when (tool) {
            PENCIL, WHITE, ERASE -> {
                val l = s.layers.getOrNull(layer) ?: return
                if (!l.visible) return
                strokeValue = when (tool) { PENCIL -> TamaEditData.DARK; WHITE -> TamaEditData.LIGHT; else -> TamaEditData.CLEAR }
                // Quick colour: a tap on a pixel already that colour clears it instead
                if (quickColour == 1 && tool != ERASE && x in 0 until s.width && y in 0 until s.height && l.rows[y][x] == strokeValue)
                    strokeValue = TamaEditData.CLEAR
                paint(x, y)
            }
            FILL -> {
                val l = s.layers.getOrNull(layer) ?: return
                if (!l.visible) return
                if (s.fill(layer, x, y, ink) > 0) tick()
                canvas?.invalidate()
            }
            SELECT -> {
                val sel = selection
                if (sel != null && sel.contains(x, y)) {
                    if (floating == null) {
                        floating = s.cut(layer, sel, clear = true)
                        floatX = sel.x; floatY = sel.y
                    }
                    moveFrom = intArrayOf(x, y)
                } else {
                    commitSelection()
                    selStart = intArrayOf(x.coerceIn(0, s.width - 1), y.coerceIn(0, s.height - 1))
                    selection = Box(selStart!![0], selStart!![1], 1, 1)
                }
                showSelection()
            }
        }
    }

    override fun strokeMove(x: Int, y: Int) {
        val s = current ?: return
        when (tool) {
            PENCIL, WHITE, ERASE -> {
                if (s.layers.getOrNull(layer)?.visible != true) return
                line(lastX, lastY, x, y) { px, py -> paint(px, py) }
            }
            SELECT -> {
                val from = moveFrom
                if (from != null) {
                    val dx = x - from[0]
                    val dy = y - from[1]
                    if (dx != 0 || dy != 0) {
                        floatX += dx; floatY += dy
                        selection = selection?.let { Box(it.x + dx, it.y + dy, it.w, it.h) }
                        moveFrom = intArrayOf(x, y)
                    }
                } else selStart?.let { st ->
                    selection = Box.between(st[0], st[1], x.coerceIn(0, s.width - 1), y.coerceIn(0, s.height - 1))
                }
                showSelection()
            }
        }
        lastX = x; lastY = y
    }

    override fun strokeEnd() {
        val before = strokeBefore ?: return
        strokeBefore = null
        when (tool) {
            PENCIL, WHITE, ERASE, FILL -> if (differs(before)) { push(before); trim(); changed() }
            SELECT -> {
                if (moveFrom != null) push(before)
                moveFrom = null; selStart = null
                showSelection()
            }
            ANCHOR -> anchorAt(lastX, lastY)
        }
    }

    override fun strokeCancel() {
        val before = strokeBefore ?: return
        strokeBefore = null
        restore(before)
        moveFrom = null; selStart = null
        refresh()
    }

    override fun hold(x: Int, y: Int) {
        if (quickColour != 2) return
        val s = current ?: return
        if (x !in 0 until s.width || y !in 0 until s.height) return
        tool = when (s.flat()[y][x]) { TamaEditData.DARK -> PENCIL; TamaEditData.LIGHT -> WHITE; else -> ERASE }
        if (tool != ERASE) ink = if (tool == PENCIL) TamaEditData.DARK else TamaEditData.LIGHT
        refresh()
    }

    /** One pixel of the stroke: the sprite grows to reach it (up to 168×144) */
    private fun paint(x: Int, y: Int) {
        val s = current ?: return
        var px = x
        var py = y
        if (strokeValue != TamaEditData.CLEAR && (px !in 0 until s.width || py !in 0 until s.height)) {
            val w = s.width
            val h = s.height
            val shift = s.growTo(px, py) ?: return
            px += shift[0]; py += shift[1]
            lastX += shift[0]; lastY += shift[1]
            canvas?.shifted(w, h, shift[0], shift[1])
            if (shift[0] != 0 || shift[1] != 0) shiftOthers(shift)
        }
        if (s.set(layer, px, py, strokeValue)) tick()
        canvas?.invalidate()
    }

    /** Selections and strokes follow when the sprite grows at its top or left */
    private fun shiftOthers(shift: IntArray) {
        selection = selection?.let { Box(it.x + shift[0], it.y + shift[1], it.w, it.h) }
        floatX += shift[0]; floatY += shift[1]
        selStart?.let { it[0] += shift[0]; it[1] += shift[1] }
        moveFrom?.let { it[0] += shift[0]; it[1] += shift[1] }
    }

    private fun trim() {
        val s = current ?: return
        val w = s.width
        val h = s.height
        val shift = s.trim()
        if (shift[0] != 0 || shift[1] != 0 || w != s.width || h != s.height) {
            canvas?.shifted(w, h, shift[0], shift[1])
            shiftOthers(shift)
        }
    }

    private fun tick() {
        val c = context ?: return
        if (TamaOptions.vibrate(c)) canvas?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private inline fun line(x0: Int, y0: Int, x1: Int, y1: Int, plot: (Int, Int) -> Unit) {
        var x = x0
        var y = y0
        val dx = kotlin.math.abs(x1 - x0)
        val dy = -kotlin.math.abs(y1 - y0)
        val sx = if (x0 < x1) 1 else -1
        val sy = if (y0 < y1) 1 else -1
        var err = dx + dy
        while (true) {
            if (x != x0 || y != y0) plot(x, y)
            if (x == x1 && y == y1) break
            val e2 = 2 * err
            if (e2 >= dy) { err += dy; x += sx }
            if (e2 <= dx) { err += dx; y += sy }
        }
    }

    // ---------------------------------------------------------------- anchors

    private fun anchorAt(x: Int, y: Int) {
        val s = current ?: return
        if (x !in 0 until s.width || y !in 0 until s.height) return
        val c = requireContext()
        val items = listOf(getString(R.string.tama_ed_feet), getString(R.string.tama_ed_head), getString(R.string.tama_ed_hand), getString(R.string.tama_ed_clear))
        TamaEditorSheets.menu(c, getString(R.string.tama_ed_anchor), items) { i ->
            val sp = current ?: return@menu
            checkpoint()
            if (i < 3) sp.anchors[TamaEditData.ANCHORS[i]] = intArrayOf(x, y)
            else TamaEditData.ANCHORS.forEach { n -> sp.anchors[n]?.let { p -> if (p[0] == x && p[1] == y) sp.anchors.remove(n) } }
            changed()
        }
    }

    // ---------------------------------------------------------------- selection

    private fun showSelection() {
        val active = selection != null && tool == SELECT
        canvas?.selection = selection
        canvas?.floating = floating
        canvas?.floatX = floatX
        canvas?.floatY = floatY
        canvas?.invalidate()
        if (active == (selectionBar != null)) return
        val bottomBox = normalPanel?.parent as? FrameLayout ?: return
        if (active) {
            val c = requireContext()
            val ink = c.getColorFromAttr(R.attr.primaryColor)
            val bar = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setPadding(8.dpToPx(), 4.dpToPx(), 8.dpToPx(), 0)
            }
            val items = listOf(
                Triple(TamaEditorIcons.COPY, R.string.tama_ed_copy) { copySelection() },
                Triple(TamaEditorIcons.PASTE, R.string.tama_ed_paste) { pasteSelection() },
                Triple(TamaEditorIcons.FLIP_H, R.string.tama_ed_flip_h) { flipSelection(true) },
                Triple(TamaEditorIcons.FLIP_V, R.string.tama_ed_flip_v) { flipSelection(false) },
                Triple(TamaEditorIcons.CLEAR, R.string.tama_ed_clear) { clearSelection() },
                Triple(TamaEditorIcons.DONE, R.string.tama_ed_done) { commitSelection() },
            )
            for (r in 0 until 2) {
                val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
                for (k in 0 until 3) {
                    val (icon, label, run) = items[r * 3 + k]
                    row.addView(toolButton(c, icon, getString(label), ink, false) { run() }, LinearLayout.LayoutParams(0, 60.dpToPx(), 1f))
                }
                bar.addView(row)
            }
            selectionBar = bar
            normalPanel?.visibility = View.INVISIBLE
            bottomBox.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else {
            bottomBox.removeView(selectionBar)
            selectionBar = null
            normalPanel?.visibility = View.VISIBLE
        }
    }

    private fun copySelection() {
        val s = current ?: return
        val sel = selection ?: return
        clipboard = floating?.map { it.copyOf() }?.toTypedArray() ?: s.cut(layer, sel, clear = false)
    }

    private fun pasteSelection() {
        val clip = clipboard ?: return
        commitSelection(keepTool = true)
        checkpoint()
        floating = clip.map { it.copyOf() }.toTypedArray()
        floatX = selection?.x ?: 0
        floatY = selection?.y ?: 0
        selection = Box(floatX, floatY, clip.firstOrNull()?.size ?: 1, clip.size)
        tool = SELECT
        showSelection()
    }

    private fun flipSelection(horizontal: Boolean) {
        val s = current ?: return
        val sel = selection ?: return
        checkpoint()
        val f = floating
        if (f != null) {
            floating = if (horizontal) f.map { it.reversedArray() }.toTypedArray() else f.reversedArray()
        } else s.flip(horizontal, sel, layer)
        changed()
    }

    private fun clearSelection() {
        val s = current ?: return
        val sel = selection ?: return
        checkpoint()
        if (floating != null) floating = null else s.cut(layer, sel, clear = true)
        selection = null
        trim()
        changed()
    }

    /** Drops what is floating where it is and ends the selection */
    private fun commitSelection(keepTool: Boolean = false) {
        val s = current
        val f = floating
        if (s != null && f != null) {
            val w = s.width
            val h = s.height
            val shift = s.paste(layer, floatX, floatY, f)
            if (shift[0] != 0 || shift[1] != 0 || w != s.width || h != s.height) canvas?.shifted(w, h, shift[0], shift[1])
            floating = null
            trim()
            changed()
        }
        floating = null
        selection = null
        if (!keepTool) showSelection()
    }

    // ---------------------------------------------------------------- Frames

    private fun framesPage(c: Context): View {
        val ink = c.getColorFromAttr(R.attr.primaryColor)
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val strip = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(16.dpToPx(), 6.dpToPx(), 16.dpToPx(), 6.dpToPx()) }
        frameNames.forEachIndexed { i, n ->
            val s = sprites[n] ?: return@forEachIndexed
            val ms = clip?.frames?.getOrNull(i)?.ms
            strip.addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                alpha = if (i == frame) 1f else 0.55f
                setPadding(4.dpToPx(), 2.dpToPx(), 4.dpToPx(), 2.dpToPx())
                addView(View(c).apply { background = TamaEditor.drawable(c, s) }, LinearLayout.LayoutParams(40.dpToPx(), 40.dpToPx()))
                addView(TextView(c, null, 0, R.style.TextSmall).apply {
                    text = ms?.let { frameMs(it) } ?: ""
                    textSize = 11f; setTextColor(ink)
                })
                setOnClickListener { selectFrame(i) }
                setOnLongClickListener { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); frameMenu(i); true }
                setOnTouchListener { v, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true); false }
            })
        }
        strip.addView(iconButton(c, TamaEditorIcons.NEW, ink, "+", 48) { addFrame() })
        list.addView(HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
            setOnTouchListener { v, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true); false }
        })
        val cl = clip
        val f = cl?.frames?.getOrNull(frame)
        if (cl != null && f != null) {
            list.addView(row(c, getString(R.string.tama_ed_duration), TamaEditorIcons.DURATION, "${f.ms} ms") {
                TamaEditorSheets.askNumber(c, getString(R.string.tama_ed_duration_ms), f.ms, 1, MAX_FRAME_MS, "frame $frame") { v -> checkpoint(); f.ms = v; changed() }
            })
            list.addView(row(c, getString(R.string.tama_ed_loop), TamaEditorIcons.LOOP, getString(if (cl.loops) R.string.tama_ed_loop else R.string.tama_ed_once)) {
                checkpoint(); cl.mode = if (cl.loops) "once" else "loop"; changed()
            })
        }
        list.addView(row(c, getString(R.string.tama_ed_onion_skin), TamaEditorIcons.ONION_SKIN, getString(if (onion) R.string.tama_ed_on else R.string.tama_ed_off)) {
            onion = !onion; refresh()
        })
        if (cl != null) {
            val actions = listOf("", "idle", "eat", "sleep")
            val labels = listOf(R.string.tama_ed_none, R.string.tama_ed_idle, R.string.tama_ed_eat, R.string.tama_ed_sleep).map { getString(it) }
            val now = actions.indexOf(cl.label).coerceAtLeast(0)
            list.addView(row(c, getString(R.string.tama_ed_action), TamaEditorIcons.ACTION, labels[now]) {
                TamaEditorSheets.options(c, getString(R.string.tama_ed_action), labels, now) { i ->
                    checkpoint()
                    if (i == 0) cl.extra.remove("label") else cl.extra.put("label", actions[i])
                    changed()
                }
            })
        }
        val tags = if (cl != null) cl.tags else current?.tags.orEmpty()
        list.addView(row(c, getString(R.string.tama_ed_tags), TamaEditorIcons.TAGS, tagsHint(tags)) {
            TamaEditorSheets.askText(c, getString(R.string.tama_ed_tags), tags.joinToString(", "), getString(R.string.tama_ed_tags_hint), getString(R.string.tama_ed_save)) { text ->
                val parsed = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                checkpoint()
                if (cl != null) cl.extra.put("tags", JSONArray(parsed)) else current?.tags = parsed.toMutableList()
                changed()
            }
        })
        return ScrollView(c).apply { addView(list); isVerticalScrollBarEnabled = false }
    }

    private fun frameMs(ms: Int) = if (ms < 1000) "$ms ms" else String.format(java.util.Locale.US, "%.1fs", ms / 1000.0)

    private fun tagsHint(tags: List<String>): String = when {
        tags.isEmpty() -> getString(R.string.tama_ed_none)
        tags.size <= 2 -> tags.joinToString(", ")
        else -> "${tags.first()} +${tags.size - 1}"
    }

    private fun row(c: Context, label: String, icon: String, value: String?, onTap: () -> Unit): View =
        StatListFragment.statRow(c, label, icon, c.getColorFromAttr(R.attr.primaryColor), value, onTap = onTap)

    private fun selectFrame(i: Int) {
        commitSelection()
        frame = i.coerceIn(0, frameNames.size - 1)
        layer = layer.coerceIn(0, (current?.layers?.size ?: 1) - 1)
        refresh()
    }

    /** A new frame after this one, a copy of it; a plain sprite becomes an animation */
    private fun addFrame() {
        val c = requireContext()
        commitSelection()
        checkpoint()
        var cl = clip
        if (cl == null) {
            // The sprite becomes the first frame of a new clip of the same name
            var clipName = name
            var k = 2
            while (TamaEdits.exists(c, Kind.CLIP, clipName)) clipName = "${name}_${k++}"
            cl = Clip(mutableListOf(Frame(name, 200)), "loop")
            clip = cl
            name = clipName
        }
        val base = current ?: Sprite.blank()
        val newName = freeSpriteName(c, name)
        sprites[newName] = base.copy().apply { extra.remove("uid") }
        cl.frames.add(frame + 1, Frame(newName, cl.frames.getOrNull(frame)?.ms ?: 200))
        frame++
        changed()
    }

    private fun freeSpriteName(c: Context, base: String): String {
        var n = (clip?.frames?.size ?: 1) + 1
        while (true) {
            val candidate = "$base.$n"
            if (candidate !in sprites && !TamaEdits.exists(c, Kind.SPRITE, candidate)) return candidate
            n++
        }
    }

    private fun frameMenu(i: Int) {
        val c = requireContext()
        val cl = clip
        val shared = cl != null && cl.frames.count { it.sprite == cl.frames[i].sprite } > 1
        val items = ArrayList<Pair<String, () -> Unit>>()
        items += getString(R.string.tama_ed_duplicate) to { frame = i; addFrame() }
        if (cl != null && cl.frames.size > 1) {
            if (shared) items += getString(R.string.tama_ed_make_independent) to {
                checkpoint()
                val newName = freeSpriteName(c, name)
                sprites[newName] = (sprites[cl.frames[i].sprite] ?: Sprite.blank()).copy().apply { extra.remove("uid") }
                cl.frames[i].sprite = newName
                changed()
            } else items += getString(R.string.tama_ed_share_art) to {
                // Shows the frame before's art (the next one's for the first frame)
                checkpoint()
                val other = if (i > 0) i - 1 else i + 1
                cl.frames[i].sprite = cl.frames[other].sprite
                changed()
            }
            items += getString(R.string.tama_ed_delete) to { deleteFrame(i) }
        }
        TamaEditorSheets.menu(c, getString(R.string.tama_ed_frame_n, i + 1), items.map { it.first }) { k -> items[k].second() }
    }

    /** One frame left: a clip made here becomes a plain sprite again */
    private fun deleteFrame(i: Int) {
        val c = requireContext()
        val cl = clip ?: return
        if (cl.frames.size <= 1) return
        checkpoint()
        cl.frames.removeAt(i)
        frame = frame.coerceIn(0, cl.frames.size - 1)
        if (cl.frames.size == 1 && !TamaEdits.isBuiltin(c, Kind.CLIP, name)) {
            val only = cl.frames.first().sprite
            if (TamaEdits.exists(c, Kind.CLIP, name)) TamaEdits.delete(c, Kind.CLIP, name, null)
            clip = null
            name = only
            savedClip = null
            frame = 0
        }
        sprites.keys.retainAll(frameNames.toSet())
        changed()
    }

    // ---------------------------------------------------------------- Layers

    private val layerHold = HoldList<Int>(onReorder = { order -> reorderLayers(order) })
    private var soloLayer: Int? = null

    private fun layersPage(c: Context): View {
        val ink = c.getColorFromAttr(R.attr.primaryColor)
        val s = current ?: return View(c)
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(c).apply { addView(list); isVerticalScrollBarEnabled = false }
        layerHold.attach(list, scroll)
        for (i in s.layers.indices.reversed()) {
            val l = s.layers[i]
            val r = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(24.dpToPx(), 8.dpToPx(), 12.dpToPx(), 8.dpToPx())
                alpha = if (i == layer) 1f else 0.6f
                addView(View(c).apply { background = TamaEditor.drawable(c, layerSprite(s, i)) }, LinearLayout.LayoutParams(32.dpToPx(), 32.dpToPx()).apply { marginEnd = 14.dpToPx() })
                addView(TextView(c, null, 0, R.style.TextLarge).apply {
                    text = l.name; textSize = Style.TEXT_TITLE; setTextColor(ink); isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
                    if (i == layer) setTypeface(typeface, android.graphics.Typeface.BOLD)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(eye(c, ink, i, l.visible), LinearLayout.LayoutParams(44.dpToPx(), 44.dpToPx()))
            }
            list.addView(r)
            val actions = ArrayList<HoldList.Action>()
            actions += HoldList.Action(getString(R.string.tama_ed_rename)) { renameLayer(i) }
            if (s.layers.size > 1) actions += HoldList.Action(getString(R.string.tama_ed_delete)) { deleteLayer(i) }
            layerHold.item(r, i, label = l.name, selectable = false, actions = actions, onTap = { layer = i; refresh() })
        }
        list.addView(row(c, getString(R.string.tama_ed_layer), TamaEditorIcons.ADD_LAYER, null) { addLayer() }.apply { alpha = 0.6f })
        return scroll
    }

    private fun layerSprite(s: Sprite, i: Int): Sprite =
        Sprite(s.width, s.height, mutableListOf(s.layers[i].copy().apply { visible = true }), LinkedHashMap(), ArrayList())

    /** The eye: tap shows or hides the layer; holding it shows that layer alone while held */
    private fun eye(c: Context, ink: Int, i: Int, visible: Boolean): View = FrameLayout(c).apply {
        addView(View(c).apply { background = StatIcons.drawable(if (visible) TamaEditorIcons.EYE else TamaEditorIcons.EYE_HIDDEN, ink, 20.dpToPx()) },
            FrameLayout.LayoutParams(20.dpToPx(), 20.dpToPx(), Gravity.CENTER))
        contentDescription = getString(R.string.tama_ed_layer)
        var held = false
        val hold = Runnable { held = true; soloLayer = i; canvas?.solo = i; canvas?.invalidate(); performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.parent?.requestDisallowInterceptTouchEvent(true); held = false; v.postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout().toLong()) }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(hold)
                    if (held) { soloLayer = null; canvas?.solo = null; canvas?.invalidate() }
                    else { val s = current; if (s != null) { checkpoint(); s.layers[i].visible = !s.layers[i].visible; changed() } }
                }
                MotionEvent.ACTION_CANCEL -> { v.removeCallbacks(hold); if (held) { soloLayer = null; canvas?.solo = null; canvas?.invalidate() } }
            }
            true
        }
    }

    private fun addLayer() {
        val s = current ?: return
        checkpoint()
        s.layers.add(TamaEditData.Layer(getString(R.string.tama_ed_layer_n, s.layers.size + 1), true,
            Array(s.height) { CharArray(s.width) { TamaEditData.CLEAR } }))
        layer = s.layers.size - 1
        changed()
    }

    private fun renameLayer(i: Int) {
        val s = current ?: return
        val c = requireContext()
        TamaEditorSheets.askText(c, getString(R.string.tama_ed_rename_layer), s.layers[i].name, getString(R.string.tama_ed_name), getString(R.string.tama_ed_save),
            check = { if (it.isBlank()) "" else null }) { n -> checkpoint(); s.layers[i].name = n; changed() }
    }

    private fun deleteLayer(i: Int) {
        val s = current ?: return
        if (s.layers.size <= 1) return
        TamaEditorSheets.confirm(requireContext(), getString(R.string.tama_ed_delete_layer), getString(R.string.tama_ed_delete)) {
            checkpoint()
            s.layers.removeAt(i)
            layer = layer.coerceIn(0, s.layers.size - 1)
            trim()
            changed()
        }
    }

    /** [order]: layer indices top first, as dropped */
    private fun reorderLayers(order: List<Int>) {
        val s = current ?: return
        if (order.size != s.layers.size) return
        checkpoint()
        val activeLayer = s.layers[layer]
        val newOrder = order.reversed().map { s.layers[it] }
        s.layers.clear()
        s.layers.addAll(newOrder)
        layer = s.layers.indexOf(activeLayer).coerceAtLeast(0)
        changed()
    }

    // ---------------------------------------------------------------- settings

    private fun settings() {
        val c = requireContext()
        val rows = listOf(
            Triple(R.string.tama_ed_quick_colour, "quick", listOf(R.string.tama_ed_off, R.string.tama_ed_tap_toggles, R.string.tama_ed_hold_eyedropper)),
            Triple(R.string.tama_ed_grid_lines, "grid", listOf(R.string.tama_ed_auto, R.string.tama_ed_always, R.string.tama_ed_never)),
            Triple(R.string.tama_ed_onion_skin, "onion", listOf(R.string.tama_ed_prev, R.string.tama_ed_prev_next)),
            Triple(R.string.tama_ed_inset, "inset", listOf(R.string.tama_ed_top_right, R.string.tama_ed_top_left, R.string.tama_ed_bottom_left,
                R.string.tama_ed_bottom_right, R.string.tama_ed_off)),
        )
        val defaults = mapOf("quick" to 0, "grid" to 0, "onion" to 1, "inset" to 0)
        val labels = rows.map { (title, key, options) -> "${getString(title)}: ${getString(options[prefs.getInt(key, defaults.getValue(key))])}" }
        Sheet(c).setTitle(getString(R.string.tama_ed_settings)).setMascot(Mascot.SETTINGS)
            .setItems(labels.toTypedArray()) { d, which ->
                d.dismiss()
                val (title, key, options) = rows[which]
                TamaEditorSheets.options(c, getString(title), options.map { getString(it) }, prefs.getInt(key, defaults.getValue(key))) { i ->
                    prefs.edit().putInt(key, i).apply()
                    refresh()
                }
            }.show()
    }

    // ---------------------------------------------------------------- undo and saving

    private fun snapshot() = Snapshot(clip?.toJson()?.toString(), name, sprites.mapValues { it.value.toJson().toString() }, frame, layer)

    private fun restore(s: Snapshot) {
        clip = s.clip?.let { Clip.fromJson(JSONObject(it)) }
        name = s.name
        sprites.clear()
        for ((k, v) in s.sprites) sprites[k] = Sprite.fromJson(JSONObject(v))
        frame = s.frame.coerceIn(0, frameNames.size - 1)
        layer = s.layer.coerceIn(0, (current?.layers?.size ?: 1) - 1)
    }

    private fun differs(before: Snapshot) = before.sprites != sprites.mapValues { it.value.toJson().toString() } || before.clip != clip?.toJson()?.toString()

    /** Before a change */
    private fun checkpoint() = push(snapshot())

    private fun push(s: Snapshot) {
        undos.addLast(s)
        while (undos.size > UNDO_STEPS) undos.removeFirst()
        redos.clear()
    }

    private fun undo() {
        val s = undos.removeLastOrNull() ?: return
        commitSelectionSilently()
        redos.addLast(snapshot())
        restore(s)
        canvas?.resetView()
        changed(keepRedo = true)
    }

    private fun redo() {
        val s = redos.removeLastOrNull() ?: return
        commitSelectionSilently()
        undos.addLast(snapshot())
        restore(s)
        canvas?.resetView()
        changed(keepRedo = true)
    }

    private fun commitSelectionSilently() {
        floating = null
        selection = null
        showSelection()
    }

    /** After any change: redraw and save soon */
    private fun changed(@Suppress("UNUSED_PARAMETER") keepRedo: Boolean = false) {
        refresh()
        main.removeCallbacks(saveNow)
        main.postDelayed(saveNow, SAVE_DELAY_MS)
    }

    /** Saves the sprites and the clip that changed ([TamaEdits], which shows them on the pet) */
    private fun save() {
        val c = context ?: return
        for ((n, s) in sprites) {
            val text = s.toJson().toString()
            if (saved[n] == text) continue
            TamaEdits.saveSprite(c, n, s)
            saved[n] = text
        }
        val cl = clip ?: return
        val text = cl.toJson().toString()
        if (text == savedClip) return
        TamaEdits.saveClip(c, name, cl)
        savedClip = text
    }

    // ---------------------------------------------------------------- drawing it all

    private fun refresh() {
        val c = context ?: return
        val s = current
        titleView?.text = name
        undoView?.alpha = if (undos.isEmpty()) 0.3f else 1f
        redoView?.alpha = if (redos.isEmpty()) 0.3f else 1f
        canvas?.let { cv ->
            cv.sprite = s
            cv.activeLayer = layer
            cv.gridMode = gridLines
            val names = frameNames
            val many = names.size > 1 && onion
            cv.onionBefore = if (many) sprites[names[(frame - 1 + names.size) % names.size]]?.takeIf { frame > 0 || clip?.loops == true } else null
            cv.onionAfter = if (many && onionNext) sprites[names[(frame + 1) % names.size]]?.takeIf { frame < names.size - 1 || clip?.loops == true } else null
            cv.selection = selection
            cv.floating = floating
            cv.invalidate()
        }
        inset?.let { iv ->
            val corner = insetCorner
            iv.visibility = if (corner == 4) View.GONE else View.VISIBLE
            (iv.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.gravity = when (corner) { 1 -> Gravity.TOP or Gravity.START; 2 -> Gravity.BOTTOM or Gravity.START; 3 -> Gravity.BOTTOM or Gravity.END; else -> Gravity.TOP or Gravity.END }
                lp.setMargins(8.dpToPx(), 8.dpToPx(), 8.dpToPx(), 8.dpToPx())
                iv.layoutParams = lp
            }
            iv.frames = clip?.frames?.mapNotNull { f -> sprites[f.sprite]?.let { it to f.ms } } ?: listOfNotNull(s?.let { it to 1000 })
        }
        for (i in 0 until 3) drawPage(i)
        highlightTab(pager?.currentItem ?: 0)
        showSelection()
        if (s == null) titleView?.text = c.getString(R.string.tama_ed_sprites)
    }
}

