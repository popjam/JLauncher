package app.olauncher.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import app.olauncher.R
import app.olauncher.helper.dpToPx

internal class LineLook(
    val name: String,
    val desc: String,
    val value: String? = null,
    val on: Boolean? = null,
    val opens: Boolean = false,
    val dim: Boolean = false,
    val drags: Boolean = false,
    val icon: String? = null,
    val color: Int? = null,
)

internal class LineView(val view: View, val toggle: () -> Boolean?)

internal object T3PageRows {

    fun heading(page: SettingsFragment, text: String): SettingItem {
        val context = page.requireContext()
        if (indexingSettings) return SettingLabel(text)
        return SettingView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val side = 4.dpToPx()
            setPadding(side, 20.dpToPx(), side, 4.dpToPx())
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                this.text = text
                textSize = Style.TEXT_BODY
                setTextColor(Style.accent(page.darkPage))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, 0, 0, 8.dpToPx())
            })
            addView(View(context).apply { setBackgroundColor(page.faint(60)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpToPx()))
        })
    }

    fun line(page: SettingsFragment, look: LineLook, tap: (() -> Unit)?): LineView {
        val context = page.requireContext()
        val accent = Style.accent(page.darkPage)
        var switch: SwitchCompat? = null
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            gravity = Gravity.CENTER_VERTICAL
            val side = 4.dpToPx()
            setPadding(side, StatListFragment.ROW_PAD_DP.dpToPx(), side, StatListFragment.ROW_PAD_DP.dpToPx())
            setBackgroundResource(rowRipple(context))
            if (look.icon != null) addView(View(context).apply { background = StatIcons.drawable(look.icon, look.color ?: accent, StatListFragment.ROW_ICON_DP.dpToPx()) },
                LinearLayout.LayoutParams(StatListFragment.ROW_ICON_DP.dpToPx(), StatListFragment.ROW_ICON_DP.dpToPx()).apply { marginEnd = StatListFragment.ROW_GAP_DP.dpToPx() })
            val words = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                alpha = if (look.dim) 0.4f else 1f
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    isBaselineAligned = false
                    addView(FlatRow(context).apply {
                        stacks = true
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = 32.dpToPx()
                        val name = rowName(context, R.style.TextLarge).apply {
                            text = look.name
                            textSize = Style.TEXT_TITLE
                            setTextColor(page.ink)
                        }
                        addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        fit(name)
                        if (look.on != null) addView(page.settingSwitch(look.on, true).also { switch = it },
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 12.dpToPx() })
                        if (look.value != null) addView(StatListFragment.valueView(context).apply {
                            text = look.value
                            alpha = 1f
                            setTextColor(accent)
                        })
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    fun mark(sign: String, color: Int) = addView(TextView(context, null, 0, R.style.TextSmall).apply {
                        text = sign
                        textSize = Style.TEXT_TITLE
                        setTextColor(color)
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = 32.dpToPx()
                        setPadding(12.dpToPx(), 0, 0, 0)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    })
                    if (look.opens) mark("›", accent)
                    if (look.drags) mark("≡", page.faint(150))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                if (look.desc.isNotEmpty()) addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = look.desc
                    textSize = Style.TEXT_SMALL
                    setTextColor(page.faint(150))
                    minLines = 2
                })
            }
            addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (tap != null) setOnClickListener { tap() }
        }
        return LineView(row) {
            switch?.let { s ->
                s.toggle()
                s.isChecked
            }
        }
    }
}
