package app.olauncher.ui.t3ui

import android.content.Context
import android.content.Intent
import android.view.ActionMode
import android.view.HapticFeedbackConstants
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import app.olauncher.R
import app.olauncher.ui.HoldButton
import app.olauncher.ui.HoldButtons
import app.olauncher.ui.HoldRow

internal class HoldFrame(context: Context) : FrameLayout(context) {

    var onHold: ((anchor: View) -> Unit)? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val anchor = View(context)
    private var downX = 0f
    private var downY = 0f
    private var held = false

    private val hold = Runnable {
        held = true
        val now = android.os.SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        parent?.requestDisallowInterceptTouchEvent(true)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        if (anchor.parent == null) addView(anchor, LayoutParams(1, 1))
        anchor.translationY = downY - paddingTop
        onHold?.invoke(anchor)
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (onHold == null) return super.dispatchTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = false
                downX = e.x
                downY = e.y
                removeCallbacks(hold)
                if (!overPicture(this, e.rawX, e.rawY)) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (Math.abs(e.x - downX) > slop || Math.abs(e.y - downY) > slop) removeCallbacks(hold)
            else -> removeCallbacks(hold)
        }
        if (held) return true
        return super.dispatchTouchEvent(e) || e.actionMasked == MotionEvent.ACTION_DOWN
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hold)
        super.onDetachedFromWindow()
    }

    private fun overPicture(view: View, x: Float, y: Float): Boolean {
        if (view !== this && view.isLongClickable && view.isShown) {
            val at = IntArray(2).also { view.getLocationOnScreen(it) }
            if (x >= at[0] && x < at[0] + view.width && y >= at[1] && y < at[1] + view.height) return true
        }
        return view is android.view.ViewGroup && (0 until view.childCount).any { overPicture(view.getChildAt(it), x, y) }
    }
}

internal object MessageHold {

    private const val KEY = "assistant"

    fun button(context: Context, words: Int, id: String? = null, run: () -> Unit): HoldButton {
        val look = HoldButtons.look(context, context.getString(words))
        return HoldButton(id ?: look.id, look.label, look.icon, run = run)
    }

    fun show(anchor: View, over: ScrollView, buttons: List<HoldButton>) = HoldRow.show(anchor, buttons, KEY, null, over = over, onHoldAt = null)

    fun share(context: Context, text: String) = ReplyMediaViews.view(context,
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

    fun startSelecting(text: TextView, onEnd: () -> Unit) {
        text.customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu) = true
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false
            override fun onDestroyActionMode(mode: ActionMode) {
                text.postDelayed({ if (text.isAttachedToWindow && !text.hasSelection()) onEnd() }, END_CHECK_MS)
            }
        }
        text.post {
            if (!text.isAttachedToWindow) return@post
            text.requestFocus()
            text.performLongClick()
        }
    }

    private const val END_CHECK_MS = 400L
}
