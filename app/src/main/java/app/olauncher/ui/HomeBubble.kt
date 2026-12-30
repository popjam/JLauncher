package app.olauncher.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.Bedtime
import app.olauncher.helper.ReplyBubble
import app.olauncher.t3.AvatarBubble
import app.olauncher.t3.AvatarLines
import app.olauncher.t3.AvatarMixStore
import app.olauncher.t3.AvatarSounds
import app.olauncher.t3.BubbleFont
import app.olauncher.t3.BubbleLayout
import app.olauncher.t3.BubbleLine
import app.olauncher.t3.BubbleSettings
import app.olauncher.t3.BubbleShape
import app.olauncher.t3.BubbleSize
import app.olauncher.t3.BubbleSpot
import app.olauncher.t3.BubbleTalk
import app.olauncher.t3.BubbleTiming
import app.olauncher.t3.CellBox
import app.olauncher.t3.OffPhoneStore
import app.olauncher.t3.ReplyBubbleRules
import app.olauncher.t3.Cells
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Block
import app.olauncher.t3.T3Hints
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3Sync
import app.olauncher.ui.t3ui.AvatarPaint
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

@SuppressLint("ViewConstructor")
class HomeBubble(private val fragment: Fragment, private val main: FrameLayout, private val host: Host) : View(main.context) {

    interface Host {
        fun face(): Rect?
        fun name(): Rect?
        fun keep(): List<Rect>
        fun widgets(): List<Rect>
        fun room(): Rect
        fun press(): Boolean
        fun release()
        fun busy(): Boolean
        fun openSettings()
        fun redraw()
        fun scene(): Boolean
    }

    private class Asking(val at: Rect, val yes: () -> Unit)

    private var asking: Asking? = null

    private class Shown(val spot: BubbleSpot.Spot, val line: BubbleLine?, val talk: BubbleTalk?) {
        private var stage = talk?.stage ?: BubbleTalk.Stage.TEXT
        var fit = spot.at(stage, 0)
            private set
        var shell = shape()
            private set
        var top = 0
        private var led = true

        private fun shape() = BubbleShape.draw(fit.layout.bubble, fit.box.width, fit.box.height, fit.tail)

        fun refit() {
            if (talk == null || talk.stage == stage) return
            stage = talk.stage
            fit = spot.at(stage, talk.picked)
            shell = shape()
            led = true
        }

        fun follow() {
            if (talk != null && led) top = fit.layout.followed(top, talk)
        }

        fun scroll(to: Int): Boolean {
            if (talk == null || fit.layout.window == null) return false
            led = false
            val before = top
            top = fit.layout.scrolled(to, talk)
            return top != before
        }
    }

