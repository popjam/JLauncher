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
import android.provider.Telephony
import app.olauncher.data.MoodStore
import app.olauncher.data.Prefs
import app.olauncher.helper.Defensive.Fix
import app.olauncher.helper.Defensive.Habit
import app.olauncher.helper.Defensive.Strictness
import java.time.LocalDate
import java.time.LocalDateTime

object DefensiveStore {

    private const val FILE = "defensive"
    private const val ON = "on"
    private const val STRICTNESS = "strictness"
    private const val OFF = "off"
    private const val SHOP = "shopApps"
    private const val SHOP_SEEDED = "shopSeeded"
    private const val STATE = "state"
    private const val WINDOWS = "windows."

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun on(context: Context) = prefs(context).getBoolean(ON, false)
    fun setOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(ON, on).apply()

    fun strictness(context: Context) = Strictness.of(prefs(context).getString(STRICTNESS, null))
    fun setStrictness(context: Context, s: Strictness) = prefs(context).edit().putString(STRICTNESS, s.id).apply()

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

    fun state(context: Context) = Defensive.decode(prefs(context).getString(STATE, null))
    fun setState(context: Context, state: Map<String, Defensive.RuleState>) =
        prefs(context).edit().putString(STATE, Defensive.encode(Defensive.prune(state, System.currentTimeMillis(), LocalDate.now()))).apply()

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

    private const val EVERY_MS = 15 * 60_000L

    @Volatile private var cached: Pair<Long, List<Defensive.Suggestion>>? = null

    @Volatile var fake: List<Defensive.Suggestion>? = null

    fun forget() { cached = null }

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

    fun signals(context: Context, habits: Set<Habit>, strictness: Strictness): Defensive.Signals {
        val today = LocalDate.now()
        val totals = mutableMapOf<LocalDate, Long>()
        if (Habit.SCREEN in habits) {
            val store = MoodStore(context)
            runCatching { store.load() }.getOrNull()?.days?.forEach { (key, day) ->
                val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@forEach
                if (date.isAfter(today.minusDays(5))) day.totalUsageMs?.let { totals[date] = it }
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
                    if (date.isBefore(today.minusDays(4))) return@forEach
                    val day = apps.getOrPut(date) { mutableMapOf() }
                    raw.forEach { (name, ms) -> val n = shown[name] ?: name; day[n] = (day[n] ?: 0L) + ms }
                }
            }
            val floor = (Defensive.APP_MS * strictness.threshold).toLong()
            val candidates = apps.values.flatMap { it.filterValues { ms -> ms > floor }.keys }.groupingBy { it }.eachCount().filterValues { it >= 3 }.keys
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
        val nights = if (Habit.LATE in habits || Habit.MORNING in habits) Sleep.nights(context).mapValues { (_, n) ->
            Defensive.Night(n.bedtime, n.wake, n.lateMs, n.morningMs)
        } else emptyMap()
        val spendOn = Habit.SPEND in habits && Spending.isEnabled(context)
        val shop = if (spendOn) DefensiveStore.shopApps(context).filter { AppLocks.canLock(context, it) } else emptyList()
        return Defensive.Signals(
            today, totals, apps, lockable, nights,
            spend = if (spendOn) Spending.dailyCents(context) else emptyMap(),
            weekLimitCents = if (spendOn) Spending.weekLimitCents(context) else 0L,
            shopApps = shop,
        )
    }

    fun due(context: Context, force: Boolean = false): List<Defensive.Suggestion> {
        if (!DefensiveStore.on(context)) return emptyList()
        val now = System.currentTimeMillis()
        val hit = cached
        val list = fake ?: if (!force && hit != null && now - hit.first < EVERY_MS) hit.second else {
            val strictness = DefensiveStore.strictness(context)
            val habits = DefensiveStore.habits(context)
            Defensive.due(signals(context, habits, strictness), strictness, habits, DefensiveStore.state(context), now)
                .also { cached = now to it }
        }
        var state = DefensiveStore.state(context)
        val left = list.filter { s ->
            val st = state[s.key]
            if (st != null && (now < st.snoozedUntil || now < st.quietUntil)) return@filter false
            val cover = coveredUntil(context, s, now)
            when {
                cover == null -> true
                cover == Long.MAX_VALUE -> false
                else -> { state = Defensive.covered(state, s.key, cover); false }
            }
        }
        if (state != DefensiveStore.state(context)) DefensiveStore.setState(context, state)
        return left
    }

