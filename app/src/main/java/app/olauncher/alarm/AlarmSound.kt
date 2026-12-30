package app.olauncher.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import java.io.File
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

internal object AlarmFiles {

    const val OWN = "file:"

    fun folder(c: Context) = File(c.applicationContext.createDeviceProtectedStorageContext().filesDir, "alarm-sounds").apply { mkdirs() }

    fun copy(c: Context, uri: Uri): String? {
        val name = "s" + System.currentTimeMillis().toString(36)
        val file = File(folder(c), name)
        return runCatching {
            c.contentResolver.openInputStream(uri)!!.use { from -> file.outputStream().use { from.copyTo(it) } }
            val player = MediaPlayer()
            try {
                player.setDataSource(file.path)
                player.prepare()
            } finally {
                player.release()
            }
            OWN + name
        }.onFailure { file.delete() }.getOrNull()
    }

    fun tidy(c: Context) {
        val used = AlarmStore.all(c).mapNotNull { it.sound?.takeIf { s -> s.startsWith(OWN) }?.removePrefix(OWN) }.toSet() +
            listOfNotNull(AlarmRunner.run(c)?.alarm?.sound?.removePrefix(OWN))
        folder(c).listFiles()?.filter { it.name !in used && System.currentTimeMillis() - it.lastModified() > DAY_MS }?.forEach { it.delete() }
    }

    fun sources(c: Context, sound: String?): List<Uri> = listOfNotNull(
        sound?.let { if (it.startsWith(OWN)) File(folder(c), it.removePrefix(OWN)).takeIf(File::exists)?.let(Uri::fromFile) else Uri.parse(it) },
        RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_ALARM), Settings.System.DEFAULT_ALARM_ALERT_URI,
        RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_RINGTONE)).distinct()

    private const val DAY_MS = 24 * 60 * 60_000L
}

internal class AlarmSound(private val c: Context) {

    private val audio = c.getSystemService(AudioManager::class.java)
    private val shape = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private var player: MediaPlayer? = null
    private var tone: AudioTrack? = null
    private var volumeBefore: Int? = null
    private var startedAt = 0L
    private var buzzing = false

    val playing get() = player != null || tone != null

    fun play(alarm: Alarm, louderMs: Long) {
        if (!playing) {
            startedAt = AlarmStore.now()
            player = AlarmFiles.sources(c, alarm.sound).firstNotNullOfOrNull(::open)
            if (player == null) tone = beeps()
        }
        hold(alarm, louderMs)
        if (alarm.vibrate && !buzzing) {
            buzzing = true
            buzz(longArrayOf(0, 600, 500), 0)
        }
    }

    private fun open(uri: Uri): MediaPlayer? {
        val p = MediaPlayer()
        return try {
            p.setAudioAttributes(shape)
            p.setDataSource(c, uri)
            p.isLooping = true
            p.setVolume(0f, 0f)
            p.setOnErrorListener { _, _, _ -> stopSound(); true }
            p.prepare()
            p.start()
            p
        } catch (e: Exception) {
            Log.w("Alarms", "Sound failed", e)
            p.release()
            null
        }
    }

    private fun beeps(): AudioTrack? = runCatching {
        val rate = 22_050
        val samples = ShortArray(rate) { i -> if ((i / (rate / 8)) % 2 == 0 && i < rate * 3 / 4) (sin(2 * PI * 880 * i / rate) * 26_000).toInt().toShort() else 0 }
        AudioTrack.Builder().setAudioAttributes(shape)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(samples.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build().apply {
                write(samples, 0, samples.size)
                setLoopPoints(0, samples.size, -1)
                play()
            }
    }.getOrNull()

    fun hold(alarm: Alarm, louderMs: Long) {
        val most = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val wanted = (most * alarm.volume / 100f).roundToInt().coerceIn(1, most)
        val now = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        if (volumeBefore == null) volumeBefore = now
        if (now != wanted) runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, wanted, 0) }
        val share = if (!alarm.louder || louderMs <= 0) 1f else ((AlarmStore.now() - startedAt).toFloat() / louderMs).coerceIn(0f, 1f)
        val loud = 0.06f + 0.94f * share * share
        runCatching { player?.setVolume(loud, loud) }
        runCatching { tone?.setVolume(loud) }
    }

    @Suppress("DEPRECATION")
    private fun buzz(pattern: LongArray, repeat: Int) {
        val v = c.getSystemService(Vibrator::class.java) ?: return
        runCatching { v.vibrate(VibrationEffect.createWaveform(pattern, repeat), shape) }
    }

    fun buzzOnce() = buzz(longArrayOf(0, 500, 250, 500), -1)

    fun ask() {
        buzz(longArrayOf(0, 300, 200, 300, 200, 300), -1)
        runCatching {
            val ping = RingtoneManager.getRingtone(c, Settings.System.DEFAULT_NOTIFICATION_URI) ?: return
            ping.audioAttributes = shape
            ping.play()
        }
    }

    private fun stopSound() {
        player?.let { p -> runCatching { p.stop() }; p.release() }
        player = null
        tone?.let { t -> runCatching { t.stop() }; t.release() }
        tone = null
    }

    fun stop() {
        stopSound()
        if (buzzing) c.getSystemService(Vibrator::class.java)?.cancel()
        buzzing = false
        volumeBefore?.let { runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, it, 0) } }
        volumeBefore = null
    }
}
