package app.olauncher.t3

import android.content.Context
import org.json.JSONObject
import kotlin.concurrent.thread

object T3Signals {

    private const val FILE = "t3signals"
    private const val SENT = "sent"
    private const val RETRY_MS = 10 * 60_000L

    @Volatile private var sending = false
    @Volatile private var failedAt = 0L
    @Volatile private var waiting: (() -> Unit)? = null

    fun body(at: Long, phone: PhoneNow): JSONObject = JSONObject().put("at", T3Assistant.iso(at)).put("bedtimeMode", phone.bedtimeMode)
        .put("charging", phone.charging).put("music", phone.music).apply {
            phone.battery?.takeIf { !phone.charging }?.let { put("battery", it) }
            phone.screenMinutes?.let { put("screenMinutes", it) }
            phone.moodMinutes?.let { put("moodMinutes", it) }
        }

    fun report(context: Context, chat: AssistantChat, phone: PhoneNow, retry: Boolean = false) {
        if (chat.moods.isEmpty()) return
        val app = context.applicationContext
        if (sending) {
            waiting = { report(app, chat, phone, retry) }
            return
        }
        val prefs = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val on = T3Moods.reported(chat.moods, phone)
        if (on == prefs.getString(SENT, "")) return
        val now = System.currentTimeMillis()
        if (!retry && now - failedAt in 0 until RETRY_MS) return
        sending = true
        thread(name = "t3-signals") {
            try {
                T3Backup.call(app) { api, _ -> api.assistantSignals(body(now, phone).toString()) }
                prefs.edit().putString(SENT, on).apply()
            } catch (e: Exception) {
                failedAt = System.currentTimeMillis()
            } finally {
                sending = false
                waiting.also { waiting = null }?.invoke()
            }
        }
    }
}
