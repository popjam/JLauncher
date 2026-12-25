package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.olauncher.helper.Defensive
import app.olauncher.helper.DefensiveCheck
import app.olauncher.helper.Spending
import app.olauncher.ui.AvatarNow
import app.olauncher.ui.HomeDrawing
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.time.LocalDate
import java.util.concurrent.Executors

object AvatarLines {

    private const val FILE = "t3-avatar-lines.json"
    private const val PREFS = "t3bubble"
    private const val CLOCK = "clock"
    private const val RETRY_MS = 10 * 60_000L
    private const val LATE_MS = 30 * 60_000L

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val random = SecureRandom()
    private var kept: List<BubbleLine>? = null
    private var asking: String? = null
    private var failedAt = 0L

    var onAsked: (() -> Unit)? = null
    var onAnswer: ((ready: Boolean) -> Unit)? = null

    fun settings(context: Context): BubbleSettings = BubbleSettings.of(T3Settings.shown(context), T3AssistantStore.chat(context)?.avatarHold == true)

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE)

    private fun lines(context: Context): List<BubbleLine> = kept ?: runCatching {
        val all = JSONArray(file(context).readText())
        (0 until all.length()).mapNotNull { BubbleLine.parse(all.optJSONObject(it)) }
    }.getOrDefault(emptyList()).also { kept = it }

    private fun save(context: Context, lines: List<BubbleLine>) {
        if (lines == kept) return
        kept = lines
        runCatching {
            val file = file(context)
            if (lines.isEmpty()) return@runCatching file.delete()
            val temp = File(file.path + ".tmp")
            temp.writeText(JSONArray(lines.map { it.json() }).toString())
            temp.renameTo(file)
        }
    }

    private fun usable(context: Context, name: String, settings: BubbleSettings) = lines(context).filter { it.avatar == name && settings.allows(it) && it.fresh(System.currentTimeMillis()) }

    fun pick(context: Context): BubbleLine? {
        val name = AvatarNow.name(context) ?: return null
        val ready = usable(context, name, settings(context))
        return if (ready.isEmpty()) null else ready[random.nextInt(ready.size)]
    }

    fun shown(context: Context, line: BubbleLine) {
        save(context, lines(context) - line)
        fill(context, force = true)
    }

    fun fill(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        val settings = settings(app)
        val name = AvatarNow.name(app)
        if (!settings.wanted || name == null || !HomeDrawing.available(app)) return save(app, emptyList())
        val ready = usable(app, name, settings)
        save(app, ready)
        if (ready.size >= settings.ready || asking != null) return
        val now = SystemClock.elapsedRealtime()
        if (!force && failedAt != 0L && now - failedAt < RETRY_MS) return
        asking = name
        val personal = settings.kinds == null || BubbleSettings.PERSONAL in settings.kinds
        worker.execute {
            val line = runCatching {
                val habits = if (personal) runCatching { habits(app) }.getOrDefault(emptyList()) else emptyList()
                val body = T3Backup.call(app) { api, _ -> api.assistantLine(name, habits) }
                BubbleLine.parse(JSONObject(body).optJSONObject("line"))
            }.getOrNull()
            main.post { answered(app, name, line) }
        }
    }

    private fun answered(app: Context, name: String, line: BubbleLine?) {
        asking = null
        failedAt = if (line == null) SystemClock.elapsedRealtime() else 0L
        if (line != null && AvatarNow.name(app) == line.avatar && lines(app).none { it.text == line.text }) save(app, lines(app) + line)
        val moved = AvatarNow.name(app) != name
        if (line != null || moved) fill(app)
        if (!moved || pick(app) != null) onAnswer?.invoke(pick(app) != null)
    }

    private fun habits(context: Context): List<String> {
        val signals = DefensiveCheck.signals(context, setOf(Defensive.Habit.SCREEN, Defensive.Habit.LATE, Defensive.Habit.SPEND))
        val today = LocalDate.now()
        val bought = if (!Spending.isEnabled(context)) emptyList() else Spending.purchases(context).filter { it.cents > 0 && it.date > today.minusDays(14) }
            .map { BubbleHabits.Bought(it.brand, it.category, it.date) }
        return BubbleHabits.notes(today, signals.totals, signals.nights.mapValues { it.value.lateMs > LATE_MS }, signals.spend, bought)
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun clock(context: Context): BubbleClock = BubbleClock.parse(prefs(context).getString(CLOCK, null))

    fun setClock(context: Context, clock: BubbleClock) = prefs(context).edit().putString(CLOCK, clock.json()).apply()

    fun askToSpeak(context: Context) {
        setClock(context, clock(context).copy(asked = true))
        fill(context, force = true)
        onAsked?.invoke()
    }

    fun waiting(context: Context): Int = AvatarNow.name(context)?.let { usable(context, it, settings(context)).size } ?: 0
}
