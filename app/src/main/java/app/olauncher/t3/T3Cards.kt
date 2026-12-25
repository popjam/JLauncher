package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

enum class T3Availability(val wire: String) {
    ONLINE("online"), RESTARTING("restarting"), OFFLINE("offline");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: ONLINE
    }
}

enum class T3CardState(val wire: String) {
    NEEDS_YOU("needsYou"), WORKING("working"), TO_READ("toRead"), SETTLED("settled"), OPEN_CHAT("openChat");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: TO_READ
    }
}

data class T3Card(
    val key: String,
    val environmentId: String?,
    val machine: String,
    val availability: T3Availability,
    val threadId: String,
    val projectId: String,
    val projectTitle: String,
    val threadTitle: String,
    val iconId: String?,
    val at: String,
    val state: T3CardState,
    val reason: String?,
    val count: Int,
    val urgent: Boolean,
    val requests: List<String>,
    val unread: String?,
    val snoozedUntil: String? = null,
    val restartingUntil: String? = null,
    val shortName: String? = null,
)

data class T3MachineState(val environmentId: String, val name: String, val availability: T3Availability, val restartingUntil: String?)

data class T3CardList(val cards: List<T3Card>, val machines: List<T3MachineState>)

class T3CardWords(
    val question: String,
    val questions: (Int) -> String,
    val allow: String,
    val allows: (Int) -> String,
    val password: String,
    val passwords: (Int) -> String,
    val signIn: String,
    val done: String,
    val stopped: String,
    val ongoing: String,
    val snoozed: String,
    val offline: (String) -> String,
    val offlineAlone: String,
    val restarting: (String) -> String,
    val restartingAlone: String,
    val sendsAfterRestart: String,
)

enum class T3Tone { PLAIN, ASK, INFO }

data class T3CardHint(val text: String, val tone: T3Tone)

