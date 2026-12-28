package app.olauncher.t3

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

object AlmanacSync {

    private const val LOOKS = "almanac"
    private const val SOUNDS = "almanac-sounds"
    private const val MOST_BYTES = 1024 * 1024
    private const val AGAIN_MS = 60_000L

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val opening = AtomicBoolean(false)
    @Volatile private var lookedAt = 0L

    private fun api(context: Context): T3Api? = T3Store(context).let { s -> s.server?.let { server -> s.token?.let { T3Api(server, it) } } }

    fun heard(context: Context, news: AlmanacNews?) {
        news ?: return
        if (AlmanacRules.asks(news, AlmanacStore.asked(context), AlmanacStore.unfinished(context))) enqueue(context, sounds = false, news.mark)
    }

    private fun enqueue(context: Context, sounds: Boolean, mark: String? = null) {
        val wifi = sounds && AlmanacStore.download(context) == AlmanacStore.WIFI
        val work = OneTimeWorkRequestBuilder<AlmanacWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .setInputData(workDataOf(AlmanacWorker.SOUNDS to sounds, AlmanacWorker.MARK to mark))
            .build()
        runCatching { WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(if (sounds) SOUNDS else LOOKS, ExistingWorkPolicy.KEEP, work) }
    }

    private fun soundsNow(context: Context): Boolean {
        if (AlmanacStore.download(context) == AlmanacStore.ANY) return true
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    fun opened(context: Context) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        if (now - lookedAt in 0 until AGAIN_MS || !opening.compareAndSet(false, true)) return
        lookedAt = now
        worker.execute {
            try {
                run(app, sounds = false)
                if (AlmanacStore.unfinished(app)) enqueue(app, sounds = true)
            } finally {
                opening.set(false)
            }
        }
    }

    fun background(context: Context, sounds: Boolean, mark: String?): Boolean {
        val done = run(context, sounds)
        if (done && mark != null) AlmanacStore.setAsked(context, mark)
        if (!sounds && done && AlmanacStore.unfinished(context)) enqueue(context, sounds = true)
        return done
    }

    @Synchronized
    private fun run(context: Context, sounds: Boolean): Boolean {
        val api = api(context) ?: return true
        return try {
            looks(context, api)
            if (sounds) sounds(context, api)
            true
        } catch (e: T3Failure) {
            e.status in 400..499 && e.status != 408 && e.status != 429
        } catch (_: Exception) {
            false
        }
    }

    private fun looks(context: Context, api: T3Api) {
        val before = AlmanacStore.index(context)
        val body = api.almanac(before.stamp)
        val list = AlmanacList.parse(body) ?: return
        AlmanacStore.keepBack(context, AlmanacBack.parse(body))
        var index = before.merged(list, whole = before.stamp == null)
        if (index != before) AlmanacStore.keep(context, index)
        for (entry in index.toDraw()) {
            val body = try {
                api.almanacCharacter(entry.number)
            } catch (e: T3Failure) {
                if (e.status == 404) continue
                throw e
            }
            val character = AlmanacStore.keepCharacter(context, body) ?: continue
            index = index.copy(drawn = index.drawn + (entry.number to entry.changedAt),
                done = if (character.sounds.isEmpty()) index.done + (entry.number to entry.changedAt) else index.done)
            AlmanacStore.keep(context, index)
        }
    }

    private fun sounds(context: Context, api: T3Api) {
        for (entry in AlmanacStore.index(context).toHear()) {
            val character = AlmanacStore.character(context, entry.number) ?: continue
            for (sound in character.sounds.values) if (AlmanacStore.sound(context, sound.id) == null) {
                if (!soundsNow(context)) return
                try {
                    fetch(context, api, sound.id)
                } catch (e: T3Failure) {
                    if (e.status != 404) throw e
                } catch (_: IllegalStateException) {
                }
            }
            val index = AlmanacStore.index(context)
            AlmanacStore.keep(context, index.copy(done = index.done + (entry.number to entry.changedAt)))
        }
    }

    private fun fetch(context: Context, api: T3Api, id: String): File {
        val bytes = AvatarSounds.kept(context, id)?.readBytes() ?: api.avatarSound(id).bytes
        check(bytes.size in 1..MOST_BYTES)
        check(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == id)
        return AlmanacStore.keepSound(context, id, bytes)
    }

    fun bringBack(context: Context, number: Int?, done: (T3Failure?) -> Unit) {
        val app = context.applicationContext
        thread(name = "almanac-back") {
            val failure = try {
                AlmanacStore.keepBack(app, AlmanacBack.parse((api(app) ?: throw T3Failure(401, "")).avatarBack(number)))
                null
            } catch (e: T3Failure) {
                e
            }
            if (failure == null) T3AssistantStore.refresh(app)
            main.post { done(failure) }
        }
    }

    fun sound(context: Context, id: String, done: (File?) -> Unit) {
        val app = context.applicationContext
        AlmanacStore.sound(app, id)?.let { return done(it) }
        worker.execute {
            val file = runCatching { fetch(app, api(app)!!, id) }.getOrNull()
            main.post { done(file) }
        }
    }
}

class AlmanacWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result = when {
        AlmanacSync.background(applicationContext, inputData.getBoolean(SOUNDS, false), inputData.getString(MARK)) -> Result.success()
        runAttemptCount >= MOST_TRIES -> Result.failure()
        else -> Result.retry()
    }

    companion object {
        const val SOUNDS = "sounds"
        const val MARK = "mark"
        private const val MOST_TRIES = 5
    }
}
