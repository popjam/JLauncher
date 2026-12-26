package app.olauncher.helper

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.olauncher.R
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Failover
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Restart
import app.olauncher.t3.T3Sync

enum class Away { PHONE, COMPUTER }

class ReachRule {

    private var lostAt: Long? = null
    private var online = true
    private var firstFailure: Long? = null
    private var lastFailure = 0L
    private var phonesFault = false
    private var looked = false
    private var due = false

    val noNetwork: Boolean get() = lostAt != null
    val phoneOff: Boolean get() = noNetwork || (!online && firstFailure != null)
    val failing: Boolean get() = firstFailure != null

    fun forgetOld(now: Long) {
        if (firstFailure != null && now - lastFailure >= ARRIVAL_MS) answered()
    }

    fun network(now: Long, there: Boolean, internet: Boolean, waitMs: Long) {
        if (!there) {
            if (lostAt == null) lostAt = now
            return
        }
        val back = lostAt != null
        lostAt = null
        if (back || (internet && !online)) {
            if (confirmed(waitMs) && !phonesFault) due = true else answered()
        }
        val gone = online && !internet
        online = internet
        if (gone && firstFailure == null) failed(now, waitMs)
    }

    fun answered() {
        firstFailure = null
        phonesFault = false
        looked = false
        due = false
    }

    fun failed(now: Long, waitMs: Long) {
        if (noNetwork) return
        if (!confirmed(waitMs) && now - lastFailure > maxOf(ARRIVAL_MS, 3 * waitMs)) answered()
        if (firstFailure == null) {
            firstFailure = now
            phonesFault = !online
        }
        lastFailure = now
        due = false
    }

    private fun confirmed(waitMs: Long): Boolean = firstFailure.let { it != null && lastFailure - it >= waitMs }

    fun away(now: Long, waitMs: Long): Away? {
        lostAt?.let { return if (now - it >= waitMs) Away.PHONE else null }
        if (!confirmed(waitMs)) return null
        return if (online && !phonesFault) Away.COMPUTER else Away.PHONE
    }

    fun nextIn(now: Long, waitMs: Long): Long? {
        val from = lostAt ?: firstFailure?.takeIf { !looked && away(now, waitMs) == null } ?: return null
        return (from + waitMs - now).takeIf { it > 0 }
    }

    fun looksNow(now: Long, waitMs: Long): Boolean {
        val first = firstFailure ?: return false
        if (due && !noNetwork) {
            due = false
            return true
        }
        if (noNetwork || looked || away(now, waitMs) != null || now - first < waitMs) return false
        looked = true
        return true
    }

    fun looksOnArrival(now: Long): Boolean {
        if (noNetwork || firstFailure == null || now - lastFailure < ARRIVAL_MS) return false
        looked = true
        return true
    }

    companion object {
        const val ARRIVAL_MS = 60_000L
    }
}

object Reach {

    const val WAIT_SECONDS = 10
    private const val REPLAY_MS = 1_000L

