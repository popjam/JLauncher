package app.olauncher.helper

import android.content.Context
import app.olauncher.data.Prefs

object AssistantChat {

    const val PKG = "app.olauncher.assistant.chat"
    const val NAME = "Assistant chat"

    enum class Shut { ON_BREAKS_OPEN, ALWAYS }

    fun shut(on: Boolean, onBreak: Boolean, breaksOn: Boolean, blocked: Collection<String>, hard: Collection<String>): Shut? = when {
        !on -> null
        PKG in hard -> Shut.ALWAYS
        onBreak || PKG !in blocked -> null
        breaksOn -> Shut.ON_BREAKS_OPEN
        else -> Shut.ALWAYS
    }

    fun shut(context: Context, prefs: Prefs = Prefs(context)): Shut? {
        val blocked = prefs.lockdownBlockedApps
        if (PKG !in blocked) return null
        if (!Lockdown.isOn(context, prefs)) return null
        return shut(true, Lockdown.onBreak(prefs), Lockdown.breaks(prefs).on, blocked, prefs.lockdownHardApps)
    }

    fun blocksPath(address: String?): Boolean {
        val rest = address?.trim()?.substringBefore(' ')?.substringAfter("://") ?: return false
        val path = rest.substringAfter('/', "").substringBefore('?').substringBefore('#')
        return path.trim('/').substringBefore('/').equals("assistant", ignoreCase = true)
    }
}
