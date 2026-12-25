package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

// The shared inbox (T3 Mod spec `.dev/updates/shared-inbox.md`, "Phone API"): what the inbox response carries besides its
// items (the known machines, the snooze choices, the icon set), resolving a project's icon, the rows' hints, and the shared
// settings the phone reads and edits through the PC. Pure rules over org.json, so they're tested without a phone.

/** One project icon of the shared set: an 11x11 grid ([grid]: rows of "X" and "." joined by newlines, as [app.olauncher.ui.StatIcons] draws) */
data class T3Icon(val id: String, val name: String, val aliases: List<String>, val color: Int, val grid: String)

/** The inbox response's extras: [machines] (names), the snooze choices in minutes, the icon set, and the threads running now ([running]) */
data class T3InboxMeta(val machines: List<String> = emptyList(), val snoozeMinutes: List<Int> = T3Inbox.DEFAULT_SNOOZE, val icons: List<T3Icon> = emptyList(),
                       val running: List<T3Running> = emptyList(), val runningTotal: Int? = null)

/** A thread running now (Personal Assistant's, for its Working face): its project's icon and title, its machine */
data class T3Running(val threadId: String, val projectTitle: String, val iconId: String?, val environmentId: String?)

/** The words a row's hint is made of (from resources on the phone, plain in tests) */
class T3HintWords(val kind: (T3Kind) -> String, val offline: (String) -> String, val offlineAlone: String, val snoozed: String,
                  val ongoing: String = "In progress")

object T3Inbox {

    /** The icon a project without a match gets */
    const val FALLBACK_ICON = "folder"
    val DEFAULT_SNOOZE = listOf(15, 60)

    /** The most buttons a notification shows */
    const val MAX_ACTIONS = 3

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { i -> optString(i).takeIf { it.isNotEmpty() } }

    /** "#RRGGBB" as an opaque colour; null when it isn't one */
    fun color(hex: String?): Int? {
        val h = hex?.trim()?.removePrefix("#") ?: return null
        if (h.length != 6) return null
        return h.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
    }

    /** The icon set (`[{ id, name, aliases, color, grid }]`); an icon that isn't a whole 11x11 grid is left out */
    fun icons(array: JSONArray?): List<T3Icon> = array.objects().mapNotNull { o ->
        val id = o.optString("id").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val rows = o.optJSONArray("grid").strings()
        if (rows.size != 11 || rows.any { it.length != 11 }) return@mapNotNull null
        T3Icon(id, o.optString("name").ifBlank { id }, o.optJSONArray("aliases").strings(), color(o.optString("color")) ?: return@mapNotNull null,
            rows.joinToString("\n"))
    }

    /** The extras of an inbox response; an older server's (none of them) gives the defaults */
    fun meta(body: String?): T3InboxMeta {
        val root = runCatching { JSONObject(body ?: return T3InboxMeta()) }.getOrNull() ?: return T3InboxMeta()
        val snooze = root.optJSONArray("snoozeMinutes")?.let { a -> (0 until a.length()).mapNotNull { a.optDouble(it).takeIf { m -> !m.isNaN() && m > 0 }?.toInt() } }
        val running = root.optJSONArray("running").objects().mapNotNull { r ->
            val thread = r.optString("threadId").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            T3Running(thread, r.optString("projectTitle"), r.optString("iconId").takeIf { it.isNotEmpty() }, r.optString("environmentId").takeIf { it.isNotEmpty() })
        }
        return T3InboxMeta(root.optJSONArray("machines").strings(), snooze?.takeIf { it.isNotEmpty() } ?: DEFAULT_SNOOZE, icons(root.optJSONArray("icons")), running,
            if (root.has("runningTotal")) root.optInt("runningTotal", 0) else null)
    }

    private fun norm(s: String?) = s?.trim()?.lowercase().orEmpty()

    /**
     * A project's icon: [iconId] when the set has it, else the first icon whose name or an alias is [projectTitle] (trimmed, any
     * case), else the folder; null only when the set has none of them (then the caller draws its own)
     */
    fun resolve(icons: List<T3Icon>, iconId: String?, projectTitle: String?): T3Icon? {
        // Personal Assistant's happy face, drawn by the phone when the server's set doesn't have it
        if (T3Pa.isPa(iconId, projectTitle) && (iconId == null || iconId == FALLBACK_ICON || icons.none { it.id == T3Pa.ICON_ID })) return T3Pa.ICON
        iconId?.let { id -> icons.firstOrNull { it.id == id }?.let { return it } }
        val title = norm(projectTitle)
        if (title.isNotEmpty()) icons.firstOrNull { icon -> norm(icon.name) == title || icon.aliases.any { norm(it) == title } }?.let { return it }
        return icons.firstOrNull { it.id == FALLBACK_ICON }
    }

