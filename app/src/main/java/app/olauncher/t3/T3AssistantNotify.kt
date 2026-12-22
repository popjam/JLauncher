package app.olauncher.t3

import app.olauncher.helper.OwnIntents
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat
import app.olauncher.MainActivity
import app.olauncher.R
import app.olauncher.ui.t3ui.AssistantFaceDraw

object T3AssistantNotify {

    const val TAG = "t3"
    const val CHANNEL = "t3_assistant_sound_w"
    const val ACTION_REPLY = "app.olauncher.t3.ASSISTANT_REPLY"
    const val ACTION_READ = "app.olauncher.t3.ASSISTANT_READ"
    const val ACTION_SNOOZE = "app.olauncher.t3.ASSISTANT_SNOOZE"
    const val EXTRA_MESSAGE = "t3.assistant.message"
    const val EXTRA_MINUTES = "t3.assistant.minutes"
    const val KEY_REPLY = "t3.assistant.replyText"
    private const val BADGE = 0xFF2A2B2F.toInt()

    val ID = T3PushMessage.ASSISTANT.hashCode()

    private fun channel(context: Context, quiet: Boolean): String {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (quiet) return T3Push.ensureQuiet(context)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(T3Push.lit(NotificationChannel(CHANNEL, context.getString(R.string.t3_channel_assistant), NotificationManager.IMPORTANCE_DEFAULT)))
        }
        return CHANNEL
    }

    private const val ITEM_KEY = "t3.card.key"
    private const val ITEM_THREAD = "t3.card.thread"
    private const val ITEM_REQUEST = "t3.card.request"

    private class Card(val key: String, val threadId: String?, val requestId: String?)

    @Volatile private var posted: Card? = null
    @Volatile private var postedAny = false

    private fun card(context: Context): Card? {
        if (postedAny) return posted
        val shown = context.getSystemService(NotificationManager::class.java).activeNotifications
            .firstOrNull { it.tag == TAG && it.id == ID }?.notification?.extras ?: return null
        return shown.getString(ITEM_KEY)?.let { Card(it, shown.getString(ITEM_THREAD), shown.getString(ITEM_REQUEST)) }
    }

    fun shows(context: Context, key: String?): Boolean = key != null && card(context)?.key == key &&
        context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.tag == TAG && it.id == ID }

    fun showsCard(context: Context): Boolean = card(context) != null

    fun cancel(context: Context) {
        if (card(context) == null) context.getSystemService(NotificationManager::class.java).cancel(TAG, ID)
        T3Hold.dropItem(context, setOf(ID), null, T3ShownRef(T3PushMessage.ASSISTANT, null, null))
    }

    fun cancelItem(context: Context, key: String?, threadId: String?, requestId: String?) {
        if (key.isNullOrEmpty() && requestId.isNullOrEmpty()) return
        T3Hold.dropItem(context, setOf(ID), threadId, T3ShownRef(key, requestId, null))
        val card = card(context) ?: return
        val same = card.key == key || (requestId != null && card.requestId == requestId && card.threadId == threadId)
        if (!same) return
        posted = null
        postedAny = true
        context.getSystemService(NotificationManager::class.java).cancel(TAG, ID)
    }

    private fun tap(context: Context): PendingIntent {
        val open = OwnIntents.marked(context, Intent(context, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(T3Push.EXTRA_OPEN, true)
            .putExtra(T3Push.EXTRA_PAGE, R.id.assistantFragment)
            .putExtra(T3Push.EXTRA_PAGE_ARGS, android.os.Bundle())
        return PendingIntent.getActivity(context, ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun builder(context: Context, message: T3PushMessage, quiet: Boolean): NotificationCompat.Builder {
        val face = AssistantFace.parseText(message.face) ?: T3AssistantStore.face(context) ?: AssistantFace.DEFAULT
        return NotificationCompat.Builder(context, channel(context, quiet))
            .setContentTitle(message.title.ifBlank { T3AssistantStore.name(context) })
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setContentIntent(tap(context))
            .setAutoCancel(true)
            .setSilent(quiet)
            .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setSmallIcon(IconCompat.createWithBitmap(AssistantFaceDraw.mono(face, 96)))
            .setLargeIcon(AssistantFaceDraw.bitmap(face, 128, BADGE))
    }

    fun showItem(context: Context, message: T3PushMessage) {
        val key = message.key ?: return
        val builder = builder(context, message, message.quiet || message.updateOnly).setOnlyAlertOnce(message.updateOnly)
        fun intent(action: String) = Intent(context, T3ActionReceiver::class.java).setAction(action)
            .putExtra(T3Push.EXTRA_TITLE, message.title).putExtra(T3Push.EXTRA_THREAD, message.threadId)
            .putExtra(T3Push.EXTRA_REQUEST, message.requestId).putExtra(T3Push.EXTRA_ENV, message.environmentId)
            .putExtra(T3Push.EXTRA_KEY, key).putExtra(T3Push.EXTRA_MACHINE, message.machine)
        fun action(slot: Int, intent: Intent) = PendingIntent.getBroadcast(context, ID * 8 + slot, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (message.itemKind == T3Kind.APPROVAL && message.requestId != null) {
            builder.addAction(0, context.getString(R.string.t3_allow), action(0, intent(T3Push.ACTION_DECIDE).putExtra(T3Push.EXTRA_DECISION, "allow")))
            builder.addAction(0, context.getString(R.string.t3_deny), action(1, intent(T3Push.ACTION_DECIDE).putExtra(T3Push.EXTRA_DECISION, "deny")))
        }
        val minutes = T3Sync.meta(context).snoozeMinutes.firstOrNull { it > 0 } ?: T3Inbox.DEFAULT_SNOOZE.first()
        builder.addAction(0, context.getString(R.string.t3_snooze), action(3, intent(T3Push.ACTION_SNOOZE).putExtra(T3Push.EXTRA_MINUTES, minutes)))
        builder.addExtras(android.os.Bundle().apply {
            putString(ITEM_KEY, key)
            putString(ITEM_THREAD, message.threadId)
            putString(ITEM_REQUEST, message.requestId)
        })
        posted = Card(key, message.threadId, message.requestId)
        postedAny = true
        context.getSystemService(NotificationManager::class.java).notify(TAG, ID, builder.build())
    }

    fun show(context: Context, message: T3PushMessage, quiet: Boolean, noReply: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val builder = builder(context, message, quiet)
        if (!noReply) {
            val input = RemoteInput.Builder(KEY_REPLY).setLabel(context.getString(R.string.t3p_reply_hint)).build()
            val reply = PendingIntent.getBroadcast(context, ID * 8 + 7, base(context, ACTION_REPLY, message), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            builder.addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.t3p_reply_hint), reply).addRemoteInput(input).setAllowGeneratedReplies(false).build())
        }
        val id = message.messageId
        if (id != null) builder.addAction(0, context.getString(R.string.t3_mark_read),
            PendingIntent.getBroadcast(context, ID * 8 + 5, base(context, ACTION_READ, message).putExtra(EXTRA_MESSAGE, id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        val minutes = T3Sync.meta(context).snoozeMinutes.firstOrNull { it > 0 } ?: T3Inbox.DEFAULT_SNOOZE.first()
        builder.addAction(0, context.getString(R.string.t3_snooze),
            PendingIntent.getBroadcast(context, ID * 8 + 2, base(context, ACTION_SNOOZE, message).putExtra(EXTRA_MINUTES, minutes), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        posted = null
        postedAny = true
        manager.notify(TAG, ID, builder.build())
    }

    private fun base(context: Context, action: String, message: T3PushMessage) = Intent(context, T3ActionReceiver::class.java).setAction(action)
        .putExtra(T3Push.EXTRA_TITLE, message.title).putExtra(EXTRA_MESSAGE, message.messageId)
}
