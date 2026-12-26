package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.R
import app.olauncher.helper.Reach
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

object AssistantListsStore {

    private const val FILE = "t3-assistant-lists.json"

    private val main = Handler(Looper.getMainLooper())
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    @Volatile private var cache: AssistantListsCache? = null
    @Volatile private var unreachable = false
    @Volatile var missing = false
        private set
    private var asking = false
    private var askAgain = false
    private var generation = 0

    private fun cache(context: Context): AssistantListsCache = cache ?: synchronized(this) {
        cache ?: AssistantListsCache(File(context.applicationContext.noBackupFilesDir, FILE)).also { cache = it }
    }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    private fun changed() { main.post { listeners.forEach { it() } } }

    fun kept(context: Context): AssistantListsData? = cache(context).kept()

    fun offline(context: Context): Boolean = unreachable || Reach.phoneOff(context)

    fun clear(context: Context) {
        synchronized(this) { generation++ }
        cache(context).drop()
        unreachable = false
        changed()
    }

    fun noteStamp(context: Context, stamp: String?) {
        stamp ?: return
        if (cache(context).outdated(stamp)) refreshSoon(context, dropOnFailure = true)
    }

    fun refreshSoon(context: Context, dropOnFailure: Boolean = false) {
        val app = context.applicationContext
        synchronized(this) {
            if (asking) {
                if (dropOnFailure) askAgain = true
                return
            }
            asking = true
        }
        thread(name = "t3-assistant-lists") {
            var drop = dropOnFailure
            while (true) {
                refresh(app, drop)
                synchronized(this) {
                    if (!askAgain) {
                        asking = false
                        return@thread
                    }
                    askAgain = false
                    drop = true
                }
            }
        }
    }

    private fun refresh(app: Context, dropOnFailure: Boolean) {
        if (!T3Store(app).signedIn) return
        val before = kept(app)
        val wasOffline = unreachable
        val wasMissing = missing
        val started = synchronized(this) { generation }
        try {
            val body = T3Backup.call(app) { api, _ -> api.assistantLists(if (dropOnFailure) null else before?.stamp) }
            if (synchronized(this) { generation } != started) return
            unreachable = false
            missing = false
            when (AssistantListsRules.parse(body)) {
                is AssistantListsAnswer.Full -> cache(app).keep(body)
                null -> missing = true
                else -> Unit
            }
        } catch (e: T3Failure) {
            if (synchronized(this) { generation } != started) return
            if (e.unauthorized) T3Sync.signedOut(app)
            T3Block.refused(app, e)
            missing = e.status == 404
            unreachable = T3Failover.unreachable(e) || e.status == 503
            if (dropOnFailure || e.status == 404) cache(app).drop()
        }
        if (kept(app) != before || unreachable != wasOffline || missing != wasMissing || before == null) changed()
    }

    fun act(context: Context, body: JSONObject, done: (String?) -> Unit) {
        val app = context.applicationContext
        thread(name = "t3-assistant-lists-act") {
            val started = synchronized(this) { generation }
            val words = try {
                val answer = T3Backup.call(app) { api, _ -> api.assistantListsAct(body) }
                if (synchronized(this) { generation } == started) {
                    cache(app).keep(answer)
                    unreachable = false
                }
                null
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                T3Block.refused(app, e)
                if (e.status == 0) unreachable = true
                if (e.status == 404 || e.status == 409) refresh(app, false)
                e.message?.takeIf { e.status != 0 } ?: app.getString(R.string.t3_cant_reach)
            }
            changed()
            main.post { done(words) }
        }
    }
}
