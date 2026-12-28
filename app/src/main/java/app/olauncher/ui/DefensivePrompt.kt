package app.olauncher.ui

import android.content.Context
import android.media.AudioManager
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
import app.olauncher.helper.DefensiveCheck
import app.olauncher.helper.DefensiveStore
import app.olauncher.helper.LockdownSync
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.dpToPx
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.T3AssistantStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object DefensivePrompt {

    private const val AFTER_APP_MS = 60_000L

    private var showing: Sheet? = null
    private var showingId: String? = null
    private var checking = false

    fun showIfDue(fragment: Fragment, onApplied: () -> Unit = {}) {
        val context = fragment.context ?: return
        if (checking || showing?.isShowing == true || !DefensiveStore.on(context) || !LockdownSync.assistantOn(context)) return
        if (quiet(context)) return
        checking = true
        val app = context.applicationContext
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val due = withContext(Dispatchers.IO) { runCatching { DefensiveCheck.current(app) }.getOrNull() }
            checking = false
            if (due != null) show(fragment, due, onApplied)
        }
    }

    fun closeIf(id: String) {
        if (showingId == id) showing?.dismiss()
    }

    internal fun quiet(context: Context): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audio?.mode in setOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_RINGTONE)) return true
        val last = MyAccessibilityService.lastApp
        return last != null && System.currentTimeMillis() - MyAccessibilityService.lastAppLeft < AFTER_APP_MS && DefensiveCheck.mapsOrCamera(context, last)
    }

    private fun canShow(fragment: Fragment): Boolean =
        fragment.isResumed && fragment.view != null && !Sheet.anyShown() &&
            runCatching { fragment.findNavController().currentDestination?.id == R.id.mainFragment }.getOrDefault(false)

    private fun show(fragment: Fragment, s: Defensive.Suggestion, onApplied: () -> Unit) {
        if (!canShow(fragment)) return
        val context = fragment.requireContext()
        if (s.id in DefensiveStore.answered(context)) return
        val known = T3AssistantStore.chat(context) != null || T3AssistantStore.inboxRow(context) != null
        lateinit var sheet: Sheet
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            s.options.forEachIndexed { i, option ->
                addView(Button(context, null, 0, R.style.AppDialogButton_Boxed).apply {
                    text = option.label
                    stateListAnimator = null
                    isSingleLine = true
                    minWidth = 0
                    minimumWidth = 0
                    setPadding(4.dpToPx(), paddingTop, 4.dpToPx(), paddingBottom)
                    TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 10, 15, 1, TypedValue.COMPLEX_UNIT_SP)
                    setOnClickListener {
                        DefensiveCheck.accept(context.applicationContext, s, i)
                        sheet.dismiss()
                        onApplied()
                    }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = 8.dpToPx() })
            }
        }
        sheet = Sheet(context)
            .setFace(T3AssistantStore.face(context) ?: AssistantFace.DEFAULT, T3AssistantStore.name(context).takeIf { known })
            .setTitle(s.title)
            .apply { if (s.body.isNotEmpty()) setMessage(s.body) }
            .setView(row)
            .setNegativeButton(R.string.defensive_not_now) { _, _ -> DefensiveCheck.decline(context.applicationContext, s) }
            .setOnDismissListener { if (showing === sheet) { showing = null; showingId = null } }
        showingId = s.id
        showing = sheet.show()
    }
}
