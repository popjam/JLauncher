package app.olauncher.t3

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import app.olauncher.data.Prefs
import app.olauncher.helper.Lockdown
import app.olauncher.helper.ScreenToday
import app.olauncher.helper.appUsagePermissionGranted
import app.olauncher.helper.usageStats.EventLogWrapper
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.Executors

object OffPhoneStore {

    private const val PREFS = "t3bubble"
    private const val STATE = "offPhone"
    private const val MOOD = "moodRest"

    private val worker = Executors.newSingleThreadExecutor()

    fun settings(context: Context): OffPhoneSettings = OffPhoneSettings.of(T3Settings.shown(context))

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun moment(context: Context) = Moment(System.currentTimeMillis(), SystemClock.elapsedRealtime(), Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0))

    private fun lock(context: Context): Lock? {
        val prefs = Prefs(context)
        if (!Lockdown.isOn(context, prefs)) return null
        fun ms(time: LocalDateTime?) = time?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L
        val plan = Lockdown.sharedPlan(context, prefs)
        val now = LocalDateTime.now()
        return Lock(prefs.lockdownOnSince, ms(plan.coveredSince(now)), ms(plan.until(now)))
    }

    @Synchronized
    private fun change(context: Context, block: (OffPhone?) -> OffPhone): OffPhone {
        val kept = OffPhone.parse(prefs(context).getString(STATE, null))
        val next = block(kept)
        if (next != kept) prefs(context).edit().putString(STATE, next.json()).apply()
        return next
    }

    private fun rules(context: Context) = OffPhoneRules(settings(context), ZoneId.systemDefault())

    fun putDown(context: Context) {
        change(context) { rules(context).putDown(it, moment(context), lock(context)) }
    }

    private fun used(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isInteractive && !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    fun look(context: Context, unlocked: Boolean = false): OffPhone {
        val now = moment(context)
        val using = unlocked || used(context)
        val state = change(context) { if (using) rules(context).inUse(it, now, lock(context)) else rules(context).look(it, now, lock(context)) }
        if (state.rests.isNotEmpty()) settle(context.applicationContext)
        return state
    }

    fun limited(context: Context): Boolean = settings(context).earn && Lockdown.isActive(context)

    fun left(context: Context): Int = look(context).lines

    fun use(context: Context) {
        change(context) { (it ?: OffPhone()).let { s -> s.copy(lines = (s.lines - 1).coerceAtLeast(0)) } }
    }

    fun nightWithNone(context: Context): Boolean = limited(context) && left(context) == 0 && rules(context).night(System.currentTimeMillis())

    fun next(context: Context): Long = rules(context).next(look(context), System.currentTimeMillis())

    private fun mood(context: Context) = MoodRest.parse(prefs(context).getString(MOOD, null)).on(LocalDate.now())

    fun moodMinutes(context: Context, usedMs: Long): Int = if (settings(context).rest) mood(context).minutes(usedMs) else (usedMs / OffPhoneRules.MINUTE).toInt()

    private fun settle(app: Context) = worker.execute {
        runCatching {
            val rests = OffPhone.parse(prefs(app).getString(STATE, null))?.rests.orEmpty()
            if (rests.isEmpty()) return@execute
            val limits = MoodRest.limits(T3AssistantStore.chat(app)?.moods.orEmpty())
            val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (app.appUsagePermissionGranted() && limits.isNotEmpty()) {
                val reader = EventLogWrapper(app)
                val next = rests.filter { it.from > start }.fold(mood(app)) { mood, rest ->
                    val used = reader.aggregateSimpleUsageStats(reader.aggregateForegroundStats(reader.getForegroundStatsByTimestamps(start, rest.from)))
                    mood.rested(used, rest.times, limits)
                }
                prefs(app).edit().putString(MOOD, next.json()).apply()
            }
            change(app) { it!!.copy(rests = it.rests - rests.toSet()) }
            ScreenToday.changed()
        }
    }
}
