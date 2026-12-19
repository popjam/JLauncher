package app.olauncher.t3

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import app.olauncher.R
import app.olauncher.helper.showToast
import java.io.File
import java.security.MessageDigest

/**
 * JLauncher updating itself from the build T3 Mod publishes (`GET /app`, `/app.apk`). It never installs on its
 * own: the home screen shows "Update ready" and the install starts on a tap. A build differs when its hash
 * differs from the installed APK's; the download is checked against that hash before it is installed.
 */
object T3AppUpdate {

    enum class State { NONE, READY, DOWNLOADING, INSTALLING }

    @Volatile var state = State.NONE
        private set

    /** Called on the main thread when [state] changes (the home screen's line) */
    var onChange: (() -> Unit)? = null

    private const val CHECK_EVERY_MS = 10 * 60_000L
    private const val PREFS = "t3_app_update"
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var checkedAt = 0L
    @Volatile private var checking = false
    @Volatile private var offered: T3AppInfo? = null

    private fun set(next: State) {
        state = next
        main.post { onChange?.invoke() }
    }

    /** Asks T3 Mod for its build, at most every 10 minutes; a failed call is tried again next time */
    fun check(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        if (checking || state == State.DOWNLOADING || state == State.INSTALLING) return
        if (!force && System.currentTimeMillis() - checkedAt < CHECK_EVERY_MS) return
        val api = T3Api.from(app) ?: return set(State.NONE)
        checking = true
        Thread {
            try {
                // Sessions left by an install that restarted the app would only hold storage
                app.packageManager.packageInstaller.mySessions.forEach { runCatching { app.packageManager.packageInstaller.abandonSession(it.sessionId) } }
                val info = api.appInfo()
                checkedAt = System.currentTimeMillis()
                offered = info?.takeIf { it.sha256 != installedSha(app) }
                if (state == State.NONE || state == State.READY) set(if (offered != null) State.READY else State.NONE)
            } catch (_: Exception) {
            } finally {
                checking = false
            }
        }.start()
    }

    /** The installed APK's hash, worked out once per install */
    private fun installedSha(context: Context): String {
        val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = pkg.lastUpdateTime.toString()
        prefs.getString("sha.$key", null)?.let { return it }
        val sha = sha256(File(context.applicationInfo.sourceDir))
        prefs.edit().clear().putString("sha.$key", sha).apply()
        return sha
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** The tap on "Update ready": download, check, then hand it to Android's installer */
    fun install(context: Context) {
        val app = context.applicationContext
        if (offered == null || state != State.READY) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !app.packageManager.canRequestPackageInstalls()) {
            // Turning it on may restart the app; the line is still there to tap after
            app.showToast(R.string.t3_update_allow)
            runCatching {
                app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        val api = T3Api.from(app) ?: return
        set(State.DOWNLOADING)
        Thread {
            val installer = app.packageManager.packageInstaller
            var sessionId = -1
            try {
                val info = api.appInfo()?.takeIf { it.sha256 != installedSha(app) }
                offered = info
                checkedAt = System.currentTimeMillis()
                if (info == null) return@Thread set(State.NONE)
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(app.packageName)
                    setSize(info.size)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                sessionId = installer.createSession(params)
                val session = installer.openSession(sessionId)
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                session.openWrite("jlauncher.apk", 0, info.size).use { out ->
                    api.downloadApp { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            digest.update(buf, 0, n); out.write(buf, 0, n); total += n
                        }
                    }
                    session.fsync(out)
                }
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                if (sha != info.sha256 || total != info.size) throw T3Failure(0, app.getString(R.string.t3_update_changed))
                set(State.INSTALLING)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val status = PendingIntent.getBroadcast(app, sessionId, Intent(app, T3AppUpdateReceiver::class.java), flags)
                session.commit(status.intentSender)
                session.close()
            } catch (e: Exception) {
                if (sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
                checkedAt = 0L
                failed(app, e.message)
            }
        }.start()
    }

    internal fun failed(context: Context, reason: String?) {
        set(State.READY)
        main.post { context.showToast(reason?.takeIf { it.isNotBlank() } ?: context.getString(R.string.t3_update_failed)) }
    }

    /** Cancelled at Android's prompt: back to "Update ready", nothing said */
    internal fun cancelled() = set(State.READY)
}

/** Android's answers about the install session; a success restarts the app, so it is never heard */
class T3AppUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return T3AppUpdate.failed(context, null)
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { T3AppUpdate.failed(context, null) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> T3AppUpdate.cancelled()
            else -> T3AppUpdate.failed(context, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.takeIf { status != PackageInstaller.STATUS_FAILURE })
        }
    }
}
