package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.MotionEvent
import android.widget.EditText
import app.olauncher.t3.T3Lines

@SuppressLint("AppCompatCustomView", "ViewConstructor")
internal class WholeLineBox(context: Context) : EditText(context) {

    private var touching = false

    var onBack: (() -> Boolean)? = null
    private var backTaken = false

    override fun onKeyPreIme(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (keyCode != android.view.KeyEvent.KEYCODE_BACK) return super.onKeyPreIme(keyCode, event)
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) backTaken = onBack?.invoke() == true
        return backTaken || super.onKeyPreIme(keyCode, event)
    }

    init {
        includeFontPadding = false
        if (Build.VERSION.SDK_INT >= 28) isFallbackLineSpacing = false
    }

    override fun scrollTo(x: Int, y: Int) = super.scrollTo(x, if (touching) y else whole(y))

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) touching = true
        val taken = super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            touching = false
            scrollTo(scrollX, scrollY)
        }
        return taken
    }

    private fun whole(y: Int): Int {
        val lines = layout ?: return y
        val room = height - extendedPaddingTop - extendedPaddingBottom
        if (y <= 0 || room <= 0) return y
        val line = lines.getLineForVertical(y)
        val bottom = lines.getLineBottom(line)
        val snapped = T3Lines.snap(y, lines.getLineTop(line), bottom, lines.height - room)
        if (y + room < lines.height && selectionEnd >= 0) {
            val cursor = lines.getLineForOffset(selectionEnd)
            if (lines.getLineBottom(cursor) <= y + room) return T3Lines.showing(snapped, bottom, room, lines.getLineTop(cursor), lines.getLineBottom(cursor))
        }
        return snapped
    }
}
