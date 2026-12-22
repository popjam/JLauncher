package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.olauncher.helper.SecretStore

object SecretMemory {

    private const val REQUEST = "request|"

    private val store = SecretStore { SystemClock.elapsedRealtime() }
    private val main = Handler(Looper.getMainLooper())
    private val sweep = Runnable { sweepLater() }

    fun key(threadId: String, requestId: String) = "$REQUEST$threadId|$requestId"

    fun key(item: T3Item) = key(item.threadId, item.requestId.orEmpty())

    fun arrive(key: String, owner: Any) = store.arrive(key, owner)

    fun leave(context: Context, key: String, owner: Any) {
        store.leave(key, owner, T3PhoneSettings.secretMs(context))
        sweepLater()
    }

    fun read(key: String, field: String): String = store.read(key, field)

    fun write(key: String, field: String, value: CharSequence) = store.write(key, field, value)

    val showing: Boolean get() = store.showing

    fun has(key: String) = store.has(key)

    fun drop(key: String) = store.drop(key)

    fun keepRequests(items: List<T3Item>) =
        store.retain(REQUEST, items.filter { it.kind == T3Kind.SECRET && it.requestId != null }.mapTo(HashSet()) { key(it) })

    fun clearRequests() = store.retain(REQUEST, emptySet())

    private fun sweepLater() {
        main.removeCallbacks(sweep)
        store.sweep()?.let { main.postDelayed(sweep, it.coerceAtLeast(0) + 50) }
    }
}
