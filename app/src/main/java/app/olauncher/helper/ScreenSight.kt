package app.olauncher.helper

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.olauncher.t3.SightRules
import app.olauncher.t3.T3QuickStore
import java.util.concurrent.Callable
import java.util.concurrent.Executors

object ScreenSight {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newCachedThreadPool { r -> Thread(r, "screen-sight") }

    var launcher: (() -> Boolean?)? = null

    fun look(context: Context): Look? {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !T3QuickStore.screenOnOpen(app)) return null
        val service = MyAccessibilityService.service as? MyAccessibilityService ?: return null
        val seen = SightRules.Seen(true, service.coversScreen, launcher?.invoke(), app.packageName, service.frontPackage)
        if (seen.covered || seen.launcher != null) return if (SightRules.takes(seen) { true }) Look { it(true) } else null
        val windows = service.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val answer = worker.submit(Callable {
            val roots = windows.map { it.root }
            val focused = roots.mapNotNull { it?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
            val whole = seen.copy(apps = roots.map { it?.packageName?.toString() }, password = focused.any { it.isPassword || passwordType(it.inputType) })
            SightRules.takes(whole) { isPrivate(app, it) }
        })
        return Look { then ->
            worker.execute {
                val yes = runCatching { answer.get() }.getOrDefault(false)
                main.post { then(yes) }
            }
        }
    }

    fun interface Look {
        fun then(answer: (Boolean) -> Unit)
    }

    fun isPrivate(context: Context, pkg: String): Boolean {
        val name = runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrDefault("")
        val edits = T3QuickStore.privateEdits(context)
        return SightRules.private(pkg, name, edits.added, edits.removed)
    }

    fun installed(context: Context): Map<String, String> = DefensiveCheck.launchable(context).entries.associate { it.value to it.key }

    fun privateApps(context: Context): Set<String> {
        val edits = T3QuickStore.privateEdits(context)
        return SightRules.list(installed(context), edits.added, edits.removed)
    }

    fun setPrivateApps(context: Context, wanted: Set<String>) =
        T3QuickStore.setPrivateEdits(context, SightRules.edits(installed(context), wanted, T3QuickStore.privateEdits(context)))

    fun packageOf(context: Context, name: String): String? {
        val text = name.trim()
        if (text in T3QuickStore.privateEdits(context).added) return text
        if (text.contains('.') && runCatching { context.packageManager.getApplicationInfo(text, 0) }.isSuccess) return text
        return installed(context).entries.firstOrNull { it.value.equals(text, true) }?.key
    }

    fun passwordType(type: Int): Boolean {
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }
}
