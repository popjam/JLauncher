package app.olauncher.t3

import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

class AssistantFace(val colors: List<Int>, val rows: List<String>) {

    fun colorAt(row: Int, col: Int): Int? {
        val c = rows.getOrNull(row)?.getOrNull(col) ?: return null
        if (c == '.') return null
        return colors.getOrNull(c - 'a')
    }

    fun text(): String = colors.joinToString(",") { "%06X".format(it and 0xFFFFFF) } + ";" + rows.joinToString("")

    fun grid(): String = rows.joinToString("\n") { r -> r.map { if (it == '.') '.' else 'X' }.joinToString("") }

    fun mono(): List<String> {
        val cells = rows.joinToString("").filter { it != '.' }
        val counts = cells.groupingBy { it }.eachCount()
        val most = if (counts.size > 1) counts.maxByOrNull { it.value }?.key else null
        val kept = rows.map { r -> r.map { if (it == '.' || it == most) '.' else 'X' }.joinToString("") }
        return if (readable(kept)) kept else DEFAULT.rows.map { r -> r.map { if (it == '.') '.' else 'X' }.joinToString("") }
    }

    private fun readable(shown: List<String>): Boolean {
        val lines = shown.indices.filter { r -> 'X' in shown[r] }
        val across = (0 until SIZE).filter { c -> shown.any { it[c] == 'X' } }
        if (lines.isEmpty() || across.isEmpty()) return false
        val high = lines.last() - lines.first() + 1
        val wide = across.last() - across.first() + 1
        val filled = shown.sumOf { r -> r.count { it == 'X' } }
        return filled >= MIN_CELLS && high >= MIN_HIGH && wide >= MIN_WIDE && filled * 10 <= high * wide * 7
    }

    override fun equals(other: Any?) = other is AssistantFace && other.colors == colors && other.rows == rows
    override fun hashCode() = colors.hashCode() * 31 + rows.hashCode()

    companion object {
        const val SIZE = 12
        private const val MIN_CELLS = 8
        private const val MIN_HIGH = 4
        private const val MIN_WIDE = 5

        val DEFAULT = AssistantFace(listOf(Color.WHITE), listOf(
            "...aaaaaa...",
            "..a......a..",
            ".a........a.",
            "a...a..a...a",
            "a...a..a...a",
            "a..........a",
            "a..........a",
            "a..a....a..a",
            "a...aaaa...a",
            ".a........a.",
            "..a......a..",
            "...aaaaaa...",
        ))

        private val COLOR = Regex("^#?[0-9A-Fa-f]{6}$")

        private fun color(text: String): Int? = if (COLOR.matches(text)) Color.parseColor("#" + text.removePrefix("#")) else null

        fun of(colors: List<String>, rows: List<String>): AssistantFace? {
            if (colors.isEmpty() || colors.size > 4 || rows.size != SIZE) return null
            if (rows.any { r -> r.length != SIZE || r.any { it != '.' && it !in 'a'..'d' } }) return null
            val parsed = colors.map { color(it) ?: return null }
            if (rows.any { r -> r.any { it != '.' && it - 'a' >= parsed.size } }) return null
            return AssistantFace(parsed, rows)
        }

        fun parse(o: JSONObject?): AssistantFace? {
            o ?: return null
            val colors = o.optJSONArray("colors") ?: return null
            val rows = o.optJSONArray("rows") ?: return null
            return of((0 until colors.length()).map { colors.optString(it) }, (0 until rows.length()).map { rows.optString(it) })
        }

        fun parseText(text: String?): AssistantFace? {
            text ?: return null
            val colors = text.substringBefore(';', "").split(',').filter { it.isNotEmpty() }
            val cells = text.substringAfter(';', "")
            if (cells.length != SIZE * SIZE) return null
            return of(colors, cells.chunked(SIZE))
        }

        fun orDefault(face: AssistantFace?) = face ?: DEFAULT
    }
}

