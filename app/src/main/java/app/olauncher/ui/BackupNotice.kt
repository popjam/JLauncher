package app.olauncher.ui

import android.os.SystemClock
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.BackupManager
import app.olauncher.data.MoodStore
import java.text.DateFormat

internal object BackupNotice {

    private const val LOOK_EVERY_MS = 60 * 60 * 1000L
    private var lookedAt = 0L

    fun showIfStopped(from: Fragment) {
        val app = from.context?.applicationContext ?: return
        val now = SystemClock.elapsedRealtime()
        if (lookedAt != 0L && now - lookedAt < LOOK_EVERY_MS || BackupManager.stopTold(app)) return
        lookedAt = now
        Thread {
            val stopped = runCatching { BackupManager.hasStopped(app) }.getOrDefault(false)
            if (stopped) from.view?.post { show(from) }
        }.start()
    }

    private fun show(from: Fragment) {
        if (!from.isResumed || Sheet.anyShown()) {
            lookedAt = 0L
            return
        }
        val context = from.requireContext()
        val saved = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(BackupManager.lastSaved(context))
        val lines = listOfNotNull(
            context.getString(R.string.backup_stopped_since, saved),
            if (MoodStore(context).isUnreadable()) context.getString(R.string.backup_stopped_unreadable) else null,
        )
        BackupManager.setStopTold(context)
        Sheet(context).setMascot(Mascot.WARNING).setTitle(R.string.backup_stopped)
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton(R.string.backup_folder) { _, _ -> if (from.isAdded) Nav.open(from, Routes.settings(from, SettingsFragment.BACKUP)) }
            .setNegativeButton(R.string.close, null)
            .show()
    }
}
