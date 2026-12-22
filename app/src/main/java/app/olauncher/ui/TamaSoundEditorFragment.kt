package app.olauncher.ui

import android.content.Context
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.tama.TamaEditData
import app.olauncher.tama.TamaEditData.Effect
import app.olauncher.tama.TamaEditData.Pitch
import app.olauncher.tama.TamaEditData.Segment
import app.olauncher.tama.TamaEditData.Sound
import app.olauncher.tama.TamaEditorAudio
import app.olauncher.tama.TamaEdits
import app.olauncher.tama.TamaEdits.Kind
import org.json.JSONObject

/**
 * Tama › Editor › a sound: a piano roll ([TamaPianoRoll]) of the eight Tamagotchi pitches (Keys: every
 * semitone). Header: the name, ▶ and loop, with the note count and length under it. Toolbar: Draw, Erase,
 * Select, ↶, ↷, Keys, ⋯. Tap a note for its effect. The same limits as `sounds.json` (1–64 notes, rests
 * count; 1–5000 ms a note). Saved about half a second after each change; 64 undo steps a visit.
 */
class TamaSoundEditorFragment : Fragment(), TamaPianoRoll.Listener {

    companion object {
        private const val NAME = "tamaSoundName"
        private const val UNDO_STEPS = 64
        private const val SAVE_DELAY_MS = 500L
        private val SNAPS = listOf(5, 10, 20, 25, 50, 100)
        private const val DRAW = 0
        private const val ERASE = 1
        private const val SELECT = 2

        fun route(name: String) = NavRoute(R.id.tamaSoundEditorFragment, bundleOf(NAME to name), name)
    }

    private var name = ""
    private var sound = Sound(mutableListOf())
    private var savedText = ""
    private val undos = ArrayDeque<String>()
    private val redos = ArrayDeque<String>()
    private var tool = DRAW
    private var loop = false
    private var selected = emptySet<Int>()
    /** A drag in progress starts from this (so the drag can be redone from it at each move) */
    private var dragBase: List<Segment>? = null

    private val prefs get() = requireContext().getSharedPreferences("tama_editor", Context.MODE_PRIVATE)
    private var snap: Int
        get() = prefs.getInt("snap", 10)
        set(v) = prefs.edit().putInt("snap", v).apply()
    private var newSteps: Int
        get() = prefs.getInt("newSteps", 4)
        set(v) = prefs.edit().putInt("newSteps", v).apply()

