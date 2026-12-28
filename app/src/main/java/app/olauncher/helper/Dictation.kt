package app.olauncher.helper

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import app.olauncher.R
import java.time.LocalDate

/**
 * The one recording going on, wherever it was started: kept going with the screen off by
 * [DictationService] (with a notification to pause or finish it), from Bluetooth headphones' mic when
 * some are connected, and finished by a press of their play/pause button. The recording popup shows
 * it and controls it while it's on screen. Main thread.
 */
object Dictation {

    var recorder: VoiceNotes.Recorder? = null
        private set
    private var date: LocalDate = LocalDate.now()
    private var onText: ((String) -> Unit)? = null

    /** Whether its words only go to [onText], not into the day's note (T3's New update) */
    private var textOnly = false

    private var live: LiveDictation? = null

    val active get() = recorder != null

    private class WrittenOut(val onEnded: (Boolean) -> Unit, val heard: LiveDictation?) {
        var file: java.io.File? = null
        var dropped = false
    }

    private val writtenOut = mutableListOf<WrittenOut>()

    val words: String get() = live?.shown.orEmpty()

    var lastFile: java.io.File? = null
        private set

    /**
     * Told once when this recording has ended: true when its words went to onText, false when there were none (too short,
     * nothing heard, writing out failed) or it was thrown away. Set it right after [start]; the quick sheet sends on true.
     */
    var onEnded: ((Boolean) -> Unit)? = null

    private fun ended(withText: Boolean) {
        val e = onEnded ?: return
        onEnded = null
        e(withText)
    }

    private fun ended(e: ((Boolean) -> Unit)?, withText: Boolean) {
        if (onEnded === e) onEnded = null
        e?.invoke(withText)
    }

    /** Told when it's paused, resumed or finished, so the popup and notification keep up */
    private val listeners = mutableListOf<() -> Unit>()

    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }
    private fun changed() = listeners.toList().forEach { it() }

    private val main = Handler(Looper.getMainLooper())

    /** The app, while recording, for finishing it by itself */
    private var appContext: Context? = null

    /**
     * Starts recording for [date], from headphones' mic if there are any; [onText] gets the words once
     * they're in the note. False if it couldn't start. From a page on screen (Android only lets a
     * recording keep going with the screen off if it starts while the app is in front).
     */
    fun start(context: Context, date: LocalDate, onText: ((String) -> Unit)? = null, textOnly: Boolean = false): Boolean {
        if (recorder != null) return true
        onEnded = null
        val app = context.applicationContext
        val mic = HeadsetMic.use(app)
        val r = VoiceNotes.Recorder(app, date)
        if (!r.start(mic)) {
            HeadsetMic.release(app)
            return false
        }
        recorder = r
        appContext = app
        this.date = date
        this.onText = onText
        this.textOnly = textOnly
        live = if (VoiceNotes.live(app)) LiveDictation(app, r).also { it.start() } else null
        ContextCompat.startForegroundService(app, Intent(app, DictationService::class.java))
        main.post(fullCheck)
        Awake.hold(context)
        changed()
        return true
    }

    /** Checks each second whether it's reached the most it can hold, and finishes it if so */
    private val fullCheck = object : Runnable {
        override fun run() {
            val r = recorder ?: return
            if (r.full) return done(appContext ?: return)
            main.postDelayed(this, 1000)
        }
    }

    fun togglePause() {
        val r = recorder ?: return
        r.paused = !r.paused
        changed()
    }

    fun redirect(onText: ((String) -> Unit)?, onEnded: ((Boolean) -> Unit)?) {
        if (recorder == null) return
        this.onText = onText
        this.onEnded = onEnded
    }

    fun done(context: Context, keepOnFailure: Boolean = false) {
        val r = recorder ?: return
        val app = context.applicationContext
        val day = date
        val callback = onText
        val endedCallback = onEnded
        val only = textOnly
        val heard = live
        val stoppedAt = SystemClock.elapsedRealtime()
        val out = endedCallback?.let { WrittenOut(it, heard) }?.also { writtenOut += it }
        end(app)
        Thread {
            val file = r.stop()
            main.post {
                if (out?.dropped == true) {
                    heard?.cancel()
                    file?.let(VoiceNotes::drop)
                    return@post
                }
                lastFile = file
                out?.file = file
                if (file == null) {
                    writtenOut.remove(out)
                    heard?.cancel()
                    Toast.makeText(app, R.string.voice_too_short, Toast.LENGTH_SHORT).show()
                    return@post ended(endedCallback, false)
                }
                val length = r.recordedMs
                fun write(words: List<String>?) {
                    if (out?.dropped == true) return
                    val got: (String?) -> Unit = { text ->
                        writtenOut.remove(out)
                        VoiceLog.add(app, length, heard, live = words != null, worked = text != null, SystemClock.elapsedRealtime() - stoppedAt)
                        if (text != null) callback?.invoke(text)
                        ended(endedCallback, text != null)
                    }
                    if (only) VoiceNotes.textOnly(app, file, keepOnFailure, words, got) else VoiceNotes.writeOut(app, day, file, words, got)
                }
                if (heard == null) write(null) else heard.finish(::write)
            }
        }.start()
    }

    fun dropWritingOut(onEnded: (Boolean) -> Unit) {
        val out = writtenOut.firstOrNull { it.onEnded === onEnded } ?: return
        writtenOut.remove(out)
        out.dropped = true
        if (this.onEnded === onEnded) this.onEnded = null
        out.heard?.cancel()
        out.file?.let(VoiceNotes::drop)
    }

    fun cancel(context: Context) {
        val r = recorder ?: return
        live?.cancel()
        end(context.applicationContext)
        Thread { r.cancel() }.start()
        ended(false)
    }

    private fun end(app: Context) {
        recorder = null
        live = null
        onText = null
        textOnly = false
        appContext = null
        main.removeCallbacks(fullCheck)
        HeadsetMic.release(app)
        Awake.release()
        changed()
    }

    private object Awake {
        private val windows = mutableListOf<java.lang.ref.WeakReference<Activity>>()
        private var registered = false

        fun hold(context: Context) {
            context.activity()?.let(::keep)
            if (registered) return
            val app = context.applicationContext as? Application ?: return
            registered = true
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) { if (active) keep(activity) }
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })
        }

        private fun keep(activity: Activity) {
            if (windows.any { it.get() === activity }) return
            activity.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            windows += java.lang.ref.WeakReference(activity)
        }

        fun release() {
            windows.forEach { it.get()?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            windows.clear()
        }

        private tailrec fun Context.activity(): Activity? = when (this) {
            is Activity -> this
            is ContextWrapper -> baseContext.activity()
            else -> null
        }
    }

    /**
     * Bluetooth headphones' mic: while recording, the phone talks to connected headphones as it would
     * on a call, so their mic is heard instead of the phone's. Android 12 on.
     */
    private object HeadsetMic {
        private var routed = false

        private val INPUTS = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 26 /* TYPE_BLE_HEADSET */)

        /** The headphones' mic to record from, having switched the phone to it; null for the phone's own */
        fun use(context: Context): AudioDeviceInfo? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
            return runCatching {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val headset = audio.availableCommunicationDevices.firstOrNull { it.type in INPUTS } ?: return null
                if (!audio.setCommunicationDevice(headset)) return null
                routed = true
                audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == headset.type }
            }.getOrNull()
        }

        fun release(context: Context) {
            if (!routed || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            routed = false
            runCatching { (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).clearCommunicationDevice() }
        }
    }
}