    private var shown: Shown? = null
    private var alone = false
    private var needs = 0
    private var said = 0
    private var arrow = false
    private var dot = 0
    private var bitmap: Bitmap? = null
    private var pictured = false
    private var bitmapX = 0
    private var bitmapY = 0
    private val paint = Paint()
    private val target = Rect()
    private var touchedAt = 0L
    private var downX = 0f
    private var downY = 0f
    private var taking = false
    private var dragFrom: Int? = null
    private var heldAgain = false
    private var resumed = false
    private var cell = 1

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        main.addView(this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    val open: Boolean get() = shown != null

    private var message: ((Boolean) -> Unit)? = null
    private var shrinking: Runnable? = null

    val saying: Boolean get() = message != null

    fun faceThere(): Boolean = resumed && host.face() != null

    fun canSay(): Boolean = resumed && AvatarNow.avatar(context)?.bubble != null && host.face() != null

    fun fits(text: String): Boolean {
        val bubble = AvatarNow.avatar(context)?.bubble ?: return true
        if (width == 0) return true
        val size = BubbleSize.cell(min(width, height), Prefs(context).bubbleSize)
        val line = BubbleLine("", "", "", text)
        return BubbleLayout.of(bubble, line, min(WIDTHS.first(), width / size - 2 * EDGE)).height * size <= height / ReplyBubbleRules.TALLEST
    }

    fun say(text: String, shrinkMs: Long?, gone: (tapped: Boolean) -> Unit) {
        if (!canSay()) return
        alone = false
        needs = needsNow()
        AvatarLines.wait.stop()
        removeCallbacks(late)
        present(BubbleLine("", "", "", text), waiting = false)
        if (!open) return
        message = gone
        if (shrinkMs != null) shrinking = Runnable {
            val was = message
            close()
            was?.invoke(false)
        }.also { postDelayed(it, shrinkMs) }
    }

    fun unsay() {
        if (saying) close()
    }

    private fun forgetMessage() {
        message = null
        shrinking?.let { removeCallbacks(it) }
        shrinking = null
    }

    fun resume() {
        if (!resumed) {
            T3AssistantStore.addListener(changed)
            T3Sync.addListener(changed)
        }
        resumed = true
        current = this
        ReplyBubble.cameHome()
        OffPhoneStore.look(context)
        AvatarLines.onAsked = { arrived() }
        arrived()
    }

    fun arrived() {
        removeCallbacks(check)
        if (resumed) postDelayed(check, SETTLE_MS)
    }

    fun homePressed() {
        if (open) return close()
        arrived()
    }

    fun pause() {
        if (resumed) {
            T3AssistantStore.removeListener(changed)
            T3Sync.removeListener(changed)
        }
        resumed = false
        if (current === this) {
            current = null
            ReplyBubble.leftHome()
        }
        AvatarLines.onAsked = null
        removeCallbacks(check)
        clear()
    }

    fun ask(text: String, at: Rect, yes: () -> Unit) {
        alone = false
        needs = needsNow()
        AvatarLines.wait.stop()
        removeCallbacks(late)
        present(BubbleLine("", "", "", text), waiting = false, ask = Asking(at, yes))
    }

    private val changed: () -> Unit = {
        val other = shown?.line?.avatar?.takeIf { it.isNotEmpty() }?.let { it != AvatarNow.name(context) } == true
        if (open && !saying && (other || needsNow() > needs)) close()
        AvatarLines.fill(context)
        if (AvatarLines.clock(context).asked) arrived()
    }

    fun hold(): Boolean {
        val settings = AvatarLines.settings(context)
        val moved = when (settings.hold) {
            BubbleSettings.HOLD_SETTINGS -> false
            BubbleSettings.HOLD_NOTHING -> true
            BubbleSettings.HOLD_LINE -> {
                val speaks = canSpeak(settings)
                if (speaks) look(told = noneLeft())
                val moved = host.press()
                if (!speaks) moved else {
                    speak(byHold = true)
                    true
                }
            }
            else -> host.press()
        }
        val sounds = settings.hold == BubbleSettings.HOLD_LINE || settings.hold == BubbleSettings.HOLD_ANIMATION
        return sounds && sound() || moved
    }

    private fun sound(): Boolean {
        if (T3AssistantStore.chat(context)?.avatarHoldSound != true) return false
        val file = AvatarSounds.find(context, AvatarNow.avatar(context), AvatarNow.onHome(context)?.mood) ?: return false
        AvatarSounds.playSoon(context, file)
        return true
    }

    private fun canSpeak(settings: BubbleSettings) = settings.on && settings.kinds?.isEmpty() != true && AvatarNow.avatar(context) != null && host.face() != null

    private fun speak(byHold: Boolean) {
        alone = !byHold
        needs = needsNow()
        AvatarLines.wait.stop()
        removeCallbacks(late)
        val spent = noneLeft()
        look(told = spent)
        if (spent) return present(BubbleLine("", "", "", putDownWords()), waiting = false)
        val line = AvatarLines.pick(context)
        if (line != null) return present(line, waiting = false)
        present(null, waiting = true)
        AvatarLines.wait.start { ready ->
            removeCallbacks(late)
            if (ready) AvatarLines.pick(context)?.let { present(it, waiting = false) } else notYet()
        }
        postDelayed(late, WAIT_MS)
        AvatarLines.fill(context, force = true)
    }

    private fun noneLeft() = OffPhoneStore.limited(context) && OffPhoneStore.left(context) == 0

    private fun putDownWords(): String {
        val all = context.resources.getStringArray(R.array.bubble_put_down)
        said = (said + 1 + Random.nextInt(all.size - 1)) % all.size
        return all[said]
    }

    private fun look(told: Boolean) {
        if (AvatarNow.told == told) return
        AvatarNow.told = told
        host.redraw()
    }

    private val late = Runnable { notYet() }

    private fun notYet() {
        AvatarLines.wait.stop()
        removeCallbacks(late)
        if (shown?.line != null || !open) return
        present(BubbleLine("", "", "", context.getString(R.string.bubble_none_yet)), waiting = false)
    }

    private fun needsNow(): Int = T3AssistantStore.unread(context) + T3AssistantStore.requests(context).size + (T3Hints.top(T3Sync.cached(context), requestsOnly = true)?.second ?: 0)

    private val check = Runnable { checkAlone() }

    private fun checkAlone() {
        if (!resumed || open) return
        AvatarLines.fill(context)
        val settings = AvatarLines.settings(context)
        val now = System.currentTimeMillis()
        val kept = AvatarLines.clock(context)
        if (!settings.alone && !kept.asked || !canSpeak(settings)) return
        val clock = BubbleTiming.set(kept, settings.perWeek, now)
        if (clock != kept) AvatarLines.setClock(context, clock)
        if (!BubbleTiming.due(clock, settings.perDay, now, ZoneId.systemDefault()) || !quietPlace(settings)) return
        if (noneLeft()) {
            if (clock.asked) AvatarLines.setClock(context, clock.copy(asked = false))
            return
        }
        if (AvatarLines.pick(context) == null) {
            if (clock.asked) AvatarLines.wait.start { ready -> if (ready) arrived() }
            return
        }
        if (SystemClock.uptimeMillis() - touchedAt < SETTLE_MS) return arrived()
        speak(byHold = false)
    }

    private fun quietPlace(settings: BubbleSettings): Boolean {
        if (BubbleTiming.quiet(LocalTime.now(), settings.quietFrom, settings.quietTo) || Bedtime.on()) return false
        if (T3Lock.assistantLocked(T3Lock.current(context)) || T3Block.on(context)) return false
        if (needsNow() > 0 || T3AssistantStore.chat(context)?.answering == true) return false
        if (Sheet.anyShown() || host.busy() || fragment.view?.hasWindowFocus() != true) return false
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio.mode != AudioManager.MODE_NORMAL) return false
        if (audio.activePlaybackConfigurations.any {
                it.audioAttributes.usage == AudioAttributes.USAGE_ALARM || it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE
            }) return false
        val alarm = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime ?: return true
        return alarm - System.currentTimeMillis() > BubbleTiming.ALARM_NEAR
    }

