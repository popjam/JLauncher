package app.olauncher.tama

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The buzzer, as the desktop plays it (`prototype/game_audio.py`): each sound is rendered from the core's
 * notes as a square wave through a small piezo disc's resonance and played whole. One sound at a time: a new
 * one replaces the one playing, as on the device. The core decides what plays; this only follows its sound
 * player. Nothing here changes the game.
 *
 * One player for the whole app (Play, Tools and its pages, the Editor), not one per page: a single streaming
 * [AudioTrack] big enough for the longest sound, worked only on its own audio thread. Starting a sound
 * flushes whatever is queued, writes the new sound in whole and lets the track play it out, so a short pop is
 * never cut by the main thread or by a busy frame, and there is no per-sound track to create (or run out of)
 * at the moment a button is pressed. [prepare] renders all the sounds and makes the track ahead of time; the
 * track is let go once no Tama page has run for a while.
 *
 * Call [update] after every [TamaNative.buttons] and [TamaNative.step], so each start is heard at the moment
 * it happens (two presses in one frame each start their sound).
 */
object TamaBuzzer {

    const val RATE = 44100
    private const val RESONANCE_HZ = 4000.0 // a typical 12 mm piezo disc's resonance
    private const val RESONANCE_Q = 1.4     // how sharp its peak is
    private const val DRY = 0.35            // plain square wave kept alongside the resonant part
    private const val EDGE_SECONDS = 0.002  // each note's quick rise and fall (no clicks)
    private const val RING_SECONDS = 0.02   // room after the last note for the ring to die away
    private const val CONTROL_SECONDS = 0.001 // an effect's pitch is worked out this often
    private const val VOLUME = 0.4          // simulator.json audio.volume_percent
    private const val EFFECT_NONE = 0
    private const val RELEASE_AFTER_MS = 60_000L // the track is let go this long after the last Tama page stops
    private const val MIN_TRACK_FRAMES = RATE * 3 // the track holds at least this (the longest sound is ~2.1 s)
    const val RING_FRAMES = (RATE * RING_SECONDS).toInt()

    /** Every sound's samples, by id, rendered once per process */
    private val rendered = ConcurrentHashMap<Int, ShortArray>()
    private val preparing = AtomicBoolean(false)

