package app.olauncher.alarm

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import app.olauncher.R
import app.olauncher.data.BackupManager
import app.olauncher.helper.AppLocks
import app.olauncher.helper.RowLocks
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.util.concurrent.CopyOnWriteArrayList

object AlarmStore {

    const val PREFS = "alarms"
    const val PAGE = "alarmFragment"
    private const val ALL = "all"
    private const val USED = "used"
    private const val LAST = "last"
    private const val RUN_PREFS = "alarm_run"
    private const val RUN = "run"
    private const val PLAN = "plan"

    class Number(val key: String, val start: Int, val range: IntRange, val guards: Boolean = true)

    val RING_MINUTES = Number("ringMinutes", 60, 5..180)
    val IN_HOURS = Number("inHours", 8, 1..12, guards = false)
    val LOUDER_SECONDS = Number("louderSeconds", 30, 5..300)
    val FIRST_CHECK = Number("firstCheck", 5, 1..30)
    val SECOND_CHECK = Number("secondCheck", 15, 0..60)
    val ANSWER_SECONDS = Number("answerSeconds", 60, 15..300)
    val CHECK_STEPS = Number("checkSteps", 50, 10..500)
    val CHECK_MINUTES = Number("checkMinutes", 15, 5..60)
    val STILL_MINUTES = Number("stillMinutes", 5, 2..30)
    val NUMBERS = listOf(RING_MINUTES, IN_HOURS, LOUDER_SECONDS, FIRST_CHECK, SECOND_CHECK, ANSWER_SECONDS, CHECK_STEPS, CHECK_MINUTES, STILL_MINUTES)

    private const val ON_HOME = "onHome"
    private const val CLOCK_OPENS = "clockOpens"
    const val OPENS_ALARMS = "alarms"
    const val OPENS_CLOCK = "clock"

    private fun file(c: Context, name: String): SharedPreferences =
        c.applicationContext.createDeviceProtectedStorageContext().getSharedPreferences(name, Context.MODE_PRIVATE)

    fun prefs(c: Context): SharedPreferences = file(c, PREFS)

    fun number(c: Context, n: Number): Int = prefs(c).getInt(n.key, n.start).coerceIn(n.range)

    fun setNumber(c: Context, n: Number, value: Int): Boolean {
        if (n.guards && held(c) != null) return false
        prefs(c).edit().putInt(n.key, value.coerceIn(n.range)).apply()
        backUp(c)
        return true
    }

    fun onHome(c: Context) = prefs(c).getBoolean(ON_HOME, true)

    fun setOnHome(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(ON_HOME, on).apply()
        backUp(c)
        tell()
    }

    fun clockOpens(c: Context): String = prefs(c).getString(CLOCK_OPENS, null) ?: OPENS_ALARMS

    fun setClockOpens(c: Context, value: String) {
        prefs(c).edit().putString(CLOCK_OPENS, value).apply()
        backUp(c)
    }

    fun rules(c: Context) = AlarmRules(
        number(c, RING_MINUTES) * 60_000L, number(c, FIRST_CHECK) * 60_000L, number(c, SECOND_CHECK) * 60_000L, number(c, ANSWER_SECONDS) * 1000L,
        number(c, CHECK_STEPS), number(c, CHECK_MINUTES) * 60_000L, number(c, STILL_MINUTES) * 60_000L)

    @Volatile private var kept: Pair<String?, List<Alarm>>? = null

    fun all(c: Context): List<Alarm> {
        val text = prefs(c).getString(ALL, null)
        kept?.let { if (it.first == text) return it.second }
        return Alarm.read(text).also { kept = text to it }
    }

    fun get(c: Context, id: String): Alarm? = all(c).firstOrNull { it.id == id }

    fun soonest(c: Context, now: ZonedDateTime = ZonedDateTime.now()): Pair<Alarm, ZonedDateTime>? = AlarmTimes.soonest(all(c), now)

    internal fun write(c: Context, alarms: List<Alarm>) {
        prefs(c).edit().putString(ALL, Alarm.write(alarms)).commit()
        AlarmPlanner.plan(c)
        backUp(c)
        tell()
    }

    fun lockKey(id: String) = RowLocks.key(PAGE, id)

    fun lockedUntil(c: Context, id: String): Long? = RowLocks.until(c, lockKey(id))

    fun ringing(c: Context, id: String): Boolean = AlarmRunner.run(c)?.let { it.live && it.alarm.id == id } == true

    fun refusal(c: Context, id: String): String? = lockedUntil(c, id)?.let { c.getString(R.string.alarm_locked, AppLocks.left(it - System.currentTimeMillis())) }
        ?: if (ringing(c, id)) c.getString(R.string.alarm_ringing) else null