    private fun Rect.cells(): CellBox {
        val c = cell.toFloat()
        val l = floor(left / c).toInt()
        val t = floor(top / c).toInt()
        return CellBox(l, t, ceil(right / c).toInt() - l, ceil(bottom / c).toInt() - t)
    }

    private fun page(): BubbleSpot.Page {
        val room = host.room().cells()
        return BubbleSpot.Page(width / cell, height / cell, room.top + 1, room.bottom - 1, EDGE)
    }

    private fun fits(box: CellBox) = page().let { box.left >= it.edge && box.right <= it.width - it.edge && box.top >= it.top && box.bottom <= it.bottom }

    private fun place(bubble: AvatarBubble, line: BubbleLine?, face: Rect): BubbleSpot.Spot {
        val page = page()
        val most = page.width - 2 * EDGE
        val keep = host.keep().map { it.cells() }
        val widgets = host.widgets().map { it.cells() }
        val long = line?.long == true
        val around = BubbleSpot.Around(face.cells(), host.name()?.cells(), if (long) emptyList() else keep, if (long) widgets + keep else widgets, host.scene())
        val layouts = when {
            line == null -> listOf(BubbleLayout.waiting(bubble))
            long -> (most downTo minOf(most, WIDTHS.first()) step 8).map { BubbleLayout.of(bubble, line, it, BubbleSpot.tall(page, around, GAP)) }
            else -> WIDTHS.map { BubbleLayout.of(bubble, line, minOf(it, most)) }
        }
        return BubbleSpot.find(page, around, layouts, GAP)
    }

