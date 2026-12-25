package app.olauncher.helper

import android.content.Context
import java.io.File

object Walks {

    private const val MINUTE = 60_000L
    private const val KEEP_MS = 35L * 24 * 3600_000
    private const val TRIM_BYTES = 1_500_000L
    private var last = -1L

    private fun file(context: Context) = File(context.noBackupFilesDir, "step_minutes")

    fun counted(context: Context, at: Long, total: Long) = counted(file(context), at, total)

    @Synchronized
    internal fun counted(file: File, at: Long, total: Long) {
        val minute = at / MINUTE
        if (minute == last) return
        last = minute
        file.appendText("$at $total\n")
        if (file.length() > TRIM_BYTES) trim(file, at - KEEP_MS)
    }

    private fun trim(file: File, cutoff: Long) {
        val kept = file.readLines().filter { (it.substringBefore(' ').toLongOrNull() ?: 0L) >= cutoff }
        file.writeText(kept.joinToString("") { "$it\n" })
    }

    fun samples(context: Context, from: Long, until: Long): List<Pair<Long, Long>> = samples(file(context), from, until)

    @Synchronized
    internal fun samples(file: File, from: Long, until: Long): List<Pair<Long, Long>> = runCatching {
        file.takeIf { it.exists() }?.useLines { lines ->
            lines.mapNotNull { line ->
                val at = line.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
                val total = line.substringAfter(' ').toLongOrNull() ?: return@mapNotNull null
                (at to total).takeIf { at in from until until }
            }.toList()
        }
    }.getOrNull().orEmpty()
}
