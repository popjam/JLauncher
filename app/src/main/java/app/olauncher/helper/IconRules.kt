package app.olauncher.helper

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

object IconRules {

    const val LEASE_MS = 5 * 60_000L
    const val WORDS_MAX = 200
    const val DRAWINGS = 6
    const val ROW = "row"
    private const val AUTO_KEPT = 300

    enum class State { SENDING, WAITING, DRAWING, FAILED }

    data class Ask(
        val id: String, val pkg: String, val user: String, val label: String, val words: String, val was: String?, val base: String, val at: Long,
        val sent: Boolean = false, val takenAt: Long = 0L, val takenSeen: Long = 0L, val error: String? = null, val cancelled: Boolean = false,
        val thing: String = "",
    ) {
        val key get() = if (user.isEmpty()) pkg else "$pkg|$user"
        val open get() = !cancelled && error == null
    }

    data class Drawing(val grid: String, val color: String?)

    class Done(val ask: Ask, val drawing: Drawing)

    class Step(val asks: List<Ask>, val done: List<Done>, val drop: List<String>)

    fun signature(look: HomeLook.AppIcon?): String = listOf(look?.icon, look?.grid, look?.color).joinToString("/") { it ?: "" }

    fun of(asks: List<Ask>, key: String): Ask? = asks.lastOrNull { !it.cancelled && it.key == key }

    fun state(ask: Ask, now: Long): State = when {
        ask.error != null -> State.FAILED
        !ask.sent -> State.SENDING
        ask.takenAt > 0L && now - ask.takenSeen in 0 until LEASE_MS -> State.DRAWING
        else -> State.WAITING
    }

    fun add(asks: List<Ask>, ask: Ask): List<Ask> = cancel(asks, ask.key) + ask

    fun cancel(asks: List<Ask>, key: String): List<Ask> = asks.mapNotNull {
        if (it.key != key || it.cancelled) it else if (it.sent) it.copy(cancelled = true) else null
    }

    fun payload(ask: Ask): JSONObject = JSONObject().put("id", ask.id).put("at", ask.at).put("package", ask.pkg).put("label", ask.label).apply {
        if (ask.words.isNotEmpty()) put("words", ask.words)
        ask.was?.let { put("was", it) }
        if (ask.thing.isNotEmpty()) put("kind", ROW)
    }

    fun rowPackage(salt: String, key: String): String =
        "row." + MessageDigest.getInstance("SHA-256").digest("$salt|$key".toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    fun rowAsk(id: String, pkg: String, key: String, words: String, was: String?, at: Long): Ask =
        Ask(id, pkg, "", words.trim().take(WORDS_MAX), "", was, "", at, thing = key)

    fun drawing(result: JSONObject): Drawing? {
        val grid = result.optString("grid").ifEmpty { null }?.let(HomeLook::cleanGrid) ?: return null
        return Drawing(grid, HomeColors.clean(result.optString("color").ifEmpty { null })?.takeIf { it != HomeColors.AUTO })
    }

    fun step(asks: List<Ask>, requests: JSONObject?, results: JSONObject?, now: Long, failed: String): Step {
        val left = mutableListOf<Ask>()
        val done = mutableListOf<Done>()
        val drop = mutableListOf<String>()
        asks.forEach { ask ->
            val result = results?.optJSONObject(ask.id)
            when {
                !ask.sent || ask.error != null || ask.cancelled -> left += ask
                result != null -> {
                    drop += ask.id
                    val drawing = if (result.optBoolean("ok")) drawing(result) else null
                    if (drawing != null) done += Done(ask, drawing)
                    else left += ask.copy(error = result.optString("error").trim().take(200).ifEmpty { failed })
                }
                requests?.optJSONObject(ask.id) == null -> left += ask.copy(sent = false, takenAt = 0L, takenSeen = 0L)
                else -> {
                    val taken = requests.optJSONObject(ask.id)?.optLong("takenAt") ?: 0L
                    left += if (taken == ask.takenAt) ask else ask.copy(takenAt = taken, takenSeen = now)
                }
            }
        }
        return Step(left, done, drop)
    }

    fun fits(ask: Ask, look: HomeLook.AppIcon?): Boolean = signature(look) == ask.base

    fun drawn(look: HomeLook.AppIcon?, drawing: Drawing): HomeLook.AppIcon = (look ?: HomeLook.AppIcon()).copy(icon = null, grid = drawing.grid, color = drawing.color)

    fun remember(kept: List<Drawing>, drawing: Drawing): List<Drawing> = (listOf(drawing) + kept.filter { it.grid != drawing.grid }).take(DRAWINGS)

    fun before(kept: List<Drawing>, grid: String?): Drawing? = if (grid == null) kept.firstOrNull() else kept.getOrNull(kept.indexOfFirst { it.grid == grid } + 1)

    fun back(look: HomeLook.AppIcon, kept: List<Drawing>): HomeLook.AppIcon? =
        before(kept, look.grid)?.let { drawn(look, it) } ?: if (look.grid == null) null else look.copy(icon = null, grid = null, color = null)

    fun autoKept(asked: List<String>): List<String> = asked.distinct().takeLast(AUTO_KEPT)

    fun wantsAuto(pkg: String, installedAt: Long, since: Long, hasIcon: Boolean, asked: Collection<String>): Boolean =
        since > 0L && installedAt > since && !hasIcon && pkg !in asked

    fun read(saved: String?): List<Ask> {
        val a = runCatching { JSONArray(saved ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            Ask(o.optString("id"), o.optString("pkg"), o.optString("user"), o.optString("label"), o.optString("words"), o.optString("was").ifEmpty { null },
                o.optString("base"), o.optLong("at"), o.optBoolean("sent"), o.optLong("takenAt"), o.optLong("takenSeen"), o.optString("error").ifEmpty { null },
                o.optBoolean("cancelled"), o.optString("thing")).takeIf { it.id.isNotEmpty() && it.pkg.isNotEmpty() }
        }
    }

    fun write(asks: List<Ask>): String = JSONArray(asks.map { a ->
        JSONObject().put("id", a.id).put("pkg", a.pkg).put("user", a.user).put("label", a.label).put("words", a.words).put("was", a.was.orEmpty())
            .put("base", a.base).put("at", a.at).put("sent", a.sent).put("takenAt", a.takenAt).put("takenSeen", a.takenSeen).put("error", a.error.orEmpty())
            .put("cancelled", a.cancelled).put("thing", a.thing)
    }).toString()

    fun readDrawings(saved: String?): Map<String, List<Drawing>> {
        val o = runCatching { JSONObject(saved ?: "{}") }.getOrNull() ?: return emptyMap()
        return o.keys().asSequence().associateWith { key ->
            val a = o.optJSONArray(key) ?: JSONArray()
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::drawing) }
        }.filterValues { it.isNotEmpty() }
    }

    fun writeDrawings(all: Map<String, List<Drawing>>): String = JSONObject().apply {
        all.filterValues { it.isNotEmpty() }.forEach { (key, list) ->
            put(key, JSONArray(list.map { d -> JSONObject().put("grid", d.grid).apply { d.color?.let { put("color", it) } } }))
        }
    }.toString()
}
