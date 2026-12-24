package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor

enum class T3UsageStatus(val wire: String) {
    OK("ok"), SIGNED_OUT("signedOut"), NEEDS_ACCESS("needsUsageAccess"), ZERO_CAP("zeroSpendCap"),
    UNSUPPORTED("unsupported"), PROBE_FAILED("probeFailed"), COLD("cold");

    companion object {
        fun of(wire: String?): T3UsageStatus = entries.firstOrNull { it.wire == wire } ?: UNSUPPORTED
    }
}

data class T3UsageWindow(
    val id: String,
    val kind: String,
    val label: String,
    val usedPercent: Double,
    val resetsAt: Long?,
    val modelIds: List<String> = emptyList(),
)

data class T3ResetOption(val creditId: String, val label: String, val description: String, val count: Int)

data class T3ResetCredits(val count: Int, val nextCreditId: String?, val options: List<T3ResetOption>)

data class T3UsageProvider(
    val id: String,
    val status: T3UsageStatus,
    val checkedAt: Long?,
    val windows: List<T3UsageWindow>,
    val credits: T3ResetCredits?,
)

data class T3UsageData(val main: String, val providers: List<T3UsageProvider>) {
    fun provider(id: String): T3UsageProvider? = providers.firstOrNull { it.id == id }
}

data class T3UsageLimit(val window: T3UsageWindow, val label: String)

data class T3ResetChoice(val key: String, val creditId: String?, val label: String?, val description: String?, val count: Int)

enum class T3AgeUnit { NOW, MINUTES, HOURS, DAYS }

object T3UsageRules {
    const val CLAUDE = "claudeAgent"
    const val CHATGPT = "codex"
    const val GEMINI = "antigravity"
    val PROVIDERS = listOf(CLAUDE, CHATGPT, GEMINI)

    const val SESSION = "session"
    const val WEEKLY = "weekly"
    private const val LABEL_MAX = 16

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    fun time(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        return runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()
    }

    fun parse(body: String?): T3UsageData? {
        val root = runCatching { JSONObject(body ?: return null) }.getOrNull() ?: return null
        val list = root.optJSONArray("providers") ?: return null
        val providers = (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let(::provider) }
        val main = root.optString("main").takeIf { it in PROVIDERS } ?: CLAUDE
        return T3UsageData(main, PROVIDERS.map { id -> providers.firstOrNull { it.id == id } ?: T3UsageProvider(id, T3UsageStatus.UNSUPPORTED, null, emptyList(), null) })
    }

    fun provider(o: JSONObject): T3UsageProvider? {
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val windows = o.optJSONArray("windows")
        val credits = o.optJSONObject("resetCredits")
        return T3UsageProvider(
            id = id,
            status = T3UsageStatus.of(o.optString("status")),
            checkedAt = time(o.optString("checkedAt").takeIf { !o.isNull("checkedAt") }),
            windows = (0 until (windows?.length() ?: 0)).mapNotNull { i -> windows!!.optJSONObject(i)?.let(::window) },
            credits = credits?.let(::credits),
        )
    }

    private fun window(o: JSONObject): T3UsageWindow? {
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        val models = o.optJSONArray("modelIds")
        return T3UsageWindow(
            id = id,
            kind = o.optString("kind"),
            label = o.optString("label").ifBlank { id },
            usedPercent = o.optDouble("usedPercent", 0.0).takeIf { !it.isNaN() } ?: 0.0,
            resetsAt = time(o.optString("resetsAt").takeIf { o.has("resetsAt") && !o.isNull("resetsAt") }),
            modelIds = (0 until (models?.length() ?: 0)).mapNotNull { i -> models!!.optString(i).takeIf { it.isNotBlank() } },
        )
    }

