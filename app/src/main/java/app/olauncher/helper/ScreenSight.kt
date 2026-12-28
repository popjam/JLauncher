package app.olauncher.helper

import android.content.Context
import android.os.Build
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.olauncher.t3.SightRules
import app.olauncher.t3.T3QuickStore
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object ScreenSight {

    private const val LIMIT_MS = 200L
    private val worker = Executors.newCachedThreadPool { r -> Thread(r, "screen-sight") }

    var launcher: (() -> Boolean?)? = null

    fun allowed(context: Context): Boolean {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !T3QuickStore.screenOnOpen(app)) return false
        val service = MyAccessibilityService.service as? MyAccessibilityService ?: return false
        val seen = SightRules.Seen(true, service.coversScreen, launcher?.invoke(), app.packageName, service.frontPackage)
        if (seen.covered || seen.launcher != null) return SightRules.takes(seen) { true }
        val look = worker.submit(Callable {
            val focused = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            val apps = service.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.map { it.root?.packageName?.toString() }
            SightRules.takes(seen.copy(apps = apps, password = focused != null && (focused.isPassword || passwordType(focused.inputType)))) { isPrivate(app, it) }
        })
        return runCatching { look.get(LIMIT_MS, TimeUnit.MILLISECONDS) }.getOrDefault(false)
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
