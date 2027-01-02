package app.olauncher.helper

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.os.SystemClock
import android.provider.Telephony
import app.olauncher.data.MoodStore
import app.olauncher.data.Prefs
import app.olauncher.helper.Defensive.Fix
import app.olauncher.helper.Defensive.Habit
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread

object DefensiveStore {

    private const val FILE = "defensive"
    private const val ON = "on"
    private const val OFF = "off"
    private const val SHOP = "shopApps"
    private const val SHOP_SEEDED = "shopSeeded"
    private const val WINDOWS = "windows."
    private const val SUGGESTION = "suggestion"
    private const val ANSWERED = "answered"
    private const val UNSENT = "unsentAnswers"
    private const val SENT_DIGEST = "sentDigest"
    private const val SENT_DIGEST_AT = "sentDigestAt"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun on(context: Context) = prefs(context).getBoolean(ON, false)
    fun setOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(ON, on).apply()

    fun habits(context: Context): Set<Habit> =
        Habit.values().toSet() - Defensive.decodeHabits(prefs(context).getString(OFF, Habit.SPEND.id))

    fun setHabit(context: Context, habit: Habit, on: Boolean) {
        val off = Habit.values().toSet() - habits(context)
        prefs(context).edit().putString(OFF, Defensive.encodeHabits(if (on) off - habit else off + habit)).apply()
    }

    fun shopApps(context: Context): Set<String> {
        val p = prefs(context)
        if (!p.getBoolean(SHOP_SEEDED, false)) {
            val installed = DefensiveCheck.launchable(context).values.toSet()
            val seeded = SHOP_SEED.filter { it in installed }.toSet()
            p.edit().putStringSet(SHOP, seeded).putBoolean(SHOP_SEEDED, true).apply()
            return seeded
        }
        return p.getStringSet(SHOP, emptySet()).orEmpty().toSet()
    }

    fun setShopApps(context: Context, pkgs: Set<String>) = prefs(context).edit().putStringSet(SHOP, pkgs).putBoolean(SHOP_SEEDED, true).apply()

    fun suggestion(context: Context): JSONObject? = prefs(context).getString(SUGGESTION, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
    fun setSuggestion(context: Context, json: JSONObject?) = prefs(context).edit().putString(SUGGESTION, json?.toString()).apply()

    fun answered(context: Context): List<String> = prefs(context).getString(ANSWERED, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    fun unsent(context: Context): JSONObject = runCatching { JSONObject(prefs(context).getString(UNSENT, null) ?: "{}") }.getOrDefault(JSONObject())

    @Synchronized
    fun addAnswer(context: Context, id: String, answer: JSONObject) {
        val unsent = unsent(context).put(id, answer)
        prefs(context).edit()
            .putString(ANSWERED, Defensive.remember(answered(context), id).joinToString("\n"))
            .putString(UNSENT, unsent.toString()).apply()
    }

    @Synchronized
    fun sentAnswer(context: Context, id: String) {
        val unsent = unsent(context).apply { remove(id) }
        prefs(context).edit().putString(UNSENT, unsent.toString()).apply()
    }

    fun sentDigest(context: Context) = prefs(context).getString(SENT_DIGEST, null)
    fun sentDigestAt(context: Context) = prefs(context).getLong(SENT_DIGEST_AT, 0L)
    fun setDigestTried(context: Context, at: Long) = prefs(context).edit().putLong(SENT_DIGEST_AT, at).apply()
    fun setDigestSent(context: Context, text: String) = prefs(context).edit().putString(SENT_DIGEST, text).apply()
    fun clearDigest(context: Context) = prefs(context).edit().remove(SENT_DIGEST).remove(SENT_DIGEST_AT).apply()

    fun windows(context: Context, habit: Habit): List<Lockdown.Window> {
        val now = LocalDateTime.now()
        return Lockdown.parseWindows(prefs(context).getString(WINDOWS + habit.id, "") ?: "").filter { it.end.isAfter(now) }
    }

    fun windows(context: Context): List<Lockdown.Window> = windows(context, Habit.LATE) + windows(context, Habit.MORNING)

    fun addWindows(context: Context, habit: Habit, add: List<Lockdown.Window>) {
        val all = (windows(context, habit) + add).distinct().sortedBy { it.start }
        prefs(context).edit().putString(WINDOWS + habit.id, Lockdown.formatWindows(all)).apply()
    }

    private val SHOP_SEED = listOf(
        "com.ubercab.eats", "com.dd.doordash", "com.menulog.m", "au.com.menulog.m", "com.deliveroo.orderapp",
        "com.amazon.mShop.android.shopping", "com.ebay.mobile", "com.einnovation.temu", "com.zzkko", "com.alibaba.aliexpresshd",
        "com.shein", "com.contextlogic.wish", "au.com.kmart", "com.catch.app", "com.target.ui",
    )
}

object DefensiveCheck {

    private const val DIGEST_EVERY_MS = 30 * 60_000L
    private const val PULL_EVERY_MS = 10 * 60_000L

    fun launchable(context: Context): Map<String, String> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0).associate { it.loadLabel(pm).toString() to it.activityInfo.packageName }
    }