    /** When [iso] is, in ms; null when it can't be read */
    fun millis(iso: String?): Long? = iso?.takeIf { it.isNotBlank() }?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }

    fun snoozed(item: T3Item, now: Long = System.currentTimeMillis()): Boolean = millis(item.snoozedUntil)?.let { it > now } ?: false

    fun hint(item: T3Item, machines: List<String>, words: T3HintWords, now: Long = System.currentTimeMillis()): String = when {
        item.offline -> item.machine.takeIf { it.isNotBlank() }?.let(words.offline) ?: words.offlineAlone
        snoozed(item, now) -> words.snoozed
        item.kind in T3Requests.KINDS -> kindWord(item, words)
        machines.size > 1 && item.machine.isNotBlank() -> "${kindWord(item, words)} · ${item.machine}"
        else -> kindWord(item, words)
    }

    /** "Done", or "In progress" for a reply that only reports work still going on */
    private fun kindWord(item: T3Item, words: T3HintWords) = if (item.ongoing) words.ongoing else words.kind(item.kind)

    fun duringLock(items: List<T3Item>, assistantLocked: Boolean, held: Boolean = false): List<T3Item> = items.filter {
        if (T3Pa.isPa(it)) !assistantLocked && (T3Requests.isRequest(it) || !held && (it.kind == T3Kind.QUIZ || it.kind == T3Kind.WAITING))
        else T3Requests.isRequest(it)
    }

    /** Newest first; items whose time can't be read go last, in the order sent */
    fun newestFirst(items: List<T3Item>): List<T3Item> = items.withIndex()
        .sortedWith(compareByDescending<IndexedValue<T3Item>> { millis(it.value.at) ?: Long.MIN_VALUE }.thenBy { it.index })
        .map { it.value }

    /** "15m", "1h", "1h 30m" */
    fun duration(minutes: Int): String = when {
        minutes < 60 -> "${minutes}m"
        minutes % 60 == 0 -> "${minutes / 60}h"
        else -> "${minutes / 60}h ${minutes % 60}m"
    }

    /** The snooze buttons a notification gets: one for an approval (beside Allow and Deny), else up to [MAX_ACTIONS] */
    fun snoozeButtons(kind: T3Kind?, minutes: List<Int>): List<Int> {
        val choices = minutes.filter { it > 0 }.ifEmpty { DEFAULT_SNOOZE }
        return if (kind == T3Kind.APPROVAL) choices.take(1) else choices.take(MAX_ACTIONS)
    }
}

/** When a device class alerts for a kind of item; [wire] is the settings' value */
enum class T3AlertRule(val wire: String) {
    ALWAYS("always"), PRESENT("present"), AWAY("away"), STARTER("starter"), NEVER("never");

    companion object {
        fun of(wire: String?): T3AlertRule? = entries.firstOrNull { it.wire == wire }
    }
}

/** A project's override; [wire] is the settings' value */
enum class T3ProjectRule(val wire: String) {
    DEFAULT("default"), MUTE("mute"), PHONE("phone"), DESKTOP("desktop");

    companion object {
        fun of(wire: String?): T3ProjectRule = entries.firstOrNull { it.wire == wire } ?: DEFAULT
    }
}

/** A machine the inbox knows ([environmentId], [name]) and a project for its override and icon ([key] = `<environmentId>:<projectId>`) */
data class T3Machine(val environmentId: String, val name: String)
data class T3InboxProject(val key: String, val title: String, val machine: String)

/**
 * The shared settings as `GET /inbox/settings` sends them: `{ settings, machines, projects }`. Read-only over its JSON; changes
 * go out as patches ([T3InboxPatch]) and come back as a whole new copy.
 */
class T3InboxSettings(val json: JSONObject) {

    private val s get() = json.optJSONObject("settings") ?: JSONObject()

