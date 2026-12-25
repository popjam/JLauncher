package app.olauncher.helper

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.data.BackupManager
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

object RowNames {

    const val PREFS = "row_names"
    const val NAME_MAX = 40
    private const val ALL = "all"
    private const val DRAWINGS = "drawings"
    private const val SALT = "salt"

    private val ROW_ONLY = listOf("rowPageFragment|", "row|", "setting|")

    data class Entry(val name: String? = null, val was: String = "", val grid: String? = null) {
        val empty get() = name == null && grid == null
    }

    fun clean(raw: String, max: Int = NAME_MAX): String = raw.replace(Regex("\\s+"), " ").trim().take(max).trim()

    fun renamed(all: Map<String, Entry>, key: String, original: String, typed: String): Map<String, Entry> {
        val name = clean(typed).takeIf { it.isNotEmpty() && it != original }
        return put(all, key, (all[key] ?: Entry()).copy(name = name, was = original))
    }

    fun drawn(all: Map<String, Entry>, key: String, original: String, grid: String?): Map<String, Entry> =
        put(all, key, (all[key] ?: Entry()).copy(grid = grid, was = original))

    fun put(all: Map<String, Entry>, key: String, entry: Entry?): Map<String, Entry> =
        if (entry == null || entry.empty) all - key else all + (key to entry)

    fun titles(all: Map<String, Entry>): Map<String, Entry> =
        all.entries.filter { (key, e) -> e.was.isNotBlank() && ROW_ONLY.none { key.startsWith(it) } }
            .groupBy({ it.value.was }, { it.value }).filterValues { it.toSet().size == 1 }.mapValues { it.value.first() }

    fun read(saved: String?): Map<String, Entry> {
        val o = runCatching { JSONObject(saved ?: "{}") }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, Entry>()
        o.keys().forEach { key ->
            val e = o.optJSONObject(key) ?: return@forEach
            val entry = Entry(clean(e.optString("name")).ifEmpty { null }, e.optString("was"), e.optString("grid").ifEmpty { null }?.let(HomeLook::cleanGrid))
            if (!entry.empty) out[key] = entry
        }
        return out
    }

    fun write(all: Map<String, Entry>): String = JSONObject().apply {
        all.forEach { (key, e) ->
            put(key, JSONObject().put("was", e.was).apply {
                e.name?.let { put("name", it) }
                e.grid?.let { put("grid", it) }
            })
        }
    }.toString()

    private val PASSING_SOURCES = listOf("massage.", "money.purchases", "snapshot", "jlauncher.changes", "places.", "place.suggestion", "newsletter.issues",
        "newsletter.subreddits", "newsletter.run", "goosepipe.updates", "t3.inbox", "t3.old", "t3.changes", "t3.added", "t3.skills", "t3.update", "t3.projects",
        "t3.order", "tama.editor", "journal", "day", "overview.insight", "overview.picked", "lockdown.stopped")
    private val PASSING_STARTS = listOf("day", "night", "on2", "hour", "change", "stretch", "step:", "activity:", "wait:", "build:", "session:", "lane:", "buy/", "call/",
        "app/", "music/", "walk/", "once:", "out:", "closed:", "off:", "reason:", "status/", "app:", "spot", "clip:", "f:", "#", "place", "group:")
    private val PASSING_KEYS = setOf("note", "earlier", "picked", "openDay", "offline", "none", "checked", "signedOut", "unavailable", "loadFailed", "rowFailed",
        "blocked", "pair", "map", "headline", "stop", "running", "add", "all", "make", "clear", "waiting", "chart", "updated")
    private val NUMBERED = Regex("(face|group)\\d+")
    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

    fun keepsRow(source: String, row: String): Boolean {
        if (row.isBlank() || row in PASSING_KEYS || row.none { it.isLetter() } || DATE.containsMatchIn(row) || NUMBERED.matches(row)) return false
        if (PASSING_SOURCES.any { if (it.endsWith(".")) source.startsWith(it) else source == it }) return false
        return PASSING_STARTS.none { row.startsWith(it) } || row in KEPT_WORDS
    }

    private val KEPT_WORDS = setOf("days", "hours", "places", "daily", "changes")

    private val PASSING_SETTINGS = listOf("add", "none", "new", "schedule.", "trigger.", "running.", "off.", "item.", "wifi.", "name.", "hidden.", "app:", "limit:",
        "t3.set.", "group:", "found.")

    fun keepsSetting(key: String): Boolean = key.isNotBlank() && '\u0000' !in key && !key.startsWith("unhideAll") && PASSING_SETTINGS.none { key.startsWith(it) } && key != "noApps"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private class Kept(val saved: String?, val all: Map<String, Entry>) {
        val titles by lazy { titles(all) }
    }

    @Volatile private var kept: Kept? = null

    private fun now(c: Context): Kept {
        val saved = prefs(c).getString(ALL, null)
        kept?.let { if (it.saved == saved) return it }
        return Kept(saved, read(saved)).also { kept = it }
    }

    fun all(c: Context): Map<String, Entry> = now(c).all

    fun of(c: Context, key: String?): Entry? = key?.let { all(c)[it] }

    fun titled(c: Context, title: String): Entry? = now(c).let { if (it.all.isEmpty()) null else it.titles[title] }

    @Synchronized
    private fun change(c: Context, by: (Map<String, Entry>) -> Map<String, Entry>) {
        val before = all(c)
        val next = by(before)
        if (next == before) return
        prefs(c).edit().apply { if (next.isEmpty()) remove(ALL) else putString(ALL, write(next)) }.apply()
        BackupManager.requestSync(c)
        changed()
    }

    fun rename(c: Context, key: String, original: String, typed: String) = change(c) { renamed(it, key, original, typed) }

    fun setGrid(c: Context, key: String, original: String, grid: String?) = change(c) { drawn(it, key, original, grid) }

    fun set(c: Context, key: String, entry: Entry?) = change(c) { put(it, key, entry) }

    fun move(c: Context, from: String, to: String) {
        if (from != to) of(c, from)?.let { entry -> change(c) { put(put(it, from, null), to, entry) } }
    }

    fun drawings(c: Context, key: String): List<IconRules.Drawing> = IconRules.readDrawings(prefs(c).getString(DRAWINGS, null))[key].orEmpty()

    @Synchronized
    fun remember(c: Context, key: String, drawing: IconRules.Drawing) {
        val all = IconRules.readDrawings(prefs(c).getString(DRAWINGS, null)).toMutableMap()
        all[key] = IconRules.remember(all[key].orEmpty(), drawing.copy(color = null))
        prefs(c).edit().putString(DRAWINGS, IconRules.writeDrawings(all)).apply()
        BackupManager.requestSync(c)
    }

    @Synchronized
    fun packageOf(c: Context, key: String): String {
        val salt = prefs(c).getString(SALT, null) ?: UUID.randomUUID().toString().also { prefs(c).edit().putString(SALT, it).apply() }
        return IconRules.rowPackage(salt, key)
    }

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun listen(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun unlisten(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun changed() {
        main.post { listeners.forEach { it() } }
    }
}