    private fun handlers(context: Context, intent: Intent): Set<String> =
        runCatching { context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }.toSet() }
            .getOrDefault(emptySet())

    fun mapsOrCamera(context: Context, pkg: String): Boolean {
        val category = runCatching { context.packageManager.getApplicationInfo(pkg, 0).category }.getOrNull()
        if (category == ApplicationInfo.CATEGORY_MAPS) return true
        return pkg in handlers(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=a"))) ||
            pkg in handlers(context, Intent(MediaStore.ACTION_IMAGE_CAPTURE)) ||
            pkg in handlers(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
    }

    private fun neverSuggested(context: Context): Set<String> {
        val set = mutableSetOf(context.packageName)
        set += Defensive.NEVER_LOCKED
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()?.let { set += it }
        set += handlers(context, Intent(Intent.ACTION_DIAL))
        set += handlers(context, Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI))
        set += handlers(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))
        set += handlers(context, Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build()))
        set += handlers(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=a")))
        set += handlers(context, Intent(MediaStore.ACTION_IMAGE_CAPTURE))
        set += handlers(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        return set
    }

    fun canLock(context: Context, installed: Set<String>, never: Set<String>, pkg: String) =
        pkg in installed && pkg !in never && AppLocks.canLock(context, pkg)

    fun signals(context: Context, habits: Set<Habit>): Defensive.Signals {
        val today = LocalDate.now()
        val from = today.minusDays(Defensive.DIGEST_DAYS.toLong())
        val totals = mutableMapOf<LocalDate, Long>()
        if (Habit.SCREEN in habits) {
            runCatching { MoodStore(context).load() }.getOrNull()?.days?.forEach { (key, day) ->
                val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@forEach
                if (date.isAfter(from)) day.totalUsageMs?.let { totals[date] = it }
            }
            totals[today] = maxOf(totals[today] ?: 0L, Lockdown.totalScreenTimeToday(context))
        }
        val apps = mutableMapOf<LocalDate, MutableMap<String, Long>>()
        val lockable = mutableMapOf<String, List<String>>()
        if (Habit.APP in habits) {
            val usage = AppGroups.usage(context)
            val shown = AppGroups.resolve(AppGroups.totals(usage), AppGroups.manual(context))
            usage.values.forEach { byDay ->
                byDay.forEach { (date, raw) ->
                    if (!date.isAfter(from)) return@forEach
                    val day = apps.getOrPut(date) { mutableMapOf() }
                    raw.forEach { (name, ms) -> val n = shown[name] ?: name; day[n] = (day[n] ?: 0L) + ms }
                }
            }
            val candidates = Defensive.lockableNames(apps)
            if (candidates.isNotEmpty()) {
                val installed = launchable(context)
                val byKey = installed.entries.groupBy({ BlockItems.key(it.key) }, { it.value })
                val never = neverSuggested(context)
                candidates.forEach { name ->
                    val members = shown.filterValues { it == name }.keys + name
                    val pkgs = members.flatMap { byKey[BlockItems.key(it)].orEmpty() + installed.values.filter { p -> p == it } }
                        .flatMap { Limits.family(it) }.distinct()
                        .filter { it !in never && it in installed.values && AppLocks.canLock(context, it) }
                    if (pkgs.isNotEmpty()) lockable[name] = pkgs
                }
            }
        }
        val nights = if (Habit.LATE in habits || Habit.MORNING in habits) Sleep.nights(context)
            .filterKeys { it.isAfter(from) }
            .mapValues { (_, n) -> Defensive.Night(n.bedtime, n.wake, n.lateMs, n.morningMs) } else emptyMap()
        val spendOn = Habit.SPEND in habits && Spending.isEnabled(context)
        val shop = if (spendOn) {
            val names = launchable(context).entries.associate { (n, p) -> p to n }
            DefensiveStore.shopApps(context).filter { AppLocks.canLock(context, it) && it in names }.associateWith { names.getValue(it) }
        } else emptyMap()
        return Defensive.Signals(
            today, totals, apps, lockable, nights,
            spend = if (spendOn) Spending.dailyCents(context).filterKeys { it.isAfter(from) } else emptyMap(),
            weekLimitCents = if (spendOn) Spending.weekLimitCents(context) else 0L,
            shopApps = shop,
        )
    }

    fun pushDigest(context: Context, base: String) {
        val now = System.currentTimeMillis()
        if (!DefensiveStore.on(context)) return
        if (now - DefensiveStore.sentDigestAt(context) in 0 until DIGEST_EVERY_MS) return
        DefensiveStore.setDigestTried(context, now)
        val app = context.applicationContext
        thread {
            val habits = DefensiveStore.habits(app)
            val text = runCatching {
                Defensive.digest(signals(app, habits), habits, ZoneId.systemDefault().id, now).toString()
            }.getOrNull() ?: return@thread
            if (strip(DefensiveStore.sentDigest(app)) == strip(text)) return@thread
            runCatching { LockdownSync.request(app, "PUT", "$base/usage.json", text) }
                .onSuccess { DefensiveStore.setDigestSent(app, text) }
                .onFailure { android.util.Log.w("Defensive", "digest not sent: ${it.message}") }
        }
    }

    private fun strip(text: String?) = text?.replace(Regex("\"at\":\\d+"), "")

    fun pushAnswers(context: Context, base: String) {
        val unsent = DefensiveStore.unsent(context)
        if (unsent.length() == 0) return
        val app = context.applicationContext
        thread {
            unsent.keys().asSequence().toList().forEach { id ->
                val body = unsent.optJSONObject(id)?.toString() ?: return@forEach
                if (runCatching { LockdownSync.request(app, "PUT", "$base/defensiveAnswers/${Uri.encode(id)}.json", body) }.isSuccess)
                    DefensiveStore.sentAnswer(app, id)
            }
        }
    }

    @Volatile private var lastPull = 0L

    fun pull(context: Context, base: String) {
        val now = SystemClock.elapsedRealtime()
        if (!DefensiveStore.on(context)) return
        if (lastPull != 0L && now - lastPull < PULL_EVERY_MS) return
        lastPull = now
        val app = context.applicationContext
        thread {
            val text = runCatching { LockdownSync.request(app, "GET", "$base/defensive.json", null) }.getOrNull() ?: return@thread
            val json = runCatching { JSONObject(text) }.getOrNull()
            DefensiveStore.setSuggestion(app, json?.optJSONObject("suggestion"))
        }
    }

    fun forgetDigest(context: Context, base: String) {
        if (DefensiveStore.sentDigest(context) == null) return
        val app = context.applicationContext
        thread {
            if (runCatching { LockdownSync.request(app, "DELETE", "$base/usage.json", null) }.isSuccess) DefensiveStore.clearDigest(app)
        }
    }

    private fun canLockNow(context: Context): (String) -> Boolean {
        val installed = launchable(context).values.toSet()
        val never = neverSuggested(context)
        return { canLock(context, installed, never, it) }
    }

    fun open(context: Context): Defensive.Suggestion? {
        if (!DefensiveStore.on(context)) return null
        val json = DefensiveStore.suggestion(context) ?: return null
        val s = Defensive.parse(json, System.currentTimeMillis(), canLockNow(context)) ?: return null
        if (s.id in DefensiveStore.answered(context)) return null
        if (s.habit !in DefensiveStore.habits(context)) return null
        return s
    }

    fun current(context: Context): Defensive.Suggestion? = open(context)?.takeIf { !it.chatOnly && !covered(context, it) }

    fun refresh(context: Context, base: String, id: String) {
        if (DefensiveStore.suggestion(context)?.optString("id") == id) return
        val text = runCatching { LockdownSync.request(context, "GET", "$base/defensive.json", null) }.getOrNull() ?: return
        val suggestion = runCatching { JSONObject(text) }.getOrNull()?.optJSONObject("suggestion") ?: return
        DefensiveStore.setSuggestion(context, suggestion)
    }

    private fun lockdownUntil(context: Context, prefs: Prefs) =
        if (Lockdown.isOn(context, prefs)) Lockdown.activeUntil(context, prefs) ?: Long.MAX_VALUE else null

    private fun lockedUntil(context: Context, prefs: Prefs, lockdownUntil: Long?): (String) -> Long = { pkg ->
        maxOf(AppLocks.until(context, pkg, prefs) ?: 0L,
            if (lockdownUntil != null && Limits.anyOf(prefs.lockdownBlockedApps, pkg)) lockdownUntil else 0L)
    }

    private fun covered(context: Context, s: Defensive.Suggestion): Boolean {
        val prefs = Prefs(context)
        val now = System.currentTimeMillis()
        val fix = s.options[s.options.size / 2].fix
        val lockdownUntil = lockdownUntil(context, prefs)
        val end = Defensive.endOf(fix, LocalDateTime.now(), now) { Lockdown.epoch(it) }
        return when (fix) {
            is Fix.Lockdown -> lockdownUntil != null && lockdownUntil >= end
            is Fix.Lock -> fix.pkgs.all { lockedUntil(context, prefs, lockdownUntil)(it) >= end }
            is Fix.Nightly -> DefensiveStore.windows(context).isNotEmpty()
        }
    }

    fun check(context: Context, s: Defensive.Suggestion, other: JSONObject): Defensive.Checked {
        val checked = Defensive.otherFix(s, other, canLockNow(context), DefensiveStore.shopApps(context))
        val fix = checked.fix ?: return checked
        val prefs = Prefs(context)
        val lockdownUntil = lockdownUntil(context, prefs)
        val tighter = Defensive.tightens(fix, LocalDateTime.now(), System.currentTimeMillis(), lockdownUntil,
            lockedUntil(context, prefs, lockdownUntil), DefensiveStore.windows(context)) { Lockdown.epoch(it) }
        return if (tighter) checked else Defensive.Checked(null, "That wouldn't tighten anything.")
    }

    @Synchronized
    fun accept(context: Context, s: Defensive.Suggestion, pick: Int, where: String = Defensive.CARD): Boolean {
        val fix = s.options.getOrNull(pick)?.fix ?: return false
        if (s.id in DefensiveStore.answered(context)) return false
        apply(context, s, fix)
        answered(context, s, pick, where)
        return true
    }

    @Synchronized
    fun acceptOther(context: Context, s: Defensive.Suggestion, fix: Fix, where: String): Boolean {
        if (s.id in DefensiveStore.answered(context)) return false
        apply(context, s, fix)
        answered(context, s, Defensive.OTHER, where, fix)
        return true
    }

    @Synchronized
    fun decline(context: Context, s: Defensive.Suggestion, where: String = Defensive.CARD, pick: Int = Defensive.NOT_NOW): Boolean {
        if (s.id in DefensiveStore.answered(context)) return false
        answered(context, s, pick, where)
        return true
    }

    private fun apply(context: Context, s: Defensive.Suggestion, fix: Fix) {
        val at = LocalDateTime.now()
        when (fix) {
            is Fix.Lockdown -> Lockdown.lockForTotal(context, fix.ms)
            is Fix.Lock -> AppLocks.addAtLeast(context, fix.pkgs, fix.days * Defensive.DAY)
            is Fix.Nightly -> DefensiveStore.addWindows(context, s.habit, Defensive.windows(fix, at))
        }
    }

    private fun answered(context: Context, s: Defensive.Suggestion, pick: Int, where: String, other: Fix? = null) {
        DefensiveStore.addAnswer(context, s.id, Defensive.answer(s, pick, System.currentTimeMillis(), where, other))
        LockdownSystem.syncLater(context)
    }
}

class DefensiveTestReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!app.olauncher.BuildConfig.DEBUG) return
        val habit = intent.getStringExtra("habit").orEmpty()
        if (habit.isEmpty() || habit == "none") {
            DefensiveStore.setSuggestion(context, null)
            return
        }
        val pkg = intent.getStringExtra("pkg") ?: "com.google.android.youtube"
        val now = System.currentTimeMillis()
        fun opt(label: String, fix: JSONObject) = JSONObject().put("label", label).put("fix", fix)
        fun lock(days: Int) = JSONObject().put("kind", "lock").put("pkgs", JSONArray().put(pkg)).put("days", days)
        fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"
        val overnight = listOf(3 to "3 days", 7 to "1 week", 14 to "2 weeks").map { (d, label) -> opt(label, JSONObject().put("kind", "overnight").put("days", d)) }
        val (title, body, options) = when (habit) {
            "screen" -> Triple("You've been on your phone a lot this week", "Over 7 hours a day for 4 days. Lock down your phone now?",
                listOf(1, 2, 4).map { opt(plural(it, "hour"), JSONObject().put("kind", "lockdown").put("minutes", it * 60)) })
            "late" -> Triple("You've been up late on your phone", "Lock it every night from 10 pm to 9 am, for how long?", overnight)
            "morning" -> Triple("You've been on your phone most mornings", "Lock it every night from 10 pm to 9 am, for how long?", overnight)
            "spend" -> Triple("You've spent \$240 this week", "Block your shopping apps for a few days?",
                listOf(2, 4, 7).map { opt(plural(it, "day"), lock(it)) })
            else -> Triple("You've been on YouTube a lot this week", "Want to block it for a few days?",
                listOf(1, 2, 4).map { opt(plural(it, "day"), lock(it)) })
        }
        val id = "test-$now"
        DefensiveStore.setSuggestion(context, JSONObject().put("id", id).put("at", now).put("expires", now + Defensive.DAY)
            .put("habit", Defensive.Habit.of(habit)?.id ?: "app").put("title", title).put("body", body).put("options", JSONArray(options)))
    }
}
