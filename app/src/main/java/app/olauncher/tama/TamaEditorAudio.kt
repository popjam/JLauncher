package app.olauncher.tama

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Editor's player: plays any sound as it stands in the Editor (unsaved, new or edited), rendered the
 * way [TamaBuzzer] renders the game's (a square wave through a piezo disc's resonance, effects worked out
 * by the core). One sound at a time; a new one stops the last. Rendering is off the main thread.
 */
object TamaEditorAudio {
    private const val RATE = TamaBuzzer.RATE
    private const val RESONANCE_HZ = 4000.0
    private const val RESONANCE_Q = 1.4
    private const val DRY = 0.35
    private const val EDGE_SECONDS = 0.002
    private const val CONTROL_SECONDS = 0.001
    private const val VOLUME = 0.4

    private var track: AudioTrack? = null
    private var startedAt = 0L
    private var lengthMs = 0
    private var looping = false
    private var serial = 0
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Plays [sound] ([loop]: over and over until [stop]); [onStart] runs when audio starts, [onEnd] when it ends by itself */
    fun play(context: Context, sound: TamaEditData.Sound, loop: Boolean = false, onStart: (() -> Unit)? = null, onEnd: (() -> Unit)? = null) {
        stop()
        val values = sound.coreValues()
        val asked = ++serial
        worker.execute {
            val samples = runCatching { render(values) }.getOrNull() ?: return@execute
            main.post {
                if (asked != serial || samples.isEmpty()) return@post
                val t = makeTrack(samples) ?: return@post
                if (loop) runCatching { t.setLoopPoints(0, samples.size, -1) }
                runCatching { t.play() }
                track = t
                looping = loop
                startedAt = SystemClock.uptimeMillis()
                lengthMs = (samples.size * 1000L / RATE).toInt()
                onStart?.invoke()
                if (!loop) main.postDelayed({ if (asked == serial) { stop(); onEnd?.invoke() } }, lengthMs + 50L)
            }
        }
    }

    /** Where the playing sound is (ms into it; looping wraps), or -1 when nothing plays */
    fun positionMs(): Int {
        if (track == null || lengthMs <= 0) return -1
        val ms = (SystemClock.uptimeMillis() - startedAt).toInt()
        return if (looping) ms % lengthMs else ms.coerceAtMost(lengthMs)
    }

    val playing get() = track != null

    fun stop() {
        serial++
        val t = track ?: return
        track = null
        runCatching { t.pause(); t.flush(); t.release() }
    }

    private fun makeTrack(samples: ShortArray): AudioTrack? = runCatching {
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build().also { it.write(samples, 0, samples.size) }
    }.getOrNull()

    /** Samples for notes given as the core's six values each */
    fun render(values: IntArray): ShortArray {
        val raw = ArrayList<Double>(RATE)
        val edge = (RATE * EDGE_SECONDS).toInt()
        val control = maxOf(1, (RATE * CONTROL_SECONDS).toInt())
        for (i in 0 until values.size / 6) {
            val hz = values[i * 6]
            val ms = values[i * 6 + 1]
            val effect = values[i * 6 + 3]
            val n = (RATE * (ms / 1000.0)).toInt()
            if (hz == 0) { repeat(n) { raw.add(0.0) }; continue }
            fun envelope(k: Int) = if (edge > 0) minOf(1.0, k.toDouble() / edge, (n - k).toDouble() / edge) else 1.0
            if (effect == 0) {
                for (k in 0 until n) raw.add(envelope(k) * if ((k.toDouble() * hz / RATE) % 1 < 0.5) 1.0 else -1.0)
                continue
            }
            val steps = (n + control - 1) / control
            val times = DoubleArray(steps) { it * control * 1000.0 / RATE }
            val freqs = IntArray(steps)
            TamaOverrides.frequencies(values.copyOfRange(i * 6, i * 6 + 6), times, freqs)
            var phase = 0.0
            for (k in 0 until n) {
                val f = freqs[k / control]
                if (f == 0) { raw.add(0.0); continue }
                phase += f.toDouble() / RATE
                raw.add(envelope(k) * if (phase % 1 < 0.5) 1.0 else -1.0)
            }
        }
        if (raw.isEmpty()) return ShortArray(0)
        val shaped = piezo(raw)
        val peak = shaped.maxOfOrNull { abs(it) }?.takeIf { it > 0 } ?: 1.0
        return ShortArray(shaped.size) { (32767 * VOLUME * shaped[it] / peak).toInt().coerceIn(-32767, 32767).toShort() }
    }

    private fun piezo(samples: List<Double>): DoubleArray {
        val w = 2 * PI * RESONANCE_HZ / RATE
        val alpha = sin(w) / (2 * RESONANCE_Q)
        val cw = cos(w)
        val a0 = 1 + alpha
        val a1 = -2 * cw
        val a2 = 1 - alpha
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        return DoubleArray(samples.size) { i ->
            val x = samples[i]
            val y = (alpha * x - alpha * x2 - a1 * y1 - a2 * y2) / a0
            x2 = x1; x1 = x; y2 = y1; y1 = y
            DRY * x + (1 - DRY) * y * 2
        }
    }
}
