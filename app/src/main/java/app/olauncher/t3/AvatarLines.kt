package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.olauncher.data.MoodStore
import app.olauncher.data.Prefs
import app.olauncher.helper.Defensive
import app.olauncher.helper.DefensiveCheck
import app.olauncher.helper.NotificationHistory
import app.olauncher.helper.Spending
import app.olauncher.ui.AvatarNow
import app.olauncher.ui.HomeDrawing
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

object AvatarLines {

    private const val FILE = "t3-avatar-lines.json"
    private const val PREFS = "t3bubble"
    private const val CLOCK = "clock"
    private const val MEMORY = "memory"
    private const val RETRY_MS = 10 * 60_000L
    private const val LATE_MS = 30 * 60_000L
    private const val HABIT_DAYS = 7

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val random = SecureRandom()
    private var kept: List<BubbleLine>? = null
    private var asking: String? = null
    private var failedAt = 0L

    var onAsked: (() -> Unit)? = null
    val wait = LineWait()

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

    private fun usable(context: Context, name: String, settings: BubbleSettings): List<BubbleLine> {
        val ready = lines(context).filter { it.avatar == name && !it.outdated && settings.allows(it) && it.fresh(System.currentTimeMillis()) }
        if (ready.none { it.once }) return ready
        val gone = memory(context).onceOn(LocalDate.now())
        return ready.filterNot { it.once && it.kind in gone }
    }

    fun pick(context: Context): BubbleLine? {
        val name = AvatarNow.name(context) ?: return null
        val ready = usable(context, name, settings(context))
        return if (ready.isEmpty()) null else ready[random.nextInt(ready.size)]
    }

    fun shown(context: Context, line: BubbleLine) {
        save(context, lines(context) - line)
        prefs(context).edit().putString(MEMORY, memory(context).shown(line, LocalDate.now()).json()).apply()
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
        if (OffPhoneStore.nightWithNone(app)) return
        asking = name
        val today = LocalDate.now()
        val memory = memory(app)
        val skip = memory.onceOn(today) + ready.filter { it.once }.map { it.kind }
        val seen = memory.items.keys + ready.mapNotNull { it.item }
        val near = if (settings.speaks(BubbleSettings.WILDLIFE)) Prefs(app).let { LineAsk.rough(it.weatherLatitude, it.weatherLongitude) } else null
        worker.execute {
            val line = runCatching {
                val ask = LineAsk(name, habits(app, settings, today), skip, seen, today, ZoneId.systemDefault(), near, journal(app, settings, today))
                val body = T3Backup.call(app) { api, _ -> api.assistantLine(ask) }
                BubbleLine.parse(JSONObject(body).optJSONObject("line"))
            }.getOrNull()
            main.post { answered(app, name, line) }
        }
    }

    private fun answered(app: Context, name: String, line: BubbleLine?) {
        asking = null
        val moved = AvatarNow.name(app) != name
        val new = line != null && AvatarNow.name(app) == line.avatar && lines(app).none { it.text == line.text }
        if (line != null && new) save(app, lines(app) + line)
        val useful = line != null && new && usable(app, name, settings(app)).any { it.text == line.text }
        failedAt = if (useful || (line != null && moved)) 0L else SystemClock.elapsedRealtime()
        if (useful || moved) fill(app)
        if (!moved || pick(app) != null) wait.answer(pick(app) != null)
    }

    private fun journal(context: Context, settings: BubbleSettings, today: LocalDate) =
        if (!settings.remembers(BubbleSettings.JOURNAL)) null
        else runCatching { LineAsk.oldNote(MoodStore(context).load().days.mapValues { it.value.note }, today) { random.nextInt(it) } }.getOrNull()

    private fun habits(context: Context, settings: BubbleSettings, today: LocalDate): List<String> {
        val screen = settings.uses(BubbleSettings.SCREEN)
        val spending = settings.uses(BubbleSettings.SPENDING)
        val used = if (!screen && !spending) emptyList() else runCatching {
            val wanted = (if (screen) setOf(Defensive.Habit.SCREEN, Defensive.Habit.LATE, Defensive.Habit.APP) else emptySet()) + if (spending) setOf(Defensive.Habit.SPEND) else emptySet()
            val signals = DefensiveCheck.signals(context, wanted)
            val bought = if (!spending || !Spending.isEnabled(context)) emptyList() else Spending.purchases(context).filter { it.cents > 0 && it.date > today.minusDays(14) }
                .map { BubbleHabits.Bought(it.brand, it.category, it.date) }
            val hidden = hiddenNames(context)
            BubbleHabits.apps(today, signals.apps.mapValues { it.value - hidden }) +
                BubbleHabits.notes(today, signals.totals, signals.nights.mapValues { it.value.lateMs > LATE_MS }, signals.spend, bought)
        }.getOrDefault(emptyList())
        val noise = if (!settings.uses(BubbleSettings.NOTIFICATIONS)) emptyList() else runCatching {
            val hidden = hiddenNames(context)
            BubbleHabits.noise(NotificationHistory.noise(context, HABIT_DAYS).filterNot { it.app in hidden })
        }.getOrDefault(emptyList())
        return (noise + used).take(BubbleHabits.MOST)
    }

    private fun hiddenNames(context: Context): Set<String> {
        val hidden = Prefs(context).hiddenApps.map { it.substringBefore('|') }.toSet() + context.packageName
        return DefensiveCheck.launchable(context).filterValues { it in hidden }.keys
    }

    private fun memory(context: Context): LineMemory = LineMemory.parse(prefs(context).getString(MEMORY, null))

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
