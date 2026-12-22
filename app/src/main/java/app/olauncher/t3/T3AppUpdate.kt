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

object T3AppUpdate {

    enum class State { NONE, READY, DOWNLOADING, INSTALLING }

    @Volatile var state = State.NONE
        private set

    var onChange: (() -> Unit)? = null

    private const val CHECK_EVERY_MS = 10 * 60_000L
    private const val PREFS = "t3_app_update"
    const val EXTRA_BY_ITSELF = "byItself"
    const val EXTRA_SHA = "sha"
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var checkedAt = 0L
    @Volatile private var checking = false
    @Volatile private var offered: T3AppInfo? = null

    private fun set(next: State) {
        state = next
        main.post { onChange?.invoke() }
    }

    @Synchronized
    private fun claim(byItself: Boolean): Boolean {
        val free = if (byItself) !checking && state != State.DOWNLOADING && state != State.INSTALLING else state == State.READY && offered != null
        if (free) set(State.DOWNLOADING)
        return free
    }

    @Synchronized
    private fun startCheck(force: Boolean): Boolean {
        if (checking || state == State.DOWNLOADING || state == State.INSTALLING) return false
        if (!force && System.currentTimeMillis() - checkedAt < CHECK_EVERY_MS) return false
        checking = true
        return true
    }

    fun check(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        val api = T3Api.from(app) ?: return if (state == State.READY) set(State.NONE) else Unit
        if (!startCheck(force)) return
        Thread {
            try {
                abandonOld(app)
                val info = api.appInfo()
                checkedAt = System.currentTimeMillis()
                offered = info?.takeIf { it.sha256 != installedSha(app) }
                synchronized(this) {
                    if (state == State.NONE || state == State.READY) set(if (offered != null) State.READY else State.NONE)
                }
            } catch (_: Exception) {
            } finally {
                checking = false
            }
        }.start()
    }

    private fun abandonOld(app: Context) {
        val installer = app.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
    }

    fun installedSha(context: Context): String {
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

    fun allowed(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun install(context: Context) {
        val app = context.applicationContext
        if (offered == null || state != State.READY) return
        if (!allowed(app)) {
            app.showToast(R.string.t3_update_allow)
            runCatching {
                app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        val api = T3Api.from(app) ?: return
        if (!claim(byItself = false)) return
        Thread {
            try {
                val info = api.appInfo()?.takeIf { it.sha256 != installedSha(app) }
                offered = info
                checkedAt = System.currentTimeMillis()
                if (info == null) return@Thread set(State.NONE)
                downloadAndCommit(app, api, info, byItself = false, goOn = { true }, beforeCommit = { true })
            } catch (e: Exception) {
                checkedAt = 0L
                failed(app, e.message)
            }
        }.start()
    }

    class Changed(message: String) : Exception(message)
    class Stopped : Exception()

    fun installByItself(context: Context, api: T3Api, info: T3AppInfo, goOn: () -> Boolean, beforeCommit: () -> Boolean): Boolean {
        val app = context.applicationContext
        if (!claim(byItself = true)) return false
        offered = info
        checkedAt = System.currentTimeMillis()
        try {
            abandonOld(app)
            downloadAndCommit(app, api, info, byItself = true, goOn = goOn, beforeCommit = beforeCommit)
            return true
        } catch (e: Exception) {
            set(State.READY)
            throw e
        }
    }

    private fun downloadAndCommit(app: Context, api: T3Api, info: T3AppInfo, byItself: Boolean, goOn: () -> Boolean, beforeCommit: () -> Boolean) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(info.size)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                session.openWrite("jlauncher.apk", 0, info.size).use { out ->
                    api.downloadApp { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (!goOn()) throw Stopped()
                            val n = input.read(buf); if (n < 0) break
                            digest.update(buf, 0, n); out.write(buf, 0, n); total += n
                        }
                    }
                    session.fsync(out)
                }
                if (total < info.size) throw T3Failure(0, app.getString(R.string.t3_update_failed))
                if (total != info.size || digest.digest().joinToString("") { "%02x".format(it) } != info.sha256) {
                    throw Changed(app.getString(R.string.t3_update_changed))
                }
                if (!beforeCommit()) throw Stopped()
                set(State.INSTALLING)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val answer = Intent(app, T3AppUpdateReceiver::class.java).putExtra(EXTRA_BY_ITSELF, byItself).putExtra(EXTRA_SHA, info.sha256)
                session.commit(PendingIntent.getBroadcast(app, sessionId, answer, flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }

    internal fun failed(context: Context, reason: String?) {
        set(State.READY)
        main.post { context.showToast(reason?.takeIf { it.isNotBlank() } ?: context.getString(R.string.t3_update_failed)) }
    }

    internal fun cancelled() = set(State.READY)
}

class T3AppUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (intent.getBooleanExtra(T3AppUpdate.EXTRA_BY_ITSELF, false)) {
            if (status == PackageInstaller.STATUS_SUCCESS) return
            val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            if (session >= 0) runCatching { context.packageManager.packageInstaller.abandonSession(session) }
            T3AutoInstall.refused(context, intent.getStringExtra(T3AppUpdate.EXTRA_SHA).orEmpty(), status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
            T3AppUpdate.cancelled()
            return
        }
        when (status) {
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
