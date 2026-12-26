package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import kotlin.concurrent.thread

class T3LiveLine private constructor(private val app: Context, private val listener: Listener) {

    interface Listener {
        fun onEvent(event: T3LiveEvent)
        fun onDown()
    }

    @Volatile var closed = false
        private set
    @Volatile var connected = false
        private set
    @Volatile private var connection: HttpURLConnection? = null
    private var reader: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    companion object {
        private var open: T3LiveLine? = null
        @Volatile private var offUntil = 0L
        @Volatile private var offFor: String? = null

        fun open(context: Context, listener: Listener): T3LiveLine? {
            val app = context.applicationContext
            val server = T3Store(app).server ?: return null
            if (offFor == server && System.currentTimeMillis() < offUntil) return null
            open?.close()
            return T3LiveLine(app, listener).also {
                open = it
                it.start()
            }
        }
    }

    private fun start() {
        reader = thread(name = "t3-live", isDaemon = true) { run() }
    }

    fun close() {
        if (closed) return
        closed = true
        connected = false
        if (open === this) open = null
        reader?.interrupt()
        val going = connection ?: return
        thread(name = "t3-live-close", isDaemon = true) { going.disconnect() }
    }

    private fun post(action: () -> Unit) = main.post { if (!closed) action() }

    private fun run() {
        var drops = 0
        while (!closed) {
            val started = System.currentTimeMillis()
            var up = false
            try {
                val stream = T3Backup.call(app, counts = false) { api, _ -> api.assistantLive { connection = it } }
                if (closed) break
                up = true
                connected = true
                stream.bufferedReader(Charsets.UTF_8).let { lines ->
                    while (!closed) {
                        val line = lines.readLine() ?: break
                        T3Live.listsStamp(line)?.let { AssistantListsStore.noteStamp(app, it) }
                        val event = T3Live.parse(line) ?: continue
                        post { listener.onEvent(event) }
                    }
                }
            } catch (e: T3Failure) {
                if (closed) break
                if (e.status == 423) post { T3Block.refused(app, e) }
                if (T3Live.unsupported(e.status)) {
                    offFor = T3Store(app).server
                    offUntil = System.currentTimeMillis() + T3Live.RECHECK_MS
                    break
                }
            } catch (_: Exception) {
            }
            connection?.disconnect()
            connection = null
            connected = false
            if (closed) break
            post { listener.onDown() }
            if (up && System.currentTimeMillis() - started >= T3Live.STEADY_MS) drops = 0
            try {
                Thread.sleep(T3Live.gap(drops++))
            } catch (_: InterruptedException) {
                break
            }
        }
        connection?.disconnect()
        connected = false
        if (!closed) post {
            listener.onDown()
            close()
        }
    }
}
