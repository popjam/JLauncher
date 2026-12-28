package app.olauncher.t3

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.Locale

object T3Sound {

    enum class Phase { IDLE, LOADING, PLAYING, PAUSED, FAILED }

    data class State(val key: String, val phase: Phase, val atMs: Int = 0, val lengthMs: Int = 0)

    private const val TICK_MS = 100L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashMap<() -> Unit, String>()
    private var state: State? = null
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var audio: AudioManager? = null

    fun of(key: String): State = state?.takeIf { it.key == key } ?: State(key, Phase.IDLE)

    fun watch(key: String, l: () -> Unit) { listeners[l] = key }

    fun unwatch(l: () -> Unit) {
        listeners -= l
        main.post { state?.let { if (it.key !in listeners.values) stop() } }
    }

    fun toggle(context: Context, key: String, ref: T3MediaCache.Ref) {
        when (of(key).phase) {
            Phase.PLAYING -> pause()
            Phase.PAUSED -> resume(key)
            Phase.LOADING -> stop()
            Phase.IDLE, Phase.FAILED -> start(context.applicationContext, key) { found ->
                T3MediaCache.download(context.applicationContext, ref, original = true, progress = null) { file, _ -> found(file) }
            }
        }
    }

    fun play(context: Context, key: String, find: ((File?) -> Unit) -> Unit) {
        if (of(key).phase == Phase.PLAYING || of(key).phase == Phase.LOADING) stop() else start(context.applicationContext, key, find)
    }

    fun stop() {
        if (state == null && player == null) return
        release()
        set(null)
    }

    private fun start(app: Context, key: String, find: ((File?) -> Unit) -> Unit) {
        release()
        val loading = State(key, Phase.LOADING)
        set(loading)
        find { file ->
            if (state !== loading) return@find
            if (file == null) set(State(key, Phase.FAILED)) else open(app, key, file)
        }
    }

    private fun open(app: Context, key: String, file: File) {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val manager = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        audio = manager
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener({ change -> if (change < 0) pause() }, main)
            .build()
        val p = MediaPlayer()
        player = p
        p.setOnPreparedListener { if (player === p) resume(key) }
        p.setOnCompletionListener { if (player === p) stop() }
        p.setOnErrorListener { _, _, _ ->
            if (player === p) fail(key)
            true
        }
        try {
            p.setAudioAttributes(attributes)
            p.setDataSource(file.path)
            p.prepareAsync()
        } catch (_: Exception) {
            fail(key)
        }
    }

    private fun fail(key: String) {
        release()
        set(State(key, Phase.FAILED))
    }

    private fun resume(key: String) {
        val p = player ?: return
        focus?.let { audio?.requestAudioFocus(it) }
        runCatching { p.start() }.onFailure { return fail(key) }
        tick()
    }

    private fun pause() {
        val p = player ?: return
        val now = state?.takeIf { it.phase == Phase.PLAYING } ?: return
        runCatching { p.pause() }
        main.removeCallbacks(ticker)
        focus?.let { audio?.abandonAudioFocusRequest(it) }
        set(now.copy(phase = Phase.PAUSED))
    }

    private val ticker = Runnable { tick() }

    private fun tick() {
        val p = player ?: return
        val key = state?.key ?: return
        main.removeCallbacks(ticker)
        val at = runCatching { State(key, Phase.PLAYING, p.currentPosition, p.duration.coerceAtLeast(0)) }.getOrNull() ?: return
        set(at)
        main.postDelayed(ticker, TICK_MS)
    }

    private fun release() {
        main.removeCallbacks(ticker)
        player?.let { p ->
            player = null
            runCatching { p.release() }
        }
        focus?.let { audio?.abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun set(next: State?) {
        state = next
        listeners.keys.toList().forEach { it() }
    }

    fun title(name: String): String =
        name.replace(Regex("\\.[A-Za-z0-9]{1,5}$"), "").replace(Regex("_+"), " ").trim().ifEmpty { name }

    fun length(ms: Int?): String = if (ms == null || ms <= 0) "" else clock(maxOf(1, (ms + 500) / 1000))

    fun clock(seconds: Int): String = String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
}
