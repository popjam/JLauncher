package app.olauncher.helper

import android.content.Context
import android.content.Intent
import app.olauncher.data.BackupManager
import app.olauncher.helper.MoneyAlerts.Direction
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

object MoneyMoves {

    data class Move(
        val time: Long,
        val cents: Long,
        val direction: Direction,
        val key: String,
        val kind: String? = null,
        val who: String? = null,
        val text: String = "",
        val manual: Boolean = false,
        val edited: Boolean = false,
        val deleted: Boolean = false,
        val readCents: Long = cents,
        val readDirection: Direction = direction,
    ) {
        val id: String get() = "$key@$time"
        val date: LocalDate get() = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

        fun json(): JSONObject = JSONObject().put("time", time).put("cents", cents).put("direction", direction.id).put("key", key).apply {
            kind?.let { put("kind", it) }
            who?.let { put("who", it) }
            if (text.isNotEmpty()) put("text", text)
            if (manual) put("manual", true)
            if (edited) put("edited", true)
            if (deleted) put("deleted", true)
            if (readCents != cents) put("readCents", readCents)
            if (readDirection != direction) put("readDirection", readDirection.id)
        }
    }

    fun fromJson(o: JSONObject): Move? {
        val direction = Direction.of(o.optString("direction")) ?: return null
        val cents = o.optLong("cents")
        return Move(o.optLong("time"), cents, direction, o.optString("key"), o.optString("kind").ifEmpty { null }, o.optString("who").ifEmpty { null },
            o.optString("text"), o.optBoolean("manual"), o.optBoolean("edited"), o.optBoolean("deleted"), o.optLong("readCents", cents),
            Direction.of(o.optString("readDirection")) ?: direction)
    }

    internal fun parse(json: String?): List<Move> {
        val a = json?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::fromJson) }
    }

    internal fun isRepeat(all: List<Move>, new: Move): Boolean = all.any { old ->
        !old.manual && old.readCents == new.cents && (old.key == new.key ||
            (new.direction != Direction.UNKNOWN && old.readDirection == new.direction && old.text != new.text &&
                abs(old.time - new.time) < SAME_ALERT_MS && (old.who == null || new.who == null || old.who.equals(new.who, true))))
    }

    internal fun trimmed(all: List<Move>, now: Long): List<Move> {
        val recent = all.filter { it.time >= now - KEEP_MS }.sortedByDescending { it.time }
        val unread = recent.filter { it.direction == Direction.UNKNOWN && !it.deleted }.drop(MAX_UNKNOWN).map { it.id }.toSet()
        return recent.filterNot { it.id in unread }
    }

    internal fun isPaidByCard(move: Move, cents: Long, time: Long) = !move.manual && !move.edited && !move.deleted &&
        move.direction == Direction.SENT && move.kind == "payment" && move.cents == cents && abs(move.time - time) < SAME_PAYMENT_MS

    fun all(context: Context): List<Move> = stored(context).filter { !it.deleted }

    fun find(context: Context, id: String): Move? = all(context).firstOrNull { it.id == id }

    internal fun record(context: Context, read: MoneyAlerts.Read, text: String, key: String, time: Long, cardPurchases: List<Pair<Long, Long>>) {
        val move = Move(time, read.cents, read.direction, key, read.kind, read.who, MoneyAlerts.mask(text).take(MAX_TEXT))
        if (cardPurchases.any { (cents, at) -> isPaidByCard(move, cents, at) }) return
        change(context) { all -> if (isRepeat(all, move)) all else trimmed(all + move, System.currentTimeMillis()) }
    }

    internal fun dropPaidByCard(context: Context, cents: Long, time: Long) = change(context) { all -> all.filterNot { isPaidByCard(it, cents, time) } }

    fun add(context: Context, direction: Direction, cents: Long, who: String?, kind: String?, time: Long): Move {
        val move = Move(time, cents, direction, "manual:" + UUID.randomUUID(), clean(kind), clean(who), manual = true)
        change(context) { it + move }
        BackupManager.requestSync(context)
        return move
    }

    fun edit(context: Context, id: String, direction: Direction?, cents: Long?, who: String?, kind: String?): Move? {
        val old = find(context, id) ?: return null
        val new = old.copy(direction = direction ?: old.direction, cents = cents ?: old.cents, who = if (who == null) old.who else clean(who),
            kind = if (kind == null) old.kind else clean(kind), edited = true)
        put(context, id, new)
        return new
    }

    fun delete(context: Context, id: String): Move? {
        val old = find(context, id) ?: return null
        put(context, id, if (old.manual) null else old.copy(deleted = true))
        return old
    }

    fun stored(context: Context, id: String): Move? = stored(context).firstOrNull { it.id == id }

    fun put(context: Context, id: String, move: Move?) {
        change(context) { all -> all.filterNot { it.id == id } + listOfNotNull(move) }
        BackupManager.requestSync(context)
    }

    private fun clean(text: String?) = text?.let { MoneyAlerts.mask(it).trim().take(MAX_NAME) }?.ifEmpty { null }

    private fun stored(context: Context): List<Move> = synchronized(LOCK) { parse(prefs(context).getString(KEY, null)) }

    private fun change(context: Context, block: (List<Move>) -> List<Move>) = synchronized(LOCK) {
        val old = stored(context)
        val new = block(old)
        if (new != old) prefs(context).edit().putString(KEY, JSONArray(new.sortedByDescending { it.time }.map { it.json() }).toString()).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("spending", Context.MODE_PRIVATE)

    private val LOCK = Any()
    private const val KEY = "moves"
    private const val MAX_TEXT = 200
    private const val MAX_NAME = 60
    private const val MAX_UNKNOWN = 60
    private const val KEEP_MS = 400L * 24 * 60 * 60 * 1000
    private const val SAME_ALERT_MS = 5 * 60 * 1000L
    private const val SAME_PAYMENT_MS = 15 * 60 * 1000L
}

class BankTestReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!app.olauncher.BuildConfig.DEBUG) return
        val source = if (intent.getStringExtra("from") == "wallet") Spending.WALLET else Spending.COMMBANK
        val time = System.currentTimeMillis() - intent.getIntExtra("agoMinutes", 0) * 60_000L
        Spending.read(context, source, intent.getStringExtra("text").orEmpty(), intent.getStringExtra("key") ?: "test|$time", time)
    }
}
