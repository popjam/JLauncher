package app.olauncher.helper

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.core.content.ContextCompat
import app.olauncher.R
import app.olauncher.data.MoodStore
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Speaking a day's note rather than typing it. What's said is recorded to a file only for as long as it
 * takes to write it out: the phone's own speech recognition turns it into words, they go on the end
 * of the day's note as they were heard ([Transcript.raw]), and the recording is deleted. A recording
 * that couldn't be written out is kept until it is ([pending]), or thrown away.
 */
object VoiceNotes {

    const val RATE = 16_000
    const val MAX_MS = 30 * 60_000L

    fun canRecord(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Whether recordings can be written out as text here (Android 13 on, with a speech recogniser) */
    fun canTranscribe(context: Context) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        (SpeechRecognizer.isOnDeviceRecognitionAvailable(context) || SpeechRecognizer.isRecognitionAvailable(context))

    @Volatile private var moved = false

    private val hushed = mutableSetOf<String>()
    private var telling: Pair<String, Toast>? = null

    fun hush(file: File) {
        hushed += file.name
        telling?.takeIf { it.first == file.name }?.second?.cancel()
    }

    fun tell(context: Context, file: File, text: Int, length: Int = Toast.LENGTH_SHORT) {
        if (file.name in hushed) return
        telling = file.name to Toast.makeText(context, text, length).also { it.show() }
    }

    /** Where recordings wait to be written out; set up for dictation the first time it's needed */
    fun folder(context: Context): File {
        val dir = File(context.filesDir, "voice").apply { mkdirs() }
        if (!moved) synchronized(this) {
            if (!moved) {
                moveToDictation(context, dir)
                moved = true
            }
        }
        return dir
    }

    /**
     * Voice notes used to be kept. Ones never written out (noted as failed, or on a day with no note,
     * as the old voice notes list judged it) stay, as [pending]. Ones already written out (compressed,
     * or WAVs not compressed yet) are put aside, untouched, in voice/old. Half-copied files go. Once,
     * before any new recording is made.
     */
    private fun moveToDictation(context: Context, dir: File) {
        val prefs = context.applicationContext.getSharedPreferences("voice_notes", Context.MODE_PRIVATE)
        if (prefs.getBoolean(DICTATION, false)) return
        val failed = prefs.getStringSet("failed", emptySet()).orEmpty()
        val days = MoodStore(context).load().days
        val old = File(dir, OLD)
        dir.listFiles().orEmpty().filter { it.isFile }.forEach { file ->
            val noNote = days[file.name.substringBefore(' ')]?.note.isNullOrBlank()
            when {
                file.name.endsWith(".part") -> file.delete()
                file.name.endsWith(".wav") && (file.name in failed || noNote) -> Unit
                file.name.endsWith(".wav") || file.name.endsWith(".m4a") -> {
                    old.mkdirs()
                    file.renameTo(File(old, file.name))
                }
            }
        }
        prefs.edit().clear().putBoolean(DICTATION, true).apply()
    }

    /** Where voice notes kept before dictation are put aside */
    private const val OLD = "old"

    private const val DICTATION = "dictation"

    /** The day a recording is for, from its name ("2026-11-17 1763350000000.wav") */
    fun dateOf(file: File): LocalDate? = runCatching { LocalDate.parse(file.name.substringBefore(' ')) }.getOrNull()

    /** When a recording was started, from its name */
    fun startedAt(file: File): Long = file.name.substringAfter(' ').substringBefore('.').toLongOrNull() ?: file.lastModified()

    /** How long a recording is, from its size */
    fun wavMs(file: File) = maxOf(0L, file.length() - 44) * 1000 / (RATE * 2)

    /** Recordings being written out right now */
    private val working = mutableSetOf<String>()

    /** Recordings that couldn't be written out, oldest first; not those being written out now */
    fun pending(context: Context): List<File> = folder(context)
        .listFiles { f -> f.name.endsWith(".wav") && f.name !in working && dateOf(f) != null }.orEmpty().sortedBy { it.name }

    /** Throws away a recording that couldn't be written out */
    fun delete(file: File) {
        file.delete()
        pendingListeners.toList().forEach { it() }
    }

    /**
     * Records to a new file for [date] until [stop]ped; [cancel] throws it away. [paused] turns the mic
     * off for a while without ending the recording; only the time spent recording counts to [MAX_MS].
     */
    class Recorder(context: Context, date: LocalDate) {
        val file = File(folder(context), "$date ${System.currentTimeMillis()}.wav")
        @Volatile private var running = true
        private var thread: Thread? = null

        /** Paused: the mic is off and nothing is written until it's unpaused */
        @Volatile var paused = false

        @Volatile private var written = 0L

        val writtenBytes get() = written

        @Volatile var finished = false
            private set

        /** How loud the last moment was, 0 to 1 (0 while paused) */
        @Volatile var level = 0f
            private set

        /** How long has been recorded, pauses left out */
        val recordedMs get() = written * 1000 / (RATE * 2)

        /** Whether it stopped by itself, having reached [MAX_MS] */
        val full get() = recordedMs >= MAX_MS

        init {
            synchronized(working) { working += file.name }
        }

        /** Starts recording, from [mic] if given (headphones'), otherwise the phone's own */
        @SuppressLint("MissingPermission")
        fun start(mic: android.media.AudioDeviceInfo? = null): Boolean {
            val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 5)
            val record = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) }
                .getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
            if (record == null) {
                synchronized(working) { working -= file.name }
                return false
            }
            if (mic != null) record.preferredDevice = mic
            thread = Thread {
                runCatching {
                    RandomAccessFile(file, "rw").use { out ->
                        out.setLength(0)
                        out.write(ByteArray(44))
                        // Small reads, so the level moves smoothly
                        val buffer = ByteArray(RATE / 10)
                        var on = false
                        while (running && !full) {
                            if (paused) {
                                if (on) { record.stop(); on = false }
                                level = 0f
                                Thread.sleep(40)
                                continue
                            }
                            if (!on) { record.startRecording(); on = true }
                            val read = record.read(buffer, 0, buffer.size)
                            if (read > 0) {
                                out.write(buffer, 0, read)
                                written += read
                                level = kotlin.math.sqrt(peakOf(buffer, read) / 32768f).coerceIn(0f, 1f)
                            }
                        }
                        if (on) record.stop()
                        level = 0f
                        writeHeader(out, (out.length() - 44).toInt())
                    }
                }
                record.release()
                finished = true
            }.also { it.start() }
            return true
        }

        /** Stops and waits for the file to be finished; null (and no file) if it was too short. Off the main thread. */
        fun stop(): File? {
            running = false
            thread?.join(3000)
            val kept = file.takeIf { wavMs(it) >= 500 } ?: run { file.delete(); null }
            // Still marked as being worked on if kept: [writeOut] takes it from here
            if (kept == null) synchronized(working) { working -= file.name }
            return kept
        }

        fun release() {
            running = false
        }

        fun cancel() {
            running = false
            thread?.join(3000)
            file.delete()
            synchronized(working) { working -= file.name }
        }

        private fun writeHeader(out: RandomAccessFile, dataSize: Int) {
            fun int(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
            fun short(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
            out.seek(0)
            out.write("RIFF".toByteArray()); out.write(int(36 + dataSize)); out.write("WAVE".toByteArray())
            out.write("fmt ".toByteArray()); out.write(int(16)); out.write(short(1)); out.write(short(1))
            out.write(int(RATE)); out.write(int(RATE * 2)); out.write(short(2)); out.write(short(16))
            out.write("data".toByteArray()); out.write(int(dataSize))
        }
    }

    // --- Writing out ---

    /** How long the recogniser has to finish once the whole recording has been fed in */
    private const val FINISH_MS = 90_000L

    /** How long the recogniser has to say it's listening before it's fed anyway */
    private const val READY_WAIT_MS = 20_000L

    const val CHUNK_BYTES = RATE * 2 / 10

    /** The language dictation listens for: one of [DictationAudio.LANGUAGES], or null for the phone's own */
    fun language(context: Context): String? = prefs(context).getString(LANGUAGE, null)

    /** Sets the dictation language, and asks for its offline pack so the on-device recogniser can use it. Main thread. */
    fun setLanguage(context: Context, tag: String?) {
        prefs(context).edit().putString(LANGUAGE, tag).apply()
        downloadLanguage(context, DictationAudio.languageTag(tag, Locale.getDefault().toLanguageTag()))
    }

    /** Languages already asked for this run, so a failing one isn't asked for on every recording */
    private val downloadsAsked = mutableSetOf<String>()

    fun downloadLanguage(context: Context, tag: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !downloadsAsked.add(tag)) return
        val app = context.applicationContext
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(app)) return
        runCatching {
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(app)
            recognizer.triggerModelDownload(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag))
            // Left a moment to pass the request on before letting go
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { recognizer.destroy() } }, 10_000)
        }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("voice_notes", Context.MODE_PRIVATE)
    private const val LANGUAGE = "language"
    private const val LIVE = "live"
    private const val LIVE_WORDS = "liveWords"

    fun live(context: Context): Boolean = prefs(context).getBoolean(LIVE, true)

    fun setLive(context: Context, on: Boolean) = prefs(context).edit().putBoolean(LIVE, on).apply()

    fun liveWords(context: Context): Boolean = prefs(context).getBoolean(LIVE_WORDS, false)

    fun setLiveWords(context: Context, on: Boolean) = prefs(context).edit().putBoolean(LIVE_WORDS, on).apply()

    fun namesFor(context: Context, done: (ArrayList<String>) -> Unit) {
        background.execute {
            val names = runCatching { expectedNames(context) }.getOrDefault(ArrayList())
            main.post { done(names) }
        }
    }

    /**
     * Names said often here, for the recogniser to expect: places, T3 projects, the projects and apps.
     * Off the main thread.
     */
    private fun expectedNames(context: Context): ArrayList<String> {
        val names = ArrayList<String>()
        runCatching { Places.all(context).forEach { names += it.name } }
        runCatching { app.olauncher.t3.T3Sync.cached(context).forEach { names += it.projectTitle } }
        names += ProjectNames.ALIASES.keys
        runCatching {
            val launcher = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as android.content.pm.LauncherApps
            launcher.getActivityList(null, android.os.Process.myUserHandle()).forEach { names += it.label.toString() }
        }
        return ArrayList(DictationAudio.expectedNames(names))
    }

    /** The loudest sample of each tenth of a second of [file]'s sound. Off the main thread. */
    private fun chunkPeaks(file: File): IntArray {
        val peaks = ArrayList<Int>()
        file.inputStream().buffered().use { input ->
            input.skip(44)
            val chunk = ByteArray(CHUNK_BYTES)
            while (true) {
                val read = readFull(input, chunk)
                if (read <= 0) break
                peaks += peakOf(chunk, read)
            }
        }
        return peaks.toIntArray()
    }

    /** Reads [buffer] full, or as much as is left; 0 at the end */
    private fun readFull(input: java.io.InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = input.read(buffer, total, buffer.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun transcribeBest(context: Context, file: File, dropped: () -> Boolean, done: (List<String>?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return done(null)
        val main = Handler(Looper.getMainLooper())
        background.execute {
            val prepared = runCatching { chunkPeaks(file) to expectedNames(context) }.getOrNull()
            main.post {
                if (prepared == null) return@post done(null)
                val (peaks, names) = prepared
                val attempts = DictationAudio.attempts(language(context), Locale.getDefault().toLanguageTag(),
                    onDevice = SpeechRecognizer.isOnDeviceRecognitionAvailable(context), default = SpeechRecognizer.isRecognitionAvailable(context))
                fun attempt(i: Int) {
                    if (dropped()) return done(null)
                    val a = attempts.getOrNull(i) ?: return done(null)
                    transcribe(context, file, peaks, names, a) { parts -> if (parts != null) done(parts) else attempt(i + 1) }
                }
                attempt(0)
            }
        }
    }

    /**
     * Writes [file] out with one recogniser, fed from the file, and hands [done] each stretch of speech it
     * heard: null if it couldn't, or stopped before the end (an error, or taking too long), so nothing is
     * half written out. It's fed at the pace it was spoken, with long pauses shortened
     * ([DictationAudio.kept], from [peaks]) so thinking time doesn't slow it down, and told the [names]
     * to expect. Call on the main thread.
     */
    private fun transcribe(context: Context, file: File, peaks: IntArray, names: ArrayList<String>, attempt: DictationAudio.Attempt, done: (List<String>?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return done(null)
        val recognizer = runCatching { recognizer(context, attempt) }.getOrNull() ?: return done(null)
        val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() ?: return done(null).also { recognizer.destroy() }
        val main = Handler(Looper.getMainLooper())
        val parts = mutableListOf<String>()
        var finished = false
        // Every bit of the file has gone to the recogniser
        val fedAll = java.util.concurrent.atomic.AtomicBoolean(false)
        // Stops the feeding when this attempt ends early
        val stopFeeding = java.util.concurrent.atomic.AtomicBoolean(false)
        val feedStarted = java.util.concurrent.atomic.AtomicBoolean(false)
        var startFeeding: () -> Unit = {}
        lateinit var giveUp: Runnable
        fun finish(complete: Boolean) {
            if (finished) return
            finished = true
            halt = null
            stopFeeding.set(true)
            main.removeCallbacks(giveUp)
            runCatching { pipe[0].close() }
            // Never fed: its end of the pipe is closed here instead
            if (feedStarted.compareAndSet(false, true)) runCatching { pipe[1].close() }
            recognizer.destroy()
            done(parts.takeIf { complete && it.isNotEmpty() })
        }
        giveUp = Runnable { finish(complete = false) }
        halt = { finish(complete = false) }
        fun take(results: Bundle?) {
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { parts += it }
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onSegmentResults(segmentResults: Bundle) = take(segmentResults)
            // Ending before the whole file went in (a recogniser that stops at the first pause) is a failure
            override fun onEndOfSegmentedSession() = finish(complete = fedAll.get())
            override fun onResults(results: Bundle?) {
                take(results)
                finish(complete = fedAll.get())
            }
            // Hearing nothing in the last stretch, once it has all been fed in, is the end; anything else is a failure
            override fun onError(error: Int) {
                // The language's offline pack isn't on the phone: fetched for next time
                if (attempt.onDevice && error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) downloadLanguage(context, attempt.language)
                finish(complete = fedAll.get() && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
            }
            override fun onReadyForSpeech(params: Bundle?) = startFeeding()
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = speechIntent(pipe[0], attempt, names, partial = false)
        runCatching { recognizer.startListening(intent) }.onFailure { return finish(complete = false) }
        val keep = DictationAudio.kept(peaks)
        val keptMs = keep.count { it } * 100L
        // The file's sound, after its header, into the pipe at the pace it was spoken, with long pauses cut short
        val feeder = Thread {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { out ->
                    file.inputStream().buffered().use { input ->
                        input.skip(44)
                        val chunk = ByteArray(CHUNK_BYTES)
                        var i = 0
                        val started = android.os.SystemClock.elapsedRealtime()
                        var fedMs = 0L
                        while (!stopFeeding.get()) {
                            val read = readFull(input, chunk)
                            if (read <= 0) break
                            if (keep.getOrElse(i++) { true }) {
                                out.write(chunk, 0, read)
                                fedMs += read * 1000L / (RATE * 2)
                                // Keeps to the speed it was spoken, without drifting
                                val ahead = fedMs - (android.os.SystemClock.elapsedRealtime() - started)
                                if (ahead > 0) Thread.sleep(ahead)
                            }
                        }
                        if (stopFeeding.get()) return@runCatching
                        // A moment of quiet so the last words are heard out
                        out.write(ByteArray(RATE * 2))
                        fedAll.set(true)
                        // All of it is in: the recogniser has a while to finish, rather than as long again
                        main.post {
                            if (!finished) {
                                main.removeCallbacks(giveUp)
                                main.postDelayed(giveUp, FINISH_MS)
                            }
                        }
                    }
                }
            }
        }
        // Fed once the recogniser is listening, so it hears it at the pace it was spoken rather than in a burst
        // after it has loaded (a slow load lost words); or after a while, for a recogniser that never says
        startFeeding = { if (feedStarted.compareAndSet(false, true)) feeder.start() }
        main.postDelayed({ if (!finished) startFeeding() }, READY_WAIT_MS)
        // In case the recogniser never says it's done: as long again as feeding it takes, and a couple of minutes
        main.postDelayed(giveUp, keptMs * 2 + 120_000L)
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun recognizer(context: Context, attempt: DictationAudio.Attempt): SpeechRecognizer =
        if (attempt.onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun speechIntent(audio: ParcelFileDescriptor, attempt: DictationAudio.Attempt, names: ArrayList<String>, partial: Boolean): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, attempt.language)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audio)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            if (partial) putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (names.isNotEmpty()) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, names)
            if (attempt.formatted) putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
        }

    fun peakOf(buffer: ByteArray, read: Int): Int {
        var max = 0
        var i = 0
        while (i + 1 < read) {
            val sample = ((buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)).toShort().toInt()
            max = maxOf(max, kotlin.math.abs(sample))
            i += 2
        }
        return max
    }

    /** Told when words are added to a day's note, so a page showing that day's note can show them */
    private val listeners = mutableListOf<(LocalDate, String) -> Unit>()

    fun addListener(listener: (LocalDate, String) -> Unit) { listeners += listener }
    fun removeListener(listener: (LocalDate, String) -> Unit) { listeners -= listener }

    /** Told when [pending] changes */
    private val pendingListeners = mutableListOf<() -> Unit>()

    fun addPendingListener(listener: () -> Unit) { pendingListeners += listener }
    fun removePendingListener(listener: () -> Unit) { pendingListeners -= listener }

    private val main = Handler(Looper.getMainLooper())
    private val background = Executors.newSingleThreadExecutor()

    /** Recordings waiting their turn: one is written out at a time */
    private class Job(val date: LocalDate?, val file: File, val keepOnFailure: Boolean, val heard: List<String>?, val done: ((String?) -> Unit)?) {
        var dropped = false
    }

    private val queue = ArrayDeque<Job>()
    private var busy = false
    private var current: Job? = null
    private var halt: (() -> Unit)? = null

    fun drop(file: File) {
        val running = current?.takeIf { it.file == file }
        if (running != null) {
            running.dropped = true
            halt?.invoke()
            return
        }
        queue.removeAll { it.file == file }
        dropped(file)
    }

    private fun dropped(file: File) {
        file.delete()
        synchronized(working) { working -= file.name }
        pendingChanged()
    }

    val writing get() = queue.size + (if (busy) 1 else 0) + if (LiveDictation.writing) 1 else 0

    private var delivering = false

    val transcribing get() = queue.any { it.heard == null } || (busy && !delivering)

    fun pendingChanged() = pendingListeners.toList().forEach { it() }

    fun resume(context: Context) {
        if (!busy && queue.isNotEmpty()) next(context.applicationContext)
    }

    private fun add(job: Job) = if (job.heard != null) queue.addFirst(job) else queue.addLast(job)

    fun writeOut(context: Context, date: LocalDate, file: File, heard: List<String>? = null, done: ((String?) -> Unit)? = null) {
        val app = context.applicationContext
        synchronized(working) { working += file.name }
        add(Job(date, file, keepOnFailure = true, heard = heard, done = done))
        pendingChanged()
        if (!busy) next(app)
    }

    private var silentFile: String? = null

    fun nothingHeardIn(file: File) = file.name == silentFile

    fun textOnly(context: Context, file: File, keepOnFailure: Boolean = false, heard: List<String>? = null, done: (String?) -> Unit) {
        val app = context.applicationContext
        synchronized(working) { working += file.name }
        add(Job(null, file, keepOnFailure, heard, done))
        pendingChanged()
        if (!busy) next(app)
    }

    private fun next(app: Context) {
        if (LiveDictation.running && queue.firstOrNull()?.heard == null) {
            busy = false
            pendingChanged()
            return
        }
        val job = queue.removeFirstOrNull()
        current = job
        if (job == null) {
            busy = false
            pendingListeners.toList().forEach { it() }
            return
        }
        val file = job.file
        val done = job.done
        busy = true
        delivering = job.heard != null
        fun failed() {
            if (!job.keepOnFailure) file.delete()
            synchronized(working) { working -= file.name }
            tell(app, file, R.string.voice_no_text, Toast.LENGTH_LONG)
            done?.invoke(null)
            pendingListeners.toList().forEach { it() }
            next(app)
        }
        if (!file.exists()) {
            synchronized(working) { working -= file.name }
            done?.invoke(null)
            return next(app)
        }
        val date = job.date
        if (job.heard != null) return if (date == null) textOut(app, job, job.heard) else add(app, date, file, job.heard, done)
        if (!canTranscribe(app)) return failed()
        tell(app, file, R.string.voice_writing)
        transcribeBest(app, file, { job.dropped }) { parts ->
            when {
                job.dropped -> {
                    dropped(file)
                    next(app)
                }
                parts == null -> failed()
                date == null -> textOut(app, job, parts)
                else -> add(app, date, file, parts, done)
            }
        }
    }

    private fun textOut(app: Context, job: Job, segments: List<String>) {
        background.execute {
            val text = Transcript.raw(segments)
            main.post {
                if (job.dropped) {
                    dropped(job.file)
                    return@post next(app)
                }
                if (!job.keepOnFailure || text.isNotEmpty()) job.file.delete()
                if (text.isEmpty()) tell(app, job.file, R.string.voice_nothing_heard)
                synchronized(working) { working -= job.file.name }
                silentFile = job.file.name.takeIf { text.isEmpty() }
                job.done?.invoke(text.ifEmpty { null })
                pendingListeners.toList().forEach { it() }
                next(app)
            }
        }
    }

    /** [segments], as they were heard, added to [date]'s note, and the recording deleted */
    private fun add(app: Context, date: LocalDate, file: File, segments: List<String>, done: ((String?) -> Unit)?) {
        background.execute {
            val text = Transcript.raw(segments)
            main.post {
                if (text.isNotEmpty()) {
                    val store = MoodStore(app)
                    val now = store.load().days[date.toString()]?.note.orEmpty().trim()
                    val note = if (now.isEmpty()) text else now + "\n\n" + text
                    store.setNote(date, note)
                    listeners.toList().forEach { it(date, text) }
                    JournalSummaries.refreshLater(app, date)
                    Toast.makeText(app, if (date == LocalDate.now()) R.string.voice_added else R.string.voice_added_day, Toast.LENGTH_SHORT).show()
                } else Toast.makeText(app, R.string.voice_nothing_heard, Toast.LENGTH_SHORT).show()
                file.delete()
                synchronized(working) { working -= file.name }
                done?.invoke(text.ifEmpty { null })
                pendingListeners.toList().forEach { it() }
                next(app)
            }
        }
    }
}
