package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.QuickKey
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3PillStyle
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.T3SideButton
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Pa
import app.olauncher.ui.t3ui.ActionPills

internal object QuickSheetSettings {

    const val PATH = "t3/assistant"

    fun title(context: Context) = context.getString(R.string.t3_quick_sheet)

    val icon get() = T3Pa.GRID

    fun rows(page: SettingsFragment): SettingsBaseFragment.Rows = SettingsBaseFragment.Rows(
        page.row("t3.link.side", page.requireContext().getString(R.string.t3_side_button), R.string.info_t3_settings_open, control = Control.Opens) {
            Nav.open(page, T3SettingsLists.route(page, "side"))
        },
    )

    fun label(b: T3SideButton): Int = when (b) {
        T3SideButton.CHAT -> R.string.t3s_opens_chat
        T3SideButton.CARD -> R.string.t3s_opens_card
        T3SideButton.VOICE -> R.string.t3s_opens_voice
    }

    fun styleLabel(s: T3PillStyle): Int = when (s) {
        T3PillStyle.COLOUR -> R.string.t3s_pill_colour
        T3PillStyle.OUTLINE -> R.string.t3s_pill_outline
    }
}

internal object T3SideKey {

    fun learn(page: SettingsFragment) {
        val context = page.requireContext()
        if (T3QuickStore.keyCode(context) != 0) {
            T3QuickStore.setKeyCode(context, 0)
            MyAccessibilityService.service?.let { QuickKey.apply(it) }
            return page.render()
        }
        val service = MyAccessibilityService.service ?: return context.showToast(context.getString(R.string.t3s_accessibility_off))
        T3QuickStore.startLearning()
        QuickKey.apply(service)
        context.showToast(context.getString(R.string.t3s_key_press))
        val stop = Runnable {
            if (!T3QuickStore.learning) return@Runnable
            T3QuickStore.stopLearning()
            MyAccessibilityService.service?.let { QuickKey.apply(it) }
        }
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ stop.run(); MyAccessibilityService.service?.let { QuickKey.apply(it) } }, T3QuickStore.LEARN_MS)
        page.viewLifecycleOwner.lifecycle.addObserver(object : androidx.lifecycle.LifecycleEventObserver {
            override fun onStateChanged(source: androidx.lifecycle.LifecycleOwner, event: androidx.lifecycle.Lifecycle.Event) {
                if (event != androidx.lifecycle.Lifecycle.Event.ON_STOP && event != androidx.lifecycle.Lifecycle.Event.ON_DESTROY) return
                source.lifecycle.removeObserver(this)
                stop.run()
            }
        })
        page.view?.postDelayed({ if (page.isAdded) page.render() }, 6000)
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
}

internal object T3OrderList {

    fun kept(context: Context) = T3Store(context).projectsJson?.let { runCatching { T3Models.projects(it) }.getOrNull() }.orEmpty()
}
