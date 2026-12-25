package app.olauncher.helper

import android.view.accessibility.AccessibilityEvent

object PowerRules {

    const val CHECK_MS = 15_000L
    const val PULL_MS = 60_000L

    val SCREEN_OFF_SECONDS = listOf(15, 60, 300)
    val MUSIC_BACKUP_MINUTES = listOf(0, 15, 60)
    val NEWS_MINUTES = listOf(1, 5, 15)

    const val ALL_EVENTS = AccessibilityEvent.TYPE_VIEW_CLICKED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED

    fun eventTypes(fewer: Boolean, mayBlock: Boolean, watchedOnScreen: Boolean): Int = when {
        !fewer || mayBlock -> ALL_EVENTS
        watchedOnScreen -> ALL_EVENTS or AccessibilityEvent.TYPE_WINDOWS_CHANGED
        else -> (ALL_EVENTS and AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED.inv()) or AccessibilityEvent.TYPE_WINDOWS_CHANGED
    }

    fun nextCheckMs(screenOffSeconds: Int, screenOn: Boolean, mayBlock: Boolean, sound: Boolean): Long =
        if (screenOn || mayBlock || sound) CHECK_MS else maxOf(CHECK_MS, screenOffSeconds * 1_000L)

    fun pullEveryMs(minutes: Int, mayBlock: Boolean): Long = if (mayBlock) PULL_MS else maxOf(PULL_MS, minutes * 60_000L)

    fun musicBackupInMs(everyMinutes: Int, lastBackup: Long, now: Long): Long =
        (lastBackup + everyMinutes * 60_000L - now).coerceIn(0L, everyMinutes * 60_000L)
}