    /** Renders every sound on a background thread, then makes the track (once per process) */
    fun prepare() {
        if (!preparing.compareAndSet(false, true)) return
        Thread({
            runCatching { for (sound in 1 until TamaNative.soundCount()) samples(sound) }
            audio.post { track(0) }
        }, "tama-sounds").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }.start()
    }

    /** [sound]'s samples: rendered already, or now */
    fun samples(sound: Int): ShortArray = rendered[sound] ?: render(sound).also { rendered[sound] = it }

    /** [sound]'s notes changed (an Editor edit or revert): it is rendered again the next time it plays */
    fun forget(sound: Int) {
        rendered.remove(sound)
    }

    /**
     * Where a sound [frames] long, started [sinceStartMs] ago, stops when the core says it's over: as far as
     * the core got, plus the ring. The track is behind the core by its output latency, so stopping at once
     * would cut the end off (a short beep would hardly sound); a sound that ran its course plays out whole.
     */
    fun stopFrame(sinceStartMs: Long, frames: Int): Int =
        (sinceStartMs * RATE / 1000 + RING_FRAMES).coerceIn(0L, frames.toLong()).toInt()

    // ---- Following the core (main thread) ------------------------------------------------------------

    private var serial: Int? = null
    private var following = 0 // the sound the core started and the track is playing (0: none)
    private var sounding = false // a sound may be playing (the core's or a preview)
    private var startedAt = 0L
    private var cutSent = false
    /** Which start is current: a start, cut or silence from before a newer one is dropped */
    @Volatile private var token = 0

    /**
     * After every core call that can start a sound: plays a sound the core has just started (not one
     * already going when the page opened), replacing the one playing; when the core stops its sound early
     * (a held note let go), the track stops as far as the core got; stops at once when sound is off or
     * [active] is false.
     */
    fun update(active: Boolean) {
        val now = TamaNative.soundSerial()
        if (serial == null) serial = now
        val started = now != serial
        serial = now
        if (!active || !TamaNative.soundOn()) return stop()
        val sound = TamaNative.soundStarted()
        if (started && sound != 0) {
            following = sound
            startedAt = SystemClock.uptimeMillis()
            cutSent = false
            return begin(sound)
        }
        if (following == 0 || cutSent || TamaNative.soundPlaying() != 0) return
        cutSent = true
        val since = SystemClock.uptimeMillis() - startedAt
        val t = token
        audio.post { cut(t, since) }
    }

    /** Plays [sound] whole now, replacing the one playing: a preview, outside the game (the Editor's sounds) */
    fun preview(sound: Int) {
        prepare()
        following = 0
        begin(sound)
    }

    private fun begin(sound: Int) {
        sounding = true
        val t = ++token
        audio.post { start(t, sound) }
    }

    /** Silence now */
    fun stop() {
        following = 0
        if (!sounding) return
        sounding = false
        val t = ++token
        audio.post { if (t == token) silence() }
    }

    /** A Tama page started: the track is kept (or made) ready; sounds started meanwhile are not replayed */
    fun pageStarted() {
        serial = null
        prepare()
        audio.removeCallbacks(releaseTrack)
        audio.post { track(0) }
    }

    /** A Tama page stopped: silence, and the track is let go if no page starts again soon */
    fun pageStopped() {
        stop()
        audio.removeCallbacks(releaseTrack)
        audio.postDelayed(releaseTrack, RELEASE_AFTER_MS)
    }

    // ---- The track (audio thread only) ---------------------------------------------------------------

    private val audio: Handler by lazy {
        Handler(HandlerThread("tama-buzzer", Process.THREAD_PRIORITY_AUDIO).apply { start() }.looper)
    }
    private var output: AudioTrack? = null
    private var capacity = 0
    private var playingToken = 0
    private var playingFrames = 0
    private val releaseTrack = Runnable {
        output?.let { runCatching { it.pause(); it.flush(); it.release() } }
        output = null
        capacity = 0
    }

    /** The track, made (or remade bigger) to hold at least [frames] */
    private fun track(frames: Int): AudioTrack? {
        output?.let { if (capacity >= frames) return it }
        releaseTrack.run()
        val longest = rendered.values.maxOfOrNull { it.size } ?: 0
        val size = maxOf(frames, longest, MIN_TRACK_FRAMES)
        fun make(lowLatency: Boolean) = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .apply { if (lowLatency) setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY) }
                .setBufferSizeInBytes(size * 2)
                .build()
        }.getOrNull()
        output = make(true) ?: make(false)
        capacity = output?.bufferCapacityInFrames ?: 0
        return output
    }

    private fun start(t: Int, sound: Int) {
        if (t != token) return // already replaced or stopped
        val samples = runCatching { samples(sound) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return silence()
        val track = track(samples.size) ?: return
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            track.flush() // the sound playing (or still playing out) is dropped: the new one replaces it
            var written = 0
            while (written < samples.size) {
                val n = track.write(samples, written, samples.size - written, AudioTrack.WRITE_NON_BLOCKING)
                if (n <= 0) break
                written += n
            }
            track.play()
            track.stop() // plays out what was written, then stops (nothing runs between sounds)
            playingToken = t
            playingFrames = samples.size
        }
    }

    /** The core stopped the sound [sinceMs] after it started: stop the track as far as the core got */
    private fun cut(t: Int, sinceMs: Long) {
        if (t != playingToken) return
        val at = stopFrame(sinceMs, playingFrames)
        if (at >= playingFrames) return // it ran its course: plays out whole
        cutAt(t, at)
    }

    private fun cutAt(t: Int, frame: Int) {
        val track = output ?: return
        if (t != playingToken || t != token) return
        val head = runCatching { track.playbackHeadPosition }.getOrDefault(frame)
        if (head >= frame) return silence()
        audio.postDelayed({ cutAt(t, frame) }, maxOf(1L, (frame - head) * 1000L / RATE))
    }

    private fun silence() {
        playingToken = 0
        val track = output ?: return
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            track.flush()
        }
    }

    // ---- Rendering ---------------------------------------------------------------------------------------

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
