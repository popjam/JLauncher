package app.olauncher.t3

import app.olauncher.ui.T3Gate
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import app.olauncher.MainActivity
import app.olauncher.QuickSheetActivity
import app.olauncher.R
import kotlin.concurrent.thread

/**
 * T3's notifications: what the push says ([T3PushMessage]) as a notification on the channel of its kind (quiz, approval,
 * stopped, done), whose sound follows the switch in JLauncher's settings, with its project's icon from the shared set;
 * quiet hours' pushes go on the quiet channel. Approvals get Allow, Deny and Snooze; the rest Snooze buttons (the inbox's
 * snooze choices). "resolved" takes one away; an update-only message only updates one already showing; a digest opens the
 * Inbox. Notifications are numbered by the item's key. The push itself comes from [T3MessagingService] (a build with
 * Firebase set up, `src/t3fcm`); without it [T3Fcm.available] is false and nothing arrives.
 */
object T3Push {

    private const val TAG = "t3"
    const val EXTRA_OPEN = "t3.open"
    const val EXTRA_INBOX = "t3.inbox"
    const val EXTRA_THREAD = "t3.thread"
    const val EXTRA_REQUEST = "t3.request"
    const val EXTRA_TURN = "t3.turn"
    const val EXTRA_ENV = "t3.env"
    const val EXTRA_KEY = "t3.key"
    const val EXTRA_MACHINE = "t3.machine"
    /** With [EXTRA_OPEN]: a settings page to open (Settings › Projects › <path>), from the quick sheet */
    const val EXTRA_SETTINGS = "t3.settings"
    const val EXTRA_PAGE = "t3.page"
    const val EXTRA_PAGE_ARGS = "t3.pageArgs"
    const val ACTION_DECIDE = "app.olauncher.t3.DECIDE"
    const val ACTION_SNOOZE = "app.olauncher.t3.SNOOZE"
    /** Personal Assistant's finished items: Android's inline Reply continues the thread */
    const val ACTION_REPLY = "app.olauncher.t3.REPLY"
    const val KEY_REPLY = "t3.replyText"
    const val EXTRA_DECISION = "t3.decision"
    const val EXTRA_MINUTES = "t3.minutes"
    const val EXTRA_ID = "t3.id"
    const val EXTRA_TITLE = "t3.title"
    const val EXTRA_ICON = "t3.icon"

    const val QUIET_CHANNEL = "t3_quiet_w"
    const val LIGHT = android.graphics.Color.WHITE
    private val OLD_CHANNELS = T3Kind.entries.flatMap { listOf("t3_${it.wire}_sound", "t3_${it.wire}_quiet") } + "t3_quiet"

    fun lit(channel: android.app.NotificationChannel) = channel.apply {
        enableLights(true)
        lightColor = LIGHT
    }

    fun channelId(kind: T3Kind, sound: Boolean) = "t3_${kind.wire}_${if (sound) "sound" else "quiet"}_w"

    private fun channelName(context: Context, kind: T3Kind) = context.getString(when (kind) {
        T3Kind.QUIZ -> R.string.t3_channel_quiz
        T3Kind.APPROVAL -> R.string.t3_channel_approval
        T3Kind.STOPPED -> R.string.t3_channel_stopped
        T3Kind.DONE -> R.string.t3_channel_done
        T3Kind.WAITING -> R.string.t3_channel_waiting
    })

    /** Makes (and, when the switch changed, swaps) the channel [kind] posts on; its id */
    fun ensureChannel(context: Context, kind: T3Kind): String {
        val manager = context.getSystemService(NotificationManager::class.java)
        val sound = T3Store(context).sound(kind)
        val id = channelId(kind, sound)
        manager.deleteNotificationChannel(channelId(kind, !sound))
        OLD_CHANNELS.forEach { manager.deleteNotificationChannel(it) }
        if (manager.getNotificationChannel(id) == null) {
            val urgent = kind == T3Kind.QUIZ || kind == T3Kind.APPROVAL || kind == T3Kind.WAITING
            val importance = if (!sound) NotificationManager.IMPORTANCE_LOW else if (urgent) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT
            manager.createNotificationChannel(lit(NotificationChannel(id, channelName(context, kind), importance)).apply {
                if (!sound) {
                    setSound(null, null)
                    enableVibration(false)
                }
            })
        }
        return id
    }

