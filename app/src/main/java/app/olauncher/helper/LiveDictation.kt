package app.olauncher.helper

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.annotation.RequiresApi
import java.io.RandomAccessFile
import java.util.Locale

class LiveDictation(private val app: Context, private val recorder: VoiceNotes.Recorder) {

    private val main = Handler(Looper.getMainLooper())
    private val words = LiveRules.Words()
    private val level = LiveRules.Level()
    private var names = ArrayList<String>()
    private var over = false
    private var complete = false
    private var onDone: ((List<String>?) -> Unit)? = null
    private var after: LiveDictation? = null
    private var session: Session? = null
    private val tooLate = Runnable { giveUp("late") }

    @Volatile private var attempts = emptyList<DictationAudio.Attempt>()
    @Volatile private var attempt = 0
    @Volatile private var stopped = false
    @Volatile private var reached = 0L
    @Volatile private var answered = false

    @Volatile var sessions = 0
        private set

    var why: String? = null
        private set

    val engine: String get() = attempts.getOrNull(attempt)?.let { (if (it.onDevice) "phone" else "service") + " " + it.language }.orEmpty()

    val shown: String get() = words.shown

    private val finishing get() = onDone != null

    fun start() {
        val before = current
        if (before != null) {
            if (before.finishing) before.after = this else giveUp("busy")
            return
        }
        if (VoiceNotes.transcribing) return giveUp("busy")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !VoiceNotes.canTranscribe(app)) return giveUp("none")
        current = this
        VoiceNotes.namesFor(app) { found ->
            if (over) return@namesFor
            names = found
            attempts = DictationAudio.attempts(VoiceNotes.language(app), Locale.getDefault().toLanguageTag(),
                onDevice = SpeechRecognizer.isOnDeviceRecognitionAvailable(app), default = SpeechRecognizer.isRecognitionAvailable(app))
            Thread {
                val failure = runCatching { RandomAccessFile(recorder.file, "r").use { listen(it) } }.getOrElse { "read" }
                main.post { if (failure == null) allHeard() else giveUp(failure) }
            }.start()
        }
    }

    fun finish(done: (List<String>?) -> Unit) {
        if (over) return done(null)
        onDone = done
        if (complete) return close(words.segments)
        val left = (recorder.writtenBytes - reached) * 1000 / (VoiceNotes.RATE * 2)
        main.postDelayed(tooLate, LiveRules.finishMs(left, recorder.recordedMs, answered))
        VoiceNotes.pendingChanged()
    }

    fun cancel() = giveUp("cancelled")

    private fun giveUp(reason: String) {
        if (over) return
        why = reason
        close(null)
    }

    private fun allHeard() {
        if (over) return
        if (words.segments.isEmpty()) return giveUp("nothing")
        complete = true
        if (onDone != null) close(words.segments)
    }

    private fun close(heard: List<String>?) {
        over = true
        stopped = true
        main.removeCallbacks(tooLate)
        session?.end()
        session = null
        val done = onDone
        onDone = null
        val held = current === this
        if (held) current = null
        done?.invoke(heard)
        val next = after
        after = null
        if (held) {
            VoiceNotes.resume(app)
            next?.takeIf { !it.over }?.start()
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun listen(file: RandomAccessFile): String? {
        var tries = 0
        var noise = true
        var from = 0L
        while (!stopped) {
            val s = Session(attempts.getOrNull(attempt) ?: return "none")
            sessions++
            main.post { if (over) s.failure = "over" else { session = s; s.begin() } }
            val stretch = LiveRules.Stretch()
            val end = s.feed(file, from, stretch)
            s.waitUntil(END_MS) { s.ended }
            if (stopped) return null
            val failure = settle(s, stretch)
            if (stretch.sound == 0 && s.failure == null && end > from) {
                from = nextSound(file, end) ?: return null
                continue
            }
            noise = noise && failure == "nothing"
            if (failure == null || noise && tries > 0) {
                tries = 0
                noise = true
                reached = end
                from = nextSound(file, end) ?: return null
                continue
            }
            tries++
            val unsupported = !s.heard && !s.busy && s.failure != null
            if (unsupported && words.segments.isEmpty() && attempt < attempts.lastIndex) {
                attempt++
                tries = 0
                noise = true
            } else if (tries >= if (s.busy) LiveRules.BUSY_TRIES else LiveRules.TRIES) return failure
            Thread.sleep(RETRY_MS)
        }
        return null
    }

    private fun settle(s: Session, stretch: LiveRules.Stretch): String? {
        var failure: String? = "over"
        var done = false
        main.post {
            if (!over) {
                val wordCount = Transcript.wordCount(Transcript.raw(words.heardNow))
                failure = when {
                    s.failure != null -> s.failure
                    !s.ended -> "late"
                    !s.fedAll -> "stopped"
                    words.unsettled -> "half"
                    !LiveRules.believable(wordCount, stretch.sound) -> if (wordCount == 0) "nothing" else "few"
                    else -> null
                }
                if (session === s) session = null
                if (failure == null) words.keep() else words.drop()
                if (s.ended && s.heard) answered = true
            }
            s.end()
            synchronized(s) { done = true }
        }
        while (!stopped && !synchronized(s) { done }) Thread.sleep(POLL_MS)
        return synchronized(s) { failure }
    }

    private fun nextSound(file: RandomAccessFile, from: Long): Long? {
        val chunk = ByteArray(VoiceNotes.CHUNK_BYTES)
        var at = from
        while (!stopped) {
            when (val read = read(file, at, chunk)) {
                FINISHED -> return null
                WAITING -> Thread.sleep(POLL_MS)
                else -> {
                    if (level.isSound(VoiceNotes.peakOf(chunk, read))) return maxOf(from, at - DictationAudio.LEAD_IN_CHUNKS * chunk.size)
                    at += read
                    reached = at
                }
            }
        }
        return null
    }

    private fun read(file: RandomAccessFile, at: Long, into: ByteArray): Int {
        val finished = recorder.finished
        val ready = recorder.writtenBytes - at
        if (ready < into.size && !finished) return WAITING
        if (ready <= 0) return FINISHED
        file.seek(WAV_HEADER + at)
        val want = minOf(into.size.toLong(), ready).toInt()
        file.readFully(into, 0, want)
        return want
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private inner class Session(private val how: DictationAudio.Attempt) {
        private var recognizer: SpeechRecognizer? = null
        private val pipe = ParcelFileDescriptor.createPipe()
        @Volatile private var ready = false
        @Volatile var ended = false
        @Volatile var fedAll = false
        @Volatile var heard = false
        @Volatile var failure: String? = null
        @Volatile var error: Int? = null

        val busy get() = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_TOO_MANY_REQUESTS

        init {
            Os.fcntlInt(pipe[1].fileDescriptor, OsConstants.F_SETFL, OsConstants.O_NONBLOCK)
        }

        fun begin() {
            val r = runCatching { VoiceNotes.recognizer(app, how) }.getOrNull()
            recognizer = r
            val began = r != null && runCatching {
                r.setRecognitionListener(listener)
                r.startListening(VoiceNotes.speechIntent(pipe[0], how, names, partial = true))
            }.isSuccess
            if (!began) onError(SpeechRecognizer.ERROR_CLIENT)
        }

        fun end() {
            recognizer?.destroy()
            recognizer = null
            runCatching { pipe[0].close() }
        }

        fun waitUntil(ms: Long, until: () -> Boolean) {
            val by = SystemClock.elapsedRealtime() + ms
            while (!stopped && failure == null && !until() && SystemClock.elapsedRealtime() < by) Thread.sleep(POLL_MS)
        }

        fun feed(file: RandomAccessFile, from: Long, stretch: LiveRules.Stretch): Long {
            var at = from
            pipe[1].use {
                waitUntil(READY_MS) { ready || ended }
                val chunk = ByteArray(VoiceNotes.CHUNK_BYTES)
                var due = SystemClock.elapsedRealtime()
                while (!halted && !stretch.over) {
                    val read = read(file, at, chunk)
                    if (read == FINISHED || read == WAITING && recorder.paused) break
                    if (read == WAITING) {
                        Thread.sleep(POLL_MS)
                        continue
                    }
                    val early = due - SystemClock.elapsedRealtime()
                    if (early > 0) Thread.sleep(early)
                    due = maxOf(due, SystemClock.elapsedRealtime() - CHUNK_MS) + CHUNK_MS * 100 / LiveRules.SPEEDUP_PERCENT
                    if (!send(chunk, read)) return at
                    stretch.next(level.isSound(VoiceNotes.peakOf(chunk, read)))
                    at += read
                    reached = at
                }
                if (!halted && send(ByteArray(VoiceNotes.RATE * 2), VoiceNotes.RATE * 2)) fedAll = true
            }
            return at
        }

        private val halted get() = stopped || ended || failure != null

        private fun send(bytes: ByteArray, count: Int): Boolean {
            var sent = 0
            while (sent < count) {
                if (halted) return false
                try {
                    sent += Os.write(pipe[1].fileDescriptor, bytes, sent, count - sent)
                } catch (e: ErrnoException) {
                    if (e.errno != OsConstants.EAGAIN) return false
                    Thread.sleep(POLL_MS)
                }
            }
            return true
        }

        private fun best(results: Bundle?) = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

        private fun current() = session === this && !ended

        private fun onError(code: Int) {
            if (ended) return
            error = code
            if (code == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE && how.onDevice) VoiceNotes.downloadLanguage(app, how.language)
            if (code != SpeechRecognizer.ERROR_NO_MATCH && code != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) failure = "error $code"
            ended = true
        }

        private val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { ready = true }

            override fun onPartialResults(partialResults: Bundle?) {
                if (!current()) return
                heard = true
                words.partial(best(partialResults))
            }

            override fun onSegmentResults(segmentResults: Bundle) {
                if (!current()) return
                heard = true
                words.segment(best(segmentResults))
            }

            override fun onEndOfSegmentedSession() { if (current()) ended = true }

            override fun onResults(results: Bundle?) {
                if (!current()) return
                heard = true
                words.result(best(results))
                ended = true
            }

            override fun onError(error: Int) { if (current()) this@Session.onError(error) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    companion object {
        private const val WAV_HEADER = 44L
        private const val FINISHED = -1
        private const val WAITING = 0
        private const val CHUNK_MS = 100L
        private const val POLL_MS = 20L
        private const val RETRY_MS = 300L
        private const val READY_MS = 20_000L
        private const val END_MS = 30_000L

        private var current: LiveDictation? = null

        val running get() = current != null

        val writing get() = current?.finishing == true
    }
}
