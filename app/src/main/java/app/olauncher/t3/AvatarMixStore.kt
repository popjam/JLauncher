package app.olauncher.t3

import android.content.Context
import app.olauncher.ui.AvatarNow
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

object AvatarMixStore {

    private const val FILE = "t3-avatar-mix.json"
    private const val MINUTES = "assistant.bubblePictureMinutes"
    private const val MINUTES_USUAL = 10

    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var kept: AvatarMixes? = null

    fun addListener(l: () -> Unit) { listeners += l }

    fun removeListener(l: () -> Unit) { listeners -= l }

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE)

    fun mixes(context: Context): AvatarMixes = kept ?: AvatarMixes.parse(runCatching { file(context).readText() }.getOrNull()).also { kept = it }

    private fun save(context: Context, next: AvatarMixes) {
        if (next == kept) return
        kept = next
        runCatching {
            val file = file(context)
            val temp = File(file.path + ".tmp")
            temp.writeText(next.json().toString())
            temp.renameTo(file)
        }
    }

    fun shown(context: Context, line: BubbleLine) {
        val picture = line.picture ?: return
        save(context, mixes(context).copy(shown = PictureShown(line.avatar, line.text, picture)))
    }

    fun turn(context: Context): Boolean {
        val all = mixes(context)
        if (all.shown == null || all.shown.avatar != AvatarNow.name(context)) return false
        val minutes = T3ServerSettingsRules.intValue(T3Settings.shown(context), MINUTES, MINUTES_USUAL)
        save(context, all.turned(AvatarNow.moods(context), minutes, System.currentTimeMillis()))
        listeners.forEach { it() }
        return true
    }

    fun off(context: Context) {
        if (mixes(context).on == null) return
        save(context, mixes(context).copy(on = null))
        listeners.forEach { it() }
    }

    fun now(context: Context, moods: () -> Set<String>): AvatarMix? {
        val all = mixes(context)
        val on = all.on ?: return null
        val next = on.next(moods(), AvatarNow.name(context), System.currentTimeMillis())
        if (next != on) save(context, all.copy(on = next))
        return next
    }

    fun endsAt(context: Context): Long? = mixes(context).on?.until
}
