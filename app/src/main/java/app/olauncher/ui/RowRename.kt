package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.text.InputFilter
import android.text.InputType
import android.text.Spanned
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast

internal object RowRename {

    private var finish: (() -> Unit)? = null

    fun close(): Boolean {
        finish?.invoke() ?: return false
        return true
    }

    private class Place(val left: Int, val from: Int, val to: Int, val high: Int, val size: Float, val ink: Int?, val atEnd: Boolean, val around: Bitmap?)

    private class Kept(private val place: Place, private val page: Int) : Drawable() {
        override fun draw(canvas: Canvas) {
            canvas.drawColor(page)
            place.around?.let { canvas.drawBitmap(it, place.left.toFloat(), bounds.top + (bounds.height() - place.high) / 2f, null) }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(filter: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun place(held: View): Place {
        val row = (held.parent as? TimedRow) ?: held
        val left = IntArray(2).also { row.getLocationInWindow(it) }[0]
        val name = if (held is TextView) held else firstText(held)
        val atEnd = (held as? HomeAppView)?.let { it.row != null && it.side == Gravity.END } == true
        val span = when {
            held is HomeAppView && held.nameSpan() != null -> held.nameSpan()!!
            name != null -> {
                val start = android.graphics.Rect().also { name.getDrawingRect(it); (row as? ViewGroup)?.takeIf { g -> g !== name }?.offsetDescendantRectToMyCoords(name, it) }.left
                start + name.compoundPaddingLeft to row.width - StatListFragment.ROW_SIDE_DP.dpToPx()
            }
            else -> StatListFragment.ROW_SIDE_DP.dpToPx().let { it to row.width - it }
        }
        val size = (held as? HomeAppView)?.nameSize() ?: name?.textSize
            ?: TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, Style.TEXT_TITLE, held.resources.displayMetrics)
        return Place(left, span.first, maxOf(span.second, span.first), row.height, size, name?.currentTextColor, atEnd, around(row, span, atEnd))
    }

    private fun firstText(view: View): TextView? = when {
        view.visibility != View.VISIBLE -> null
        view is TextView -> view
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { firstText(view.getChildAt(it)) }
        else -> null
    }

    private fun around(row: View, name: Pair<Int, Int>, atEnd: Boolean): Bitmap? {
        if (row.width <= 0 || row.height <= 0) return null
        return Bitmap.createBitmap(row.width, row.height, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            if (atEnd) canvas.clipRect(name.second, 0, row.width, row.height) else canvas.clipRect(0, 0, name.first, row.height)
            row.background?.let { ripple -> ripple.jumpToCurrentState() }
            row.draw(canvas)
        }
    }

    private fun limit(context: Context, max: Int) = object : InputFilter.LengthFilter(max) {
        override fun filter(source: CharSequence, start: Int, end: Int, dest: Spanned, dstart: Int, dend: Int): CharSequence? =
            super.filter(source, start, end, dest, dstart, dend)?.also {
                context.showToast(context.getString(R.string.rename_limit, max))
            }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(held: View, name: String, hint: String, key: String, max: Int = app.olauncher.helper.RowNames.NAME_MAX, onDone: (String) -> Unit) {
        close()
        val context = held.context
        val host = KeptText.activity(context)?.findViewById<FrameLayout>(android.R.id.content) ?: return
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val kept = "rename|$key"
        val keyboard = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val place = place(held)
        val box = EditText(context, null, 0, R.style.TextLarge).apply {
            setText(name)
            this.hint = hint
            setTextColor(place.ink ?: ink)
            setHintTextColor(ColorUtils.setAlphaComponent(ink, 110))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, place.size)
            gravity = (if (place.atEnd) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            background = null
            isSingleLine = true
            filters = arrayOf(limit(context, maxOf(max, name.length)))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            isFocusable = true
            isFocusableInTouchMode = true
            isCursorVisible = true
            contentDescription = context.getString(R.string.rename)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setPadding(0, 0, 0, 0)
        }
        val backdrop = View(context).apply { isClickable = true }
        val row = FrameLayout(context).apply {
            background = Kept(place, ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryShadeDarkColor), 255))
            isClickable = true
            minimumHeight = place.high
            addView(box, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL).apply {
                leftMargin = place.left + place.from
                rightMargin = (host.width - place.left - place.to).coerceAtLeast(0)
                topMargin = 6.dpToPx()
                bottomMargin = 6.dpToPx()
            })
        }
        host.addView(backdrop, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        row.measure(View.MeasureSpec.makeMeasureSpec(host.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val at = IntArray(2).also { held.getLocationInWindow(it) }
        val hostAt = IntArray(2).also { host.getLocationInWindow(it) }
        val top = (at[1] - hostAt[1] + held.height / 2 - row.measuredHeight / 2).coerceIn(0, (host.height - row.measuredHeight).coerceAtLeast(0))
        host.addView(row, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = top })

        var over = false
        var typing = false
        lateinit var watch: ViewTreeObserver.OnGlobalLayoutListener
        lateinit var detach: View.OnAttachStateChangeListener
        fun end(save: Boolean) {
            if (over) return
            over = true
            finish = null
            val typed = box.text.toString()
            host.viewTreeObserver.removeOnGlobalLayoutListener(watch)
            held.removeOnAttachStateChangeListener(detach)
            keyboard.hideSoftInputFromWindow(box.windowToken, 0)
            host.post {
                host.removeView(row)
                host.removeView(backdrop)
            }
            if (save) {
                KeptText.forget(context, kept)
                onDone(typed.trim())
            } else KeptText.remember(context, kept, typed, name)
        }
        watch = ViewTreeObserver.OnGlobalLayoutListener {
            val insets = ViewCompat.getRootWindowInsets(host) ?: return@OnGlobalLayoutListener
            val up = insets.isVisible(WindowInsetsCompat.Type.ime())
            val room = host.rootView.height - insets.getInsets(WindowInsetsCompat.Type.ime()).bottom - hostAt[1] - row.height
            row.translationY = if (up) minOf(0, room - top).toFloat() else 0f
            if (up) typing = true
            else if (typing && box.hasWindowFocus()) end(true)
        }
        detach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) = end(false)
        }
        host.viewTreeObserver.addOnGlobalLayoutListener(watch)
        held.addOnAttachStateChangeListener(detach)
        backdrop.setOnClickListener { end(true) }
        box.setOnEditorActionListener { _: TextView, action, _ -> (action == EditorInfo.IME_ACTION_DONE).also { if (it) end(true) } }
        finish = { end(true) }
        KeptText.bind(box, kept, name)
        box.requestFocus()
        box.selectAll()
        box.post { keyboard.showSoftInput(box, 0) }
    }
}

internal object AppNames {

    fun own(context: Context, pkg: String, user: UserHandle): String = runCatching {
        val apps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        apps.getActivityList(pkg, user).firstOrNull()?.label?.toString()
            ?: context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() }
    }.getOrDefault("")
}
