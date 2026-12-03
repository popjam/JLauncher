package app.olauncher.helper

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Process
import app.olauncher.data.AppModel
import java.util.UUID

/**
 * Websites added from the app list's search: JLauncher's own pinned shortcuts (ids starting "web:"),
 * so they list, sort, rename, delete and go in home slots like the shortcuts other apps pin. Each
 * opens its address in the default browser.
 */
object Websites {

    private const val PREFIX = "web:"

    /** The address [text] would open ("bbc.co.uk" → "https://bbc.co.uk"), or null when it doesn't look like one */
    fun addressFrom(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        val lower = trimmed.lowercase()
        val withScheme = when {
            lower.startsWith("https://") || lower.startsWith("http://") -> trimmed
            "://" in lower -> return null
            else -> "https://$trimmed"
        }
        val host = hostOf(withScheme) ?: return null
        val labels = host.split('.')
        if (labels.size < 2 || labels.any { it.isEmpty() }) return null
        if (!labels.all { label -> label.all { it.isLetterOrDigit() || it == '-' } }) return null
        val tld = labels.last()
        if (tld.length < 2 || !tld.all { it.isLetter() }) return null
        return withScheme
    }

    /** The host of [address], lowercased, without a port; null when there's none */
    fun hostOf(address: String): String? {
        val afterScheme = address.substringAfter("://", "")
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfter('@').substringBefore(':').lowercase()
        return host.ifEmpty { null }
    }

    private val secondLevel = setOf("co", "com", "org", "net", "ac", "gov", "edu", "ltd", "plc", "me")

    /** A name for [address] from its site's name: "https://www.bbc.co.uk/news" → "BBC", "en.wikipedia.org" → "Wikipedia" */
    fun nameFor(address: String): String {
        val host = hostOf(address) ?: return address
        val labels = host.removePrefix("www.").split('.').dropLast(1).toMutableList()
        if (labels.size > 1 && labels.last() in secondLevel) labels.removeAt(labels.lastIndex)
        val site = labels.lastOrNull()?.takeIf { it.isNotEmpty() } ?: return host
        return if (site.length <= 3) site.uppercase() else site.replaceFirstChar { it.uppercase() }
    }

    fun isWebsite(context: Context, app: AppModel): Boolean =
        app is AppModel.PinnedShortcut && app.appPackage == context.packageName && app.shortcutId.startsWith(PREFIX)

    private fun opener(address: String) = Intent(Intent.ACTION_VIEW, Uri.parse(address))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Adds [address] as a website called [name]; the new shortcut, or null when the phone refused it */
    fun add(context: Context, address: String, name: String): AppModel.PinnedShortcut? = runCatching {
        val shortcuts = context.getSystemService(ShortcutManager::class.java)
        val launcher = context.getSystemService(LauncherApps::class.java)
        val user = Process.myUserHandle()
        val id = PREFIX + UUID.randomUUID()
        val info = ShortcutInfo.Builder(context, id)
            .setShortLabel(name)
            .setLongLabel(name)
            .setIntent(opener(address))
            .build()
        // Pinning needs the shortcut published first; once pinned it stays after the dynamic one goes
        if (!shortcuts.addDynamicShortcuts(listOf(info))) return null
        val query = LauncherApps.ShortcutQuery()
            .setPackage(context.packageName)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        val pinned = launcher.getShortcuts(query, user).orEmpty().map { it.id }
        launcher.pinShortcuts(context.packageName, pinned + id, user)
        shortcuts.removeDynamicShortcuts(listOf(id))
        AppModel.PinnedShortcut(
            appLabel = name,
            key = null,
            appPackage = context.packageName,
            shortcutId = id,
            user = user,
        )
    }.onFailure { it.printStackTrace() }.getOrNull()

    /** The address the website [shortcutId] opens */
    fun addressOf(context: Context, shortcutId: String): String? = runCatching {
        context.getSystemService(ShortcutManager::class.java).pinnedShortcuts
            .firstOrNull { it.id == shortcutId }?.intent?.dataString
    }.getOrNull()

    /** Points the website [shortcutId] at [address]; false when the phone refused it */
    fun setAddress(context: Context, shortcutId: String, address: String): Boolean = runCatching {
        val info = ShortcutInfo.Builder(context, shortcutId).setIntent(opener(address)).build()
        context.getSystemService(ShortcutManager::class.java).updateShortcuts(listOf(info))
    }.onFailure { it.printStackTrace() }.getOrDefault(false)
}
