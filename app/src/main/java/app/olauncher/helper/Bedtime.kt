package app.olauncher.helper

import android.app.Notification
import android.os.Build

object Bedtime {

    private const val WELLBEING = "com.google.android.apps.wellbeing"
    private val MARKS = listOf("wind", "bed")

    fun shows(pkg: String, channel: String?, ongoing: Boolean, title: String?): Boolean =
        pkg == WELLBEING && ongoing && title?.contains("paused", true) != true &&
            MARKS.any { channel?.contains(it, true) == true || title?.contains(it, true) == true }

    private const val KEPT_MS = 10_000L
    private var readAt = 0L
    private var read = false

    fun on(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (readAt == 0L || now - readAt >= KEPT_MS) {
            readAt = now
            read = look()
        }
        return read
    }

    private fun look(): Boolean = runCatching {
        SpendingListener.running?.activeNotifications.orEmpty().any {
            val channel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) it.notification.channelId else null
            shows(it.packageName, channel, it.isOngoing, it.notification.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        }
    }.getOrDefault(false)
}
