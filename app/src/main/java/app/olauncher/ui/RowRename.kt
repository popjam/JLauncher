package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.LauncherApps
import android.os.UserHandle
import android.text.InputFilter
import android.text.InputType
import android.view.View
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

internal object RowRename {

    private const val MAX = 40

    private var finish: (() -> Unit)? = null

    fun close(): Boolean {
        finish?.invoke() ?: return false
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(held: View, name: String, hint: String, key: String, max: Int = MAX, onDone: (String) -> Unit) {
        close()
        val context = held.context
        val host = KeptText.activity(context)?.findViewById<FrameLayout>(android.R.id.content) ?: return
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val kept = "rename|$key"
        val keyboard = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val box = EditText(context, null, 0, R.style.TextLarge).apply {
            setText(name)
            this.hint = hint
            setTextColor(ink)
            setHintTextColor(ColorUtils.setAlphaComponent(ink, 110))
            textSize = Style.TEXT_TITLE
            background = null
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(maxOf(max, name.length)))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            isFocusable = true
            isFocusableInTouchMode = true
            isCursorVisible = true
            contentDescription = context.getString(R.string.rename)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setPadding(24.dpToPx(), 14.dpToPx(), 24.dpToPx(), 14.dpToPx())
        }
        val backdrop = View(context).apply { isClickable = true }
        val row = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(box, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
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
