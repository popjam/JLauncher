package app.olauncher.tama

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The buzzer, as the desktop plays it (`prototype/game_audio.py`): each sound the core starts is rendered
 * from the core's notes the first time it plays, as a square wave through a small piezo disc's resonance,
 * and kept as a static [AudioTrack]. The core decides what plays; this only follows its sound player.
 * Nothing here changes the game.
 */
class TamaBuzzer {

    companion object {
        const val RATE = 44100
        private const val RESONANCE_HZ = 4000.0 // a typical 12 mm piezo disc's resonance
        private const val RESONANCE_Q = 1.4     // how sharp its peak is
        private const val DRY = 0.35            // plain square wave kept alongside the resonant part
        private const val EDGE_SECONDS = 0.002  // each note's quick rise and fall (no clicks)
        private const val RING_SECONDS = 0.02   // room after the last note for the ring to die away
        private const val CONTROL_SECONDS = 0.001 // an effect's pitch is worked out this often
        private const val VOLUME = 0.4          // simulator.json audio.volume_percent
        private const val EFFECT_NONE = 0
        private const val CACHED = 8            // sounds kept ready to play

        /** Signed 16-bit mono samples for [sound], as render_notes(normalize=True) makes them */
        fun render(sound: Int): ShortArray {
            val raw = ArrayList<Double>()
            val edge = (RATE * EDGE_SECONDS).toInt()
            val control = maxOf(1, (RATE * CONTROL_SECONDS).toInt())
            for (i in 0 until TamaNative.noteCount(sound)) {
                val hz = TamaNative.noteHz(sound, i)
                val ms = TamaNative.noteMs(sound, i)
                val n = (RATE * (ms / 1000.0)).toInt()
                if (hz == 0) {
                    repeat(n) { raw.add(0.0) }
                    continue
                }
                fun envelope(k: Int) = if (edge > 0) minOf(1.0, k.toDouble() / edge, (n - k).toDouble() / edge) else 1.0
                if (TamaNative.noteEffect(sound, i) == EFFECT_NONE) {
                    for (k in 0 until n) raw.add(envelope(k) * if ((k.toDouble() * hz / RATE) % 1 < 0.5) 1.0 else -1.0)
                    continue
                }
                // An effect: the pitch moves, so the wave keeps its place (phase) as the frequency changes
                val steps = (n + control - 1) / control
                val times = DoubleArray(steps) { it * control * 1000.0 / RATE }
                val freqs = IntArray(steps)
                TamaNative.noteFrequencies(sound, i, times, freqs)
                var phase = 0.0
                for (k in 0 until n) {
                    val f = freqs[k / control]
                    if (f == 0) {
                        raw.add(0.0)
                        continue
                    }
                    phase += f.toDouble() / RATE
                    raw.add(envelope(k) * if (phase % 1 < 0.5) 1.0 else -1.0)
                }
            }
            repeat((RATE * RING_SECONDS).toInt()) { raw.add(0.0) }
            val shaped = piezo(raw)
            val peak = shaped.maxOfOrNull { abs(it) }?.takeIf { it > 0 } ?: 1.0
            return ShortArray(shaped.size) { (32767 * VOLUME * shaped[it] / peak).toInt().coerceIn(-32767, 32767).toShort() }
        }

        /** A square wave through a piezo-like resonance (a band-pass at RESONANCE_HZ, plus some dry signal) */
        private fun piezo(samples: List<Double>): DoubleArray {
            val w = 2 * PI * RESONANCE_HZ / RATE
            val alpha = sin(w) / (2 * RESONANCE_Q)
            val cw = cos(w)
            val b0 = alpha
            val b2 = -alpha
            val a0 = 1 + alpha
            val a1 = -2 * cw
            val a2 = 1 - alpha
            var x1 = 0.0
            var x2 = 0.0
            var y1 = 0.0
            var y2 = 0.0
            return DoubleArray(samples.size) { i ->
                val x = samples[i]
                val y = (b0 * x + b2 * x2 - a1 * y1 - a2 * y2) / a0
                x2 = x1; x1 = x
                y2 = y1; y1 = y
                DRY * x + (1 - DRY) * y * 2
            }
        }
    }

    private var serial: Int? = null
    private var playing: AudioTrack? = null
    private val tracks = object : LinkedHashMap<Int, AudioTrack>(CACHED, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, AudioTrack>): Boolean {
            if (size <= CACHED) return false
            if (eldest.value !== playing) eldest.value.release()
            return true
        }
    }

    private fun track(sound: Int): AudioTrack? = tracks[sound] ?: runCatching {
        val samples = render(sound)
        if (samples.isEmpty()) return null
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build().also {
                it.write(samples, 0, samples.size)
                tracks[sound] = it
            }
    }.getOrNull()

    /**
     * Each frame, after the core's step: plays a sound the core has just started (not one already going when
     * the page opened); stops at once when the core cuts it short, sound is off, or [active] is false.
     */
    fun update(active: Boolean) {
        val now = TamaNative.soundSerial()
        if (serial == null) serial = now
        val started = now != serial
        serial = now
        if (!active || !TamaNative.soundOn()) return stop()
        val sound = TamaNative.soundStarted()
        if (started && sound != 0) {
            stop()
            val track = track(sound) ?: return
            runCatching {
                track.reloadStaticData()
                track.play()
                playing = track
            }
        } else if (!started && TamaNative.soundPlaying() == 0 && playing != null) {
            stop()
        }
    }

    fun stop() {
        val track = playing ?: return
        playing = null
        runCatching {
            track.pause()
            track.stop()
        }
    }

    /** Lets go of every track (the page stopped); sounds are rendered again when next needed */
    fun release() {
        stop()
        tracks.values.forEach { runCatching { it.release() } }
        tracks.clear()
        serial = null
    }
}
