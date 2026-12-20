package app.olauncher.t3

import android.content.Context
import org.json.JSONArray

object T3PushIds {
    const val KEEP = 50
    private const val PREFS = "t3push"
    private const val KEY = "seen"
    private val lock = Any()

    fun remember(seen: List<String>, pushId: String): List<String>? =
        if (pushId in seen) null else (seen + pushId).takeLast(KEEP)

    fun alreadyRead(message: T3PushMessage, readTurns: Set<String>): Boolean {
        val kind = message.itemKind
        if (kind != T3Kind.DONE && kind != T3Kind.STOPPED) return false
        val thread = message.threadId ?: return false
        val turn = message.turnId ?: return false
        return "$thread/$turn" in readTurns
    }

    fun firstTime(context: Context, pushId: String): Boolean = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = runCatching { JSONArray(prefs.getString(KEY, "[]")).let { a -> List(a.length()) { a.getString(it) } } }
            .getOrDefault(emptyList())
        val next = remember(seen, pushId) ?: return false
        prefs.edit().putString(KEY, JSONArray(next).toString()).commit()
        true
    }
}
