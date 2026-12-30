package app.olauncher.helper

import android.content.Context
import app.olauncher.data.Prefs

object AssistantLockdown {

    const val PKG = "app.olauncher.assistant.chat"
    const val NAME = "Assistant chat"
    const val ID = "a_assistantchat"

    const val PHONE_SETTING = "lockdown.assistantPhone"
    const val MAC_SETTING = "lockdown.assistantMac"
    val SETTINGS = setOf(PHONE_SETTING, MAC_SETTING)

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

    fun refusesChange(id: String, old: BlockItems.State, new: BlockItems.State, held: Boolean) =
        held && id == ID && BlockItems.loosens(old, new)

    fun ticked(items: Map<String, BlockItems.Item>, device: Lockdown.Device) = BlockItems.state(items[ID], device) != BlockItems.State.OFF

    fun switched(items: Map<String, BlockItems.Item>, device: Lockdown.Device, on: Boolean, now: Long): Map<String, BlockItems.Item> =
        if (on == ticked(items, device)) items
        else BlockItems.setState(items, BlockItems.Kind.APP, NAME, device, if (on) BlockItems.State.ON else BlockItems.State.OFF, now, pkg = PKG)

    private val PAGES = listOf("assistant", "settings/memories", "settings/changes", "settings/jobs")

    fun blocksPath(address: String?): Boolean {
        val rest = address?.trim()?.substringBefore(' ')?.substringAfter("://") ?: return false
        val path = rest.substringAfter('/', "").substringBefore('?').substringBefore('#').trim('/').lowercase()
        return PAGES.any { path == it || path.startsWith("$it/") }
    }
}