data class AssistantFaceAt(val at: Long, val face: AssistantFace, val name: String? = null, val avatar: String? = null)

data class AssistantThreadLink(val environmentId: String, val threadId: String, val title: String)

data class AssistantMessage(
    val id: String,
    val at: Long,
    val fromUser: Boolean,
    val text: String,
    val kind: String = "message",
    val topic: String? = null,
    val urgent: Boolean = false,
    val read: Boolean = true,
    val answer: String = "answered",
    val files: List<String> = emptyList(),
    val threads: List<AssistantThreadLink> = emptyList(),
    val face: AssistantFace? = null,
    val clientRequestId: String? = null,
    val pictures: List<T3Media> = emptyList(),
    val sounds: List<T3Media> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val jobs: List<AssistantJob> = emptyList(),
    val replyTo: List<String> = emptyList(),
    val short: String? = null,
)

data class AssistantChat(
    val enabled: Boolean,
    val name: String,
    val environmentId: String?,
    val machine: String?,
    val availability: String,
    val face: AssistantFace?,
    val messages: String,
    val pausedUntil: String?,
    val snoozedUntil: String?,
    val unread: Int,
    val answering: Boolean,
    val fixing: String?,
    val chat: List<AssistantMessage>,
    val restartingUntil: Long? = null,
    val faceSchedule: List<AssistantFaceAt> = emptyList(),
    val styleJson: String? = null,
    val states: List<AssistantState> = emptyList(),
    val looks: List<AssistantLook> = emptyList(),
    val backupFor: String? = null,
    val requests: List<T3Item> = emptyList(),
    val requestsJson: String? = null,
    val moodsJson: String? = null,
    val avatar: String? = null,
    val avatars: List<AvatarRef>? = null,
    val avatarHold: Boolean = true,
    val avatarMoves: String = T3Moods.MOVES_OFF,
    val avatarEverySeconds: Int = 20,
    val avatarBatterySaver: Boolean = true,
    val moodMusicSeconds: Int = 0,
    val moodOfflineSeconds: Int = app.olauncher.helper.Reach.WAIT_SECONDS,
    val avatarHoldSound: Boolean = true,
    val avatarNotificationSound: Boolean = true,
    val remind: AssistantRemind? = null,
    val almanac: AlmanacNews? = null,
) {
    val moods: List<Mood> by lazy { T3Moods.parse(moodsJson) }
}

data class AssistantInboxRow(
    val name: String,
    val unread: Int,
    val at: Long?,
    val text: String?,
    val face: AssistantFace?,
    val answering: Boolean,
    val fixing: String?,
    val snoozedUntil: String?,
    val faceSchedule: List<AssistantFaceAt> = emptyList(),
    val requests: Int = 0,
    val blocked: Boolean = false,
    val states: List<AssistantState>? = null,
)

object T3Assistant {

