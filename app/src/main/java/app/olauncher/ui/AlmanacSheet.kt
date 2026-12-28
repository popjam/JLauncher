package app.olauncher.ui

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.AlmanacCharacter
import app.olauncher.t3.AlmanacEntry
import app.olauncher.t3.AlmanacStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object AlmanacSheet {

    private const val PICTURE_DP = 150
    private var checking = false

    fun showIfDue(fragment: Fragment, where: String) {
        val context = fragment.context ?: return
        if (checking || !AlmanacStore.due(context)) return
        val moment = AlmanacStore.moment(context)
        if (moment == AlmanacStore.OFF) return AlmanacStore.announced(context)
        if (moment != where || DefensivePrompt.quiet(context) || RowGate.refusesQuietly(context, AlmanacPages.PATH)) return
        checking = true
        val app = context.applicationContext
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val found = try {
                withContext(Dispatchers.IO) {
                    val number = AlmanacStore.newest(app)
                    AlmanacStore.index(app).entry(number)?.let { it to AlmanacStore.character(app, number) }
                }
            } finally {
                checking = false
            }
            if (found != null) show(fragment, found.first, found.second)
        }
    }

    private fun ready(fragment: Fragment): Boolean = fragment.isResumed && fragment.view != null && !Sheet.anyShown() &&
        (fragment is AlmanacFragment || runCatching { fragment.findNavController().currentDestination?.id == R.id.mainFragment }.getOrDefault(false))

    private fun show(fragment: Fragment, entry: AlmanacEntry, character: AlmanacCharacter?) {
        if (!ready(fragment)) return
        val context = fragment.requireContext()
        Sheet(context).staysOnHome().setTitle(R.string.almanac_new).setView(body(context, entry, character))
            .setPositiveButton(R.string.almanac_open) { _, _ -> if (fragment.isAdded) Nav.open(fragment, AlmanacPages.character(entry.number, entry.name)) }
            .show()
        AlmanacStore.announced(context)
    }

    private fun body(context: Context, entry: AlmanacEntry, character: AlmanacCharacter?) = LinearLayout(context).apply {
        val look = AlmanacInk(context)
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        fun fit(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top.dpToPx() }
        fun line(words: String, sp: Float, color: Int) = TextView(context, null, 0, R.style.TextLarge).apply {
            text = words
            textSize = sp
            gravity = Gravity.CENTER
            setTextColor(color)
        }
        addView(AlmanacPortrait(context, PICTURE_DP.dpToPx(), moves = true).apply {
            show(character?.normal ?: entry.look, character?.bubble)
            running = true
        }, fit(0))
        addView(AlmanacNumber(context, entry.number.toString(), 2f, look.accent), fit(12))
        addView(line(entry.name, Style.TEXT_LARGE, look.ink), fit(4))
        if (entry.what.isNotBlank()) addView(line(entry.what, Style.TEXT_BODY, look.ink).apply { alpha = 0.6f }, fit(0))
    }
}
