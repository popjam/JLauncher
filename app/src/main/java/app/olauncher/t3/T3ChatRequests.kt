package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

enum class T3CardAct { DECLINE, SEND, NO, YES, DENY, ALLOW, ALWAYS, ANSWER, DONE, OPEN, LINK, PICK }

data class T3ChatCard(
    val title: String?,
    val line: String?,
    val command: Boolean,
    val fields: List<T3SecretField>,
    val hints: List<String>,
    val rows: List<List<T3CardAct>>,
    val options: List<T3Option> = emptyList(),
    val multi: Boolean = false,
    val pictureId: String? = null,
)

object T3ChatRequests {

    fun parse(array: JSONArray?): List<T3Item> = if (array == null) emptyList()
    else (0 until array.length()).mapNotNull { array.optJSONObject(it) }.mapNotNull { runCatching { T3Models.item(it) }.getOrNull() }

    private fun String?.said() = this?.takeIf { it.isNotBlank() }

    fun assistants(item: T3Item, chat: List<T3Item>, wide: Boolean = false): Boolean =
        T3Pa.isPa(item) || (wide || item.kind == T3Kind.QUIZ) && chat.any { matches(it, item.key, item.threadId, item.requestId) }

    fun said(item: T3Item): String? = when (item.kind) {
        T3Kind.WAITING -> item.reason.said() ?: item.needsYou.said() ?: item.message.said()
        T3Kind.QUIZ -> T3Requests.question(item) ?: item.quiz?.title.said() ?: item.threadTitle.said()
        else -> null
    }?.trim()?.let { if (it.length > SAID_MAX) it.take(SAID_MAX - 1).trimEnd() + "…" else it }

    private const val SAID_MAX = 240

    fun card(item: T3Item, canOpen: Boolean = true): T3ChatCard = when (item.kind) {
        T3Kind.SECRET -> {
            val fields = T3Requests.fields(item)
            val hints = if (item.fields.isEmpty()) listOf(item.placeholder.said().orEmpty()) else fields.map { T3Requests.placeholder(item, it) }
            val link = item.url.said()?.let { T3Links.safe(it) }?.let { listOf(T3CardAct.LINK) }
            T3ChatCard(item.label.said() ?: item.placeholder.said(), T3Requests.body(item), false, fields, hints,
                listOfNotNull(link, listOf(T3CardAct.DECLINE, T3CardAct.SEND)))
        }
        T3Kind.YESNO -> T3ChatCard(T3Requests.question(item) ?: item.threadTitle.said(), T3Requests.body(item), false,
            emptyList(), emptyList(), listOf(listOf(T3CardAct.NO, T3CardAct.YES)))
        T3Kind.APPROVAL -> T3ChatCard(null, item.summary.said() ?: item.detail.said(), true, emptyList(), emptyList(),
            listOfNotNull(listOf(T3CardAct.DENY, T3CardAct.ALLOW), listOf(T3CardAct.ALWAYS).takeIf { item.canAlwaysAllow }))
        T3Kind.QUIZ -> single(item)?.let { q ->
            T3ChatCard(item.quiz?.title.said() ?: item.threadTitle.said(), q.question, false, emptyList(), emptyList(),
                listOf(if (q.multiSelect) listOf(T3CardAct.OPEN, T3CardAct.SEND) else listOf(T3CardAct.OPEN)), q.ordered, q.multiSelect, q.pictureId)
        } ?: run {
            val named = item.quiz?.title.said()
            val question = T3Requests.question(item)
            T3ChatCard(named ?: question ?: item.threadTitle.said(), if (named != null) question else item.title.said(), false,
                emptyList(), emptyList(), listOf(listOf(T3CardAct.ANSWER)))
        }
        else -> T3ChatCard(item.threadTitle.said() ?: item.projectTitle.said(),
            item.reason.said() ?: item.needsYou.said() ?: item.message.said(), false,
            emptyList(), emptyList(), listOf(listOfNotNull(T3CardAct.DONE, T3CardAct.OPEN.takeIf { canOpen })))
    }

    fun single(item: T3Item): T3Question? = item.quiz?.questions?.singleOrNull()
        ?.takeIf { q -> q.options.isNotEmpty() && q.parentQuestionId == null && q.options.all { it.mockupId == null } }

    fun removes(status: Int, reason: String?): Boolean =
        status == 404 || reason == "agent_stopped" || status == 409 && reason in setOf(null, "already_answered", "not_found")

    fun shown(requests: List<T3Item>, gone: Set<String>): List<T3Item> = requests.filterNot { it.key in gone }

    fun locked(requests: List<T3Item>): List<T3Item> = requests.filter { T3Requests.isRequest(it) }

    fun matches(item: T3Item, key: String?, threadId: String?, requestId: String?): Boolean =
        (!key.isNullOrBlank() && item.key == key) || (!threadId.isNullOrBlank() && !requestId.isNullOrBlank() && item.threadId == threadId && item.requestId == requestId)

    fun without(chatJson: String, key: String): String? {
        val root = runCatching { JSONObject(chatJson) }.getOrNull() ?: return null
        val array = root.optJSONArray("requests") ?: return null
        val kept = JSONArray()
        var found = false
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val item = runCatching { T3Models.item(o) }.getOrNull()
            if (item?.key == key) found = true else kept.put(o)
        }
        return if (found) root.put("requests", kept).toString() else null
    }
}

object T3CardMemory {

    const val RELISTED_NANOS = 10_000_000_000L

    private val typed = HashMap<String, MutableMap<Int, String>>()
    private val errors = HashMap<String, String>()
    private val busy = HashSet<String>()
    private val gone = HashMap<String, Long>()

    @Synchronized fun typed(key: String, field: Int): String = typed[key]?.get(field).orEmpty()

    @Synchronized fun type(key: String, field: Int, value: String) {
        if (value.isEmpty()) typed[key]?.remove(field) else typed.getOrPut(key) { HashMap() }[field] = value
    }

    @Synchronized fun error(key: String): String? = errors[key]

    @Synchronized fun busy(key: String): Boolean = key in busy

    @Synchronized fun start(key: String): Boolean {
        if (!busy.add(key)) return false
        errors.remove(key)
        return true
    }

    @Synchronized fun failed(key: String, words: String) {
        busy.remove(key)
        errors[key] = words
    }

    @Synchronized fun finished(key: String, at: Long = System.nanoTime()) {
        forget(key)
        gone[key] = at
    }

    @Synchronized fun listed(keys: Set<String>, askedAt: Long) {
        gone.entries.removeAll { (key, at) -> key in keys && askedAt - at >= RELISTED_NANOS }
    }

    @Synchronized fun released(key: String) { busy.remove(key) }

    @Synchronized fun gone(): Set<String> = gone.keys.toSet()

    private fun forget(key: String) {
        typed.remove(key)
        errors.remove(key)
        busy.remove(key)
    }

    @Synchronized fun keep(keys: Set<String>) {
        (typed.keys + errors.keys).filter { it !in keys }.toList().forEach { forget(it) }
    }

    @Synchronized fun clear() {
        typed.clear()
        errors.clear()
        busy.clear()
        gone.clear()
    }
}
