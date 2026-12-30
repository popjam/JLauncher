package app.olauncher.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import app.olauncher.R
import app.olauncher.helper.Formats

internal object AlarmNotices {

    const val ID = 7301
    private const val MISSED_ID = 7302
    private const val RINGS = "alarm_rings"
    private const val QUIET = "alarm_quiet"

    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)

    private fun channels(c: Context) {
        manager(c).createNotificationChannel(NotificationChannel(RINGS, c.getString(R.string.alarms), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        manager(c).createNotificationChannel(NotificationChannel(QUIET, c.getString(R.string.alarm_channel_quiet), NotificationManager.IMPORTANCE_LOW))
    }

    fun wall(elapsed: Long) = System.currentTimeMillis() + elapsed - AlarmStore.now()

    fun title(c: Context, alarm: Alarm): String = alarm.name.ifEmpty { c.getString(R.string.alarm) }

    fun words(c: Context, run: AlarmRun): String = when (run.phase) {
        AlarmRun.Phase.RINGING -> c.getString(R.string.alarm_ringing)
        AlarmRun.Phase.SNOOZED -> c.getString(R.string.alarm_snoozed_until, Formats.time(c, wall(run.until)))
        AlarmRun.Phase.WAITING -> c.getString(R.string.alarm_check_at, Formats.time(c, wall(run.until)))
        AlarmRun.Phase.ASKING -> c.getString(R.string.alarm_are_you_up)
        AlarmRun.Phase.WALKING -> c.getString(R.string.alarm_walk_by, run.rules.checkSteps, Formats.time(c, wall(run.until)))
        AlarmRun.Phase.WATCHING -> c.getString(R.string.alarm_watching_until, Formats.time(c, wall(run.until)))
        else -> ""
    }

    fun ongoing(c: Context, run: AlarmRun?, loud: Boolean): Notification {
        channels(c)
        val open = PendingIntent.getActivity(c, 1, AlarmActivity.intent(c), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(c, if (loud) RINGS else QUIET)
            .setSmallIcon(R.drawable.ic_hold_bell)
            .setContentTitle(run?.let { title(c, it.alarm) } ?: c.getString(R.string.alarm))
            .setContentText(run?.let { words(c, it) })
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(if (loud) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .apply { if (loud) setFullScreenIntent(open, true) }
            .build()
    }

    fun missed(c: Context, alarm: Alarm, at: Long) {
        channels(c)
        manager(c).notify(alarm.id, MISSED_ID, NotificationCompat.Builder(c, QUIET)
            .setSmallIcon(R.drawable.ic_hold_bell)
            .setContentTitle(c.getString(R.string.alarm_missed))
            .setContentText(listOf(title(c, alarm).takeIf { alarm.name.isNotEmpty() }, Formats.time(c, Formats.minutesOfDay(alarm.minute))).filterNotNull().joinToString(" · "))
            .setWhen(at)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(c, 0, AlarmActivity.list(c), PendingIntent.FLAG_IMMUTABLE))
            .build())
    }
}
