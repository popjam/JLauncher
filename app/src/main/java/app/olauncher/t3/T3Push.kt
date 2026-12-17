package app.olauncher.t3

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import app.olauncher.MainActivity
import app.olauncher.R
import kotlin.concurrent.thread

/**
 * T3's notifications: what the push says ([T3PushMessage]) as a notification on the channel of its kind (quiz, approval,
 * stopped, done), whose sound follows the switch in JLauncher's settings; Allow and Deny on approvals; "resolved" takes
 * one away; a silent message only updates one already showing. The push itself comes from [T3MessagingService]
 * (a build with Firebase set up, `src/t3fcm`); without it [T3Fcm.available] is false and nothing arrives.
 */
object T3Push {

    private const val TAG = "t3"
    const val EXTRA_OPEN = "t3.open"
    const val EXTRA_THREAD = "t3.thread"
    const val EXTRA_REQUEST = "t3.request"
    const val EXTRA_TURN = "t3.turn"
    const val ACTION_DECIDE = "app.olauncher.t3.DECIDE"
    const val EXTRA_DECISION = "t3.decision"

    /** The channel for [kind] with its sound on or off: a channel's sound can't be changed once made, so each state has its own */
    fun channelId(kind: T3Kind, sound: Boolean) = "t3_${kind.wire}_${if (sound) "sound" else "quiet"}"

    private fun channelName(context: Context, kind: T3Kind) = context.getString(when (kind) {
        T3Kind.QUIZ -> R.string.t3_channel_quiz
        T3Kind.APPROVAL -> R.string.t3_channel_approval
        T3Kind.STOPPED -> R.string.t3_channel_stopped
        T3Kind.DONE -> R.string.t3_channel_done
    })

    /** Makes (and, when the switch changed, swaps) the channel [kind] posts on; its id */
    fun ensureChannel(context: Context, kind: T3Kind): String {
        val manager = context.getSystemService(NotificationManager::class.java)
        val sound = T3Store(context).sound(kind)
        val id = channelId(kind, sound)
        manager.deleteNotificationChannel(channelId(kind, !sound))
        if (manager.getNotificationChannel(id) == null) {
            val urgent = kind == T3Kind.QUIZ || kind == T3Kind.APPROVAL
            val importance = if (!sound) NotificationManager.IMPORTANCE_LOW else if (urgent) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT
            manager.createNotificationChannel(NotificationChannel(id, channelName(context, kind), importance).apply {
                if (!sound) {
                    setSound(null, null)
                    enableVibration(false)
                }
            })
        }
        return id
    }

    /**
     * A notification's number: the same item always gets the same one, so it's updated or taken away. A thread's finished or
     * stopped turns share one, so a newer one replaces the last instead of stacking.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun notificationId(threadId: String, requestId: String?, turnId: String?) = "$threadId/${requestId ?: "turn"}".hashCode()

    /** A push arrived (any thread): shows, updates or takes away the notification it's about */
    fun onMessage(context: Context, data: Map<String, String>) {
        val app = context.applicationContext
        val message = T3PushMessage.parse(data) ?: return
        if (!T3Store(app).signedIn) return
        val manager = app.getSystemService(NotificationManager::class.java)
        val id = notificationId(message.threadId, message.requestId, message.turnId)
        if (message.resolved) {
            manager.cancel(TAG, id)
            // A quiz answered elsewhere also drops out of the kept inbox
            message.requestId?.let { T3Sync.dropRequest(app, message.threadId, it) }
            return
        }
        val kind = message.itemKind ?: return
        if (message.silent && manager.activeNotifications.none { it.tag == TAG && it.id == id }) {
            // A shuffle's news: nothing to update; the quiz page shows the new options when it's open
            thread(name = "t3-push-refresh") { T3Sync.refresh(app, force = true) }
            return
        }
        show(app, message, kind, id)
        thread(name = "t3-push-refresh") { T3Sync.refresh(app, force = true) }
    }