    private fun ensureQuietChannel(context: Context): String {
        val manager = context.getSystemService(NotificationManager::class.java)
        OLD_CHANNELS.forEach { manager.deleteNotificationChannel(it) }
        if (manager.getNotificationChannel(QUIET_CHANNEL) == null) {
            manager.createNotificationChannel(lit(NotificationChannel(QUIET_CHANNEL, context.getString(R.string.t3_channel_quiet), NotificationManager.IMPORTANCE_LOW)).apply {
                setSound(null, null)
                enableVibration(false)
            })
        }
        return QUIET_CHANNEL
    }

    /**
     * A notification's number: the item's [key] (the same item always gets the same one, so it's updated or taken away);
     * without one (an older server), a thread's request, or its turns sharing one
     */
    fun notificationId(key: String?, threadId: String?, requestId: String?) =
        key?.hashCode() ?: "${threadId.orEmpty()}/${requestId ?: "turn"}".hashCode()

    fun onMessage(context: Context, data: Map<String, String>, priority: Int? = null, originalPriority: Int? = null) {
        val app = context.applicationContext
        val message = T3PushMessage.parse(data) ?: return
        val store = T3Store(app)
        if (!store.signedIn) return
        val pushId = message.pushId
        try {
            if (pushId != null && !T3PushIds.firstTime(app, pushId)) return
            if (T3PushIds.alreadyRead(message, store.readTurns())) return
            handle(app, message, data)
        } finally {
            if (pushId != null) runCatching { T3Api.from(app)?.pushReceived(pushId, priority, originalPriority) }
        }
    }

    private fun handle(app: Context, message: T3PushMessage, data: Map<String, String>) {
        val manager = app.getSystemService(NotificationManager::class.java)
        if (message.resolved) {
            cancel(app, message.threadId, message.requestId, message.turnId, message.key)
            val thread = message.threadId
            val request = message.requestId
            if (thread != null && request != null) T3Sync.dropRequest(app, thread, request)
            return
        }
        val id = notificationId(message.key ?: if (message.digest) T3PushMessage.DIGEST else null, message.threadId, message.requestId)
        val kind = message.itemKind
        if (!message.digest && kind == null) return
        val state = T3Lock.current(app)
        val pa = !message.digest && T3Pa.isPa(message.iconId, message.title.substringBefore(" · "))
        val route = T3Hold.route(state, kind, pa)
        if (message.updateOnly && T3Hold.updateHeld(app, id, data)) return
        if (route == T3Hold.Route.HOLD && state != null && !message.updateOnly) {
            T3Hold.hold(app, id, data, state)
            if (!message.digest) thread(name = "t3-push-refresh") { T3Sync.refresh(app, force = true) }
            return
        }
        T3Hold.check(app)
        if (!message.updateOnly) T3Hold.drop(app, setOf(id), null, null)
        val shown = if (route == T3Hold.Route.SILENT) message.copy(quiet = true) else message
        val noReply = T3Hold.paRepliesLocked(state, pa)
        if (message.digest) {
            show(app, shown, null, id, noReply)
            return
        }
        if (message.updateOnly && manager.activeNotifications.none { it.tag == TAG && it.id == id }) {
            thread(name = "t3-push-refresh") { T3Sync.refresh(app, force = true) }
            return
        }
        show(app, shown, kind, id, noReply)
        thread(name = "t3-push-refresh") { T3Sync.refresh(app, force = true) }
    }

    fun release(context: Context, id: Int, data: Map<String, String>) {
        val app = context.applicationContext
        val message = T3PushMessage.parse(data) ?: return
        if (!T3Store(app).signedIn || message.resolved) return
        if (!message.digest && message.itemKind == null) return
        show(app, message, message.itemKind, id, noReply = false)
    }