    private var roll: TamaPianoRoll? = null
    private var titleView: TextView? = null
    private var subView: TextView? = null
    private var playView: View? = null
    private var loopView: View? = null
    private var toolbar: LinearLayout? = null
    private val main = Handler(Looper.getMainLooper())
    private val saveNow = Runnable { save() }
    private val playheadTick = object : Runnable {
        override fun run() {
            val p = TamaEditorAudio.positionMs()
            roll?.playhead = p
            if (p >= 0 && TamaEditorAudio.playing) main.postDelayed(this, 16) else { roll?.playhead = -1; drawHeader() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        name = requireArguments().getString(NAME).orEmpty()
        sound = TamaEdits.sound(requireContext(), name) ?: Sound.fromJson(TamaEditor.newSoundJson())
        savedText = sound.toJson().toString()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val c = requireContext()
        val ink = c.getColorFromAttr(R.attr.primaryColor)
        val column = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
        }
        // Header: name, ▶ and loop; count and length under it
        val head = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 36.dpToPx(), 12.dpToPx(), 0)
            addView(TextView(c, null, 0, R.style.TextLarge).apply {
                textSize = Style.TEXT_LARGE; setTextColor(ink); isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
                titleView = this
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(button(c, TamaEditorIcons.PLAY, ink, getString(R.string.tama_ed_play)) { togglePlay() }.also { playView = it })
            addView(button(c, TamaEditorIcons.LOOP, ink, getString(R.string.tama_ed_loop)) { loop = !loop; drawHeader() }.also { loopView = it })
        }
        column.addView(head)
        column.addView(TextView(c, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY; setTextColor(ink); alpha = 0.6f
            setPadding(24.dpToPx(), 0, 24.dpToPx(), 8.dpToPx())
            subView = this
        })
        column.addView(LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; toolbar = this; setPadding(8.dpToPx(), 0, 8.dpToPx(), 4.dpToPx()) })
        val r = TamaPianoRoll(c, ink, TamaColorsAccent.of(c)).also { roll = it; it.listener = this }
        column.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = 24.dpToPx() })
        return PullDismissLayout(c).apply {
            addView(column)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            pullUpTo(this@TamaSoundEditorFragment) { DataLists.route(c, TamaEditor.SOURCE, "sounds") }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        refresh()
        roll?.post { roll?.fit() }
    }

    override fun onPause() {
        TamaEditorAudio.stop()
        main.removeCallbacks(saveNow)
        save()
        super.onPause()
    }

    override fun onDestroyView() {
        main.removeCallbacksAndMessages(null)
        roll = null; titleView = null; subView = null; playView = null; loopView = null; toolbar = null
        super.onDestroyView()
    }

    private fun button(c: Context, icon: String, ink: Int, label: String, chosen: Boolean = false, onTap: () -> Unit): View = FrameLayout(c).apply {
        contentDescription = label
        if (chosen) background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 10f * resources.displayMetrics.density
            setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 40))
        } else {
            val ripple = android.util.TypedValue().also { c.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }.resourceId
            setBackgroundResource(ripple)
        }
        addView(View(c).apply { background = StatIcons.drawable(icon, ink, 22.dpToPx()) }, FrameLayout.LayoutParams(22.dpToPx(), 22.dpToPx(), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(44.dpToPx(), 44.dpToPx())
        setOnClickListener { onTap() }
    }

    private fun drawHeader() {
        val c = context ?: return
        titleView?.text = name
        subView?.text = c.getString(R.string.tama_ed_sound_sub, sound.notes.size, TamaEditData.lengthLabel(sound.lengthMs()))
        (playView as? FrameLayout)?.getChildAt(0)?.background =
            StatIcons.drawable(if (TamaEditorAudio.playing) TamaEditorIcons.STOP else TamaEditorIcons.PLAY, c.getColorFromAttr(R.attr.primaryColor), 22.dpToPx())
        loopView?.alpha = if (loop) 1f else 0.35f
    }

    private fun drawToolbar() {
        val c = context ?: return
        val bar = toolbar ?: return
        val ink = c.getColorFromAttr(R.attr.primaryColor)
        bar.removeAllViews()
        fun add(v: View) = bar.addView(v, LinearLayout.LayoutParams(0, 44.dpToPx(), 1f))
        add(button(c, TamaEditorIcons.PENCIL, ink, getString(R.string.tama_ed_draw), tool == DRAW) { setTool(DRAW) })
        add(button(c, TamaEditorIcons.ERASE, ink, getString(R.string.tama_ed_erase), tool == ERASE) { setTool(ERASE) })
        add(button(c, TamaEditorIcons.SELECT, ink, getString(R.string.tama_ed_select), tool == SELECT) { setTool(SELECT) })
        add(button(c, TamaEditorIcons.UNDO, ink, getString(R.string.tama_ed_undo)) { undo() }.apply { alpha = if (undos.isEmpty()) 0.3f else 1f })
        add(button(c, TamaEditorIcons.REDO, ink, getString(R.string.tama_ed_redo)) { redo() }.apply { alpha = if (redos.isEmpty()) 0.3f else 1f })
        add(button(c, TamaEditorIcons.KEYS, ink, getString(R.string.tama_ed_keys), roll?.keys == true) { roll?.let { it.keys = !it.keys }; drawToolbar() })
        add(button(c, TamaEditorIcons.MORE, ink, getString(R.string.tama_ed_more)) { more() })
    }

    private fun setTool(t: Int) {
        tool = t
        roll?.erasing = t == ERASE
        if (t != SELECT) { selected = emptySet(); roll?.selected = selected }
        drawToolbar()
    }

    private fun refresh() {
        val r = roll ?: return
        r.segments = sound.segments()
        r.lengthMs = sound.lengthMs()
        r.selected = selected
        drawHeader()
        drawToolbar()
    }

    // ---------------------------------------------------------------- playing

    private fun togglePlay() {
        val c = context ?: return
        if (TamaEditorAudio.playing) { TamaEditorAudio.stop(); roll?.playhead = -1; drawHeader(); return }
        TamaEditorAudio.play(
            c,
            sound,
            loop,
            onStart = { if (isAdded) { drawHeader(); main.removeCallbacks(playheadTick); main.post(playheadTick) } },
            onEnd = { if (isAdded) { roll?.playhead = -1; drawHeader() } },
        )
    }

    // ---------------------------------------------------------------- notes

    private fun snapped(ms: Int) = ((ms + snap / 2) / snap) * snap

    /** Applies [segments] (false and a toast when over the note limit) */
    private fun apply(segments: List<Segment>): Boolean {
        val trial = sound.copy()
        if (!trial.setSegments(segments)) {
            context?.showToast(getString(R.string.tama_ed_too_many_notes))
            return false
        }
        sound = trial
        return true
    }

    override fun tapEmpty(ms: Int, pitch: Pitch) {
        when (tool) {
            DRAW -> {
                checkpoint()
                if (!apply(Sound.place(sound.segments(), snapped(ms).coerceAtLeast(0) / snap * snap, newSteps * snap, pitch))) undos.removeLastOrNull()
                changed()
            }
            SELECT -> { selected = emptySet(); refresh() }
        }
    }

    override fun dragEmpty(startMs: Int, endMs: Int, startPitch: Pitch, endPitch: Pitch, done: Boolean) {
        val r = roll ?: return
        when (tool) {
            DRAW -> {
                // A new note from where the finger went down, as long as the drag (at least one snap)
                val base = dragBase ?: sound.segments().also { dragBase = it; checkpoint() }
                val start = (startMs / snap) * snap
                val length = maxOf(snap, snapped(endMs) - start).coerceAtMost(TamaEditData.MAX_NOTE_MS)
                apply(Sound.place(base, start, length, startPitch))
                if (done) { dragBase = null; changed() } else refresh()
            }
            SELECT -> {
                val rows = r.rowRange(startPitch, endPitch)
                val lo = minOf(startMs, endMs)
                val hi = maxOf(startMs, endMs)
                r.box = if (done) null else RectF(lo.toFloat(), rows.first.toFloat(), hi.toFloat(), rows.last + 1f)
                selected = r.segments.indices.filter { i -> val s = r.segments[i]; s.end > lo && s.start < hi && r.rowOf(s.pitch) in rows }.toSet()
                r.selected = selected
            }
        }
    }

    override fun tapNote(index: Int) {
        when (tool) {
            SELECT -> { selected = if (index in selected) selected - index else selected + index; roll?.selected = selected }
            else -> effectSheet(index)
        }
    }

    override fun dragNote(index: Int, dMs: Int, dRows: Int, done: Boolean) {
        if (tool != DRAW && tool != SELECT) return
        val r = roll ?: return
        val base = dragBase ?: sound.segments().also { dragBase = it; checkpoint() }
        val moving = if (tool == SELECT && index in selected) selected else setOf(index)
        val shift = (dMs / snap) * snap
        val kept = base.filterIndexed { i, _ -> i !in moving }
        var out: MutableList<Segment> = kept.map { it.copy() }.toMutableList()
        for (i in moving.sorted()) {
            val s = base.getOrNull(i) ?: continue
            val pitch = if (dRows == 0) s.pitch else r.pitchOfRow(r.rowOf(s.pitch) + dRows)
            out = Sound.place(out, (s.start + shift).coerceAtLeast(0), s.length, pitch, s.effect?.copy())
        }
        apply(out)
        if (done) { dragBase = null; changed() } else refresh()
    }

    override fun erase(index: Int) {
        val segs = sound.segments()
        if (index !in segs.indices || segs.size <= 1) return
        checkpoint()
        segs.removeAt(index)
        apply(segs)
        changed()
    }

    // ---------------------------------------------------------------- a note's effect

    private fun effectSheet(index: Int) {
        val c = requireContext()
        val ink = c.getColorFromAttr(R.attr.primaryColor)
        val seg = sound.segments().getOrNull(index) ?: return
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val kinds = TamaEditData.EFFECTS
        val kindLabels = listOf(R.string.tama_ed_effect_none, R.string.tama_ed_effect_slide, R.string.tama_ed_effect_vibrato, R.string.tama_ed_effect_arpeggio,
            R.string.tama_ed_effect_repeat, R.string.tama_ed_effect_noise).map { getString(it) }

        fun setEffect(e: Effect?) {
            val segs = sound.segments()
            val s = segs.getOrNull(index) ?: return
            checkpoint()
            s.effect = e
            apply(segs)
            changed()
        }
        fun current(): Effect? = sound.segments().getOrNull(index)?.effect

        fun draw() {
            box.removeAllViews()
            val e = current()
            fun row(label: String, value: String, onTap: () -> Unit) =
                box.addView(StatListFragment.statRow(c, label, TamaEditorIcons.SOUNDS, ink, value, onTap = onTap))
            row(getString(R.string.tama_ed_effect), kindLabels[kinds.indexOf(e?.kind ?: "none").coerceAtLeast(0)]) {
                TamaEditorSheets.options(c, getString(R.string.tama_ed_effect), kindLabels, kinds.indexOf(e?.kind ?: "none").coerceAtLeast(0)) { i ->
                    setEffect(Effect.of(kinds[i], TamaEditData.transposed(seg.pitch, 2, true)))
                    draw()
                }
            }
            if (e == null) return
            fun number(key: String, label: String, format: (Int) -> String) {
                val s = TamaEditData.SETTINGS.getValue(e.kind).first { it.key == key }
                row(label, format(e.int(key))) {
                    TamaEditorSheets.askNumber(c, label, e.int(key), s.low, s.high, "effect $index $key") { v ->
                        current()?.copy()?.let { ne -> ne.values[key] = v; setEffect(ne) }
                        draw()
                    }
                }
            }
            fun choice(key: String, label: String, values: List<String>, labels: List<String>, now: String) {
                row(label, labels[values.indexOf(now).coerceAtLeast(0)]) {
                    TamaEditorSheets.options(c, label, labels, values.indexOf(now).coerceAtLeast(0)) { i ->
                        current()?.copy()?.let { ne -> ne.values[key] = values[i]; setEffect(ne) }
                        draw()
                    }
                }
            }
            when (e.kind) {
                "slide" -> {
                    val pitches = TamaEditData.PITCHES.keys.toList()
                    val end = e.slideTo
                    row(getString(R.string.tama_ed_end_pitch), TamaEditData.label(end)) {
                        TamaEditorSheets.options(c, getString(R.string.tama_ed_end_pitch), pitches, pitches.indexOf(TamaEditData.nearestPitch(end).name).coerceAtLeast(0)) { i ->
                            current()?.copy()?.let { ne -> ne.values["slide"] = pitches[i]; setEffect(ne) }
                            draw()
                        }
                    }
                    choice("curve", getString(R.string.tama_ed_curve), TamaEditData.CURVES, listOf("Even", "Slow start", "Fast start"), e.curve)
                    val trips = (0..16).map { if (it == 0) getString(R.string.tama_ed_one_way) else "$it×" }
                    row(getString(R.string.tama_ed_back_forth), trips[e.int("trips").coerceIn(0, 16)]) {
                        TamaEditorSheets.options(c, getString(R.string.tama_ed_back_forth), trips, e.int("trips").coerceIn(0, 16)) { i ->
                            current()?.copy()?.let { ne -> ne.values["trips"] = i; setEffect(ne) }
                            draw()
                        }
                    }
                }
                "vibrato" -> { number("vibrato", getString(R.string.tama_ed_depth)) { "$it cents" }; number("speed", getString(R.string.tama_ed_speed)) { "$it/s" } }
                "arpeggio" -> {
                    choice("arpeggio", getString(R.string.tama_ed_chord), TamaEditData.CHORDS,
                        listOf("Major", "Minor", "Fifth", "Fourth", "Third", "Octave", "Trill", "Half step"), e.chord)
                    number("step", getString(R.string.tama_ed_step)) { "$it ms" }
                }
                "repeat" -> { number("repeat", getString(R.string.tama_ed_count)) { "$it×" }; number("on", getString(R.string.tama_ed_sounding)) { "$it%" } }
                "noise" -> { number("noise", getString(R.string.tama_ed_spread)) { "$it st" }; number("step", getString(R.string.tama_ed_step)) { "$it ms" } }
            }
        }
        draw()
        Sheet(c).setTitle("${TamaEditData.label(seg.pitch)} · ${seg.length} ms").setView(box).setDestructive()
            .setPositiveButton(getString(R.string.tama_ed_delete)) { _, _ -> erase(index) }
            .setNegativeButton(getString(R.string.tama_ed_done), null)
            .show()
    }

    // ---------------------------------------------------------------- ⋯

    private fun more() {
        val c = requireContext()
        val chosen = selected.takeIf { it.isNotEmpty() }
        val played = TamaEdits.playedBy(c, name)
        val edited = TamaEdits.edit(c, Kind.SOUND, name)?.let { !it.created } == true
        val items = ArrayList<Pair<String, () -> Unit>>()
        fun transform(label: Int, f: (List<Segment>) -> List<Segment>) {
            items += getString(label) to {
                checkpoint()
                if (!apply(f(sound.segments()))) undos.removeLastOrNull()
                changed()
            }
        }
        val tama = roll?.keys != true
        transform(R.string.tama_ed_up) { Sound.transpose(it, 1, tama, chosen) }
        transform(R.string.tama_ed_down) { Sound.transpose(it, -1, tama, chosen) }
        transform(R.string.tama_ed_faster) { Sound.scaleTime(it, 0.5, chosen) }
        transform(R.string.tama_ed_slower) { Sound.scaleTime(it, 2.0, chosen) }
        transform(R.string.tama_ed_reverse) { Sound.reverse(it, chosen) }
        transform(R.string.tama_ed_to_tamagotchi) { Sound.toTamagotchi(it, chosen) }
        items += "${getString(R.string.tama_ed_snap)}: $snap ms" to {
            TamaEditorSheets.options(c, getString(R.string.tama_ed_snap), SNAPS.map { "$it ms" }, SNAPS.indexOf(snap).coerceAtLeast(0)) { snap = SNAPS[it] }
        }
        items += "${getString(R.string.tama_ed_new_note)}: ${newSteps * snap} ms" to {
            TamaEditorSheets.options(c, getString(R.string.tama_ed_new_note), (1..16).map { "${it * snap} ms" }, newSteps - 1) { newSteps = it + 1 }
        }
        items += getString(R.string.tama_ed_new) to {
            TamaEditorSheets.askText(c, getString(R.string.tama_ed_new_sound), "", getString(R.string.tama_ed_name), getString(R.string.tama_ed_create),
                check = { n -> soundNameError(c, n) }) { n ->
                TamaEdits.create(c, Kind.SOUND, n, TamaEditor.newSoundJson())
                Nav.open(this, route(n))
            }
        }
        items += getString(R.string.tama_ed_duplicate) to {
            save()
            TamaEditorSheets.askText(c, getString(R.string.tama_ed_duplicate), TamaEditor.unique(c, Kind.SOUND, name), getString(R.string.tama_ed_name),
                getString(R.string.tama_ed_duplicate), check = { n -> soundNameError(c, n) }) { n ->
                TamaEdits.duplicate(c, Kind.SOUND, name, n)
                Nav.open(this, route(n))
            }
        }
        if (played.isEmpty()) {
            items += getString(R.string.tama_ed_rename) to {
                save()
                TamaEditorSheets.askText(c, getString(R.string.tama_ed_rename), name, getString(R.string.tama_ed_name), getString(R.string.tama_ed_save),
                    check = { n -> if (n == name) null else soundNameError(c, n) }) { n ->
                    if (TamaEdits.rename(c, Kind.SOUND, name, n)) { name = n; savedText = sound.toJson().toString(); drawHeader() }
                }
            }
            items += getString(R.string.tama_ed_delete) to {
                TamaEditor.confirmDelete(this, Kind.SOUND, name) { if (isAdded) findNavController().popBackStack() }
            }
        }
        items += getString(R.string.tama_ed_describe) to {
            TamaEditorSheets.askText(c, getString(R.string.tama_ed_description), sound.note, getString(R.string.tama_ed_note), getString(R.string.tama_ed_save),
                multiline = true) { text -> checkpoint(); sound.note = text; changed() }
        }
        if (edited) items += getString(R.string.tama_ed_revert) to {
            TamaEditor.confirmRevert(this, Kind.SOUND, name) {
                sound = TamaEdits.sound(c, name) ?: sound
                savedText = sound.toJson().toString()
                undos.clear(); redos.clear()
                refresh()
            }
        }
        items += "${getString(R.string.tama_ed_played_by)}: ${played.joinToString(", ").ifEmpty { getString(R.string.tama_ed_unused) }}" to {}
        TamaEditorSheets.menu(c, name, items.map { it.first }) { i -> items[i].second() }
    }

    private fun soundNameError(c: Context, n: String): String? = when {
        !TamaEditData.validSoundName(n) -> getString(R.string.tama_ed_sound_name_invalid)
        TamaEdits.exists(c, Kind.SOUND, n) -> getString(R.string.tama_ed_name_taken)
        else -> null
    }

    // ---------------------------------------------------------------- undo and saving

    private fun checkpoint() {
        undos.addLast(sound.toJson().toString())
        while (undos.size > UNDO_STEPS) undos.removeFirst()
        redos.clear()
    }

    private fun undo() {
        val s = undos.removeLastOrNull() ?: return
        redos.addLast(sound.toJson().toString())
        sound = Sound.fromJson(JSONObject(s))
        selected = emptySet()
        changed()
    }

    private fun redo() {
        val s = redos.removeLastOrNull() ?: return
        undos.addLast(sound.toJson().toString())
        sound = Sound.fromJson(JSONObject(s))
        selected = emptySet()
        changed()
    }

    private fun changed() {
        refresh()
        main.removeCallbacks(saveNow)
        main.postDelayed(saveNow, SAVE_DELAY_MS)
    }

    private fun save() {
        val c = context ?: return
        val text = sound.toJson().toString()
        if (text == savedText) return
        TamaEdits.saveSound(c, name, sound)
        savedText = text
    }
}

/** The accent for selected notes and the playhead: the theme's accent colour */
internal object TamaColorsAccent {
    fun of(c: Context): Int = runCatching { c.getColorFromAttr(R.attr.primaryColor) }.getOrDefault(0xFFFFFFFF.toInt()).let {
        androidx.core.graphics.ColorUtils.blendARGB(it, app.olauncher.tama.TamaColors.OLIVE, 0.6f)
    }
}