    private fun credits(o: JSONObject): T3ResetCredits {
        val options = o.optJSONArray("options")
        return T3ResetCredits(
            count = o.optInt("availableCount", 0),
            nextCreditId = o.optString("nextCreditId").takeIf { it.isNotBlank() && !o.isNull("nextCreditId") },
            options = (0 until (options?.length() ?: 0)).mapNotNull { i ->
                val opt = options!!.optJSONObject(i) ?: return@mapNotNull null
                val creditId = opt.optString("creditId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                T3ResetOption(creditId, opt.optString("label"), opt.optString("description"), opt.optInt("availableCount", 0))
            },
        )
    }

    fun toJson(data: T3UsageData): String = JSONObject()
        .put("main", data.main)
        .put("providers", JSONArray().apply { data.providers.forEach { put(toJson(it)) } })
        .toString()

    private fun iso(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString()

    fun toJson(p: T3UsageProvider): JSONObject = JSONObject()
        .put("id", p.id)
        .put("status", p.status.wire)
        .put("checkedAt", p.checkedAt?.let(::iso) ?: JSONObject.NULL)
        .put("windows", JSONArray().apply {
            p.windows.forEach { w ->
                put(JSONObject().put("id", w.id).put("kind", w.kind).put("label", w.label).put("usedPercent", w.usedPercent)
                    .apply {
                        w.resetsAt?.let { put("resetsAt", iso(it)) }
                        if (w.modelIds.isNotEmpty()) put("modelIds", JSONArray(w.modelIds))
                    })
            }
        })
        .put("resetCredits", p.credits?.let { c ->
            JSONObject().put("availableCount", c.count).apply { c.nextCreditId?.let { put("nextCreditId", it) } }
                .put("options", JSONArray().apply {
                    c.options.forEach { put(JSONObject().put("creditId", it.creditId).put("label", it.label).put("description", it.description).put("availableCount", it.count)) }
                })
        } ?: JSONObject.NULL)

    private fun blank(p: T3UsageProvider) = p.windows.isEmpty() && (p.status == T3UsageStatus.COLD || p.status == T3UsageStatus.PROBE_FAILED)

    fun merge(kept: T3UsageData?, fresh: T3UsageData): T3UsageData {
        if (kept == null) return fresh
        return fresh.copy(providers = fresh.providers.map { p ->
            val old = kept.provider(p.id)
            if (old == null || !blank(p) || old.windows.isEmpty()) p
            else old.copy(status = if (p.status == T3UsageStatus.PROBE_FAILED) p.status else old.status)
        })
    }

    fun resetPassed(p: T3UsageProvider, now: Long): Boolean =
        shown(p).any { w -> w.resetsAt != null && w.resetsAt <= now && (p.checkedAt == null || w.resetsAt > p.checkedAt) }

    fun nextReset(p: T3UsageProvider, now: Long): Long? = shown(p).mapNotNull { it.resetsAt }.filter { it > now }.minOrNull()

    fun mergeNewer(kept: T3UsageData?, fresh: T3UsageData): T3UsageData {
        val merged = merge(kept, fresh)
        return merged.copy(providers = merged.providers.map { p ->
            kept?.provider(p.id)?.takeIf { old -> old.checkedAt != null && p.checkedAt != null && old.checkedAt > p.checkedAt } ?: p
        })
    }

    fun replace(data: T3UsageData?, provider: T3UsageProvider): T3UsageData? {
        if (data == null) return null
        val merged = merge(data, data.copy(providers = listOf(provider))).provider(provider.id) ?: provider
        return data.copy(providers = data.providers.map { if (it.id == provider.id) merged else it })
    }

    fun shown(p: T3UsageProvider): List<T3UsageWindow> {
        val main = p.windows.filter { it.kind == SESSION || it.kind == WEEKLY }
        if (p.id == GEMINI) return main
        return main.filter { it.modelIds.isEmpty() }.ifEmpty { main }
    }

    fun ellipsize(text: String, max: Int = LABEL_MAX): String =
        if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"

    fun limits(p: T3UsageProvider, sessionLabel: String, weeklyLabel: String): List<T3UsageLimit> {
        val windows = shown(p).sortedBy { if (it.kind == SESSION) 0 else 1 }
        val counts = windows.groupingBy { it.kind }.eachCount()
        return windows.map { w ->
            val label = if ((counts[w.kind] ?: 0) > 1) ellipsize(w.label) else if (w.kind == SESSION) sessionLabel else weeklyLabel
            T3UsageLimit(w, label)
        }
    }

    fun left(usedPercent: Double): Int = floor(100.0 - usedPercent.coerceIn(0.0, 100.0)).toInt()

    fun countdown(resetsAt: Long?, now: Long): String? {
        if (resetsAt == null || resetsAt <= now) return null
        val ms = resetsAt - now
        return when {
            ms >= DAY -> "${ms / DAY}d"
            ms >= HOUR -> "${ms / HOUR}h"
            else -> "${ms / MINUTE}m"
        }
    }

    fun percent(w: T3UsageWindow): String = "${left(w.usedPercent)}%"

    fun value(w: T3UsageWindow, now: Long): String {
        val pct = percent(w)
        return countdown(w.resetsAt, now)?.let { "$pct $it" } ?: pct
    }

    private fun liveReset(w: T3UsageWindow, now: Long) = w.resetsAt?.takeIf { it > now }

    fun lowest(windows: List<T3UsageWindow>, now: Long): T3UsageWindow? = windows.minWithOrNull(
        compareBy<T3UsageWindow> { left(it.usedPercent) }
            .thenBy { w ->
                val at = liveReset(w, now)
                when {
                    at == null -> Long.MAX_VALUE
                    left(w.usedPercent) == 0 -> -at
                    else -> at
                }
            }
            .thenBy { if (it.kind == SESSION) 0 else 1 }
    )

    fun lowest(p: T3UsageProvider, now: Long): T3UsageWindow? = lowest(shown(p), now)

    fun rowHint(data: T3UsageData?, now: Long): T3UsageWindow? {
        val p = data?.provider(data.main) ?: return null
        val shown = shown(p)
        val session = lowest(shown.filter { it.kind == SESSION }, now)
        return session ?: lowest(shown, now)
    }

    fun age(checkedAt: Long, now: Long): Pair<T3AgeUnit, Long> {
        val ms = (now - checkedAt).coerceAtLeast(0)
        return when {
            ms < MINUTE -> T3AgeUnit.NOW to 0
            ms < HOUR -> T3AgeUnit.MINUTES to ms / MINUTE
            ms < DAY -> T3AgeUnit.HOURS to ms / HOUR
            else -> T3AgeUnit.DAYS to ms / DAY
        }
    }

    fun resetChoices(p: T3UsageProvider): List<T3ResetChoice> {
        val credits = p.credits ?: return emptyList()
        val options = credits.options.filter { it.count > 0 }
        if (options.size > 1) return options.map { T3ResetChoice("reset:${it.creditId}", it.creditId, it.label.ifBlank { null }, it.description.ifBlank { null }, it.count) }
        val one = options.firstOrNull()
        val count = one?.count ?: credits.count
        if (count <= 0) return emptyList()
        return listOf(T3ResetChoice("reset", one?.creditId ?: credits.nextCreditId, null, one?.description?.ifBlank { null }, count))
    }
}