    private fun coveredUntil(context: Context, s: Defensive.Suggestion, now: Long): Long? {
        val prefs = Prefs(context)
        val fix = s.options.getOrNull(s.options.size / 2) ?: return null
        val lockdownOn = Lockdown.isOn(context, prefs)
        val lockdownUntil = if (lockdownOn) Lockdown.activeUntil(context, prefs) ?: Long.MAX_VALUE else null
        val end = Defensive.endOf(fix, LocalDateTime.now(), now) { Lockdown.epoch(it) }
        return when (fix) {
            is Fix.Lockdown -> lockdownUntil?.takeIf { it >= end }
            is Fix.Lock -> {
                val untils = fix.pkgs.map { pkg ->
                    maxOf(AppLocks.until(context, pkg, prefs) ?: 0L,
                        if (lockdownUntil != null && Limits.anyOf(prefs.lockdownBlockedApps, pkg)) lockdownUntil else 0L)
                }
                untils.minOrNull()?.takeIf { it >= end }
            }
            else -> DefensiveStore.windows(context, s.habit).maxOfOrNull { Lockdown.epoch(it.end) }
        }
    }

    fun accept(context: Context, s: Defensive.Suggestion, fix: Fix) {
        val now = System.currentTimeMillis()
        val at = LocalDateTime.now()
        when (fix) {
            is Fix.Lockdown -> Lockdown.lockForTotal(context, fix.ms)
            is Fix.Lock -> AppLocks.addAtLeast(context, fix.pkgs, fix.days * Defensive.DAY)
            else -> DefensiveStore.addWindows(context, s.habit, Defensive.windows(fix, at))
        }
        val end = Defensive.endOf(fix, at, now) { Lockdown.epoch(it) }
        DefensiveStore.setState(context, Defensive.accepted(DefensiveStore.state(context), s.key, end, LocalDate.now()))
        forget()
        LockdownSystem.syncLater(context)
    }

    fun decline(context: Context, s: Defensive.Suggestion) {
        DefensiveStore.setState(context, Defensive.declined(DefensiveStore.state(context), s.key, DefensiveStore.strictness(context), System.currentTimeMillis()))
    }
}

class DefensiveTestReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!app.olauncher.BuildConfig.DEBUG) return
        val hour = Defensive.HOUR
        val pkg = intent.getStringExtra("pkg") ?: "com.google.android.youtube"
        val today = LocalDate.now()
        val strictness = DefensiveStore.strictness(context)
        val night = (0..6).associate { i ->
            val d = today.minusDays(i.toLong())
            d to Defensive.Night(d.minusDays(1).atTime(23, 40), d.atTime(6, 50), 50 * 60_000L, 35 * 60_000L)
        }
        val signals = Defensive.Signals(today,
            totals = (0..3).associate { today.minusDays(it.toLong()) to 8 * hour },
            apps = (0..3).associate { today.minusDays(it.toLong()) to mapOf("YouTube" to 160 * 60_000L) },
            lockable = mapOf("YouTube" to listOf(pkg)),
            nights = night,
            spend = (0..2).associate { today.minusDays(it.toLong()) to 60_00L },
            weekLimitCents = 200_00L,
            shopApps = listOf(pkg))
        val wanted = intent.getStringExtra("habit").orEmpty().split(',').mapNotNull { id -> Habit.values().firstOrNull { it.id == id } }.toSet()
        DefensiveCheck.fake = if (wanted.isEmpty()) null else Defensive.due(signals, strictness, wanted, emptyMap(), System.currentTimeMillis())
    }
}