    private fun present(line: BubbleLine?, waiting: Boolean, ask: Asking? = null) {
        val bubble = AvatarNow.avatar(context)?.bubble
        val face = ask?.at ?: host.face()
        if (bubble == null || face == null || width == 0) return clear()
        cell = BubbleSize.cell(min(width, height), Prefs(context).bubbleSize)
        var spot = place(bubble, line, face)
        val usual = BubbleSize.cell(min(width, height), BubbleSize.MEDIUM)
        while (cell > 1 && (!fits(spot.box) || line?.long != true && cell > usual && BubbleSize.narrow(spot.box))) {
            cell--
            spot = place(bubble, line, face)
        }
        val typed = AvatarLines.settings(context).typing && ask == null && ValueAnimator.areAnimatorsEnabled()
        val was = open
        stopTicking()
        shown = Shown(spot, line, line?.let { BubbleTalk(it, typed) })
        asking = ask
        forgetMessage()
        if (!was && host.scene()) host.redraw()
        taking = line != null && line.id.isNotEmpty()
        arrow = false
        dot = 0
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = line?.text ?: context.getString(R.string.bubble_none_yet)
        if (was || !ValueAnimator.areAnimatorsEnabled()) {
            draw(whole = true)
            postDelayed(tick, if (waiting) BubbleTalk.Pace.DOTS else if (typed) BubbleTalk.Pace.EMPTY else 0L)
        } else grow(0)
    }

    private fun grow(at: Int) {
        val size = BubbleTalk.Pace.SIZES.getOrNull(at)
        if (size == null) {
            draw(whole = true)
            postDelayed(tick, BubbleTalk.Pace.EMPTY)
            return
        }
        small(size)
        step = Runnable { grow(at + 1) }.also { postDelayed(it, BubbleTalk.Pace.GROW) }
    }

    private var step: Runnable? = null

    private fun small(size: Float) {
        val s = shown ?: return
        val fit = s.fit
        val bubble = fit.layout.bubble
        val upright = s.spot.side == BubbleShape.Side.TOP || s.spot.side == BubbleShape.Side.BOTTOM
        fun least(whole: Int, span: IntRange) = whole - (span.last - span.first)
        val w = max(bubble.frame?.let { least(it.width, it.across) } ?: 10, (fit.box.width * size).roundToInt())
        val h = max(bubble.frame?.let { least(it.height, it.down) } ?: 10, (fit.box.height * size).roundToInt())
        val share = fit.tail.base / (if (upright) fit.box.width else fit.box.height).toFloat()
        val (dx, dy) = when (s.spot.side) {
            BubbleShape.Side.TOP -> ((fit.box.width - w) * share).roundToInt() to 0
            BubbleShape.Side.BOTTOM -> ((fit.box.width - w) * share).roundToInt() to fit.box.height - h
            BubbleShape.Side.LEFT -> 0 to ((fit.box.height - h) * share).roundToInt()
            BubbleShape.Side.RIGHT -> fit.box.width - w to ((fit.box.height - h) * share).roundToInt()
        }
        val base = (share * (if (upright) w else h)).roundToInt()
        val drawn = BubbleShape.draw(bubble, w, h, BubbleShape.Tail(s.spot.side, app.olauncher.t3.Cell(fit.tail.tip.x - dx, fit.tail.tip.y - dy), base))
        pictured = false
        put(drawn.cells, fit.box.left + dx + drawn.left, fit.box.top + dy + drawn.top)
    }

