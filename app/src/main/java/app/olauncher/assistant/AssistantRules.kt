package app.olauncher.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object AssistantRules {

    const val FROM = "assistant"
    const val KEEP_MS = 30L * 24 * 60 * 60_000L
    const val MAX_AGE_MS = 24L * 60 * 60_000L
    const val UNLOCK_MS = 24L * 60 * 60_000L
    const val SKEW_MS = 2L * 60_000L
    const val PLACES_EVERY_MS = 60L * 60_000L
    const val TAMA_EVERY_MS = 30L * 60_000L
    const val SLOW_EVERY_MS = 10L * 60_000L
    const val FAST_EVERY_MS = 5L * 60_000L

    enum class Code(val wire: String) {
        OFF("off"), LOCKDOWN("lockdown"), UNLOCK("unlock"), CONFLICT("conflict"), INVALID("invalid"),
        MISSING("missing"), OLD_BUILD("old-build"), PERMISSION("permission"), FAILED("failed"),
        EXPIRED("expired")
    }

    object Messages {
        const val OFF = "Assistant changes are turned off on the phone (Lockdown › Devices › Assistant)."
        const val LOCKDOWN = "Blocked by lockdown on the phone."
        const val DEFENSIVE = "Defensive mode can't be changed while lockdown is on."
        const val UNLOCK = "Needs the lockdown unlock first."
        const val CONFLICT = "Not applied: changed on the phone since this was sent."
        const val FAILED = "Something went wrong on the phone."
        const val OLD_BUILD = "The phone needs a newer JLauncher build for this action."
        const val EXPIRED = "Not done: it reached the phone too late."
        fun timed(until: String) = "Can't change during a timed lockdown (until $until)."
        fun permission(name: String) = "Needs the $name permission on the phone."
    }

    class Refused(val code: Code, override val message: String, val extra: Map<String, Any> = emptyMap()) : Exception(message)

    fun refuse(code: Code, message: String, extra: Map<String, Any> = emptyMap()): Nothing = throw Refused(code, message, extra)

    fun needsPermission(name: String): Nothing = refuse(Code.PERMISSION, Messages.permission(name), mapOf("permission" to name))

    fun invalid(message: String): Nothing = throw Refused(Code.INVALID, message)

    fun missing(message: String): Nothing = throw Refused(Code.MISSING, message)

    data class Unlocked(val plan: String, val at: Long, val stamp: String)

    data class Command(
        val pushId: String,
        val id: String,
        val at: Long,
        val op: String,
        val args: JSONObject,
        val from: String,
        val hasExpect: Boolean,
        val expect: Any?,
        val unlocked: Unlocked?,
        val expiresAt: Long = 0L,
    )

    fun parse(pushId: String, json: JSONObject?): Command? {
        json ?: return null
        val op = json.optString("op").ifEmpty { return null }
        val unlocked = json.optJSONObject("unlocked")?.let { u ->
            Unlocked(u.optString("plan"), u.optLong("at"), u.optString("lockdownStamp", u.optString("stamp")))
        }
        return Command(
            pushId = pushId,
            id = json.optString("id").ifEmpty { pushId },
            at = json.optLong("at"),
            op = op,
            args = json.optJSONObject("args") ?: JSONObject(),
            from = json.optString("from"),
            hasExpect = json.has("expect"),
            expect = json.opt("expect")?.takeIf { it != JSONObject.NULL },
            unlocked = unlocked,
            expiresAt = json.optLong("expiresAt"),
        )
    }

    fun commands(json: JSONObject?): List<Command> =
        json?.keys()?.asSequence()?.toList()?.sorted()?.mapNotNull { parse(it, json.optJSONObject(it)) }.orEmpty()

    fun tooOld(command: Command, now: Long) = command.at <= 0L || (now - command.at > MAX_AGE_MS && now > command.expiresAt)

    fun expired(command: Command, now: Long) = command.expiresAt > 0L && now > command.expiresAt

    fun ran(text: String?): Map<String, Long> = runCatching {
        val o = JSONObject(text ?: return emptyMap())
        o.keys().asSequence().associateWith { o.optLong(it) }
    }.getOrDefault(emptyMap())

    fun prune(ran: Map<String, Long>, now: Long): Map<String, Long> = ran.filterValues { now - it <= KEEP_MS }

    fun writeRan(ran: Map<String, Long>): String = JSONObject(ran as Map<*, *>).toString()

    enum class Guard { NONE, LOOSENS, CHANGING_APPS, HIDDEN_APPS, DEFENSIVE }

    data class LockState(
        val on: Boolean,
        val open: Boolean,
        val timedEnd: Long?,
        val never: Boolean,
        val stamp: String,
        val changingApps: Boolean,
        val hiddenApps: Boolean,
    )

    fun lockKey(on: Boolean, onSince: Long, why: String?, timed: Boolean, breakStart: Long, challenge: String, rules: List<String>) =
        hash(listOf(on, if (on) onSince else 0L, why.orEmpty(), timed, breakStart, challenge).joinToString("|") + "|" + rules.joinToString("|"))

    fun nextStamp(key: String, savedKey: String?, savedStamp: Long, now: Long): Long =
        if (key == savedKey && savedStamp > 0L) savedStamp else now

    fun clock(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(ms).atZone(zone))

    fun unlockedOk(state: LockState, unlocked: Unlocked?, now: Long) =
        unlocked != null && unlocked.stamp.isNotEmpty() && unlocked.stamp == state.stamp && unlocked.at > 0L && now - unlocked.at in -SKEW_MS..UNLOCK_MS + SKEW_MS

    fun check(state: LockState, guard: Guard, unlocked: Unlocked?, now: Long, zone: ZoneId = ZoneId.systemDefault()) {
        when (guard) {
            Guard.NONE -> return
            Guard.CHANGING_APPS -> if (state.changingApps) refuse(Code.LOCKDOWN, Messages.LOCKDOWN)
            Guard.HIDDEN_APPS -> if (state.hiddenApps || state.changingApps) refuse(Code.LOCKDOWN, Messages.LOCKDOWN)
            Guard.DEFENSIVE -> if (state.on) refuse(Code.LOCKDOWN, Messages.DEFENSIVE, mapOf("reason" to "defensive"))
            Guard.LOOSENS -> {
                if (state.open) return
                state.timedEnd?.let { refuse(Code.LOCKDOWN, Messages.timed(clock(it, zone)), mapOf("reason" to "timed", "until" to it)) }
                if (state.never) refuse(Code.LOCKDOWN, Messages.LOCKDOWN)
                if (!unlockedOk(state, unlocked, now)) refuse(Code.UNLOCK, Messages.UNLOCK)
            }
        }
    }

    fun canonical(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canonical(value.opt(it)) }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonical(value.opt(it)) }
        is Map<*, *> -> canonical(JSONObject(value))
        is Collection<*> -> canonical(JSONArray(value))
        is String -> JSONObject.quote(value)
        is Boolean -> value.toString()
        is Number -> number(value)
        else -> JSONObject.quote(value.toString())
    }

    private fun number(n: Number): String {
        val d = n.toDouble()
        return if (d == Math.floor(d) && !d.isInfinite() && Math.abs(d) < 1e15) d.toLong().toString() else d.toString()
    }

    fun hash(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    fun hashOf(value: Any?) = "sha:" + hash(canonical(value))

    fun conflicts(command: Command, current: Any?): Boolean {
        if (!command.hasExpect) return false
        val expect = command.expect
        if (expect is String && expect.startsWith("sha:")) return expect != hashOf(current)
        return canonical(expect) != canonical(current)
    }

    fun result(ok: Boolean, at: Long, code: Code? = null, message: String? = null, before: Any? = null, after: Any? = null,
               tombstone: String? = null, extra: Map<String, Any> = emptyMap()): JSONObject = JSONObject().apply {
        put("at", at)
        put("ok", ok)
        code?.let { put("error", it.wire) }
        message?.let { put("message", it) }
        extra.forEach { (k, v) -> put(k, v) }
        if (ok) {
            put("before", before ?: JSONObject.NULL)
            put("after", after ?: JSONObject.NULL)
        }
        tombstone?.let { put("tombstone", it) }
    }

    fun changedAreas(hashes: Map<String, String>, sent: Map<String, String>): Set<String> =
        hashes.filter { (area, h) -> sent[area] != h }.keys

    fun tamaDue(lastSent: Long, now: Long) = due(lastSent, now, TAMA_EVERY_MS, false)

    fun due(last: Long, now: Long, every: Long, force: Boolean) = force || every <= 0L || last <= 0L || now - last >= every || now < last

    fun unanswered(pending: Map<String, String>, sent: Boolean, sentIds: Set<String>): Map<String, String> =
        if (sent) pending - sentIds else pending

    fun removable(commands: List<Command>, ran: Set<String>, sent: Boolean): List<String> =
        if (sent) commands.filter { it.id in ran }.map { it.pushId } else emptyList()

    fun oldResults(written: Map<String, Long>, now: Long): Set<String> = written.filterValues { now - it > KEEP_MS }.keys

    fun allowsAssistant(from: String, assistantOn: Boolean) = from != FROM || assistantOn

    fun opsOf(json: JSONObject): List<String> = json.optJSONArray("ops")?.let { a ->
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("op")?.ifEmpty { null } }
    }.orEmpty()
}
