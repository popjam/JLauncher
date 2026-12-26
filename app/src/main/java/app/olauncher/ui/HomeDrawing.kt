package app.olauncher.ui

import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.Arrangement
import app.olauncher.helper.DrawingPlace
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.AvatarMixStore
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Moods
import app.olauncher.t3.T3Sync
import app.olauncher.ui.t3ui.AssistantDrawingView

class HomeDrawing(
    private val fragment: Fragment,
    private val main: FrameLayout,
    index: Int,
    private val clockBlock: View,
    private val clockLines: List<View>,
    private val appsLayout: View,
    private val apps: List<TextView>,
    private val bubble: () -> HomeBubble?,
    private val widgetRows: () -> List<View>,
) {
    private val context = main.context
    private val prefs = Prefs(context)
    private val view = AssistantDrawingView(context, context.getColorFromAttr(R.attr.primaryColor)).apply { isVisible = false }
    private val changed: () -> Unit = { show() }
    private var resumed = false
    private val turn = Runnable { show() }
    private val watch = AvatarWatch(context) { show() }
    private val answer = AnswerWatch(view)

    init {
        main.addView(view, index, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        view.setOnClickListener { tapped(fragment) }
        var played = false
        view.setOnTouchListener(HoldToDrag(onHold = { if (!played) openSettings() }, onLift = { played = bubble()?.hold() == true },
            onLetGo = { view.moving.release() }) { _, x, y -> startDrag(x, y) })
    }

    fun resume() {
        if (resumed) return
        resumed = true
        view.motion.running = true
        view.moving.running = true
        T3AssistantStore.addListener(changed)
        T3Sync.addListener(changed)
        AvatarMixStore.addListener(changed)
        show()
        if (view.isVisible) {
            refreshIfStale(context)
            answer.resume()
        }
    }

    fun arrive() = view.moving.arrive()

    fun press() = view.moving.press()

    fun release() = view.moving.release()

    fun faceBox(): Rect? = if (view.isVisible && view.width > 0) Rect(view.left, view.top, view.right, view.bottom) else null

    fun pause() {
        resumed = false
        answer.pause()
        view.motion.running = false
        view.moving.running = false
        watch.on(false)
        view.removeCallbacks(turn)
        T3AssistantStore.removeListener(changed)
        T3Sync.removeListener(changed)
        AvatarMixStore.removeListener(changed)
    }

    fun show() {
        val shown = prefs.assistantDrawing && available(context)
        view.isVisible = shown
        if (!shown) {
            watch.on(false)
            answer.pause()
            return
        }
        val unread = T3AssistantStore.unread(context)
        val portrait = AvatarNow.onHome(context)
        val chat = T3AssistantStore.chat(context)
        view.show(T3AssistantStore.face(context) ?: AssistantFace.DEFAULT, unread, prefs.assistantDrawingBadge, T3AssistantStore.look(context), portrait)
        view.moving.setMoves(chat?.avatarMoves ?: T3Moods.MOVES_OFF, chat?.avatarEverySeconds ?: 20, chat?.avatarBatterySaver ?: true)
        view.moving.refresh()
        watch.on(resumed && portrait != null)
        val name = T3AssistantStore.name(context)
        view.removeCallbacks(turn)
        val now = System.currentTimeMillis()
        if (resumed) listOfNotNull(T3AssistantStore.nextFaceAt(context, now), T3AssistantStore.nextStateAt(context, now), AvatarMixStore.endsAt(context)).minOrNull()
            ?.let { view.postDelayed(turn, it - now + 500) }
        answer.changed()
        view.contentDescription = if (unread > 0) context.getString(R.string.drawing_unread, name, unread) else name
        place()
    }

    fun place() {
        if (!view.isVisible || main.width == 0 || main.height == 0) return
        val wanted = DrawingPlace.sizeDp(prefs.assistantDrawingSize).dpToPx()
        val at = Arrangement.drawingAt(context)
        val spot = if (at != null) DrawingPlace.moved(at.first, at.second, main.width, main.height, wanted)
            else DrawingPlace.default(home(wanted), wanted, DrawingPlace.Room(MIN_DP.dpToPx(), EDGE_DP.dpToPx(), GAP_DP.dpToPx()))
        val params = view.layoutParams as FrameLayout.LayoutParams
        if (params.width == spot.size && params.height == spot.size && params.leftMargin == spot.left && params.topMargin == spot.top) return
        params.width = spot.size
        params.height = spot.size
        params.leftMargin = spot.left
        params.topMargin = spot.top
        view.layoutParams = params
    }

    private fun home(wanted: Int): DrawingPlace.Home {
        val keep = ArrayList<DrawingPlace.Box>()
        fun add(child: View, parent: View) {
            if (child.isVisible && parent.isVisible && child.width > 0 && child.height > 0)
                keep.add(DrawingPlace.Box(parent.left + child.left, parent.top + child.top, parent.left + child.right, parent.top + child.bottom))
        }
        clockLines.forEach { add(it, clockBlock) }
        apps.forEach { add(it, appsLayout) }
        val rows = widgetRows().filter { it.isVisible && it.width > 0 && it.height > 0 }
        val widgets = if (rows.isEmpty()) null
            else DrawingPlace.Box(rows.minOf { it.left }, rows.minOf { it.top }, rows.maxOf { it.right }, rows.maxOf { it.bottom })
        val restCentre = if (clockBlock.isVisible && clockBlock.height > 0) clockBlock.top + clockBlock.height / 2 else REST_DP.dpToPx() + wanted / 2
        val status = if (!prefs.showStatusBar) 0
            else ViewCompat.getRootWindowInsets(main)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
        val moved = Arrangement.widgetsAt(context) != null
        return DrawingPlace.Home(main.width, main.height, widgets, keep, prefs.homeAlignment != Gravity.END,
            !moved && prefs.homeAlignment != Gravity.CENTER, restCentre, status + CORNER_DP.dpToPx())
    }

    private fun startDrag(x: Float, y: Float): DragSession? {
        if (!view.isVisible || view.width == 0) return null
        bubble()?.close()
        val origin = IntArray(2).also { main.getLocationOnScreen(it) }
        val bounds = Rect(origin[0], origin[1], origin[0] + main.width, origin[1] + main.height)
        val zone = DragSession.Zone(HomeFragment.HIDE, context.getString(R.string.hide), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        lateinit var session: DragSession
        session = DragSession(view, x, y, zones = listOf(zone), bounds = bounds) { key ->
            if (key == HomeFragment.HIDE) {
                prefs.assistantDrawing = false
                fragment.hiddenBar({ prefs.assistantDrawing = true }) { if (fragment.view != null) show() }
            } else {
                val to = session.ghostAt
                Arrangement.setDrawingAt(context, (to.x - origin[0]) / main.width to (to.y - origin[1]) / main.height)
            }
            show()
        }
        return session
    }

    private fun openSettings() = openSettings(fragment)

    fun hide() {
        watch.on(false)
        view.removeCallbacks(turn)
        view.isVisible = false
    }

    companion object {
        private const val MIN_DP = 32
        private const val EDGE_DP = 8
        private const val GAP_DP = 4
        private const val CORNER_DP = 16
        private const val REST_DP = 72
        private const val STALE_MS = 60L * 60 * 1000
        private const val RETRY_MS = 10L * 60 * 1000
        private var triedAt = 0L

        fun openSettings(fragment: Fragment) = Nav.open(fragment, AvatarSettings.route(fragment))

        fun tapped(fragment: Fragment) {
            when (app.olauncher.data.Prefs(fragment.requireContext()).faceOpens) {
                "settings" -> openSettings(fragment)
                "nothing" -> Unit
                else -> Nav.open(fragment, AssistantPageFragment.route())
            }
        }

        fun available(context: android.content.Context) = T3AssistantStore.usable(context) && T3AssistantStore.chat(context)?.enabled != false

        fun refreshIfStale(context: android.content.Context) {
            val now = System.currentTimeMillis()
            if (now - T3AssistantStore.readAt(context) <= STALE_MS || now - triedAt <= RETRY_MS) return
            triedAt = now
            T3AssistantStore.refreshSoon(context)
        }
    }
}