    private fun draw(whole: Boolean = false) {
        val s = shown ?: return
        s.refit()
        s.follow()
        val layout = s.fit.layout
        val cells = Cells(s.shell.cells.width, s.shell.cells.height, s.shell.cells.pixels.copyOf())
        val x = -s.shell.left
        val y = -s.shell.top
        when {
            s.talk == null -> layout.dots(cells, x, y, dot)
            !whole || s.talk.count > 0 || s.talk.stage != BubbleTalk.Stage.TEXT -> layout.words(cells, x, y, s.talk, s.top)
        }
        if (arrow) layout.arrow(cells, x, y)
        pictured = s.line?.picture != null
        put(cells, s.fit.box.left + s.shell.left, s.fit.box.top + s.shell.top)
    }

    private fun put(cells: Cells, x: Int, y: Int) {
        val b = bitmap?.takeIf { it.width == cells.width && it.height == cells.height } ?: Bitmap.createBitmap(cells.width, cells.height, Bitmap.Config.ARGB_8888).also { bitmap = it }
        b.setPixels(cells.pixels, 0, cells.width, 0, 0, cells.width, cells.height)
        bitmapX = x
        bitmapY = y
        invalidate()
    }

    private val tick = Runnable { beat() }

    private fun beat() {
        val s = shown ?: return
        val talk = s.talk
        if (talk == null) {
            dot = (dot + 1) % 3
            draw()
            postDelayed(tick, BubbleTalk.Pace.DOTS)
            return
        }
        take()
        if (!talk.still) {
            arrow = false
            val next = talk.step()
            draw()
            postDelayed(tick, next ?: BubbleTalk.Pace.STOP)
            return
        }
        if (!talk.arrow || asking != null) return draw()
        arrow = !arrow || !ValueAnimator.areAnimatorsEnabled()
        draw()
        if (ValueAnimator.areAnimatorsEnabled()) postDelayed(tick, if (arrow) BubbleTalk.Pace.ARROW_ON else BubbleTalk.Pace.ARROW_OFF)
    }

    private fun take() {
        val line = shown?.line ?: return
        if (!taking) return
        taking = false
        if (alone) {
            val perWeek = AvatarLines.settings(context).perWeek
            AvatarLines.setClock(context, BubbleTiming.spoke(AvatarLines.clock(context), perWeek, System.currentTimeMillis(), ZoneId.systemDefault()))
        } else AvatarLines.setClock(context, AvatarLines.clock(context).copy(spokeAt = System.currentTimeMillis(), asked = false))
        if (OffPhoneStore.limited(context)) OffPhoneStore.use(context)
        AvatarMixStore.shown(context, line)
        AvatarLines.shown(context, line)
    }

    private fun stopTicking() {
        removeCallbacks(tick)
        step?.let { removeCallbacks(it) }
        step = null
    }

    fun close() {
        if (!open) return
        val s = shown
        stopTicking()
        letGo()
        if (s == null || !ValueAnimator.areAnimatorsEnabled()) return clear()
        fun shrink(at: Int) {
            val size = BubbleTalk.Pace.SIZES.getOrNull(at) ?: return clear()
            shown = s
            small(size)
            shown = null
            step = Runnable { shrink(at - 1) }.also { postDelayed(it, BubbleTalk.Pace.GROW) }
        }
        shrink(BubbleTalk.Pace.SIZES.lastIndex)
    }