object T3Cards {

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotEmpty() } }

    fun parse(body: String?): T3CardList? {
        val root = runCatching { JSONObject(body ?: return null) }.getOrNull() ?: return null
        val array = root.optJSONArray("cards") ?: return null
        val cards = (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val key = o.str("key") ?: return@mapNotNull null
            val thread = o.str("threadId") ?: return@mapNotNull null
            T3Card(
                key = key,
                environmentId = o.str("environmentId"),
                machine = o.optString("machine"),
                availability = T3Availability.of(o.str("availability")),
                threadId = thread,
                projectId = o.optString("projectId"),
                projectTitle = o.optString("projectTitle"),
                threadTitle = o.optString("threadTitle"),
                iconId = o.str("iconId"),
                at = o.optString("at"),
                state = T3CardState.of(o.str("state")),
                reason = o.str("reason"),
                count = if (o.has("count") && !o.isNull("count")) o.optInt("count", 1) else 1,
                urgent = o.optBoolean("urgent", false),
                requests = o.optJSONArray("requests").strings(),
                unread = o.str("unread"),
                snoozedUntil = o.str("snoozedUntil"),
                restartingUntil = o.str("restartingUntil"),
                shortName = o.str("shortName")?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
        val machines = root.optJSONArray("machineStates")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { m ->
                val env = m.str("environmentId") ?: return@mapNotNull null
                T3MachineState(env, m.optString("name"), T3Availability.of(m.str("availability")), m.str("restartingUntil"))
            }
        }.orEmpty()
        return T3CardList(cards, machines)
    }

    fun requestItem(card: T3Card, items: List<T3Item>): T3Item? =
        card.requests.firstNotNullOfOrNull { key -> items.firstOrNull { it.key == key } }

    fun unreadItem(card: T3Card, items: List<T3Item>): T3Item? = card.unread?.let { key -> items.firstOrNull { it.key == key } }

    fun primary(card: T3Card, items: List<T3Item>): T3Item? = requestItem(card, items) ?: unreadItem(card, items)

    fun visible(cards: List<T3Card>, items: List<T3Item>, readTurns: Set<String>): List<T3Card> = cards.mapNotNull { card ->
        val requests = card.requests.filter { key -> items.any { it.key == key } }
        val unreadItem = unreadItem(card, items)
        val unread = unreadItem?.takeIf { it.turnId == null || "${it.threadId}/${it.turnId}" !in readTurns }
        if (requests.isEmpty() && unread == null) return@mapNotNull null
        val state = if (requests.isEmpty() && card.state == T3CardState.NEEDS_YOU) T3CardState.TO_READ else card.state
        if (requests == card.requests && unread?.key == card.unread && state == card.state) card
        else card.copy(requests = requests, unread = unread?.key, state = state, count = if (requests.isEmpty()) 1 else minOf(card.count, requests.size).coerceAtLeast(1))
    }

    fun newestFirst(cards: List<T3Card>): List<T3Card> = cards.withIndex()
        .sortedWith(compareByDescending<IndexedValue<T3Card>> { T3Inbox.millis(it.value.at) ?: Long.MIN_VALUE }.thenBy { it.index })
        .map { it.value }

    fun duringLock(cards: List<T3Card>, items: List<T3Item>, assistantLocked: Boolean, held: Boolean = false): List<T3Card> {
        val shown = T3Inbox.duringLock(items, assistantLocked, held).map { it.key }.toSet()
        return cards.filter { card -> (card.requests + listOfNotNull(card.unread)).any { it in shown } }
    }

    fun snoozed(card: T3Card, now: Long = System.currentTimeMillis()): Boolean = T3Inbox.millis(card.snoozedUntil)?.let { it > now } ?: false

    fun availability(card: T3Card, machines: List<T3MachineState>, now: Long = System.currentTimeMillis()): T3Availability {
        val state = machines.firstOrNull { it.environmentId == card.environmentId }
        val availability = state?.availability ?: card.availability
        val until = state?.restartingUntil ?: card.restartingUntil
        return if (availability == T3Availability.RESTARTING && until != null && (T3Inbox.millis(until) ?: Long.MAX_VALUE) <= now) T3Availability.OFFLINE else availability
    }

    fun hint(card: T3Card, machines: List<T3MachineState>, multipleMachines: Boolean, words: T3CardWords, held: Boolean = false, heldWords: String = words.sendsAfterRestart,
             now: Long = System.currentTimeMillis()): T3CardHint {
        val machine = card.machine.takeIf { it.isNotBlank() }
        val availability = availability(card, machines, now)
        if (held) return T3CardHint(heldWords, T3Tone.INFO)
        if (availability == T3Availability.RESTARTING) return T3CardHint(machine?.let(words.restarting) ?: words.restartingAlone, T3Tone.INFO)
        if (availability == T3Availability.OFFLINE) return T3CardHint(machine?.let(words.offline) ?: words.offlineAlone, T3Tone.PLAIN)
        if (snoozed(card, now)) return T3CardHint(words.snoozed, T3Tone.PLAIN)
        val n = card.count
        val (word, tone) = when (card.state) {
            T3CardState.NEEDS_YOU -> when (card.reason) {
                "approval" -> (if (n > 1) words.allows(n) else words.allow) to T3Tone.ASK
                "secret" -> (if (n > 1) words.passwords(n) else words.password) to T3Tone.ASK
                "signIn" -> words.signIn to T3Tone.ASK
                else -> (if (n > 1) words.questions(n) else words.question) to T3Tone.ASK
            }
            T3CardState.WORKING -> words.ongoing to T3Tone.PLAIN
            else -> (if (card.reason == "stopped") words.stopped else words.done) to T3Tone.PLAIN
        }
        val text = if (multipleMachines && machine != null) "$word · $machine" else word
        return T3CardHint(text, tone)
    }

    fun hasHeldAnswer(card: T3Card, held: List<T3Outgoing>): Boolean = heldAnswer(card, held) != null

    fun heldAnswer(card: T3Card, held: List<T3Outgoing>): T3Outgoing? =
        held.firstOrNull { o -> o.payload != null && o.state == T3OutState.WAITING && (o.itemKey in card.requests || (o.threadId == card.threadId && o.itemKey == null)) }
}