    private fun show(context: Context, message: T3PushMessage, kind: T3Kind, id: Int) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = ensureChannel(context, kind)
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_OPEN, true).putExtra(EXTRA_THREAD, message.threadId)
            .putExtra(EXTRA_REQUEST, message.requestId).putExtra(EXTRA_TURN, message.turnId)
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notify_t3)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setOnlyAlertOnce(message.silent)
            .setPriority(if (kind == T3Kind.QUIZ || kind == T3Kind.APPROVAL) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
        if (kind == T3Kind.APPROVAL && message.requestId != null) {
            builder.addAction(0, context.getString(R.string.t3_allow), decide(context, message, id, "allow"))
            builder.addAction(0, context.getString(R.string.t3_deny), decide(context, message, id, "deny"))
        }
        manager.notify(TAG, id, builder.build())
    }

    private fun decide(context: Context, message: T3PushMessage, id: Int, decision: String): PendingIntent {
        val intent = Intent(context, T3ActionReceiver::class.java).setAction(ACTION_DECIDE)
            .putExtra(EXTRA_THREAD, message.threadId).putExtra(EXTRA_REQUEST, message.requestId).putExtra(EXTRA_DECISION, decision)
        return PendingIntent.getBroadcast(context, id * 2 + if (decision == "allow") 0 else 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Takes the notification of an item away (answered on the phone) */
    fun cancel(context: Context, threadId: String, requestId: String?, turnId: String? = null) {
        context.getSystemService(NotificationManager::class.java).cancel(TAG, notificationId(threadId, requestId, turnId))
    }

    /** Firebase gave this phone a new token: the server gets it */
    fun onNewToken(context: Context, token: String) {
        val app = context.applicationContext
        val store = T3Store(app)
        if (!store.signedIn || token == store.fcmSent) return
        thread(name = "t3-token") { send(app, token) }
    }

    /** Tells T3 Mod this phone's push token, if there is one and it wasn't sent already. Blocks: call off the main thread. */
    fun register(context: Context) {
        val app = context.applicationContext
        if (!T3Fcm.available(app) || !T3Store(app).signedIn) return
        T3Fcm.token(app) { token -> if (token != null && token != T3Store(app).fcmSent) thread(name = "t3-token") { send(app, token) } }
    }

    private fun send(app: Context, token: String) {
        val api = T3Api.from(app) ?: return
        try {
            api.putDevice(token)
            T3Store(app).fcmSent = token
        } catch (_: T3Failure) {
        }
    }
}

/** Allow or Deny on an approval's notification */
class T3ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != T3Push.ACTION_DECIDE) return
        val threadId = intent.getStringExtra(T3Push.EXTRA_THREAD) ?: return
        val request = intent.getStringExtra(T3Push.EXTRA_REQUEST) ?: return
        val decision = intent.getStringExtra(T3Push.EXTRA_DECISION) ?: return
        val app = context.applicationContext
        val pending = goAsync()
        thread(name = "t3-decide") {
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            try {
                T3Api.from(app)?.approve(threadId, request, decision)
                T3Push.cancel(app, threadId, request)
                T3Sync.dropRequest(app, threadId, request)
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                if (e.answered) {
                    T3Push.cancel(app, threadId, request)
                    T3Sync.dropRequest(app, threadId, request)
                    main.post { Toast.makeText(app, R.string.t3_already_answered, Toast.LENGTH_SHORT).show() }
                } else main.post { Toast.makeText(app, e.message ?: app.getString(R.string.t3_cant_reach), Toast.LENGTH_SHORT).show() }
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * Debug builds only: `adb shell am broadcast -n app.olauncher.debug/app.olauncher.t3.T3TestReceiver --es kind quiz --es thread t-1
 * --es request r-1 --es title "Massage · Vouchers" --es body "How? (+2)"` posts a push as if it came from Firebase, for testing
 * notifications without it. Also `--es kind resolved`, `--ez silent true`.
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
            "title" to intent.getStringExtra("title").orEmpty(),
            "body" to intent.getStringExtra("body").orEmpty(),
        )
        T3Push.onMessage(context, data)
    }
}
