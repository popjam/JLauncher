package app.olauncher.ui

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.Defensive
import app.olauncher.helper.Defensive.Fix
import app.olauncher.helper.Defensive.Habit
import app.olauncher.helper.DefensiveCheck
import app.olauncher.helper.DefensiveStore
import app.olauncher.helper.Formats
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.Sleep
import app.olauncher.helper.dpToPx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime

object DefensivePrompt {

    private const val AFTER_APP_MS = 60_000L

    private var showing: Sheet? = null
    private var checking = false

    fun showIfDue(fragment: Fragment) {
        val context = fragment.context ?: return
        if (checking || showing?.isShowing == true || !DefensiveStore.on(context)) return
        if (quiet(context)) return
        checking = true
        val app = context.applicationContext
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val due = withContext(Dispatchers.IO) { runCatching { DefensiveCheck.due(app) }.getOrDefault(emptyList()) }
            checking = false
            if (due.isNotEmpty()) show(fragment, due)
        }
    }

    private fun quiet(context: Context): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audio?.mode in setOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_RINGTONE)) return true
        val last = MyAccessibilityService.lastApp
        return last != null && System.currentTimeMillis() - MyAccessibilityService.lastAppLeft < AFTER_APP_MS && DefensiveCheck.mapsOrCamera(context, last)
    }

    private fun canShow(fragment: Fragment): Boolean =
        fragment.isResumed && fragment.view != null && !Sheet.anyShown() &&
            runCatching { fragment.findNavController().currentDestination?.id == R.id.mainFragment }.getOrDefault(false)

    private fun show(fragment: Fragment, queue: List<Defensive.Suggestion>) {
        if (queue.isEmpty() || !canShow(fragment)) return
        val context = fragment.requireContext()
        val s = queue.first()
        val rest = queue.drop(1)
        val next = {
            Handler(Looper.getMainLooper()).postDelayed({ if (fragment.isAdded) show(fragment, rest) }, 250)
        }
        lateinit var sheet: Sheet
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            s.options.forEachIndexed { i, fix ->
                addView(Button(context, null, 0, R.style.AppDialogButton_Boxed).apply {
                    text = label(context, fix)
                    stateListAnimator = null
                    isSingleLine = true
                    minWidth = 0
                    minimumWidth = 0
                    setPadding(4.dpToPx(), paddingTop, 4.dpToPx(), paddingBottom)
                    TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 10, 15, 1, TypedValue.COMPLEX_UNIT_SP)
                    setOnClickListener {
                        DefensiveCheck.accept(context.applicationContext, s, fix)
                        sheet.dismiss()
                        next()
                    }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = 8.dpToPx() })
            }
        }
        sheet = Sheet(context)
            .setMascot(Mascot.WARNING)
            .setTitle(title(context, s))
            .setMessage(ask(context, s))
            .setView(row)
            .setNegativeButton(R.string.defensive_not_now) { _, _ ->
                DefensiveCheck.decline(context.applicationContext, s)
                next()
            }
            .setOnDismissListener { if (showing === sheet) showing = null }
        showing = sheet.show()
    }

    private fun label(context: Context, fix: Fix): String = when (fix) {
        is Fix.Lockdown -> Formats.duration(fix.ms)
        is Fix.Lock -> context.resources.getQuantityString(R.plurals.defensive_days, fix.days, fix.days)
        is Fix.Nightly -> context.resources.getQuantityString(R.plurals.defensive_nights, fix.nights, fix.nights)
        is Fix.Mornings -> Formats.time(context, fix.end)
    }

    private fun dollars(cents: Long) = "$" + (cents + 50) / 100

    fun title(context: Context, s: Defensive.Suggestion): String = when (s.habit) {
        Habit.APP -> context.getString(R.string.defensive_title_app, s.subject, Formats.duration(s.amount), s.days, s.of)
        Habit.SCREEN -> context.getString(R.string.defensive_title_screen, Formats.duration(s.amount), s.days, s.of)
        Habit.LATE -> context.getString(R.string.defensive_title_late, Formats.time(context, LocalTime.of(Sleep.LATE_HOUR, 0)), s.days, s.of)
        Habit.MORNING -> context.getString(R.string.defensive_title_morning, s.days, s.of)
        Habit.SPEND -> if (s.days >= 3) context.getString(R.string.defensive_title_spend_run, s.days)
            else context.getString(R.string.defensive_title_spend_week, dollars(s.amount), dollars(app.olauncher.helper.Spending.weekLimitCents(context)))
    }

    fun ask(context: Context, s: Defensive.Suggestion): String = when (val fix = s.options.first()) {
        is Fix.Lock -> if (s.habit == Habit.SPEND) context.getString(R.string.defensive_ask_spend) else context.getString(R.string.defensive_ask_app, s.subject)
        is Fix.Lockdown -> context.getString(R.string.defensive_ask_screen)
        is Fix.Nightly -> context.getString(R.string.defensive_ask_late, Formats.timeRange(context, fix.start, fix.end))
        is Fix.Mornings -> context.getString(R.string.defensive_ask_morning, Formats.time(context, fix.start))
    }
}
