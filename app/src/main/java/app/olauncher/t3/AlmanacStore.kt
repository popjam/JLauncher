package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

object AlmanacStore {

    const val HOME = "home"
    const val IN_ALMANAC = "almanac"
    const val OFF = "off"
    const val WIFI = "wifi"
    const val ANY = "any"

    private const val PREFS = "almanac"
    private const val DIR = "almanac"
    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()

    @Volatile private var kept: AlmanacIndex? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun dir(context: Context) = File(context.applicationContext.noBackupFilesDir, DIR)
    private fun soundDir(context: Context) = File(dir(context), "sounds")
    private fun file(context: Context, number: Int) = File(dir(context), "$number.json.gz")

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    private fun changed() = main.post { listeners.toList().forEach { it() } }

    fun columns(context: Context): Int = prefs(context).getInt("columns", 3).coerceIn(AlmanacRules.COLUMNS_MIN, AlmanacRules.COLUMNS_MAX)
    fun setColumns(context: Context, value: Int) = prefs(context).edit().putInt("columns", value).apply()

    fun newestFirst(context: Context): Boolean = prefs(context).getBoolean("newestFirst", false)
    fun setNewestFirst(context: Context, on: Boolean) = prefs(context).edit().putBoolean("newestFirst", on).apply()

    fun moment(context: Context): String = prefs(context).getString("moment", HOME) ?: HOME
    fun setMoment(context: Context, value: String) = prefs(context).edit().putString("moment", value).apply()

    fun download(context: Context): String = prefs(context).getString("download", WIFI) ?: WIFI
    fun setDownload(context: Context, value: String) = prefs(context).edit().putString("download", value).apply()

    fun count(context: Context): Int = prefs(context).getInt("count", 0)
    fun asked(context: Context): String? = prefs(context).getString("asked", null)
    fun setAsked(context: Context, mark: String) = prefs(context).edit().putString("asked", mark).apply()
    fun unfinished(context: Context): Boolean = prefs(context).getBoolean("unfinished", false)

    fun due(context: Context): Boolean = prefs(context).let { p ->
        AlmanacRules.announces(p.getInt("newest", 0), if (p.contains("seen")) p.getInt("seen", 0) else null)
    }

    fun newest(context: Context): Int = prefs(context).getInt("newest", 0)
    fun announced(context: Context) = prefs(context).edit().putInt("seen", newest(context)).apply()

    fun back(context: Context): AlmanacBack? = prefs(context).let { p ->
        AlmanacBack(p.getInt("back", 0), p.getLong("backUntil", 0L)).takeIf { it.number > 0 && it.holds(System.currentTimeMillis()) }
    }

    fun keepBack(context: Context, back: AlmanacBack?) {
        val had = back(context)
        prefs(context).edit().putInt("back", back?.number ?: 0).putLong("backUntil", back?.until ?: 0L).apply()
        if (had != back) changed()
    }

    val loaded: AlmanacIndex? get() = kept

    @Synchronized
    fun index(context: Context): AlmanacIndex = kept
        ?: (AlmanacIndex.parse(runCatching { File(dir(context), "index.json").takeIf { it.isFile }?.readText() }.getOrNull()) ?: AlmanacIndex()).also { kept = it }

    @Synchronized
    fun keep(context: Context, index: AlmanacIndex) {
        write(File(dir(context), "index.json")) { it.writeText(index.json().toString()) }
        kept = index
        val newest = index.newestDrawn
        prefs(context).edit().apply {
            putInt("count", index.characters.size)
            putInt("newest", newest)
            putBoolean("unfinished", index.toDraw().isNotEmpty() || index.toHear().isNotEmpty())
            if (!prefs(context).contains("seen") && newest > 0 && index.toDraw().isEmpty()) putInt("seen", newest)
        }.apply()
        changed()
    }

    private fun write(to: File, how: (File) -> Unit) {
        to.parentFile?.mkdirs()
        val part = File(to.path + ".part")
        how(part)
        check(part.renameTo(to))
    }

    fun character(context: Context, number: Int): AlmanacCharacter? = AlmanacCharacter.parse(runCatching {
        file(context, number).takeIf { it.isFile }?.let { f -> GZIPInputStream(f.inputStream()).use { String(it.readBytes(), Charsets.UTF_8) } }
    }.getOrNull())

    fun keepCharacter(context: Context, body: String): AlmanacCharacter? {
        val next = AlmanacCharacter.parse(body) ?: return null
        val before = character(context, next.number)
        write(file(context, next.number)) { f -> GZIPOutputStream(f.outputStream()).use { it.write(body.toByteArray(Charsets.UTF_8)) } }
        val still = next.sounds.values.map { it.id }.toSet()
        before?.sounds?.values?.map { it.id }?.filter { it !in still }?.forEach { id -> soundFiles(context, id).forEach { it.delete() } }
        return next
    }

    private fun soundFiles(context: Context, id: String) = listOf(File(soundDir(context), "$id.m4a"), File(soundDir(context), "$id.wav"))

    fun sound(context: Context, id: String): File? = soundFiles(context, id).firstOrNull { it.isFile }

    fun keepSound(context: Context, id: String, wav: ByteArray): File {
        val (small, plain) = soundFiles(context, id)
        val pressed = runCatching { write(small) { check(SoundPress.press(wav, it)) } }.isSuccess
        if (pressed) return small
        File(small.path + ".part").delete()
        write(plain) { it.writeBytes(wav) }
        return plain
    }

    fun bytes(context: Context): Long = dir(context).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    @Synchronized
    fun clear(context: Context) {
        dir(context).deleteRecursively()
        kept = null
        prefs(context).edit().remove("count").remove("asked").remove("newest").remove("unfinished").remove("seen").remove("back").remove("backUntil").apply()
        changed()
    }
}
