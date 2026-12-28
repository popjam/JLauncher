package app.olauncher.t3

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.PowerManager
import java.io.File
import java.util.concurrent.Executors

data class SoundRoom(val ringerOn: Boolean, val mayDisturb: Boolean, val calling: Boolean, val volume: Int)

object SoundRules {

    const val NEW_MESSAGE = "new-message"
    const val REPEAT_MS = 2 * 60_000L

    fun canPlay(room: SoundRoom) = room.ringerOn && room.mayDisturb && !room.calling && room.volume > 0

    fun soundOf(sounds: Map<String, String>, mood: String?): String? = sounds[mood] ?: sounds[T3Moods.NORMAL]

    fun repeats(last: Pair<String, Long>?, key: String, now: Long) = last != null && last.first == key && now - last.second in 0 until REPEAT_MS
}

object AvatarSounds {

    private const val DIR = "t3-avatar-sounds"
    private const val MOST_BYTES = 1024 * 1024
    private const val RETRY_MS = 10 * 60_000L
    private val ID = Regex("^[0-9a-f]{64}$")

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val worker = Executors.newSingleThreadExecutor()
    private val failed = HashMap<String, Long>()
    private var player: MediaPlayer? = null

    private fun dir(context: Context) = File(context.applicationContext.filesDir, DIR)

    private fun file(context: Context, id: String) = File(dir(context), "$id.wav")

    fun kept(context: Context, id: String): File? = file(context, id).takeIf { it.isFile }

    fun sync(context: Context, avatars: List<Avatar>) {
        val wanted = avatars.flatMap { it.sounds.values }.filter { ID.matches(it) }.toSet()
        dir(context).listFiles()?.filter { it.name.removeSuffix(".wav") !in wanted }?.forEach { it.delete() }
        for (id in wanted) {
            val now = System.currentTimeMillis()
            if (file(context, id).isFile || failed[id]?.let { now - it in 0 until RETRY_MS } == true) continue
            if (runCatching { fetch(context, id) }.isSuccess) failed.remove(id) else failed[id] = now
        }
        failed.keys.retainAll(wanted)
    }

    private fun fetch(context: Context, id: String) {
        val bytes = T3Backup.call(context) { api, _ -> api.avatarSound(id) }.bytes
        check(bytes.size in 1..MOST_BYTES)
        check(java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == id)
        dir(context).mkdirs()
        val part = File(dir(context), "$id.part")
        part.writeBytes(bytes)
        check(part.renameTo(file(context, id)))
    }

    fun find(context: Context, avatar: Avatar?, mood: String?): File? =
        avatar?.let { SoundRules.soundOf(it.sounds, mood) }?.let { file(context, it) }?.takeIf { it.isFile }

    fun canPlay(context: Context): Boolean {
        val audio = context.getSystemService(AudioManager::class.java)
        return SoundRules.canPlay(SoundRoom(
            ringerOn = audio.ringerMode == AudioManager.RINGER_MODE_NORMAL,
            mayDisturb = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL,
            calling = audio.mode != AudioManager.MODE_NORMAL,
            volume = audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION),
        ))
    }

    fun playSoon(context: Context, file: File) {
        val app = context.applicationContext
        worker.execute { if (canPlay(app)) play(app, file) }
    }

    @Synchronized
    fun play(context: Context, file: File): Boolean {
        stop()
        val next = MediaPlayer()
        return try {
            next.setWakeMode(context.applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            next.setAudioAttributes(attributes)
            next.setDataSource(file.path)
            next.setOnCompletionListener { ended(it) }
            next.setOnErrorListener { it, _, _ -> ended(it); true }
            next.prepare()
            next.start()
            player = next
            true
        } catch (_: Exception) {
            next.release()
            false
        }
    }

    @Synchronized
    private fun ended(which: MediaPlayer) {
        if (player !== which) return
        player = null
        which.release()
    }

    @Synchronized
    private fun stop() {
        player?.release()
        player = null
    }
}