    fun stripReplies(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag == TAG }.forEach { sbn ->
            val actions = sbn.notification.actions ?: return@forEach
            if (actions.none { !it.remoteInputs.isNullOrEmpty() }) return@forEach
            val builder = android.app.Notification.Builder.recoverBuilder(app, sbn.notification)
                .setActions(*actions.filter { it.remoteInputs.isNullOrEmpty() }.toTypedArray())
                .setOnlyAlertOnce(true)
            runCatching { manager.notify(TAG, sbn.id, builder.build()) }
        }
    }

    fun voiceNotSent(context: Context, kept: Boolean, page: Pair<Int, android.os.Bundle>? = null, key: String = "") {
        val app = context.applicationContext
        val channel = ensureChannel(app, T3Kind.STOPPED)
        val id = T3VoiceSend.notificationId(VOICE_NOT_SENT, key)
        val open = if (page == null) Intent(app, QuickSheetActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        else Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_OPEN, true).putExtra(EXTRA_PAGE, page.first).putExtra(EXTRA_PAGE_ARGS, page.second)
        val tap = PendingIntent.getActivity(app, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(app, channel)
            .setSmallIcon(R.drawable.ic_notify_t3)
            .setContentTitle(app.getString(R.string.t3s_voice_not_sent))
            .setContentText(app.getString(if (kept) R.string.t3s_voice_not_sent_detail else R.string.t3s_voice_not_sent_lost))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { app.getSystemService(NotificationManager::class.java).notify(TAG, id, n) }
    }

    private const val VOICE_NOT_SENT = 0x7f3c0001

    private fun show(context: Context, message: T3PushMessage, kind: T3Kind?, id: Int, noReply: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = if (message.quiet) ensureQuietChannel(context) else ensureChannel(context, kind ?: T3Kind.DONE)
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_OPEN, true)
        if (message.digest) open.putExtra(EXTRA_INBOX, true)
        else open.putExtra(EXTRA_THREAD, message.threadId).putExtra(EXTRA_REQUEST, message.requestId).putExtra(EXTRA_TURN, message.turnId)
            .putExtra(EXTRA_KEY, message.key).putExtra(EXTRA_ENV, message.environmentId)
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val urgent = kind == T3Kind.QUIZ || kind == T3Kind.APPROVAL || kind == T3Kind.WAITING
        val builder = NotificationCompat.Builder(context, channel)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setOnlyAlertOnce(message.updateOnly)
            .setSilent(message.quiet || message.updateOnly)
            .setPriority(if (message.quiet) NotificationCompat.PRIORITY_LOW else if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
        val icon = if (message.digest) null else T3Inbox.resolve(T3Sync.meta(context).icons, message.iconId, null)
        if (icon != null) {
            builder.setSmallIcon(IconCompat.createWithBitmap(iconBitmap(icon.grid, android.graphics.Color.WHITE, 96)))
            val light = androidx.core.graphics.ColorUtils.calculateLuminance(icon.color) > 0.6
            builder.setLargeIcon(iconBitmap(icon.grid, icon.color, 128, badge = light))
        } else builder.setSmallIcon(R.drawable.ic_notify_t3)
        val key = message.key
        if (kind == T3Kind.APPROVAL && message.requestId != null) {
            builder.addAction(0, context.getString(R.string.t3_allow), decide(context, message, id, "allow", 0))
            builder.addAction(0, context.getString(R.string.t3_deny), decide(context, message, id, "deny", 1))
        }
        val canReply = !noReply && (kind == T3Kind.DONE || kind == T3Kind.STOPPED) && message.threadId != null &&
            T3Pa.isPa(message.iconId, message.title.substringBefore(" · "))
        if (canReply) {
            val input = androidx.core.app.RemoteInput.Builder(KEY_REPLY).setLabel(context.getString(R.string.t3p_reply_hint)).build()
            val reply = PendingIntent.getBroadcast(context, id * 8 + 7, base(context, ACTION_REPLY, message, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            builder.addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.t3p_reply_hint), reply)
                .addRemoteInput(input).setAllowGeneratedReplies(false).build())
        }
        if (kind != null && key != null) {
            T3Inbox.snoozeButtons(kind, T3Sync.meta(context).snoozeMinutes).take(if (canReply) 2 else T3Inbox.MAX_ACTIONS).forEachIndexed { i, minutes ->
                val label = if (kind == T3Kind.APPROVAL) context.getString(R.string.t3_snooze)
                else context.getString(R.string.t3_snooze_for, T3Inbox.duration(minutes))
                builder.addAction(0, label, snooze(context, message, id, minutes, 2 + i))
            }
        }
        manager.notify(TAG, id, builder.build())
    }

    /** [grid] drawn [size] px square in [color], a little in from the edges, on nothing (or, [badge], on a dark circle) */
    private fun iconBitmap(grid: String, color: Int, size: Int, badge: Boolean = false): android.graphics.Bitmap {
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        var inset = size / 8f
        if (badge) {
            canvas.drawCircle(size / 2f, size / 2f, size / 2f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = BADGE })
            inset = size * 0.2f
        }
        app.olauncher.ui.StatIcons.draw(canvas, grid, inset, inset, size - 2 * inset, color, android.graphics.Paint(), liftDark = !badge)
        return bitmap
    }

    /** The dark circle behind light icons */
    private const val BADGE = 0xFF2A2B2F.toInt()

    private fun base(context: Context, action: String, message: T3PushMessage, id: Int) = Intent(context, T3ActionReceiver::class.java).setAction(action)
        .putExtra(EXTRA_TITLE, message.title).putExtra(EXTRA_ICON, message.iconId)
        .putExtra(EXTRA_THREAD, message.threadId).putExtra(EXTRA_REQUEST, message.requestId).putExtra(EXTRA_TURN, message.turnId)
        .putExtra(EXTRA_ENV, message.environmentId).putExtra(EXTRA_KEY, message.key).putExtra(EXTRA_MACHINE, message.machine).putExtra(EXTRA_ID, id)

    private fun decide(context: Context, message: T3PushMessage, id: Int, decision: String, slot: Int): PendingIntent =
        PendingIntent.getBroadcast(context, id * 8 + slot, base(context, ACTION_DECIDE, message, id).putExtra(EXTRA_DECISION, decision),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun snooze(context: Context, message: T3PushMessage, id: Int, minutes: Int, slot: Int): PendingIntent =
        PendingIntent.getBroadcast(context, id * 8 + slot, base(context, ACTION_SNOOZE, message, id).putExtra(EXTRA_MINUTES, minutes),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun cancel(context: Context, threadId: String?, requestId: String?, turnId: String? = null, key: String? = null) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (key != null) manager.cancel(TAG, notificationId(key, null, null))
        if (threadId != null) manager.cancel(TAG, notificationId(null, threadId, requestId))
        T3Hold.drop(context, setOfNotNull(key?.let { notificationId(it, null, null) }, threadId?.let { notificationId(null, it, requestId) }), threadId, requestId)
    }

    fun dismissAfterReply(context: Context, id: Int?, title: String, text: String, since: Long) {
        val wait = since + REPLY_SETTLE_MS - android.os.SystemClock.elapsedRealtime()
        if (wait > 0) Thread.sleep(wait)
        if (id == null) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val n = NotificationCompat.Builder(context, ensureQuietChannel(context))
            .setSmallIcon(R.drawable.ic_notify_t3)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        runCatching { manager.notify(TAG, id, n) }
        Thread.sleep(REPOST_CANCEL_MS)
        manager.cancel(TAG, id)
    }

    private const val REPLY_SETTLE_MS = 1500L
    private const val REPOST_CANCEL_MS = 400L

    /** Firebase gave this phone a new token: the server gets it */
    fun onNewToken(context: Context, token: String) {
        val app = context.applicationContext
        val store = T3Store(app)
        if (!store.signedIn || token == store.fcmSent) return
        thread(name = "t3-token") { send(app, token) }
    }

    fun register(context: Context) {
        val app = context.applicationContext
        if (!T3Fcm.available(app) || !T3Store(app).signedIn) return
        val cert = signingCert(app)
        val sendIfNew = { token: String? -> if (token != null && token != T3Store(app).fcmSent) thread(name = "t3-token") { send(app, token) } }
        if (T3TokenRules.needsNewToken(T3Store(app).fcmCert, cert)) {
            T3Fcm.renewToken(app) { token ->
                if (token != null) T3Store(app).fcmCert = cert
                sendIfNew(token)
            }
            return
        }
        T3Fcm.token(app, sendIfNew)
    }

    private fun signingCert(app: Context): String? = runCatching {
        val pm = app.packageManager
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                ?: return@runCatching null
            val signers = if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
            (if (info.hasMultipleSigners()) signers.first() else signers.last()).toByteArray()
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.toByteArray()
                ?: return@runCatching null
        }
        java.security.MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun send(app: Context, token: String) {
        val api = T3Api.from(app) ?: return
        try {
            api.putDevice(token)
            T3Store(app).fcmSent = token
        } catch (_: T3Failure) {
        }
    }
}