    val machines: List<T3Machine> = json.optJSONArray("machines")?.let { a ->
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { m ->
            val id = m.optString("environmentId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            T3Machine(id, m.optString("name").ifBlank { id })
        }
    }.orEmpty()

    val projects: List<T3InboxProject> = json.optJSONArray("projects")?.let { a ->
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { p ->
            val key = p.optString("key").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            T3InboxProject(key, p.optString("title").ifBlank { key }, p.optString("machine"))
        }
    }.orEmpty()

    fun rule(kind: T3Kind, device: String): T3AlertRule {
        val fallback = if (kind == T3Kind.DONE) T3AlertRule.STARTER else if (device == PHONE) T3AlertRule.ALWAYS else T3AlertRule.PRESENT
        return T3AlertRule.of(s.optJSONObject("rules")?.optJSONObject(kind.wire)?.optString(device)) ?: fallback
    }

    val presenceMinutes get() = s.optDouble("presenceMinutes", 3.0).toInt()
    val escalateMinutes get() = s.optDouble("escalateMinutes", 0.0).toInt()

    private val quiet get() = s.optJSONObject("quietHours") ?: JSONObject()
    val quietEnabled get() = quiet.optBoolean("enabled", false)
    val quietStart get() = quiet.optString("start").ifBlank { "22:00" }
    val quietEnd get() = quiet.optString("end").ifBlank { "07:00" }

    fun projectRule(key: String): T3ProjectRule = T3ProjectRule.of(s.optJSONObject("projects")?.optString(key))

    val snoozeMinutes: List<Int>
        get() = s.optJSONArray("snoozeMinutes")?.let { a -> (0 until a.length()).map { a.optDouble(it).toInt() }.filter { it > 0 } }
            ?.takeIf { it.isNotEmpty() } ?: T3Inbox.DEFAULT_SNOOZE

    val digest get() = s.optJSONObject("digest")?.optBoolean("enabled", true) ?: true
    val desktopNotifications get() = s.optJSONObject("desktop")?.optBoolean("notifications", true) ?: true
    val clickOpensOnMac get() = s.optJSONObject("desktop")?.optString("clickOpensOnMac")?.ifBlank { null } ?: "raycast"
    val raycastScope get() = s.optJSONObject("raycast")?.optString("scope")?.ifBlank { null } ?: "all"

    val icons: List<T3Icon> get() = T3Inbox.icons(s.optJSONArray("icons"))

    /** Summary size: "sentence", "paragraphs" (default) or "off" */
    val summarySize get() = s.optString("summarySize").ifBlank { "paragraphs" }

    /** Summary style: "chat" (default), "report" or "bullets" */
    val summaryStyle get() = s.optString("summaryStyle").ifBlank { "chat" }

    val summaryModel get() = s.optString("summaryModel").ifBlank { "opus" }

    val watchdog: T3WatchdogSettings? get() = s.optJSONObject("watchdog")?.let(T3WatchdogSettings::of)

    /** The shared quiz settings (its quiz object) */
    val quiz: T3QuizSettings get() = T3Models.quizSettings(s.optJSONObject("quiz"))

    /** The icon id chosen for [key], or null when it's matched by name */
    fun chosenIcon(key: String): String? = s.optJSONObject("projectIcons")?.optString(key)?.takeIf { it.isNotBlank() }

    /** The icon [project] shows: its chosen one, else matched by its title */
    fun iconOf(project: T3InboxProject): T3Icon? = T3Inbox.resolve(icons, chosenIcon(project.key), project.title)

    companion object {
        const val PHONE = "phone"
        const val DESKTOP = "desktop"

        fun parse(body: String?): T3InboxSettings? = body?.let { runCatching { T3InboxSettings(JSONObject(it)) }.getOrNull() }
    }
}

/** The bodies of `PATCH /inbox/settings`: only what changed; objects merge on the server, `icons` is replaced whole */
object T3InboxPatch {
    fun rule(kind: T3Kind, device: String, rule: T3AlertRule) =
        JSONObject().put("rules", JSONObject().put(kind.wire, JSONObject().put(device, rule.wire)))

    fun presenceMinutes(minutes: Int) = JSONObject().put("presenceMinutes", minutes)
    fun escalateMinutes(minutes: Int) = JSONObject().put("escalateMinutes", minutes)
    fun quiet(enabled: Boolean? = null, start: String? = null, end: String? = null) = JSONObject().put("quietHours", JSONObject().apply {
        enabled?.let { put("enabled", it) }
        start?.let { put("start", it) }
        end?.let { put("end", it) }
    })

    /** A project goes back to the default by writing "default" (a key is never removed) */
    fun project(key: String, rule: T3ProjectRule) = JSONObject().put("projects", JSONObject().put(key, rule.wire))
    fun projectIcon(key: String, iconId: String) = JSONObject().put("projectIcons", JSONObject().put(key, iconId))
    fun snoozeMinutes(minutes: List<Int>) = JSONObject().put("snoozeMinutes", JSONArray(minutes))
    fun digest(on: Boolean) = JSONObject().put("digest", JSONObject().put("enabled", on))
    fun desktopNotifications(on: Boolean) = JSONObject().put("desktop", JSONObject().put("notifications", on))
    fun clickOpensOnMac(target: String) = JSONObject().put("desktop", JSONObject().put("clickOpensOnMac", target))
    fun raycastScope(scope: String) = JSONObject().put("raycast", JSONObject().put("scope", scope))
    fun machineName(environmentId: String, name: String) = JSONObject().put("machineNames", JSONObject().put(environmentId, name))
    fun summarySize(size: String) = JSONObject().put("summarySize", size)
    fun summaryStyle(style: String) = JSONObject().put("summaryStyle", style)
    fun summaryModel(model: String) = JSONObject().put("summaryModel", model)

