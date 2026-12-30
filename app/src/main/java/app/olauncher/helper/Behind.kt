package app.olauncher.helper

import android.content.Context
import app.olauncher.helper.usageStats.ComponentForegroundStat

object BehindRules {

    data class Span(val pkg: String, val from: Long, val to: Long)

    private const val KEEP_MS = 11L * 24 * 60 * 60_000L
    private const val MOST = 600

    fun kept(spans: List<Span>, now: Long): List<Span> = spans.filter { it.to > it.from && it.to > now - KEEP_MS }.takeLast(MOST)

    fun within(spans: List<Span>, start: Long, end: Long): List<Span> = spans.mapNotNull {
        val from = maxOf(it.from, start)
        val to = minOf(it.to, end)
        if (to > from) Span(it.pkg, from, to) else null
    }

    fun write(spans: List<Span>): String = spans.joinToString(";") { "${it.pkg},${it.from},${it.to}" }

    fun read(text: String?): List<Span> = text.orEmpty().split(';').mapNotNull {
        val parts = it.split(',')
        if (parts.size != 3) return@mapNotNull null
        Span(parts[0], parts[1].toLongOrNull() ?: return@mapNotNull null, parts[2].toLongOrNull() ?: return@mapNotNull null)
    }

    fun front(seen: String?, systemOnTop: Boolean, resumed: () -> String?): String? =
        if (seen != null && !systemOnTop) seen else resumed()

    fun lastResumed(resumed: List<Pair<String, String?>>, skip: Set<String>, counts: (String) -> Boolean): String? =
        resumed.lastOrNull { it.second !in skip && counts(it.first) }?.first

    fun checks(sheetUp: Boolean, toHome: Boolean, sticky: Boolean): Boolean = !sheetUp || (!toHome && !sticky)

    fun counts(front: String?, own: String): String? = front?.takeIf { it != own }
}

object Behind {

    private const val FILE = "behind_window"
    private const val KEY = "spans"

    private class Open(val pkg: String, val from: Long, val close: () -> Unit)

    @Volatile private var open: Open? = null

    val pkg: String? get() = open?.pkg

    @Volatile var unseen: (() -> Unit)? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized
    fun begin(context: Context, pkg: String, close: () -> Unit) {
        val now = System.currentTimeMillis()
        open?.let { if (it.pkg == pkg) return run { open = Open(pkg, it.from, close) } }
        end(context)
        open = Open(pkg, now, close)
    }

    @Synchronized
    fun end(context: Context) {
        unseen = null
        val was = open ?: return
        open = null
        val now = System.currentTimeMillis()
        val spans = BehindRules.kept(BehindRules.read(prefs(context).getString(KEY, null)) + BehindRules.Span(was.pkg, was.from, now), now)
        prefs(context).edit().putString(KEY, BehindRules.write(spans)).apply()
    }

    fun closeFor(pkg: String?) {
        val now = open ?: return
        if (pkg != null && now.pkg == pkg) now.close()
    }

    fun stats(context: Context, start: Long, end: Long): List<ComponentForegroundStat> {
        val now = System.currentTimeMillis()
        val ongoing = open?.let { BehindRules.Span(it.pkg, it.from, now) }
        val all = BehindRules.read(prefs(context).getString(KEY, null)) + listOfNotNull(ongoing)
        return BehindRules.within(all, start, minOf(end, now)).map { ComponentForegroundStat(it.from, it.to, it.pkg) }
    }
}
