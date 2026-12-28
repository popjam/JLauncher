package app.olauncher.scene

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract

object SceneCalendar {

    private const val AHEAD_MS = 12 * 60 * 60_000L
    private const val FRESH_MS = 10 * 60_000L
    private var readAt = 0L
    private var reading = false

    var starts: List<Long> = emptyList()
        private set

    fun look(context: Context, now: Long, onRead: () -> Unit) {
        if (reading || now - readAt in 0 until FRESH_MS) return
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return
        reading = true
        val app = context.applicationContext
        SceneStore.reader.execute {
            val found = runCatching { read(app, now) }.getOrDefault(emptyList())
            Handler(Looper.getMainLooper()).post {
                reading = false
                readAt = now
                if (found == starts) return@post
                starts = found
                onRead()
            }
        }
    }

    fun forget() {
        readAt = 0L
    }

    private fun read(context: Context, now: Long): List<Long> {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now)
            ContentUris.appendId(it, now + AHEAD_MS)
        }.build()
        val columns = arrayOf(CalendarContract.Instances.BEGIN)
        val rule = "${CalendarContract.Instances.ALL_DAY} = 0 AND ${CalendarContract.Instances.VISIBLE} = 1" +
            " AND ${CalendarContract.Instances.AVAILABILITY} IS NOT ${CalendarContract.Instances.AVAILABILITY_FREE}" +
            " AND ${CalendarContract.Instances.STATUS} IS NOT ${CalendarContract.Instances.STATUS_CANCELED}" +
            " AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} IS NOT ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
        return context.contentResolver.query(uri, columns, rule, null, CalendarContract.Instances.BEGIN)?.use { c ->
            generateSequence { if (c.moveToNext()) c.getLong(0) else null }.filter { it >= now }.toList()
        }.orEmpty()
    }
}
