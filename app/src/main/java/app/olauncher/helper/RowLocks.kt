package app.olauncher.helper

import android.content.Context
import org.json.JSONObject

object RowLocks {

    private val NEVER = setOf(
        "mainFragment", "projectListFragment", "hiddenFragment", "pauseFragment", "t3RequestFragment",
        "newsletterScheduleFragment", "appListFragment",
    )
    private val NEVER_FOLDERS = setOf("massage", "jlauncher")
    private val LOCKDOWN_WORDS = listOf("settings", "lockdown", "massage")
    private const val PROJECT_WITH_ALL = "massage"

    val WHILE_LOCKED = setOf("lock", "unhide")

    fun allowed(page: String, source: String? = null, path: String? = null): Boolean {
        if (page.isBlank() || page in NEVER) return false
        if (LOCKDOWN_WORDS.any { page.contains(it, ignoreCase = true) }) return false
        if (source != null && (source.startsWith(PROJECT_WITH_ALL, ignoreCase = true) || source.startsWith("lockdown", ignoreCase = true))) return false
        val first = path?.substringBefore('/').orEmpty()
        if (path != null && path in NEVER_FOLDERS) return false
        return !first.startsWith(PROJECT_WITH_ALL, ignoreCase = true)
    }

    private val REACHED_ELSEWHERE = setOf("stats")

    private fun home(page: String, source: String?, path: String?, old: Boolean, elsewhere: Boolean): String? = when {
        path != null -> path
        page == "t3SummaryFragment" || page == "t3QuizFragment" -> if (elsewhere) "t3" else if (old) "t3/old" else "t3/inbox"
        page == "goosepipeUpdateFragment" || source == "t3.update" -> if (elsewhere) "t3" else "t3/updates"
        page == "t3NewUpdateFragment" -> "t3"
        source != null && source.startsWith("t3.stats") -> "t3/stats"
        source != null && source.startsWith("t3.usage") -> "t3/usage"
        source != null && source.startsWith("t3.") -> "t3"
        page == "newsletterRunFragment" || page == "newsletterCustomRunFragment" || source == "newsletter.run" -> "newsletter/run"
        page == "newsletterStoriesFragment" || page == "newsletterReaderFragment" -> "newsletter/issues"
        page == "newsletterSubredditsFragment" -> "newsletter/subreddits"
        page == "newsletterFragment" -> "newsletter"
        page == "meowfiaCardFragment" || source != null && source.startsWith("meowfia.") -> "meowfia"
        page in setOf("tamaStatsFragment", "tamaEncyclopediaPageFragment", "tamaViewerFragment") || source != null && source.startsWith("tama.") -> "tama"
        page == "jlauncherUseFragment" || source == "jlauncher.use" -> "jlauncher/use"
        else -> null
    }

    fun over(page: String, source: String? = null, path: String? = null, old: Boolean = false, elsewhere: Boolean = false): List<String> {
        if (page in NEVER) return emptyList()
        val home = home(page, source, path, old, elsewhere) ?: return emptyList()
        val parts = home.split('/')
        if (parts.first() in REACHED_ELSEWHERE) return emptyList()
        return parts.indices.map { parts.take(it + 1).joinToString("/") }
    }

    fun behindLock(folder: String, locked: Boolean, children: List<String>): List<String> =
        if (locked && folder == "t3") children.filter { it == "inbox" } else children

    fun key(page: String, thing: String): String = "$page|$thing"

    fun host(key: String, row: String): String? =
        key.takeIf { page(it) == "rowPageFragment" }?.substringAfter('|')?.takeIf { it.endsWith("/$row") }?.removeSuffix("/$row")

    fun page(key: String): String = key.substringBefore('|')

    fun add(locks: Map<String, AppLocks.Lock>, key: String, addMs: Long, now: AppLocks.Now): Map<String, AppLocks.Lock> {
        if (addMs <= 0L) return locks
        val total = (locks[key]?.let { AppLocks.msLeft(it, now) }?.coerceAtLeast(0L) ?: 0L) + addMs
        return locks + (key to AppLocks.Lock(now.wall + total, now.elapsed + total, now.boot))
    }

    fun until(locks: Map<String, AppLocks.Lock>, key: String, now: AppLocks.Now): Long? =
        locks[key]?.let { AppLocks.msLeft(it, now) }?.takeIf { it > 0L }?.let { now.wall + it }

    fun <K> unlocked(keys: List<K>, opened: K?, locked: (K) -> Boolean): List<K> = keys.filter { it == opened || !locked(it) }

    private const val FILE = "row_locks"
    private const val LOCKS = "locks"
    private const val NAMES = "names"

    private fun store(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Volatile private var cache: Pair<String, Map<String, AppLocks.Lock>>? = null

    private fun stored(context: Context): Map<String, AppLocks.Lock> {
        val text = store(context).getString(LOCKS, "") ?: ""
        cache?.takeIf { it.first == text }?.let { return it.second }
        return AppLocks.decode(text.ifEmpty { null }).also { cache = text to it }
    }

    private fun names(context: Context): JSONObject =
        runCatching { JSONObject(store(context).getString(NAMES, null) ?: "{}") }.getOrDefault(JSONObject())

    fun until(context: Context, key: String): Long? {
        val locks = stored(context)
        return if (locks.isEmpty()) null else until(locks, key, AppLocks.now(context))
    }

    fun any(context: Context): Boolean = stored(context).isNotEmpty()

    class Live(val key: String, val name: String, val until: Long)

    fun live(context: Context): List<Live> {
        val locks = stored(context)
        if (locks.isEmpty()) return emptyList()
        val names = names(context)
        return AppLocks.live(locks, AppLocks.now(context)).map { (key, until) -> Live(key, names.optString(key), until) }.sortedBy { it.until }
    }

    @Synchronized
    fun lock(context: Context, key: String, name: String, ms: Long): Long? {
        val now = AppLocks.now(context)
        val before = stored(context)
        val after = AppLocks.prune(add(before, key, ms, now), now)
        val names = names(context)
        names.keys().asSequence().toList().filter { it !in after }.forEach { names.remove(it) }
        names.put(key, name)
        store(context).edit().putString(LOCKS, AppLocks.encode(after)).putString(NAMES, names.toString()).apply()
        android.os.Handler(android.os.Looper.getMainLooper()).post { listeners.toList().forEach { it(key) } }
        return until(after, key, now)
    }

    internal fun forgetAll(context: Context) {
        store(context).edit().clear().apply()
    }

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(String) -> Unit>()

    fun listen(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    fun unlisten(listener: (String) -> Unit) {
        listeners.remove(listener)
    }
}