    /** One quiz setting ([key]: shuffle, mockups, unfinishedShuffle or followUps); the server merges quiz key by key */
    fun quiz(key: String, value: Any?) = JSONObject().put("quiz", JSONObject().put(key, value ?: JSONObject.NULL))

    /** [patch] applied to the `settings` of a kept `GET /inbox/settings` reply, as the server would (shown before it answers) */
    fun t3Lock(settings: JSONObject) = JSONObject().put("t3Lock", settings)

    fun watchdog(enabled: Boolean? = null, check: String? = null, checkOn: Boolean? = null, quietEnabled: Boolean? = null,
                 quietStart: String? = null, quietEnd: String? = null, digestEnabled: Boolean? = null, digestTime: String? = null) =
        JSONObject().put("watchdog", JSONObject().apply {
            enabled?.let { put("enabled", it) }
            if (check != null && checkOn != null) put("checks", JSONObject().put(check, JSONObject().put("enabled", checkOn)))
            if (quietEnabled != null || quietStart != null || quietEnd != null) put("quietHours", JSONObject().apply {
                quietEnabled?.let { put("enabled", it) }
                quietStart?.let { put("start", it) }
                quietEnd?.let { put("end", it) }
            })
            if (digestEnabled != null || digestTime != null) put("digest", JSONObject().apply {
                digestEnabled?.let { put("enabled", it) }
                digestTime?.let { put("time", it) }
            })
        })

    fun applied(reply: JSONObject, patch: JSONObject): JSONObject {
        val copy = JSONObject(reply.toString())
        val settings = copy.optJSONObject("settings") ?: JSONObject().also { copy.put("settings", it) }
        merge(settings, patch)
        return copy
    }

    private fun merge(into: JSONObject, patch: JSONObject) {
        for (k in patch.keys()) {
            val v = patch.get(k)
            val old = into.optJSONObject(k)
            if (v is JSONObject && old != null && k != "icons") merge(old, v) else into.put(k, v)
        }
    }
}

/** "22:00" as minutes after midnight, and back */
object T3Clock {
    fun minutes(hhmm: String): Int {
        val (h, m) = hhmm.split(':').let { (it.getOrNull(0)?.toIntOrNull() ?: 0) to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
        return (h.coerceIn(0, 23) * 60 + m.coerceIn(0, 59))
    }

    fun text(minutes: Int): String = "%02d:%02d".format((minutes / 60) % 24, minutes % 60)
}

data class T3WatchdogSettings(
    val enabled: Boolean,
    val checks: Map<String, Boolean>,
    val quietEnabled: Boolean,
    val quietStart: String,
    val quietEnd: String,
    val digestEnabled: Boolean,
    val digestTime: String,
) {
    fun checkOn(id: String) = checks[id] ?: true

    companion object {
        val CHECKS = listOf("idleWaiting", "noProgress", "usage", "outages", "machineHealth", "alarms", "errors", "updates")
        private val TIME = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

        private fun time(json: JSONObject?, key: String, fallback: String) =
            json?.optString(key)?.takeIf { TIME.matches(it) } ?: fallback

        private fun flag(json: JSONObject?, key: String, fallback: Boolean) =
            json?.opt(key) as? Boolean ?: fallback

        fun of(json: JSONObject): T3WatchdogSettings {
            val checks = json.optJSONObject("checks")
            val quiet = json.optJSONObject("quietHours")
            val digest = json.optJSONObject("digest")
            return T3WatchdogSettings(
                enabled = flag(json, "enabled", true),
                checks = CHECKS.associateWith { flag(checks?.optJSONObject(it), "enabled", true) },
                quietEnabled = flag(quiet, "enabled", false),
                quietStart = time(quiet, "start", "23:00"),
                quietEnd = time(quiet, "end", "07:00"),
                digestEnabled = flag(digest, "enabled", true),
                digestTime = time(digest, "time", "08:00"),
            )
        }
    }
}

class T3InboxView(val locked: Boolean, private val hidesAssistant: Boolean, private val requestsOnly: Boolean) {

    fun items(all: List<T3Item>): List<T3Item> = if (locked) T3Inbox.duringLock(all, hidesAssistant, requestsOnly) else all

    fun cards(all: List<T3Card>, items: List<T3Item>): List<T3Card> = if (locked) T3Cards.duringLock(all, items, hidesAssistant, requestsOnly) else all
}
