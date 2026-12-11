package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.graphics.ColorUtils
import app.olauncher.tama.TamaEditData
import app.olauncher.tama.TamaEditData.Pitch
import app.olauncher.tama.TamaEditData.Segment
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The sound editor's piano roll: time runs right, pitch up. Rows are the eight Tamagotchi pitches (P0 at
 * the top), or every semitone in [keys] mode. One finger uses the tool; two fingers pinch time and pan.
 * Reports what happens ([listener]); the editor changes the sound and sets [segments].
 */
@SuppressLint("ViewConstructor")
internal class TamaPianoRoll(context: Context, private val ink: Int, private val accent: Int) : View(context) {

    interface Listener {
        /** A tap on empty space: ([ms], row's pitch) */
        fun tapEmpty(ms: Int, pitch: Pitch)
        /** A drag from empty space (Draw: the new note's end; Select: the box) */
        fun dragEmpty(startMs: Int, endMs: Int, startPitch: Pitch, endPitch: Pitch, done: Boolean)
        fun tapNote(index: Int)
        /** A note dragged by [dMs] and [dRows] */
        fun dragNote(index: Int, dMs: Int, dRows: Int, done: Boolean)
        /** Erase: the finger passed over these notes */
        fun erase(index: Int)
    }

    var listener: Listener? = null
    var segments: List<Segment> = emptyList()
        set(value) { field = value; invalidate() }
    var selected: Set<Int> = emptySet()
        set(value) { field = value; invalidate() }
    var keys = false
        set(value) { field = value; scrollRows = -1f; invalidate() }
    /** The box being dragged out (Select), in ms and rows */
    var box: RectF? = null
        set(value) { field = value; invalidate() }
    /** Where the sound playing is (ms), or -1 */
    var playhead = -1
        set(value) { field = value; invalidate() }
    var lengthMs = 0

    private val density = resources.displayMetrics.density
    private val labelWidth = 36 * density
    private var msPerPx = 2f
    private var scrollMs = 0f
    /** Keys mode: the top row shown (row index from the top) */
    private var scrollRows = -1f

    private val tamaRows: List<Pitch> = TamaEditData.PITCHES.keys.map { Pitch.named(it) }
    private val lowMidi = 60
    private val highMidi = 108 // C4 .. C8
    private val keyRows: List<Pitch> = (highMidi downTo lowMidi).map { Pitch(null, TamaEditData.midiHz(it.toDouble()).roundToInt()) }
    private val rows get() = if (keys) keyRows else tamaRows
    private val rowHeight get() = if (keys) 22 * density else (height / tamaRows.size.toFloat())