    private val rule = ReachRule()
    private val main = Handler(Looper.getMainLooper())
    private val server = ReachRule()
    private val listeners = LinkedHashSet<() -> Unit>()
    private val serverListeners = LinkedHashSet<() -> Unit>()
    private val networks = HashMap<Network, Boolean>()
    private var app: Context? = null
    private var shown: Pair<Away?, Boolean> = null to false
    private var serverShown: Away? = null
    private var startedAt = 0L
    private val look = Runnable { look() }
    private val replayed = Runnable { if (networks.isEmpty()) network(startedAt) }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val internet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (networks.put(network, internet) != internet) network(now())
        }

        override fun onLost(network: Network) {
            networks.remove(network)
            network(now())
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun manager(context: Context) = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    private fun waitMs(context: Context): Long = (T3AssistantStore.chat(context)?.moodOfflineSeconds ?: WAIT_SECONDS) * 1000L

    fun away(context: Context): Away? = waitMs(context).let { wait -> synchronized(rule) { rule.away(now(), wait) } }

    fun words(context: Context, away: Away?): String? = when (away) {
        null -> null
        Away.PHONE -> context.getString(R.string.t3_phone_offline)
        Away.COMPUTER -> T3AssistantStore.chat(context)?.let { it.backupFor ?: it.machine }?.takeIf { it.isNotBlank() }
            ?.let { context.getString(R.string.t3_machine_offline, it) } ?: context.getString(R.string.t3_offline)
    }

    fun phoneOff(context: Context): Boolean =
        if (tracking()) synchronized(rule) { rule.phoneOff } else !connected(context)

    private fun tracking(): Boolean = synchronized(listeners) { listeners.isNotEmpty() || serverListeners.isNotEmpty() }

    fun serverAway(context: Context): Away? {
        if (!tracking() && !connected(context)) return Away.PHONE
        val wait = waitMs(context)
        val watched = synchronized(listeners) { serverListeners.isNotEmpty() }
        return synchronized(rule) {
            if (!watched) server.forgetOld(now())
            server.away(now(), wait)
        }
    }

    fun serverFailing(): Boolean = synchronized(rule) { server.failing }

    fun serverAnswered() {
        val failing = synchronized(rule) { server.failing.also { if (it) server.answered() } }
        if (failing) main.post(look)
    }

    fun serverFailed(context: Context, failure: T3Failure) {
        if (!failure.offline) return serverAnswered()
        if (failure.restarting || T3Restart.holds(context)) return
        if (!tracking() && !connected(context)) return
        val wait = waitMs(context)
        synchronized(rule) { server.failed(now(), wait) }
        main.post(look)
    }

    @Suppress("DEPRECATION")
    private fun connected(context: Context): Boolean = runCatching {
        val manager = manager(context) ?: return true
        manager.allNetworks.any { network ->
            manager.getNetworkCapabilities(network)?.let {
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            } == true
        }
    }.getOrDefault(true)

    fun answered() {
        synchronized(rule) { rule.answered() }
        main.post(look)
    }

    fun failed(context: Context, failure: T3Failure) {
        if (!T3Failover.unreachable(failure)) return answered()
        if (failure.restarting || T3Restart.holds(context)) return
        val wait = waitMs(context)
        synchronized(rule) { rule.failed(now(), wait) }
        main.post(look)
    }

    fun addListener(context: Context, l: () -> Unit) {
        val tracked = tracking()
        val first = synchronized(listeners) { listeners.isEmpty().also { listeners += l } }
        if (!first) return
        shown = state(context)
        if (!tracked) begin(context)
        if (synchronized(rule) { rule.looksOnArrival(now()) }) T3AssistantStore.refreshSoon(context)
        main.post(look)
    }

    fun addServerListener(context: Context, l: () -> Unit) {
        val tracked = tracking()
        val first = synchronized(listeners) { serverListeners.isEmpty().also { serverListeners += l } }
        if (!first) return
        synchronized(rule) { server.forgetOld(now()) }
        if (!tracked) begin(context)
        serverShown = serverAway(context)
        main.post(look)
    }

    private fun begin(context: Context) {
        app = context.applicationContext
        startedAt = now()
        val wait = waitMs(context)
        val connected = connected(context)
        synchronized(rule) {
            listOf(rule, server).forEach { if (it.noNetwork && connected) it.network(startedAt, there = true, internet = true, wait) }
        }
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        runCatching { manager(context)?.registerNetworkCallback(request, callback, main) }.onSuccess { main.postDelayed(replayed, REPLAY_MS) }
    }

    fun removeListener(context: Context, l: () -> Unit) {
        if (synchronized(listeners) { listeners.remove(l) } && !tracking()) end(context)
    }

    fun removeServerListener(context: Context, l: () -> Unit) {
        if (synchronized(listeners) { serverListeners.remove(l) } && !tracking()) end(context)
    }

    private fun end(context: Context) {
        runCatching { manager(context)?.unregisterNetworkCallback(callback) }
        main.removeCallbacks(replayed)
        main.removeCallbacks(look)
        networks.clear()
    }

    private fun network(at: Long) {
        if (!tracking()) return
        val wait = waitMs(app ?: return)
        synchronized(rule) { listOf(rule, server).forEach { it.network(at, networks.isNotEmpty(), networks.values.any { v -> v }, wait) } }
        look()
    }

    private fun state(context: Context): Pair<Away?, Boolean> = away(context) to synchronized(rule) { rule.phoneOff }

    private fun look() {
        val context = app ?: return
        val (watching, watchingServer) = synchronized(listeners) { listeners.toList() to serverListeners.toList() }
        main.removeCallbacks(look)
        val wait = waitMs(context)
        val waits = mutableListOf<Long>()
        if (watching.isNotEmpty()) {
            if (synchronized(rule) { rule.looksNow(now(), wait) }) T3AssistantStore.refreshSoon(context)
            synchronized(rule) { rule.nextIn(now(), wait) }?.let { waits += it }
        }
        if (watchingServer.isNotEmpty()) {
            if (synchronized(rule) { server.looksNow(now(), wait) }) T3Sync.refreshSoon(context, force = true)
            synchronized(rule) { server.nextIn(now(), wait) }?.let { waits += it }
        }
        waits.minOrNull()?.let { main.postDelayed(look, it + 50) }
        if (watching.isNotEmpty()) {
            val next = state(context)
            if (next != shown) {
                shown = next
                watching.forEach { it() }
            }
        }
        if (watchingServer.isNotEmpty()) {
            val next = serverAway(context)
            if (next != serverShown) {
                serverShown = next
                watchingServer.forEach { it() }
            }
        }
    }
}