    private fun letGo() {
        AvatarLines.wait.stop()
        removeCallbacks(late)
        removeCallbacks(holding)
        val was = open
        forgetMessage()
        shown = null
        asking = null
        if (was && host.scene()) host.redraw()
        taking = false
        look(told = false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        contentDescription = null
    }

    private fun clear() {
        stopTicking()
        letGo()
        if (bitmap == null) return
        bitmap = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        val c = cell
        target.set(bitmapX * c, bitmapY * c, (bitmapX + b.width) * c, (bitmapY + b.height) * c)
        canvas.drawBitmap(b, null, target, paint)
        val s = shown?.takeIf { pictured } ?: return
        val at = s.fit.layout.picture ?: return
        AvatarPaint.draw(canvas, s.line?.picture ?: return, null, -1, ((s.fit.box.left + at.left) * c).toFloat(), ((s.fit.box.top + at.top) * c).toFloat(), (at.width * c).toFloat())
    }

    private val holding = Runnable {
        heldAgain = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        if (!hold()) {
            clear()
            host.openSettings()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        tapped(null)
        return true
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            touchedAt = SystemClock.uptimeMillis()
            if (!open) return false
            if (saying && !holds(event.x, event.y)) return false
        }
        return super.dispatchTouchEvent(event)
    }

    private fun holds(x: Float, y: Float): Boolean {
        val box = shown?.fit?.box ?: return false
        return box.contains(floor(x / cell).toInt(), floor(y / cell).toInt())
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                heldAgain = false
                dragFrom = null
                parent?.requestDisallowInterceptTouchEvent(true)
                if (asking == null && host.face()?.contains(event.x.toInt(), event.y.toInt()) == true)
                    postDelayed(holding, (ViewConfiguration.getLongPressTimeout() - 60L).coerceAtLeast(250L))
            }
            MotionEvent.ACTION_MOVE -> if (dragFrom != null || abs(event.x - downX) + abs(event.y - downY) > ViewConfiguration.get(context).scaledTouchSlop) {
                removeCallbacks(holding)
                if (!heldAgain) drag(event)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(holding)
                if (heldAgain) host.release() else if (dragFrom == null && event.actionMasked == MotionEvent.ACTION_UP) tapped(event)
            }
        }
        return true
    }

    private fun drag(event: MotionEvent) {
        val s = shown?.takeIf { it.fit.layout.window != null } ?: return
        val from = dragFrom ?: s.top.also { dragFrom = it }
        if (s.scroll(from + ((downY - event.y) / (cell * BubbleFont.LINE)).roundToInt())) draw()
    }

    private fun tapped(event: MotionEvent?) {
        val s = shown ?: return
        message?.let { gone ->
            close()
            gone(true)
            return
        }
        val talk = s.talk ?: return close()
        if (s.line?.picture != null) {
            if (!pictured) return
            take()
            AvatarMixStore.turn(context)
            return close()
        }
        val fit = s.fit
        val x = event?.let { floor(it.x / cell).toInt() - fit.box.left }
        val y = event?.let { floor(it.y / cell).toInt() - fit.box.top }
        val inside = x == null || y == null || (x in 0 until fit.box.width && y in 0 until fit.box.height)
        asking?.let { ask ->
            close()
            if (inside || event != null && ask.at.contains(event.x.toInt(), event.y.toInt())) ask.yes()
            return
        }
        val choice = if (x == null || y == null) null else fit.layout.choices.indexOfFirst { (box, _) -> box.contains(x, y) }.takeIf { it >= 0 }
        stopTicking()
        take()
        if (talk.tap(inside, choice) == BubbleTalk.Tap.CLOSE) return close()
        arrow = false
        draw()
        announceForAccessibility(when (talk.stage) {
            BubbleTalk.Stage.ANSWER -> talk.line.answer
            BubbleTalk.Stage.REPLY -> talk.line.choices[talk.picked].reply
            BubbleTalk.Stage.CHOICES -> talk.line.choices.joinToString(". ") { it.text }
            else -> talk.line.text
        })
        postDelayed(tick, BubbleTalk.Pace.EMPTY)
    }

    companion object {
        var current: HomeBubble? = null
            private set

        private const val EDGE = 4
        private const val GAP = 6
        private const val SETTLE_MS = 1200L
        private const val WAIT_MS = 15_000L
        private val WIDTHS = (104 downTo 56 step 4).toList()

    }
}