    private val fill = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10 * density }
    private val rect = RectF()

    fun fit() {
        val span = maxOf(lengthMs, 400) * 1.25f
        msPerPx = (span / (width - labelWidth).coerceAtLeast(1f)).coerceIn(0.2f, 40f)
        scrollMs = 0f
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    /** The row a note sits in: its pitch's nearest row */
    fun rowOf(p: Pitch): Int {
        if (!keys) {
            val near = TamaEditData.nearestPitch(p).name
            return tamaRows.indexOfFirst { it.name == near }.coerceAtLeast(0)
        }
        val m = TamaEditData.hzMidi((p.name?.let { TamaEditData.PITCHES[it] } ?: p.hz).toDouble()).roundToInt()
        return (highMidi - m).coerceIn(0, keyRows.size - 1)
    }

    fun pitchOfRow(r: Int): Pitch = rows[r.coerceIn(0, rows.size - 1)]

    private fun topRow(): Float {
        if (!keys) return 0f
        if (scrollRows < 0) {
            // Start with the notes in view (else the Tamagotchi pitches' range)
            val notes = segments.map { rowOf(it.pitch) }
            val mid = if (notes.isEmpty()) rowOf(Pitch.named("P4")) else (notes.min() + notes.max()) / 2
            scrollRows = (mid - height / rowHeight / 2f).coerceIn(0f, maxOf(0f, keyRows.size - height / rowHeight))
        }
        return scrollRows
    }

    private fun xOf(ms: Float) = labelWidth + (ms - scrollMs) / msPerPx
    private fun yOf(row: Float) = (row - topRow()) * rowHeight
    private fun msAt(x: Float) = ((x - labelWidth) * msPerPx + scrollMs).roundToInt().coerceAtLeast(0)
    private fun rowAt(y: Float) = (y / rowHeight + topRow()).toInt().coerceIn(0, rows.size - 1)

    private fun noteAt(x: Float, y: Float): Int? {
        val ms = msAt(x)
        val r = rowAt(y)
        return segments.indices.lastOrNull { i -> val s = segments[i]; ms in s.start until s.end && rowOf(s.pitch) == r }
    }

    override fun onDraw(canvas: Canvas) {
        val rh = rowHeight
        val top = topRow()
        // Rows: black keys a shade darker in Keys mode
        for (r in rows.indices) {
            val y = yOf(r.toFloat())
            if (y + rh < 0 || y > height) continue
            val black = keys && TamaEditData.blackKey(highMidi - r)
            fill.color = ColorUtils.setAlphaComponent(ink, if (black) 26 else if (r % 2 == 0) 14 else 6)
            canvas.drawRect(0f, y, width.toFloat(), y + rh, fill)
            text.color = ColorUtils.setAlphaComponent(ink, 170)
            val label = if (keys) { val m = highMidi - r; if (m % 12 == 0 || rh >= 20 * density) TamaEditData.midiName(m) else "" } else rows[r].name.orEmpty()
            canvas.drawText(label, 4 * density, y + rh / 2 + text.textSize / 3, text)
        }
        // Beats: a line every 100 ms (every 500 ms bolder)
        val step = if (msPerPx > 6) 500 else 100
        var t = (scrollMs / step).toInt() * step
        while (xOf(t.toFloat()) < width) {
            val x = xOf(t.toFloat())
            if (x >= labelWidth) {
                fill.color = ColorUtils.setAlphaComponent(ink, if (t % 500 == 0) 50 else 22)
                canvas.drawRect(x, 0f, x + 1, height.toFloat(), fill)
            }
            t += step
        }
        // The end of the sound
        if (lengthMs > 0) {
            val x = xOf(lengthMs.toFloat())
            fill.color = ColorUtils.setAlphaComponent(ink, 90)
            canvas.drawRect(x, 0f, x + 2 * density, height.toFloat(), fill)
        }
        canvas.save()
        canvas.clipRect(labelWidth, 0f, width.toFloat(), height.toFloat())
        segments.forEachIndexed { i, s ->
            val r = rowOf(s.pitch).toFloat()
            rect.set(xOf(s.start.toFloat()), yOf(r) + 2 * density, xOf(s.end.toFloat()) - 1, yOf(r) + rh - 2 * density)
            fill.color = if (i in selected) accent else ink
            canvas.drawRoundRect(rect, 3 * density, 3 * density, fill)
            // An effect: a small mark at the note's start
            if (s.effect != null) {
                fill.color = ColorUtils.setAlphaComponent(if (i in selected) ink else accent, 255)
                canvas.drawRect(rect.left, rect.top, rect.left + minOf(4 * density, rect.width()), rect.bottom, fill)
            }
        }
        box?.let { b ->
            fill.color = ColorUtils.setAlphaComponent(accent, 50)
            canvas.drawRect(xOf(b.left), yOf(b.top), xOf(b.right), yOf(b.bottom), fill)
        }
        if (playhead >= 0) {
            fill.color = accent
            val x = xOf(playhead.toFloat())
            canvas.drawRect(x, 0f, x + 2 * density, height.toFloat(), fill)
        }
        canvas.restore()
        if (keys && top < 0) scrollRows = 0f
    }

    // ---------------------------------------------------------------- touch

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var downNote: Int? = null
    private var pinching = false
    private var lastSpan = 0f
    private var lastMidX = 0f
    private var lastMidY = 0f
    var erasing = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = e.x; downY = e.y; dragging = false; pinching = false
                downNote = noteAt(e.x, e.y)
                if (erasing) downNote?.let { listener?.erase(it) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount >= 2) {
                if (dragging) end(e, cancel = true)
                pinching = true
                lastSpan = abs(e.getX(0) - e.getX(1)); lastMidX = (e.getX(0) + e.getX(1)) / 2; lastMidY = (e.getY(0) + e.getY(1)) / 2
            }
            MotionEvent.ACTION_MOVE -> {
                if (pinching && e.pointerCount >= 2) {
                    val span = abs(e.getX(0) - e.getX(1))
                    val midX = (e.getX(0) + e.getX(1)) / 2
                    val midY = (e.getY(0) + e.getY(1)) / 2
                    if (lastSpan > 20 * density && span > 20 * density) {
                        val anchor = msAt(midX).toFloat()
                        msPerPx = (msPerPx * lastSpan / span).coerceIn(0.2f, 40f)
                        scrollMs = (anchor - (midX - labelWidth) * msPerPx).coerceAtLeast(0f)
                    }
                    scrollMs = (scrollMs - (midX - lastMidX) * msPerPx).coerceAtLeast(0f)
                    if (keys) scrollRows = (scrollRows - (midY - lastMidY) / rowHeight).coerceIn(0f, maxOf(0f, keyRows.size - height / rowHeight))
                    lastSpan = span; lastMidX = midX; lastMidY = midY
                    invalidate()
                    return true
                }
                if (pinching) return true
                if (erasing) { noteAt(e.x, e.y)?.let { listener?.erase(it) }; return true }
                if (!dragging && hypot(e.x - downX, e.y - downY) > slop) dragging = true
                if (dragging) move(e, done = false)
            }
            MotionEvent.ACTION_UP -> {
                if (pinching) { pinching = false; return true }
                if (erasing) return true
                if (dragging) end(e, cancel = false)
                else downNote?.let { listener?.tapNote(it) } ?: listener?.tapEmpty(msAt(downX), pitchOfRow(rowAt(downY)))
            }
            MotionEvent.ACTION_CANCEL -> { if (dragging) end(e, cancel = true); pinching = false }
        }
        return true
    }

    private fun move(e: MotionEvent, done: Boolean) {
        val note = downNote
        if (note != null) listener?.dragNote(note, msAt(e.x) - msAt(downX), rowAt(e.y) - rowAt(downY), done)
        else listener?.dragEmpty(msAt(downX), msAt(e.x), pitchOfRow(rowAt(downY)), pitchOfRow(rowAt(e.y)), done)
    }

    private fun end(e: MotionEvent, cancel: Boolean) {
        dragging = false
        if (cancel) { box = null; return }
        move(e, done = true)
    }

    /** Rows for a select box from the pitches at its corners */
    fun rowRange(a: Pitch, b: Pitch): IntRange = minOf(rowOf(a), rowOf(b))..maxOf(rowOf(a), rowOf(b))
}