/** Allow, Deny and Snooze on a notification */
class T3ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val threadId = intent.getStringExtra(T3Push.EXTRA_THREAD)
        val request = intent.getStringExtra(T3Push.EXTRA_REQUEST)
        val env = intent.getStringExtra(T3Push.EXTRA_ENV)
        val key = intent.getStringExtra(T3Push.EXTRA_KEY)
        val machine = intent.getStringExtra(T3Push.EXTRA_MACHINE)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        fun say(text: String) = main.post { Toast.makeText(app, text, Toast.LENGTH_SHORT).show() }
        fun failed(e: T3Failure) = say(when {
            e.ownerOffline -> machine?.let { app.getString(R.string.t3_machine_offline, it) } ?: app.getString(R.string.t3_offline)
            else -> e.message ?: app.getString(R.string.t3_cant_reach)
        })
        when (intent.action) {
            T3Push.ACTION_DECIDE -> {
                threadId ?: return
                request ?: return
                val decision = intent.getStringExtra(T3Push.EXTRA_DECISION) ?: return
                val pending = goAsync()
                thread(name = "t3-decide") {
                    try {
                        T3Api.from(app)?.approve(threadId, request, decision, env)
                        T3Push.cancel(app, threadId, request, null, key)
                        T3Sync.dropRequest(app, threadId, request)
                    } catch (e: T3Failure) {
                        if (e.unauthorized) T3Sync.signedOut(app)
                        if (e.answered) {
                            T3Push.cancel(app, threadId, request, null, key)
                            T3Sync.dropRequest(app, threadId, request)
                            say(app.getString(R.string.t3_already_answered))
                        } else failed(e)
                    } finally {
                        pending.finish()
                    }
                }
            }
            T3Push.ACTION_REPLY -> {
                threadId ?: return
                val text = androidx.core.app.RemoteInput.getResultsFromIntent(intent)?.getCharSequence(T3Push.KEY_REPLY)?.toString()?.trim().orEmpty()
                if (text.isEmpty()) return
                val turn = intent.getStringExtra(T3Push.EXTRA_TURN)
                T3Lock.lockedFor(app, T3Lock.Surface.REPLY, pa = true)?.let { state ->
                    T3Drafts.update(app, T3Drafts.replyKey(threadId)) { it.copy(text = T3Lock.keptReply(it.text, text)) }
                    T3Push.cancel(app, threadId, null, turn, key)
                    T3Gate.showBlock(app, state)
                    return
                }
                val since = android.os.SystemClock.elapsedRealtime()
                val title = intent.getStringExtra(T3Push.EXTRA_TITLE).orEmpty()
                T3Push.cancel(app, threadId, null, turn, key)
                val pending = goAsync()
                thread(name = "t3-inline-reply") {
                    try {
                        T3InlineReply.send(app, threadId, env, machine.orEmpty(), key, turn, title, intent.getStringExtra(T3Push.EXTRA_ICON), text)?.let(::say)
                    } finally {
                        try {
                            T3Push.dismissAfterReply(app, intent.getIntExtra(T3Push.EXTRA_ID, 0).takeIf { intent.hasExtra(T3Push.EXTRA_ID) },
                                title, text, since)
                            T3Push.cancel(app, threadId, null, turn, key)
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
            T3Push.ACTION_SNOOZE -> {
                key ?: return
                val minutes = intent.getIntExtra(T3Push.EXTRA_MINUTES, 0).takeIf { it > 0 } ?: return
                val pending = goAsync()
                thread(name = "t3-snooze") {
                    try {
                        val failure = T3Sync.snooze(app, key, minutes)
                        when {
                            failure == null -> T3Push.cancel(app, threadId, request, null, key)
                            failure.answered -> {
                                T3Push.cancel(app, threadId, request, null, key)
                                say(app.getString(R.string.t3_item_gone))
                            }
                            else -> failed(failure)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}

/**
 * Debug builds only: `adb shell am broadcast -n app.olauncher.debug/app.olauncher.t3.T3TestReceiver --es kind quiz --es thread t-1
 * --es request r-1 --es title "Massage · Vouchers" --es body "How? (+2)"` posts a push as if it came from Firebase, for testing
 * notifications without it. Also `--es kind resolved`, `--ez silent true`, `--es kind digest`, and the shared inbox's `--es env`,
 * `--es machine`, `--es key`, `--es iconId`, `--es quiet true` (t3-mock's `/_push?kind=…` prints one).
 */
class T3TestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!app.olauncher.BuildConfig.DEBUG) return
        val data = mapOf(
            "kind" to intent.getStringExtra("kind").orEmpty(),
            "threadId" to intent.getStringExtra("thread").orEmpty(),
            "requestId" to intent.getStringExtra("request").orEmpty(),
            "turnId" to intent.getStringExtra("turn").orEmpty(),
            "silent" to intent.getBooleanExtra("silent", false).toString(),
            "environmentId" to intent.getStringExtra("env").orEmpty(),
            "machine" to intent.getStringExtra("machine").orEmpty(),
            "key" to intent.getStringExtra("key").orEmpty(),
            "iconId" to intent.getStringExtra("iconId").orEmpty(),
            "quiet" to (intent.getStringExtra("quiet") ?: "false"),
            "title" to intent.getStringExtra("title").orEmpty(),
            "body" to intent.getStringExtra("body").orEmpty(),
        )
        T3Push.onMessage(context, data)
    }
}

object T3InlineReply {

    /** Blocks; what to say, or null */
    fun send(app: Context, threadId: String, env: String?, machine: String, key: String?, turnId: String?, title: String, iconId: String?, text: String): String? {
        val id = java.util.UUID.randomUUID().toString()
        val api = T3Api.from(app) ?: return app.getString(R.string.t3_sign_in)
        return try {
            api.reply(threadId, env, T3ReplyRequest(text, clientRequestId = id))
            // Remembered as sent from here (the sheet's "Sent here" replies and its bubble); Personal Assistant shows Working
            T3QuickStore.sent(app, threadId, text.trim())
            T3QuickStore.setSending(app)
            T3Sync.markRead(app, threadId, turnId, env, key)
            app.getString(R.string.t3p_reply_sent)
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(app)
            when (T3Queue.outcome(e.status, queued = false, unreachableWaits = true)) {
                T3SendOutcome.WAIT -> {
                    T3Outbox.put(app, T3Outgoing(id, reply = true, draftKey = T3Drafts.replyKey(threadId), title = title, draft = T3Draft(text = text),
                        environmentId = env, machine = machine, projectTitle = title.substringBefore(" · "), iconId = iconId, threadId = threadId,
                        itemKey = key, state = T3OutState.WAITING, at = System.currentTimeMillis(), fromSheet = true))
                    if (machine.isBlank()) app.getString(R.string.t3p_waiting) else app.getString(R.string.t3p_waiting_for, machine)
                }
                else -> e.message?.takeIf { e.status != 0 } ?: app.getString(R.string.t3_cant_reach)
            }
        }
    }
}