    fun held(c: Context): String? = if (AlarmRunner.run(c)?.live == true) c.getString(R.string.alarm_ringing) else all(c).firstNotNullOfOrNull { refusal(c, it.id) }

    fun put(c: Context, alarm: Alarm): Boolean {
        if (refusal(c, alarm.id) != null) return false
        val all = all(c)
        prefs(c).edit().putString(LAST, alarm.id).apply()
        write(c, if (all.any { it.id == alarm.id }) all.map { if (it.id == alarm.id) alarm else it } else all + alarm)
        return true
    }

    fun change(c: Context, id: String, by: (Alarm) -> Alarm): Boolean = get(c, id)?.let { put(c, by(it)) } == true

    fun turn(c: Context, id: String, on: Boolean): Boolean =
        change(c, id) { if (on) AlarmTimes.turnedOn(it, ZonedDateTime.now()) else it.copy(on = false, date = null, skip = null) }

    fun time(c: Context, id: String, minute: Int): Boolean = change(c, id) { AlarmTimes.timed(it, minute, it.days, ZonedDateTime.now()) }

    fun days(c: Context, id: String, days: Set<DayOfWeek>): Boolean = change(c, id) { AlarmTimes.timed(it, it.minute, days, ZonedDateTime.now()) }

    fun delete(c: Context, id: String): Boolean {
        if (get(c, id) == null || refusal(c, id) != null) return false
        write(c, all(c).filter { it.id != id })
        return true
    }

    private fun fresh(c: Context, minute: Int): Alarm {
        val all = all(c)
        val last = prefs(c).getString(LAST, null)
        val id = generateSequence(System.currentTimeMillis()) { it + 1 }.map { "a" + it.toString(36) }.first { id -> all.none { it.id == id } }
        return (all.firstOrNull { it.id == last } ?: all.lastOrNull() ?: Alarm(id, minute))
            .copy(id = id, minute = minute, on = true, days = emptySet(), date = null, skip = null, name = "")
    }

    class Added(val alarm: Alarm, val before: Alarm?)

    fun add(c: Context, minute: Int, days: Set<DayOfWeek> = emptySet(), name: String = "", now: ZonedDateTime = ZonedDateTime.now()): Added {
        val same = if (name.isNotEmpty()) null else all(c).filter { it.minute == minute && it.days == days && refusal(c, it.id) == null }.maxByOrNull { it.on }
        val made = AlarmTimes.turnedOn((same ?: fresh(c, minute)).copy(days = days).let { if (name.isEmpty()) it else it.copy(name = name.take(Alarm.NAME_MOST)) }, now)
        put(c, made)
        return Added(made, same)
    }

    fun undo(c: Context, added: Added): Boolean = if (added.before == null) delete(c, added.alarm.id) else put(c, added.before)

    fun used(c: Context): Map<Int, Int> = runCatching {
        val o = JSONObject(prefs(c).getString(USED, null) ?: "{}")
        o.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { it to o.optInt(k) } }.toMap()
    }.getOrDefault(emptyMap())

    fun use(c: Context, minute: Int, by: Int = 1) {
        val now = used(c).toMutableMap()
        now[minute] = ((now[minute] ?: 0) + by).coerceAtLeast(0)
        prefs(c).edit().putString(USED, JSONObject(now.filterValues { it > 0 }.mapKeys { it.key.toString() }).toString()).apply()
    }

    internal fun boot(c: Context): Int = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1)

    internal fun readRun(c: Context): AlarmRun? = AlarmRun.read(file(c, RUN_PREFS).getString(RUN, null), boot(c))

    internal fun writeRun(c: Context, run: AlarmRun?) {
        file(c, RUN_PREFS).edit().apply { if (run == null) remove(RUN) else putString(RUN, run.json().toString()) }.commit()
    }

    internal fun planned(c: Context): Pair<Long, List<String>>? = file(c, RUN_PREFS).getString(PLAN, null)?.split('|')
        ?.let { parts -> parts[0].toLongOrNull()?.let { it to parts.drop(1) } }

    internal fun writePlan(c: Context, at: Long?, ids: List<String>) {
        file(c, RUN_PREFS).edit().apply { if (at == null) remove(PLAN) else putString(PLAN, (listOf(at.toString()) + ids).joinToString("|")) }.commit()
    }

    private fun backUp(c: Context) {
        if (c.getSystemService(UserManager::class.java).isUserUnlocked) BackupManager.requestSync(c)
    }

    fun now() = SystemClock.elapsedRealtime()

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun listen(l: () -> Unit) {
        listeners.addIfAbsent(l)
    }

    fun unlisten(l: () -> Unit) {
        listeners.remove(l)
    }

    fun tell() {
        main.post { listeners.forEach { it() } }
    }
}
