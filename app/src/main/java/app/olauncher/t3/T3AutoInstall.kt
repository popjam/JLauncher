package app.olauncher.t3

import android.app.AlarmManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.AlarmClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.EditText
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import app.olauncher.alarm.AlarmRunner
import app.olauncher.helper.Dictation
import app.olauncher.helper.FilePicking
import app.olauncher.helper.RecentsCardRule
import app.olauncher.helper.SpendingListener
import app.olauncher.helper.VoiceNotes
import app.olauncher.helper.WhatsNew
import app.olauncher.helper.appUsagePermissionGranted
import app.olauncher.ui.WhatsNewSheet
import app.olauncher.ui.WhereIWasPages
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object T3AutoInstall {

    private const val PREFS = "t3_auto_install"
    private const val WORK = "auto-install"
    private const val REPORT_WORK = "app-installed"
    private const val TAG = "AutoInstall"
    private const val MAX_POINTS = 50
    private const val LOOK_EVERY_MS = 2_000L

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun schedule(context: Context) {
        val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<AutoInstallWorker>(15, TimeUnit.MINUTES).setConstraints(online).build())
        }
    }

    private fun tries(context: Context): AutoInstallRules.Tries = runCatching {
        val o = JSONObject(prefs(context).getString("tries", null) ?: return AutoInstallRules.Tries())
        AutoInstallRules.Tries(o.getString("sha"), o.getInt("downloads"), o.getInt("commits"), o.getBoolean("refused"))
    }.getOrDefault(AutoInstallRules.Tries())

    private fun keep(context: Context, t: AutoInstallRules.Tries): Boolean = prefs(context).edit().putString("tries", JSONObject()
        .put("sha", t.sha).put("downloads", t.downloads).put("commits", t.commits).put("refused", t.refused).toString()).commit()

    private fun note(context: Context, outcome: String) {
        android.util.Log.i(TAG, outcome)
        prefs(context).edit().putString("outcome", outcome).putLong("outcomeAt", System.currentTimeMillis()).apply()
    }

    fun refused(context: Context, sha: String, status: Int, message: String?) {
        keep(context, tries(context).of(sha).copy(refused = true))
        note(context, "refused")
        android.util.Log.w(TAG, "Android answered $status: $message")
    }

    @Synchronized
    fun run(context: Context, stopped: () -> Boolean = { false }) {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val api = T3Api.from(app) ?: return
        if (T3Settings.stale(app)) T3Settings.refresh(app)
        AutoInstallRules.blocker(AutoInstallRules.settings(T3Settings.kept(app)), phone(app))
            ?.takeIf { it != AutoInstallRules.Blocker.OFF }?.let { return note(app, it.wire) }
        val settings = AutoInstallRules.settings(T3Settings.refresh(app) ?: return note(app, "unreachable"))
        if (!settings.on) return note(app, AutoInstallRules.Blocker.OFF.wire)
        val info = try {
            api.appInfo()
        } catch (e: T3Failure) {
            return note(app, "unreachable")
        }
        val sha = T3AppUpdate.installedSha(app)
        val offer = AutoInstallRules.offer(info, sha, commitAt(app), tries(app))
        if (info == null || offer != AutoInstallRules.Offer.INSTALL) return note(app, offer.wire)
        AutoInstallRules.blocker(settings, phone(app))?.let { return note(app, it.wire) }
        val power = app.getSystemService(PowerManager::class.java)
        var lookedAt = 0L
        var goOn = true
        try {
            T3AppUpdate.installByItself(app, api, info,
                goOn = {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lookedAt > LOOK_EVERY_MS) {
                        lookedAt = now
                        goOn = !stopped() && !power.isInteractive
                    }
                    goOn
                },
                beforeCommit = {
                    val blocked = AutoInstallRules.blocker(settings, phone(app))
                    if (blocked != null) note(app, blocked.wire)
                    val before = tries(app).of(info.sha256)
                    blocked == null && !stopped() && keep(app, before.copy(commits = before.commits + 1)) &&
                        prefs(app).edit().putString("installing", info.sha256).putLong("installingAt", System.currentTimeMillis())
                            .putString("outcome", "installing").putLong("outcomeAt", System.currentTimeMillis()).commit()
                })
        } catch (_: T3AppUpdate.Stopped) {
            android.util.Log.i(TAG, "Stopped: the phone is in use")
        } catch (e: T3AppUpdate.Changed) {
            keep(app, tries(app).of(info.sha256).copy(refused = true))
            note(app, "damaged")
        } catch (e: Exception) {
            val before = tries(app).of(info.sha256)
            keep(app, before.copy(downloads = before.downloads + 1))
            note(app, "failed")
            android.util.Log.w(TAG, "Not installed", e)
        }
    }

    private class Use(val screenOffMs: Long, val lastApp: String?)

    private fun use(app: Context): Use? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !app.appUsagePermissionGranted()) return null
        val stats = app.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val events = stats.queryEvents(now - 5 * 60 * 60_000L, now + 1_000) ?: return null
        val event = UsageEvents.Event()
        var last: Long? = null
        var lastApp: String? = null
        while (events.getNextEvent(event)) {
            if (event.eventType == UsageEvents.Event.SCREEN_INTERACTIVE || event.eventType == UsageEvents.Event.SCREEN_NON_INTERACTIVE) last = event.timeStamp
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED && !RecentsCardRule.isCard(event.className)) lastApp = event.packageName
        }
        return Use(last?.let { now - it } ?: Long.MAX_VALUE, lastApp)
    }

    private fun phone(app: Context): AutoInstallRules.Phone {
        val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val network = app.getSystemService(ConnectivityManager::class.java)
        val capabilities = network.getNetworkCapabilities(network.activeNetwork)
        val audio = app.getSystemService(AudioManager::class.java)
        val alarms = app.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val (busy, text) = onMain { (Dictation.active || VoiceNotes.writing > 0 || FilePicking.active) to unsentText() } ?: (true to true)
        val use = use(app)
        return AutoInstallRules.Phone(
            allowed = T3AppUpdate.allowed(app),
            screenOn = app.getSystemService(PowerManager::class.java).isInteractive,
            screenOffMs = use?.screenOffMs,
            battery = (battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0) * 100 / scale,
            charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
            online = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            metered = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true,
            inCall = audio.mode != AudioManager.MODE_NORMAL,
            recording = busy || audio.activeRecordingConfigurations.isNotEmpty(),
            alarmSounding = AlarmRunner.run(app)?.live == true || audio.activePlaybackConfigurations.any {
                it.audioAttributes.usage == AudioAttributes.USAGE_ALARM || it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE
            },
            nextAlarmInMs = alarms.nextAlarmClock?.let { it.triggerTime - now },
            clockRunning = clockRunning(app, alarms, use?.lastApp),
            sending = T3Outbox.sending || T3Api.writing,
            unsentText = text,
        )
    }

    private fun clockRunning(app: Context, alarms: AlarmManager, lastApp: String?): Boolean {
        val clocks = app.packageManager.queryIntentActivities(Intent(AlarmClock.ACTION_SHOW_ALARMS), 0).map { it.activityInfo.packageName }.toSet() +
            listOfNotNull(alarms.nextAlarmClock?.showIntent?.creatorPackage?.takeIf { it != app.packageName })
        if (lastApp != null && lastApp in clocks) return true
        val shown = runCatching { SpendingListener.running?.activeNotifications }.getOrNull().orEmpty()
        return shown.any {
            it.packageName in clocks && AutoInstallRules.timing(it.isOngoing, it.notification.fullScreenIntent != null, it.notification.category,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) it.notification.channelId else null)
        }
    }

    private fun unsentText(): Boolean {
        if (WhereIWasPages.keepsText) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return WindowInspector.getGlobalWindowViews().any(::hasText)
    }

    private fun hasText(view: View): Boolean = when (view) {
        is EditText -> view.isEnabled && !view.text.isNullOrBlank()
        is ViewGroup -> (0 until view.childCount).any { i -> view.getChildAt(i).let { it.visibility == View.VISIBLE && hasText(it) } }
        else -> false
    }

    private fun <T : Any> onMain(read: () -> T): T? {
        val latch = CountDownLatch(1)
        var value: T? = null
        Handler(Looper.getMainLooper()).post {
            value = runCatching(read).getOrNull()
            latch.countDown()
        }
        return if (latch.await(10, TimeUnit.SECONDS)) value else null
    }

    private fun build(context: Context): JSONObject? =
        runCatching { JSONObject(context.assets.open("build.json").bufferedReader().use { it.readText() }) }.getOrNull()

    private fun commitAt(context: Context): String? = build(context)?.optString("commitAt")?.takeIf { it.isNotEmpty() }

    @Synchronized
    fun noteInstalled(context: Context) {
        val app = context.applicationContext
        val pkg = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull() ?: return
        val p = prefs(app)
        if (p.getLong("notedFor", 0L) == pkg.lastUpdateTime) return
        val entries = WhatsNewSheet.entries(app)
        val told = p.getStringSet("told", null) ?: WhatsNewSheet.seen(app)
        val edit = p.edit().putLong("notedFor", pkg.lastUpdateTime).putStringSet("told", WhatsNew.allKeys(entries) + told.orEmpty())
        if (pkg.firstInstallTime == pkg.lastUpdateTime) {
            edit.remove("report").commit()
            return
        }
        val startedAt = p.getLong("installingAt", 0L)
        val byItself = p.contains("installing") && pkg.lastUpdateTime - startedAt in 0..10 * 60_000L
        edit.remove("installing").remove("installingAt")
            .putString("report", JSONObject()
                .put("byItself", byItself)
                .put("at", pkg.lastUpdateTime)
                .put("chat", AutoInstallRules.Chat.WAITING.name)
                .put("points", JSONArray(WhatsNew.toShow(entries, told, MAX_POINTS))).toString())
            .commit()
        note(app, if (byItself) "installed" else "installed-by-tap")
        val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        runCatching {
            WorkManager.getInstance(app).enqueueUniqueWork(REPORT_WORK, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<AppInstalledWorker>().setConstraints(online).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build())
        }
    }

    private fun report(context: Context): JSONObject? = runCatching { JSONObject(prefs(context).getString("report", null)!!) }.getOrNull()

    fun sendReport(context: Context): Boolean {
        val app = context.applicationContext
        val report = report(app) ?: return true
        if (report.optString("chat") != AutoInstallRules.Chat.WAITING.name) return true
        if (System.currentTimeMillis() - report.getLong("at") !in 0 until AutoInstallRules.CHAT_WAIT_MS) return true
        val points = report.getJSONArray("points").let { a -> (0 until a.length()).map(a::getString) }
        val status = try {
            val api = T3Api.from(app) ?: throw T3Failure(401, "")
            api.appInstalled(T3AppUpdate.installedSha(app), points, report.getBoolean("byItself"))
            null
        } catch (e: T3Failure) {
            e.status
        }
        val chat = AutoInstallRules.chatAfter(status)
        synchronized(this) {
            val now = report(app) ?: return true
            if (now.getLong("at") != report.getLong("at")) return true
            prefs(app).edit().putString("report", now.put("chat", chat.name).toString()).commit()
        }
        return chat != AutoInstallRules.Chat.WAITING
    }

    fun sheet(context: Context): AutoInstallRules.Sheet {
        noteInstalled(context)
        val report = report(context) ?: return AutoInstallRules.Sheet.SHOW
        val chat = runCatching { AutoInstallRules.Chat.valueOf(report.getString("chat")) }.getOrDefault(AutoInstallRules.Chat.FAILED)
        return AutoInstallRules.sheet(report.optBoolean("byItself"), chat, System.currentTimeMillis() - report.optLong("at"))
    }

    fun state(context: Context): JSONObject {
        val p = prefs(context)
        val report = report(context)
        val at = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        return JSONObject()
            .put("commit", build(context)?.optString("commit").orEmpty())
            .put("commitAt", commitAt(context).orEmpty())
            .put("installedAt", at)
            .put("byItself", report?.optLong("at") == at && report.optBoolean("byItself"))
            .put("on", AutoInstallRules.settings(T3Settings.kept(context)).on)
            .put("allowed", T3AppUpdate.allowed(context))
            .put("updateReady", T3AppUpdate.state != T3AppUpdate.State.NONE)
            .put("lastLook", p.getString("outcome", null) ?: JSONObject.NULL)
            .put("lastLookAt", p.getLong("outcomeAt", 0L))
    }
}

class AutoInstallWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        runCatching { T3AutoInstall.run(applicationContext) { isStopped } }.onFailure { android.util.Log.w("AutoInstall", "A look failed", it) }
        return Result.success()
    }
}

class AppInstalledWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = if (runCatching { T3AutoInstall.sendReport(applicationContext) }.getOrDefault(false)) Result.success() else Result.retry()
}
