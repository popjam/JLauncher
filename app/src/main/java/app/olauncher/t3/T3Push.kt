package app.olauncher.t3

import app.olauncher.helper.AssistantLockdown
import app.olauncher.helper.LockdownSync
import app.olauncher.helper.OwnIntents
import app.olauncher.ui.T3Gate
import app.olauncher.helper.ReplyBubble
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

object T3Push {

    private const val TAG = "t3"
    private const val ASSISTANT_SYNC = "assistant-sync"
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
    const val ACTION_MARK_READ = "app.olauncher.t3.MARK_READ"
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
        T3Kind.QUIZ, T3Kind.SECRET, T3Kind.YESNO -> R.string.t3_channel_quiz
        T3Kind.APPROVAL -> R.string.t3_channel_approval
        T3Kind.STOPPED -> R.string.t3_channel_stopped
        T3Kind.DONE -> R.string.t3_channel_done
        T3Kind.WAITING -> R.string.t3_channel_waiting
    })

    fun ensureChannel(context: Context, posted: T3Kind): String {
        val kind = if (posted == T3Kind.SECRET || posted == T3Kind.YESNO) T3Kind.QUIZ else posted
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

    fun ensureQuiet(context: Context): String = ensureQuietChannel(context)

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

    fun notificationId(key: String?, threadId: String?, requestId: String?) =
        if (threadId != null) "t3thread:$threadId".hashCode() else key?.hashCode() ?: "/${requestId ?: "turn"}".hashCode()

    private const val ASSISTANT_SHORT = "assistant-short"

    fun onMessage(context: Context, data: Map<String, String>, priority: Int? = null, originalPriority: Int? = null, sentAt: Long = 0L) {
        val app = context.applicationContext
        if (data["kind"] == T3ScreenRules.KIND) return T3Screen.onPush(app, data["id"].orEmpty(), sentAt)
        if (data["kind"] == ASSISTANT_SYNC) return LockdownSync.syncAssistant(app)
        if (data["kind"] == ASSISTANT_SHORT) {
            if (!T3Store(app).signedIn) return
            val id = data["messageId"]?.takeIf { it.isNotEmpty() } ?: return
            val short = data["short"]?.takeIf { it.isNotBlank() } ?: return
            ReplyBubble.short(app, id, short)
            return
        }
        if (data["kind"] == T3Block.PUSH) {
            if (!T3Store(app).signedIn) return
            T3Block.learn(app, data["startedAt"]?.toLongOrNull() ?: 0L, data["until"]?.toLongOrNull() ?: 0L)
            ReplyBubble.refresh()
            data["pushId"]?.takeIf { it.isNotEmpty() }?.let { runCatching { T3Api.from(app)?.pushReceived(it, priority, originalPriority) } }
            return
        }
        val message = T3PushMessage.parse(data) ?: return
        val store = T3Store(app)
        if (!store.signedIn) return
        val pushId = message.pushId
        try {
            if (pushId != null && !T3PushIds.firstTime(app, pushId)) return
            if (T3PushIds.alreadyRead(message, store.readTurns())) return
            if (message.restarting) {
                val until = T3Inbox.millis(message.until) ?: return
                T3Restart.note(app, message.environmentId ?: return, message.machine.orEmpty(), until)
                thread(name = "t3-push-refresh") { T3Sync.refresh(app, force = true) }
                return
            }
            if (message.settings) {
                T3LockSync.pull(app)
                return
            }
            if (message.assistantFace) {
                thread(name = "t3-assistant-refresh") { T3AssistantStore.refresh(app) }
                return
            }
            handle(app, message, data)
        } finally {
            if (pushId != null) runCatching { T3Api.from(app)?.pushReceived(pushId, priority, originalPriority) }
        }
    }

    private fun handleAssistant(app: Context, message: T3PushMessage, data: Map<String, String>) {
        if (message.resolved) {
            T3AssistantNotify.cancel(app)
            ReplyBubble.resolved(app, message.messageId)
            thread(name = "t3-assistant-refresh") { T3AssistantStore.refresh(app) }
            return
        }
        message.messageId?.let {
            if (T3BackupAnswers.shownHere(app, it) || T3AssistantStore.wasRead(app, it)) {
                thread(name = "t3-assistant-refresh") { T3AssistantStore.refresh(app) }
                return
            }
            T3BackupAnswers.pushed(app, it)
        }
        T3AssistantStore.notified(app, message.messageId)
        val state = T3Lock.current(app)
        val id = T3AssistantNotify.ID
        val route = T3Hold.route(state, T3Kind.DONE, true)
        if (route == T3Hold.Route.HOLD && state != null) {
            T3Hold.hold(app, id, data, state)
            return
        }
        T3Hold.check(app)
        T3Hold.drop(app, setOf(id), null, null)
        val quiet = message.quiet || route == T3Hold.Route.SILENT
        T3AssistantNotify.show(app, message, quiet)
        bubble(app, message, quiet)
        thread(name = "t3-assistant-refresh") { T3AssistantStore.refresh(app) }
    }

    private fun bubble(app: Context, message: T3PushMessage, quiet: Boolean) {
        val id = message.messageId ?: return
        ReplyBubble.arrived(app, ReplyBubble.Arrived(id, message.body, message.short, message.shortPending, message.messageKind,
            message.replyTo, message.face, quiet || T3Quiet.now(app) == true))
    }

    private fun handleCard(app: Context, message: T3PushMessage, data: Map<String, String>) {
        fun refresh() = thread(name = "t3-push-refresh") {
            T3AssistantStore.refresh(app)
            T3Sync.refresh(app, force = true)
        }
        if (message.resolved) {
            cancel(app, message.threadId, message.requestId, message.turnId, message.key)
            refresh()
            return
        }
        val kind = message.itemKind ?: return
        val state = T3Lock.current(app)
        val id = T3AssistantNotify.ID
        val route = T3Hold.route(state, kind, true)
        if (route == T3Hold.Route.HOLD && state != null) {
            if (message.updateOnly) T3Hold.updateHeld(app, id, data) else T3Hold.hold(app, id, data, state)
            refresh()
            return
        }
        if (message.updateOnly && !T3AssistantNotify.shows(app, message.key)) {
            refresh()
            return
        }
        T3Hold.check(app)
        T3Hold.drop(app, setOf(id), null, null)
        val quiet = message.quiet || route == T3Hold.Route.SILENT || T3Quiet.now(app) == true
        T3AssistantNotify.showItem(app, message.copy(quiet = quiet))
        refresh()
    }

    private fun handle(app: Context, message: T3PushMessage, data: Map<String, String>) {
        val manager = app.getSystemService(NotificationManager::class.java)
        if (message.assistant) return handleAssistant(app, message, data)
        if (message.card) return handleCard(app, message, data)
        if (message.resolved) {
            cancel(app, message.threadId, message.requestId, message.turnId, message.key)
            if (T3Sync.everyItem(app).any { T3ChatRequests.matches(it, message.key, message.threadId, message.requestId) })
                thread(name = "t3-push-refresh") { T3Sync.refresh(app, force = true) }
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
        val quietNow = !message.digest && T3Quiet.now(app) == true
        val shown = if (route == T3Hold.Route.SILENT || quietNow) message.copy(quiet = true) else message
        val noReply = state != null && !pa
        if (message.digest) {
            show(app, shown, null, id, noReply)
            return
        }
        if (message.updateOnly && (manager.activeNotifications.none { it.tag == TAG && it.id == id } || !shows(app, id, message.ref))) {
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
        val hushed = message.quiet || T3Quiet.now(app) == true
        if (message.assistant) {
            T3AssistantNotify.show(app, message, quiet = hushed)
            bubble(app, message, hushed)
            return
        }
        if (message.card) return T3AssistantNotify.showItem(app, message.copy(quiet = hushed))
        if (!message.digest && message.itemKind == null) return
        val quiet = if (message.digest) message.quiet else T3Quiet.now(app) ?: message.quiet
        show(app, message.copy(quiet = quiet), message.itemKind, id, noReply = false)
    }

    private val lastShown = java.util.concurrent.ConcurrentHashMap<Int, T3ShownRef>()

    private fun shownRef(context: Context, id: Int): T3ShownRef? = lastShown[id]
        ?: context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.tag == TAG && it.id == id }
            ?.notification?.extras?.let { T3ShownRef(it.getString(SHOWN_KEY), it.getString(SHOWN_REQUEST), it.getString(SHOWN_TURN)) }

    private fun shows(context: Context, id: Int, ref: T3ShownRef): Boolean = T3NotifyRules.sameItem(shownRef(context, id), ref)

    private const val SHOWN_KEY = "t3.shown.key"
    private const val SHOWN_REQUEST = "t3.shown.request"
    private const val SHOWN_TURN = "t3.shown.turn"
    private const val SHOWN_PA = "t3.shown.pa"

    fun stripAssistantReply(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag == TAG && it.id == T3AssistantNotify.ID }.forEach { sbn ->
            val actions = sbn.notification.actions ?: return@forEach
            val kept = actions.filter { it.remoteInputs.isNullOrEmpty() }
            if (kept.size == actions.size) return@forEach
            val builder = android.app.Notification.Builder.recoverBuilder(app, sbn.notification)
                .setActions(*kept.toTypedArray())
                .setOnlyAlertOnce(true)
            runCatching { manager.notify(TAG, sbn.id, builder.build()) }
        }
    }

    fun stripActions(context: Context, assistantLocked: Boolean) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag == TAG }.forEach { sbn ->
            val actions = sbn.notification.actions ?: return@forEach
            val pa = sbn.id == T3AssistantNotify.ID || sbn.notification.extras.getBoolean(SHOWN_PA)
            val kept = when {
                !pa -> actions.filter { it.remoteInputs.isNullOrEmpty() }
                assistantLocked -> emptyList()
                else -> return@forEach
            }
            if (kept.size == actions.size) return@forEach
            val builder = android.app.Notification.Builder.recoverBuilder(app, sbn.notification)
                .setActions(*kept.toTypedArray())
                .setOnlyAlertOnce(true)
            runCatching { manager.notify(TAG, sbn.id, builder.build()) }
        }
    }

    fun stripReplies(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag == TAG }.forEach { sbn ->
            val actions = sbn.notification.actions ?: return@forEach
            if (sbn.id != T3AssistantNotify.ID && !sbn.notification.extras.getBoolean(SHOWN_PA)) return@forEach
            val kept = actions.filter { it.remoteInputs.isNullOrEmpty() }
            if (kept.size == actions.size) return@forEach
            val builder = android.app.Notification.Builder.recoverBuilder(app, sbn.notification)
                .setActions(*kept.toTypedArray())
                .setOnlyAlertOnce(true)
            runCatching { manager.notify(TAG, sbn.id, builder.build()) }
        }
    }

    fun voiceNotSent(context: Context, kept: Boolean, page: Pair<Int, android.os.Bundle>? = null, key: String = "") {
        val app = context.applicationContext
        val channel = ensureChannel(app, T3Kind.STOPPED)
        val id = T3VoiceSend.notificationId(VOICE_NOT_SENT, key)
        val open = if (page == null) QuickSheetActivity.intent(app, card = true)
        else OwnIntents.marked(app, Intent(app, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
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
        val open = OwnIntents.marked(context, Intent(context, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_OPEN, true)
        if (message.digest) open.putExtra(EXTRA_INBOX, true)
        else open.putExtra(EXTRA_THREAD, message.threadId).putExtra(EXTRA_REQUEST, message.requestId).putExtra(EXTRA_TURN, message.turnId)
            .putExtra(EXTRA_KEY, message.key).putExtra(EXTRA_ENV, message.environmentId)
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val urgent = kind == T3Kind.QUIZ || kind == T3Kind.APPROVAL || kind == T3Kind.WAITING || kind == T3Kind.SECRET || kind == T3Kind.YESNO
        val (project, thread) = T3Notify.split(message.title)
        val body = T3Notify.styled(if (message.digest) message.body else T3Notify.withReason(context, message.body, kind))
        val builder = NotificationCompat.Builder(context, channel)
            .setContentTitle(thread)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setOnlyAlertOnce(message.updateOnly)
            .setSilent(message.quiet || message.updateOnly)
            .setPriority(if (message.quiet) NotificationCompat.PRIORITY_LOW else if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
        if (project != null) builder.setSubText(project)
        val icon = if (message.digest) null else T3Inbox.resolve(T3Sync.meta(context).icons, message.iconId, null)
        if (icon != null) {
            builder.setSmallIcon(IconCompat.createWithBitmap(iconBitmap(icon.grid, android.graphics.Color.WHITE, 96)))
            val light = androidx.core.graphics.ColorUtils.calculateLuminance(icon.color) > 0.6
            builder.setLargeIcon(iconBitmap(icon.grid, icon.color, 128, badge = light))
        } else builder.setSmallIcon(R.drawable.ic_notify_t3)
        val key = message.key
        val snoozeMinutes = T3Sync.meta(context).snoozeMinutes.firstOrNull { it > 0 } ?: T3Inbox.DEFAULT_SNOOZE.first()
        val pa = !message.digest && T3Pa.isPa(message.iconId, message.title.substringBefore(" · "))
        val blocked = pa && T3Lock.assistantLocked(T3Lock.current(context))
        val noAnswer = pa && AssistantLockdown.shut(context) != null
        if (!blocked && kind == T3Kind.APPROVAL && message.requestId != null) {
            builder.addAction(0, context.getString(R.string.t3_allow), decide(context, message, id, "allow", 0))
            builder.addAction(0, context.getString(R.string.t3_deny), decide(context, message, id, "deny", 1))
        }
        if (!blocked && (kind == T3Kind.QUIZ || kind == T3Kind.YESNO) && message.requestId != null) builder.addAction(0, context.getString(R.string.t3_answer), tap)
        val finished = kind == T3Kind.DONE || kind == T3Kind.STOPPED
        if (!blocked && finished && message.threadId != null) {
            if (!noReply && !noAnswer) {
                val input = androidx.core.app.RemoteInput.Builder(KEY_REPLY).setLabel(context.getString(R.string.t3p_reply_hint)).build()
                val reply = PendingIntent.getBroadcast(context, id * 8 + 7, base(context, ACTION_REPLY, message, id),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                builder.addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.t3p_reply_hint), reply)
                    .addRemoteInput(input).setAllowGeneratedReplies(false).build())
            }
            if (message.turnId != null) builder.addAction(0, context.getString(R.string.t3_mark_read), markRead(context, message, id, 5))
        }
        if (!blocked && kind != null && key != null && kind != T3Kind.SECRET && kind != T3Kind.YESNO && kind != T3Kind.APPROVAL) {
            builder.addAction(0, context.getString(R.string.t3_snooze), snooze(context, message, id, snoozeMinutes, 2))
        }
        builder.addExtras(android.os.Bundle().apply {
            putString(SHOWN_KEY, message.key)
            putString(SHOWN_REQUEST, message.requestId)
            putString(SHOWN_TURN, message.turnId)
            putBoolean(SHOWN_PA, pa)
        })
        lastShown[id] = message.ref
        manager.notify(TAG, id, builder.build())
    }

    private fun markRead(context: Context, message: T3PushMessage, id: Int, slot: Int): PendingIntent =
        PendingIntent.getBroadcast(context, id * 8 + slot, base(context, ACTION_MARK_READ, message, id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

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
        T3AssistantNotify.cancelItem(context, key, threadId, requestId)
        val manager = context.getSystemService(NotificationManager::class.java)
        val ref = T3ShownRef(key, requestId, turnId)
        val remaining = if (threadId != null && requestId != null) otherRequests(context, threadId, requestId, key) else emptyList()
        if (key != null) manager.cancel(TAG, notificationId(key, null, null))
        if (threadId != null) {
            val id = notificationId(null, threadId, requestId)
            if (shows(context, id, ref)) {
                if (remaining.isEmpty()) {
                    lastShown.remove(id)
                    manager.cancel(TAG, id)
                } else replaceWith(context, remaining.first(), remaining.map { it.kind }, id)
            }
        }
        T3Hold.dropItem(context, setOfNotNull(key?.let { notificationId(it, null, null) }, threadId?.takeIf { remaining.isEmpty() }?.let { notificationId(null, it, requestId) }), threadId, ref)
    }

    private fun otherRequests(context: Context, threadId: String, requestId: String, key: String?): List<T3Item> =
        T3Sync.rawItems(context).filter { it.threadId == threadId && T3Requests.isRequest(it) && it.requestId != requestId && it.key != key }

    private fun replaceWith(context: Context, item: T3Item, otherKinds: List<T3Kind>, id: Int) {
        val count = otherKinds.size
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.activeNotifications.none { it.tag == TAG && it.id == id }) return
        val kind = if (item.kind == T3Kind.QUIZ && item.quiz?.yesNo == true) T3Kind.YESNO else item.kind
        val body = if (count > 1) context.getString(T3Notify.needsWords(otherKinds), count) else context.getString(R.string.t3_needs_you_body, T3Notify.detail(context, item))
        val message = T3PushMessage(item.kind.wire, item.threadId, item.requestId, item.turnId, true, item.title, body, item.key, item.environmentId, item.machine, item.iconId, true,
            yesNo = kind == T3Kind.YESNO)
        show(context, message, kind, id, noReply = true)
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
        if (!store.signedIn || token == store.fcmSent && bubbleWanted(app) == ReplyBubbleStore.told(app)) return
        thread(name = "t3-token") { send(app, token) }
    }

    fun register(context: Context) {
        val app = context.applicationContext
        if (!T3Fcm.available(app) || !T3Store(app).signedIn) return
        val cert = signingCert(app)
        val sendIfNew = { token: String? -> if (token != null && (token != T3Store(app).fcmSent || bubbleWanted(app) != ReplyBubbleStore.told(app))) thread(name = "t3-token") { send(app, token) } }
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

    private fun bubbleWanted(app: Context) = ReplyBubbleStore.mode(app) != ReplyBubbleRules.Mode.OFF

    private fun send(app: Context, token: String) {
        val api = T3Api.from(app) ?: return
        try {
            val wanted = bubbleWanted(app)
            api.putDevice(token, wanted)
            T3Store(app).fcmSent = token
            ReplyBubbleStore.setTold(app, wanted)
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
        if (intent.action == T3AssistantNotify.ACTION_REPLY || intent.action == T3AssistantNotify.ACTION_READ || intent.action == T3AssistantNotify.ACTION_SNOOZE) {
            return assistantAction(app, intent) { say(it) }
        }
        val pa = T3Pa.isPa(intent.getStringExtra(T3Push.EXTRA_ICON), intent.getStringExtra(T3Push.EXTRA_TITLE).orEmpty().substringBefore(" · ")) ||
            T3AssistantStore.asked(app, key, threadId, request)
        if (pa && intent.action != T3Push.ACTION_REPLY) T3Lock.lockedFor(app, T3Lock.Surface.REPLY, pa = true)?.let { state ->
            T3Gate.showBlock(app, state, pa = true)
            return
        }
        fun failed(e: T3Failure) = say(when {
            e.ownerOffline -> e.machineWords(app, machine)
            else -> e.message ?: app.getString(R.string.t3_cant_reach)
        })
        when (intent.action) {
            T3Push.ACTION_DECIDE -> {
                threadId ?: return
                request ?: return
                val decision = intent.getStringExtra(T3Push.EXTRA_DECISION) ?: return
                val pending = goAsync()
                fun hold(state: T3OutState): T3Outgoing {
                    val item = (T3Sync.rawItems(app) + T3AssistantStore.allRequests(app)).firstOrNull { it.threadId == threadId && it.requestId == request }
                        ?: T3HeldRules.item(threadId, request, key, env, machine, intent.getStringExtra(T3Push.EXTRA_TITLE).orEmpty(), intent.getStringExtra(T3Push.EXTRA_ICON))
                    return T3Held.holdApproval(app, item, decision, null, state)
                }
                fun held() {
                    T3Push.cancel(app, threadId, request, null, key)
                    say(T3Held.words(app, env))
                }
                thread(name = "t3-decide") {
                    var kept: T3Outgoing? = null
                    try {
                        if (T3Held.holds(app, env)) {
                            hold(T3OutState.WAITING)
                            return@thread held()
                        }
                        kept = hold(T3OutState.SENDING)
                        T3AssistantStore.apiFor(app, key, threadId, request)?.approve(threadId, request, decision, env)
                        T3Held.release(app, kept)
                        T3Outbox.dropHeld(app, key ?: "$threadId/$request")
                        T3Push.cancel(app, threadId, request, null, key)
                        T3Sync.dropRequest(app, threadId, request)
                    } catch (e: T3Failure) {
                        if (e.unauthorized) T3Sync.signedOut(app)
                        if (kept != null && T3Held.keeps(app, env, machine, e)) {
                            T3Held.waitFor(app, kept)
                            return@thread held()
                        }
                        kept?.let { T3Held.release(app, it) }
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
                if (pa && AssistantLockdown.shut(app) != null) {
                    T3Drafts.update(app, T3Drafts.replyKey(threadId)) { it.copy(text = T3Lock.keptReply(it.text, text)) }
                    T3Push.cancel(app, threadId, null, turn, key)
                    T3Gate.showAssistantBlock(app)
                    return
                }
                T3Lock.lockedFor(app, T3Lock.Surface.REPLY, pa = pa)?.let { state ->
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
            T3Push.ACTION_MARK_READ -> {
                threadId ?: return
                val turn = intent.getStringExtra(T3Push.EXTRA_TURN) ?: return
                val pending = goAsync()
                thread(name = "t3-mark-read") {
                    try {
                        T3Push.cancel(app, threadId, null, turn, key)
                        T3Sync.markRead(app, threadId, turn, env, key)
                    } finally {
                        pending.finish()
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

private fun BroadcastReceiver.assistantAction(app: Context, intent: Intent, say: (String) -> Unit) {
    if (intent.action != T3AssistantNotify.ACTION_REPLY) T3Lock.lockedFor(app, T3Lock.Surface.REPLY, pa = true)?.let { state ->
        T3Gate.showBlock(app, state, pa = true)
        return
    }
    val pending = goAsync()
    when (intent.action) {
        T3AssistantNotify.ACTION_REPLY -> {
            val text = androidx.core.app.RemoteInput.getResultsFromIntent(intent)?.getCharSequence(T3AssistantNotify.KEY_REPLY)?.toString()?.trim().orEmpty()
            if (text.isEmpty()) return pending.finish()
            T3Block.current(app)?.let { block ->
                T3Drafts.update(app, T3AssistantSend.DRAFT_KEY) { it.copy(text = T3Lock.keptReply(it.text, text)) }
                T3AssistantNotify.cancel(app)
                say(T3Block.words(app, block.until))
                return pending.finish()
            }
            if (AssistantLockdown.shut(app) != null) {
                T3Drafts.update(app, T3AssistantSend.DRAFT_KEY) { it.copy(text = T3Lock.keptReply(it.text, text)) }
                T3AssistantNotify.cancel(app)
                T3Gate.showAssistantBlock(app)
                return pending.finish()
            }
            T3Lock.lockedFor(app, T3Lock.Surface.REPLY, pa = true)?.let { state ->
                T3Drafts.update(app, T3AssistantSend.DRAFT_KEY) { it.copy(text = T3Lock.keptReply(it.text, text)) }
                T3AssistantNotify.cancel(app)
                T3Gate.showBlock(app, state, pa = true)
                return pending.finish()
            }
            val since = android.os.SystemClock.elapsedRealtime()
            val title = intent.getStringExtra(T3Push.EXTRA_TITLE).orEmpty()
            thread(name = "t3-assistant-reply") {
                try {
                    T3AssistantReply.send(app, text)?.let(say)
                } finally {
                    try {
                        if (!T3AssistantNotify.showsCard(app)) T3Push.dismissAfterReply(app, T3AssistantNotify.ID, title, text, since)
                        T3AssistantNotify.cancel(app)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
        T3AssistantNotify.ACTION_READ -> thread(name = "t3-assistant-read") {
            try {
                intent.getStringExtra(T3AssistantNotify.EXTRA_MESSAGE)?.let { T3AssistantStore.markRead(app, it) }
                T3AssistantNotify.cancel(app)
            } finally {
                pending.finish()
            }
        }
        T3AssistantNotify.ACTION_SNOOZE -> thread(name = "t3-assistant-snooze") {
            try {
                val minutes = intent.getIntExtra(T3AssistantNotify.EXTRA_MINUTES, 0).takeIf { it > 0 }
                if (minutes != null) T3AssistantStore.snooze(app, minutes)?.let { failure ->
                    say(when {
                        failure.ownerOffline -> failure.machineWords(app, T3AssistantStore.chat(app)?.machine)
                        failure.status == 0 -> app.getString(R.string.t3_cant_reach)
                        else -> failure.message ?: app.getString(R.string.t3_cant_reach)
                    })
                }
            } finally {
                pending.finish()
            }
        }
    }
}

object T3AssistantReply {

    fun send(app: Context, text: String): String? {
        val id = java.util.UUID.randomUUID().toString()
        return try {
            if (!T3Store(app).signedIn) throw T3Failure(401, app.getString(R.string.t3_sign_in))
            T3Backup.call(app) { api, onBackup -> T3Backup.send(app, api, onBackup, text, id, emptyList()) }
            app.getString(R.string.t3p_reply_sent)
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(app)
            val chat = T3AssistantStore.chat(app)
            val out = T3AssistantSend.outgoing(id, text, chat?.machine.orEmpty(), chat?.environmentId)
            if (T3Block.refused(app, e)) {
                T3Outbox.put(app, out)
                T3Block.words(app, T3Block.current(app)?.until)
            } else T3Outbox.keepFailed(app, out, e)
        }
    }
}

object T3AssistantSend {

    const val DRAFT_KEY = "assistant"

    fun outgoing(id: String, text: String, machine: String, env: String?, draft: T3Draft = T3Draft(text = text), fromSheet: Boolean = false) =
        T3Outgoing(id = id, reply = false, draftKey = DRAFT_KEY, title = "", draft = draft, environmentId = env, machine = machine,
            state = T3OutState.WAITING, at = System.currentTimeMillis(), fromSheet = fromSheet, assistant = true)

    fun messageOf(body: String, clientRequestId: String, text: String): AssistantMessage =
        runCatching { org.json.JSONObject(body).optJSONObject("message") }.getOrNull()?.let { m ->
            T3Assistant.parse(org.json.JSONObject().put("enabled", true).put("chat", org.json.JSONArray().put(m)).toString())?.chat?.firstOrNull()
        } ?: AssistantMessage("local-$clientRequestId", System.currentTimeMillis(), true, text, answer = "waiting", clientRequestId = clientRequestId)
}

class T3TestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!app.olauncher.BuildConfig.DEBUG) return
        if (intent.getStringExtra("kind") == "auto-install") {
            androidx.work.WorkManager.getInstance(context).enqueue(androidx.work.OneTimeWorkRequestBuilder<AutoInstallWorker>().build())
            return
        }
        if (intent.getStringExtra("kind") == "assistant-lists") {
            val page = android.content.Intent(context, app.olauncher.MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(T3Push.EXTRA_OPEN, true)
                .putExtra(T3Push.EXTRA_PAGE, R.id.assistantListsFragment)
                .putExtra(T3Push.EXTRA_PAGE_ARGS, app.olauncher.ui.AssistantListPages.route(AssistantList.of(intent.getStringExtra("list"))).args)
            context.startActivity(app.olauncher.helper.OwnIntents.marked(context, page))
            return
        }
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
            "assistant" to intent.getStringExtra("assistant").orEmpty(),
            "title" to intent.getStringExtra("title").orEmpty(),
            "body" to intent.getStringExtra("body").orEmpty(),
            "pushId" to intent.getStringExtra("pushId").orEmpty(),
            "yesNo" to (intent.getStringExtra("yesNo") ?: "false"),
            "until" to intent.getStringExtra("until").orEmpty(),
            "updateOnly" to (intent.getStringExtra("updateOnly") ?: "false"),
            "card" to intent.getStringExtra("card").orEmpty(),
            "messageId" to intent.getStringExtra("messageId").orEmpty(),
            "messageKind" to intent.getStringExtra("messageKind").orEmpty(),
            "replyTo" to intent.getStringExtra("replyTo")?.let { ids -> org.json.JSONArray(ids.split(',')).toString() }.orEmpty(),
            "shortPending" to intent.getStringExtra("shortPending").orEmpty(),
            "short" to intent.getStringExtra("short").orEmpty(),
            "face" to intent.getStringExtra("face").orEmpty(),
            "id" to intent.getStringExtra("id").orEmpty(),
            "startedAt" to intent.getStringExtra("startedAt").orEmpty(),
        )
        val sentAt = System.currentTimeMillis() - intent.getIntExtra("agoMs", 0)
        val pending = goAsync()
        val app = context.applicationContext
        thread(name = "t3-test-push") {
            try {
                T3Push.onMessage(app, data, sentAt = sentAt)
            } finally {
                pending.finish()
            }
        }
    }
}

object T3InlineReply {

    /** Blocks; what to say, or null */
    fun send(app: Context, threadId: String, env: String?, machine: String, key: String?, turnId: String?, title: String, iconId: String?, text: String): String? {
        val id = java.util.UUID.randomUUID().toString()
        return try {
            val api = T3Api.from(app) ?: throw T3Failure(401, app.getString(R.string.t3_sign_in))
            api.reply(threadId, env, T3ReplyRequest(text, clientRequestId = id))
            // Remembered as sent from here (the sheet's "Sent here" replies and its bubble); Personal Assistant shows Working
            T3QuickStore.sent(app, threadId, text.trim())
            T3QuickStore.setSending(app)
            T3Sync.markRead(app, threadId, turnId, env, key)
            app.getString(R.string.t3p_reply_sent)
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(app)
            T3Outbox.keepFailed(app, T3Outgoing(id, reply = true, draftKey = T3Drafts.replyKey(threadId), title = title, draft = T3Draft(text = text),
                environmentId = env, machine = machine, projectTitle = title.substringBefore(" · "), iconId = iconId, threadId = threadId,
                itemKey = key, state = T3OutState.WAITING, at = System.currentTimeMillis(), fromSheet = true), e)
        }
    }
}
