package app.olauncher.tama

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The buzzer, as the desktop plays it (`prototype/game_audio.py`): each sound is rendered from the core's
 * notes as a square wave through a small piezo disc's resonance ([prepare] renders them all off the main
 * thread) and played from a static [AudioTrack]. One sound at a time: a new one replaces the one playing,
 * as on the device. Each sound has two tracks used in turn, so starting it again while it plays never
 * rewinds the track that is sounding. The core decides what plays; this only follows its sound player.
 * Nothing here changes the game.
 *
 * Call [update] after every [TamaNative.buttons] and [TamaNative.step], so each start is heard at the moment
 * it happens (two presses in one frame each start their sound).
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
        private const val CACHED = 8            // sounds whose tracks are kept ready to play
        private const val VOICES = 2            // tracks per sound, used in turn
        const val RING_FRAMES = (RATE * RING_SECONDS).toInt()

        /** Every sound's samples, by id, rendered once per process */
        private val rendered = ConcurrentHashMap<Int, ShortArray>()
        private val preparing = AtomicBoolean(false)

        /** Renders every sound on a background thread (once per process), so none is rendered as it starts */
        fun prepare() {
            if (!preparing.compareAndSet(false, true)) return
            Thread({
                runCatching { for (sound in 1 until TamaNative.soundCount()) samples(sound) }
            }, "tama-sounds").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }.start()
        }

        /** [sound]'s samples: rendered already, or now */
        fun samples(sound: Int): ShortArray = rendered[sound] ?: render(sound).also { rendered[sound] = it }

        /** How often each sound has changed (the Editor's overrides), so a buzzer's kept tracks are made again */
        private val changes = ConcurrentHashMap<Int, Int>()

        /** [sound]'s notes changed (an Editor edit or revert): it is rendered again the next time it plays */
        fun forget(sound: Int) {
            changes.merge(sound, 1, Int::plus)
            rendered.remove(sound)
        }

        /**
         * Where a sound [frames] long, started [sinceStartMs] ago, stops when the core says it's over: as far as
         * the core got, plus the ring. The track is behind the core by its output latency, so stopping at once
         * would cut the end off (a short beep would hardly sound); a sound that ran its course plays out whole.
         */
        fun stopFrame(sinceStartMs: Long, frames: Int): Int =
            (sinceStartMs * RATE / 1000 + RING_FRAMES).coerceIn(0L, frames.toLong()).toInt()

        /** A growing list of samples without boxing */
        private class Samples {
            var values = DoubleArray(4096)
            var size = 0
            fun add(v: Double) {
                if (size == values.size) values = values.copyOf(size * 2)
                values[size++] = v
            }
        }

        /** Signed 16-bit mono samples for [sound], as render_notes(normalize=True) makes them */
        fun render(sound: Int): ShortArray {
            val raw = Samples()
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
        private fun piezo(samples: Samples): DoubleArray {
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
                val x = samples.values[i]
                val y = (b0 * x + b2 * x2 - a1 * y1 - a2 * y2) / a0
                x2 = x1; x1 = x
                y2 = y1; y1 = y
                DRY * x + (1 - DRY) * y * 2
            }
        }
    }

    private var serial: Int? = null
    private var playing: AudioTrack? = null
    private var playingFrames = 0
    private var startedAt = 0L
    /** The frame the playing track stops at (-1: not known yet, the core's sound is still going) */
    private var stopAt = -1

    /** Each cached sound's tracks (made as needed) and which plays next; least recently used first */
    private class Voices(val tracks: Array<AudioTrack?>, val frames: Int, var next: Int = 0, val change: Int = 0)
    private val voices = object : LinkedHashMap<Int, Voices>(CACHED, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Voices>): Boolean {
            if (size <= CACHED) return false
            eldest.value.tracks.forEach { t -> if (t != null && t !== playing) runCatching { t.release() } }
            return true
        }
    }

    private fun makeTrack(samples: ShortArray): AudioTrack? = runCatching {
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build().also { it.write(samples, 0, samples.size) }
    }.getOrNull()

    /** The next of [sound]'s tracks to play, made if needed */
    private fun nextTrack(sound: Int): Pair<AudioTrack, Int>? {
        val change = changes[sound] ?: 0
        voices[sound]?.takeIf { it.change != change }?.let { old ->
            old.tracks.forEach { t -> if (t != null && t !== playing) runCatching { t.release() } }
            voices.remove(sound)
        }
        val v = voices[sound] ?: run {
            val samples = samples(sound)
            if (samples.isEmpty()) return null
            Voices(arrayOfNulls(VOICES), samples.size, change = change).also { voices[sound] = it }
        }
        val i = v.next
        v.next = (i + 1) % VOICES
        val track = v.tracks[i] ?: makeTrack(samples(sound))?.also { v.tracks[i] = it } ?: return null
        return track to v.frames
    }

    /**
     * After every core call that can start a sound: plays a sound the core has just started (not one
     * already going when the page opened), replacing the one playing; when the core's sound is over, lets
     * the track play as far as the core got; stops at once when sound is off or [active] is false.
     */
    fun update(active: Boolean) {
        val now = TamaNative.soundSerial()
        if (serial == null) serial = now
        val started = now != serial
        serial = now
        if (!active || !TamaNative.soundOn()) return stop()
        val sound = TamaNative.soundStarted()
        if (started && sound != 0) return start(sound)
        val track = playing ?: return
        if (stopAt < 0 && TamaNative.soundPlaying() == 0) stopAt = stopFrame(SystemClock.uptimeMillis() - startedAt, playingFrames)
        if (stopAt >= 0 && runCatching { track.playbackHeadPosition }.getOrDefault(Int.MAX_VALUE) >= stopAt) stop()
    }

    private fun start(sound: Int) {
        val (track, frames) = nextTrack(sound) ?: return stop()
        if (playing !== track) stop()
        val ok = runCatching {
            // From the start again without stop() + reloadStaticData(), which can glitch on a busy track
            track.pause()
            if (track.setPlaybackHeadPosition(0) != AudioTrack.SUCCESS) {
                track.stop()
                track.reloadStaticData()
            }
            track.play()
        }.isSuccess
        if (!ok) return
        playing = track
        playingFrames = frames
        startedAt = SystemClock.uptimeMillis()
        stopAt = -1
    }

    fun stop() {
        val track = playing ?: return
        playing = null
        stopAt = -1
        runCatching { track.pause() }
    }

    /** Lets go of every track (the page stopped); the rendered sounds are kept */
    fun release() {
        stop()
        voices.values.forEach { v -> v.tracks.forEach { t -> runCatching { t?.release() } } }
        voices.clear()
        serial = null
    }
}
