package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

enum class T3ComputerState(val id: String) {
    ASLEEP("asleep"),
    RESTING("resting"),
    WORKING("working"),
    BUSY("busy"),
    DRAINED("drained"),
    OVERLOADED("overloaded"),
    FULL("full"),
    OVERHEATING("overheating"),
    DISCONNECTED("disconnected");

    companion object {
        fun of(id: String?): T3ComputerState? = entries.firstOrNull { it.id == id }
    }
}

data class T3Computer(
    val id: String,
    val name: String,
    val local: Boolean = false,
    val alwaysOn: Boolean = false,
    val state: T3ComputerState? = null,
    val rank: Int = -1,
)

object T3Computers {

    fun of(machines: List<T3StatsMachine>): List<T3Computer> = machines.map { it.computer }.filter { it.id.isNotEmpty() }

    fun worst(computers: List<T3Computer>): T3Computer? = computers.filter { it.state != null }.maxByOrNull { it.rank }

    fun update(kept: List<T3Computer>, one: T3Computer): List<T3Computer> =
        if (kept.any { it.id == one.id }) kept.map { if (it.id == one.id) one else it } else kept + one

    fun withoutServer(kept: List<T3Computer>): List<T3Computer> = kept.map { c ->
        when {
            !c.local -> c.copy(state = null, rank = -1)
            c.alwaysOn -> c.copy(state = T3ComputerState.DISCONNECTED, rank = T3ComputerState.DISCONNECTED.ordinal)
            else -> c.copy(state = T3ComputerState.ASLEEP, rank = T3ComputerState.ASLEEP.ordinal)
        }
    }

    fun encode(computers: List<T3Computer>): String = JSONArray(computers.map {
        JSONObject().put("id", it.id).put("name", it.name).put("local", it.local).put("alwaysOn", it.alwaysOn).put("state", it.state?.id).put("rank", it.rank)
    }).toString()

    fun decode(raw: String?): List<T3Computer> = runCatching {
        val a = JSONArray(raw ?: return emptyList())
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            T3Computer(it.getString("id"), it.getString("name"), it.optBoolean("local"), it.optBoolean("alwaysOn"),
                T3ComputerState.of(it.optString("state")), it.optInt("rank", -1))
        }
    }.getOrDefault(emptyList())

    fun canTell(needsVpn: Boolean?, internet: Boolean, vpn: Boolean): Boolean = when (needsVpn) {
        null -> false
        true -> internet && vpn
        false -> internet
    }
}

class T3Reach {
    private var first: Long? = null
    private var last = 0L

    @Synchronized
    fun answered() { first = null }

    @Synchronized
    fun failed(now: Long): Boolean {
        val since = first?.takeIf { now - last <= FORGET_MS } ?: now.also { first = it }
        last = now
        return now - since >= SURE_MS
    }

    companion object {
        const val SURE_MS = 45_000L
        const val FORGET_MS = 10 * 60_000L
    }
}
