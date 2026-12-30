package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.QuickKey
import app.olauncher.helper.ScreenSight
import app.olauncher.helper.showToast
import app.olauncher.t3.T3LineControl
import app.olauncher.t3.T3LineShow
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3Page
import app.olauncher.t3.T3PageLine
import app.olauncher.t3.T3PageRules
import app.olauncher.t3.T3PillStyle
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.GlassLook
import app.olauncher.t3.T3SideButton
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Pa
import app.olauncher.ui.t3ui.ActionPills

internal object QuickSheetSettings {

    const val PATH = "t3/assistant"
    const val PRIVATE_APPS = "pa.privateApps"

    fun title(context: Context) = context.getString(R.string.t3_quick_sheet)

    val icon get() = T3Pa.GRID

    fun rows(page: SettingsFragment): SettingsBaseFragment.Rows = SettingsBaseFragment.Rows(
        page.row("t3.link.side", page.requireContext().getString(R.string.t3_side_button), R.string.info_t3_settings_open, control = Control.Opens) {
            Nav.open(page, T3SettingsLists.route(page, "side"))
        },
    )

    fun withOverlay(context: Context, page: T3Page): T3Page = if (page.id != "side") page else T3PageRules.withPhone(page, listOf(
        T3PageLine("side/screen-picture", context.getString(R.string.t3s_screen_on_open), context.getString(R.string.t3s_screen_on_open_info),
            T3LineControl.Phone("pa.screenOnOpen", switch = true, show = T3LineShow())),
        T3PageLine("side/private-apps", context.getString(R.string.t3s_private_apps), context.getString(R.string.t3s_private_apps_info),
            T3LineControl.Phone(PRIVATE_APPS, switch = false, show = T3LineShow(count = "apps"))),
    ))

    fun pickPrivateApps(page: SettingsFragment, title: String) {
        val context = page.requireContext()
        val chosen = ScreenSight.privateApps(context)
        val installed = ScreenSight.installed(context)
        val apps = (installed + (chosen - installed.keys).associateWith { it }).entries.sortedWith(compareBy({ it.key !in chosen }, { it.value.lowercase() }))
        val checked = BooleanArray(apps.size) { apps[it].key in chosen }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title)
            .setMultiChoiceItems(apps.map { it.value }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(R.string.okay) { _, _ ->
                ScreenSight.setPrivateApps(context, apps.indices.filter { checked[it] }.map { apps[it].key }.toSet())
                page.render()
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    fun label(look: GlassLook): Int = when (look) {
        GlassLook.CLEAR -> R.string.t3s_glass_clear
        GlassLook.LIGHT -> R.string.t3s_glass_light
        GlassLook.HEAVY -> R.string.t3s_glass_heavy
        GlassLook.MESSAGES -> R.string.t3s_glass_messages
        GlassLook.PANEL -> R.string.t3s_glass_panel
        GlassLook.FADE -> R.string.t3s_glass_fade
    }

    fun label(b: T3SideButton): Int = when (b) {
        T3SideButton.GLASS -> R.string.t3s_opens_glass
        T3SideButton.OVERLAY -> R.string.t3s_opens_overlay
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