    const val DEFAULT_NAME = "Personal Assistant"
    const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
    const val ROUTE_KEY = "assistant"
    const val OFF = "off"

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    private fun message(o: JSONObject): AssistantMessage? {
        val id = o.str("id") ?: return null
        val at = T3Inbox.millis(o.str("at")) ?: return null
        val from = o.optString("from")
        if (from != "assistant" && from != "user") return null
        val kind = o.str("kind")?.takeIf { it in KINDS } ?: "message"
        val files = o.optJSONArray("files")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        val threads = o.optJSONArray("threads")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { t ->
                AssistantThreadLink(t.str("environmentId") ?: return@mapNotNull null, t.str("threadId") ?: return@mapNotNull null, t.optString("title"))
            }
        }.orEmpty()
        return AssistantMessage(id, at, from == "user", o.optString("text"), kind, o.str("topic"), o.optBoolean("urgent", false),
            o.optBoolean("read", true), o.str("answer") ?: "answered", files, threads, AssistantFace.parse(o.optJSONObject("face")), o.str("clientRequestId"),
            T3ReplyMedia.parse(o.optJSONArray("pictures")).orEmpty(), T3ReplyMedia.parse(o.optJSONArray("sounds")).orEmpty(),
            o.optJSONArray("suggestions")?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() } }.orEmpty(),
            T3Jobs.parse(o.optJSONArray("jobs")),
            o.optJSONArray("replyTo")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() } }.orEmpty(), o.str("short"))
    }

    private fun schedule(o: JSONObject): List<AssistantFaceAt> {
        val a = o.optJSONArray("faceSchedule") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { e ->
            AssistantFaceAt(T3Inbox.millis(e.str("at")) ?: return@mapNotNull null, AssistantFace.parse(e.optJSONObject("face")) ?: return@mapNotNull null,
                e.str("name")?.takeIf { it.isNotBlank() }, e.str("avatar"))
        }.sortedBy { it.at }
    }

    private val KINDS = setOf("message", "morning", "reply", "result", "rule")

    private const val MESSAGE_ROW = "message:"

    fun messageRow(id: String): String = MESSAGE_ROW + id

    fun messageIn(rowKey: String?): String? = rowKey?.takeIf { it.startsWith(MESSAGE_ROW) }?.removePrefix(MESSAGE_ROW)

    fun parse(body: String?): AssistantChat? {
        val o = runCatching { JSONObject(body ?: return null) }.getOrNull() ?: return null
        if (!o.has("chat") && !o.has("enabled")) return null
        val chat = o.optJSONArray("chat")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull(::message) }.orEmpty()
        return AssistantChat(o.optBoolean("enabled", true), o.str("name") ?: DEFAULT_NAME, o.str("environmentId"), o.str("machine"),
            o.str("availability") ?: "online", AssistantFace.parse(o.optJSONObject("face")), o.str("messages") ?: "all", o.str("pausedUntil"),
            o.str("snoozedUntil"), o.optInt("unread", 0), o.optBoolean("answering", false), o.str("fixing"), chat,
            T3Inbox.millis(o.str("restartingUntil")), schedule(o), o.optJSONObject("style")?.toString(),
            T3AssistantLooks.states(o.optJSONArray("states")), T3AssistantLooks.looks(o.optJSONArray("looks")), o.str("backupFor"),
            T3ChatRequests.parse(o.optJSONArray("requests")), o.optJSONArray("requests")?.toString(), o.optJSONArray("moods")?.toString(),
            o.str("avatar"), AvatarRef.parse(o.optJSONArray("avatars")), o.optBoolean("avatarHold", true), o.str("avatarMoves") ?: T3Moods.MOVES_OFF,
            o.optInt("avatarEverySeconds", 20), o.optBoolean("avatarBatterySaver", true), o.optInt("moodMusicSeconds", 0),
            o.optInt("moodOfflineSeconds", app.olauncher.helper.Reach.WAIT_SECONDS), o.optBoolean("avatarHoldSound", true),
            o.optBoolean("avatarNotificationSound", true), T3Jobs.remind(o.optJSONObject("remind")),
            AlmanacNews.parse(o.optJSONObject("almanac")))
    }

    fun parseInbox(inboxBody: String?): AssistantInboxRow? {
        val root = runCatching { JSONObject(inboxBody ?: return null) }.getOrNull() ?: return null
        val a = root.optJSONObject("assistant") ?: return null
        return AssistantInboxRow(a.str("name") ?: DEFAULT_NAME, a.optInt("unread", 0), T3Inbox.millis(a.str("at")), a.str("text"),
            AssistantFace.parse(a.optJSONObject("face")), a.optBoolean("answering", false), a.str("fixing"), a.str("snoozedUntil"), schedule(a), a.optInt("requests", 0), a.optJSONObject("blocked") != null,
            a.optJSONArray("states")?.let { T3AssistantLooks.states(it) })
    }

    fun visible(chat: List<AssistantMessage>, now: Long): List<AssistantMessage> = chat.filter { now - it.at <= WEEK_MS }.sortedBy { it.at }

    fun fileNames(m: AssistantMessage): List<String> {
        val drawn = m.pictures.mapTo(ArrayList()) { it.name }
        return m.files.filterNot { drawn.remove(it) }
    }

    fun unreadIds(chat: List<AssistantMessage>): List<String> = chat.filter { !it.fromUser && !it.read }.map { it.id }

    fun readWith(chat: List<AssistantMessage>, upTo: String): List<String> {
        val at = chat.indexOfFirst { it.id == upTo }
        return if (at < 0) listOf(upTo) else unreadIds(chat.take(at + 1)) + upTo
    }

    fun reached(rows: List<Pair<String?, Int>>, bottom: Int): String? = rows.lastOrNull { (id, top) -> id != null && top < bottom }?.first

    fun onlyUnread(chat: List<AssistantMessage>, id: String): Boolean = readWith(chat, id).distinct().size == 1

    fun withRead(json: String, ids: Set<String>): String {
        if (ids.isEmpty()) return json
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return json
        val chat = o.optJSONArray("chat") ?: return json
        var cleared = 0
        for (i in 0 until chat.length()) {
            val m = chat.optJSONObject(i) ?: continue
            if (m.optString("from") == "user" || m.optBoolean("read", true) || m.optString("id") !in ids) continue
            m.put("read", true)
            cleared++
        }
        if (cleared == 0) return json
        return o.put("unread", (o.optInt("unread", 0) - cleared).coerceAtLeast(0)).toString()
    }

    fun fewer(rowUnread: Int, rowAt: Long?, chatUnread: Int, chat: List<AssistantMessage>?): Int {
        val last = chat?.maxOfOrNull { it.at } ?: return rowUnread
        return if (rowAt != null && last >= rowAt) minOf(rowUnread, chatUnread) else rowUnread
    }

    fun chatFresher(chatAt: Long, inboxAt: Long): Boolean = chatAt >= inboxAt

    fun nextFaceAt(chat: AssistantChat?, inbox: AssistantInboxRow?, now: Long): Long? =
        (chat?.faceSchedule.orEmpty() + inbox?.faceSchedule.orEmpty()).map { it.at }.filter { it > now }.minOrNull()

    private class Current(val face: AssistantFace?, val name: String?)

    private fun current(chat: AssistantChat?, inbox: AssistantInboxRow?, chatFresher: Boolean, now: Long): Current? {
        val fromChat = chat?.let { current(it.faceSchedule, it.face, now) }
        val fromInbox = inbox?.let { current(it.faceSchedule, it.face, now) }
        return if (chatFresher) fromChat ?: fromInbox else fromInbox ?: fromChat
    }

    private fun current(schedule: List<AssistantFaceAt>, face: AssistantFace?, now: Long): Current? =
        schedule.lastOrNull { it.at <= now }?.let { Current(it.face, it.name) } ?: face?.let { Current(it, null) }

    fun faceNow(chat: AssistantChat?, inbox: AssistantInboxRow?, chatFresher: Boolean = true, now: Long = System.currentTimeMillis()): AssistantFace? =
        current(chat, inbox, chatFresher, now)?.face

    fun unreadNow(chat: AssistantChat?, inbox: AssistantInboxRow?, chatFresher: Boolean): Int =
        when {
            chat == null -> inbox?.unread ?: 0
            inbox == null || chatFresher -> chat.unread
            else -> fewer(inbox.unread, inbox.at, chat.unread, chat.chat)
        } + requestsNow(chat, inbox, chatFresher)

    fun requestsNow(chat: AssistantChat?, inbox: AssistantInboxRow?, chatFresher: Boolean, now: Long = System.currentTimeMillis()): Int {
        val inChat = chat?.requests?.count { !T3Inbox.snoozed(it, now) }
        return (if (chatFresher) inChat ?: inbox?.requests else inbox?.requests ?: inChat) ?: 0
    }

    fun nameOf(chat: AssistantChat?, inbox: AssistantInboxRow?, chatFresher: Boolean = true, now: Long = System.currentTimeMillis()): String =
        current(chat, inbox, chatFresher, now)?.name
            ?: (if (chatFresher) chat?.name ?: inbox?.name else inbox?.name ?: chat?.name)
            ?: DEFAULT_NAME

    fun lookNow(chat: AssistantChat?, now: Long, unreachable: Boolean = false, states: List<AssistantState>? = chat?.states): AssistantLook? =
        chat?.let { T3AssistantLooks.current(states.orEmpty(), it.looks, now, if (unreachable) "offline" else availabilityNow(it, now)) }

    fun gone(notified: String?, notifiedAt: Long, askedAt: Long, chat: List<AssistantMessage>): Boolean =
        notified != null && askedAt >= notifiedAt && chat.none { it.id == notified && !it.read }

    fun sameDay(a: Long, b: Long, zoneOffsetA: Long = 0, zoneOffsetB: Long = 0): Boolean =
        (a + zoneOffsetA).floorDiv(DAY_MS) == (b + zoneOffsetB).floorDiv(DAY_MS)

    private const val DAY_MS = 24L * 60 * 60 * 1000

    sealed class Row {
        class Stamp(val at: Long) : Row()
        class Bubble(val message: AssistantMessage) : Row()
        class Held(val out: T3Outgoing) : Row()
    }

    const val STAMP_GAP_MS = 3L * 60 * 60 * 1000

    fun rows(chat: List<AssistantMessage>, held: List<T3Outgoing>, now: Long, offset: (Long) -> Long = { 0L }): List<Row> {
        val shown = visible(chat, now)
        val out = ArrayList<Row>()
        var prev: Long? = null
        for (m in shown) {
            if (prev == null || m.at - prev > STAMP_GAP_MS || !sameDay(prev, m.at, offset(prev), offset(m.at))) out += Row.Stamp(m.at)
            out += Row.Bubble(m)
            prev = m.at
        }
        val known = shown.mapNotNull { it.clientRequestId }.toSet()
        val waiting = held.filter { it.assistant && it.id !in known }.sortedBy { it.at }
        for (h in waiting) {
            if (prev == null || h.at - prev > STAMP_GAP_MS || !sameDay(prev, h.at, offset(prev), offset(h.at))) out += Row.Stamp(h.at)
            out += Row.Held(h)
            prev = h.at
        }
        return out
    }

    fun availabilityNow(chat: AssistantChat?, now: Long): String? =
        if (chat?.availability == "restarting" && chat.restartingUntil != null && chat.restartingUntil <= now) "online" else chat?.availability

    fun machineState(chat: AssistantChat): T3MachineState? {
        val env = chat.environmentId?.takeIf { it.isNotBlank() } ?: return null
        val until = chat.restartingUntil?.let { java.time.Instant.ofEpochMilli(it).toString() }
        return T3MachineState(env, chat.machine.orEmpty(), T3Availability.of(chat.availability), until)
    }

    fun showsSendBox(chat: AssistantChat?): Boolean = chat?.enabled != false

    fun supported(inboxBody: String?): Boolean = parseInbox(inboxBody) != null

    fun withSnooze(json: String, key: String, until: String): String? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val array = root.optJSONArray("requests") ?: return null
        var found = false
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            if (o.optString("key") != key) continue
            o.put("snoozedUntil", until)
            found = true
        }
        return if (found) root.toString() else null
    }

    fun withAnswer(chat: AssistantChat, sent: AssistantMessage): AssistantChat {
        if (chat.chat.any { it.id == sent.id || (sent.clientRequestId != null && it.clientRequestId == sent.clientRequestId) }) return chat
        return chat.copy(chat = chat.chat + sent)
    }

    fun readUpTo(chat: AssistantChat, upTo: String): AssistantChat {
        val at = chat.chat.indexOfFirst { it.id == upTo }
        if (at < 0) return chat
        val next = chat.chat.mapIndexed { i, m -> if (i <= at && !m.fromUser) m.copy(read = true) else m }
        return chat.copy(chat = next, unread = next.count { !it.fromUser && !it.read })
    }

    fun json(chat: AssistantChat): String = JSONObject().apply {
        put("enabled", chat.enabled)
        put("name", chat.name)
        chat.environmentId?.let { put("environmentId", it) }
        chat.machine?.let { put("machine", it) }
        put("availability", chat.availability)
        chat.restartingUntil?.let { put("restartingUntil", iso(it)) }
        chat.face?.let { put("face", faceJson(it)) }
        if (chat.faceSchedule.isNotEmpty()) put("faceSchedule", JSONArray(chat.faceSchedule.map { JSONObject().put("at", iso(it.at)).put("face", faceJson(it.face)).apply {
            it.name?.let { n -> put("name", n) }
            it.avatar?.let { n -> put("avatar", n) }
        } }))
        chat.styleJson?.let { put("style", JSONObject(it)) }
        if (chat.states.isNotEmpty()) put("states", T3AssistantLooks.statesJson(chat.states))
        if (chat.looks.isNotEmpty()) put("looks", T3AssistantLooks.looksJson(chat.looks))
        chat.moodsJson?.let { put("moods", JSONArray(it)) }
        chat.avatar?.let { put("avatar", it) }
        chat.avatars?.let { put("avatars", AvatarRef.json(it)) }
        put("avatarHold", chat.avatarHold)
        put("avatarMoves", chat.avatarMoves)
        put("avatarEverySeconds", chat.avatarEverySeconds)
        put("avatarBatterySaver", chat.avatarBatterySaver)
        put("avatarHoldSound", chat.avatarHoldSound)
        put("avatarNotificationSound", chat.avatarNotificationSound)
        put("moodMusicSeconds", chat.moodMusicSeconds)
        put("messages", chat.messages)
        chat.remind?.let { put("remind", T3Jobs.remindJson(it)) }
        chat.pausedUntil?.let { put("pausedUntil", it) }
        chat.snoozedUntil?.let { put("snoozedUntil", it) }
        put("unread", chat.unread)
        put("answering", chat.answering)
        chat.fixing?.let { put("fixing", it) }
        chat.backupFor?.let { put("backupFor", it) }
        chat.requestsJson?.let { put("requests", JSONArray(it)) }
        put("chat", JSONArray(chat.chat.map { m ->
            JSONObject().put("id", m.id).put("at", iso(m.at)).put("from", if (m.fromUser) "user" else "assistant").put("text", m.text).put("kind", m.kind)
                .put("read", m.read).put("answer", m.answer).put("urgent", m.urgent).apply {
                    m.topic?.let { put("topic", it) }
                    m.clientRequestId?.let { put("clientRequestId", it) }
                    m.face?.let { put("face", faceJson(it)) }
                    put("files", JSONArray(m.files))
                    if (m.pictures.isNotEmpty()) put("pictures", T3ReplyMedia.toJson(m.pictures))
                    if (m.sounds.isNotEmpty()) put("sounds", T3ReplyMedia.toJson(m.sounds))
                    if (m.suggestions.isNotEmpty()) put("suggestions", JSONArray(m.suggestions))
                    if (m.jobs.isNotEmpty()) put("jobs", T3Jobs.json(m.jobs))
                    if (m.replyTo.isNotEmpty()) put("replyTo", JSONArray(m.replyTo))
                    m.short?.let { put("short", it) }
                    put("threads", JSONArray(m.threads.map { JSONObject().put("environmentId", it.environmentId).put("threadId", it.threadId).put("title", it.title) }))
                }
        }))
    }.toString()

    internal fun faceJson(f: AssistantFace) = JSONObject().put("colors", JSONArray(f.colors.map { "#%06X".format(it and 0xFFFFFF) })).put("rows", JSONArray(f.rows))

    fun iso(ms: Long): String = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
    }.format(java.util.Date(ms))
}
