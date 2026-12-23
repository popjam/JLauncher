package app.olauncher.t3

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

object T3MediaCache {

    /** The longest edge asked of the computer for pictures shown in a reply */
    const val SMALL_PX = 1440
    private const val WEB_MAX = 20L * 1024 * 1024
    private const val LOCAL_MAX = 50L * 1024 * 1024
    private const val CONNECT_MS = 8_000
    private const val READ_MS = 60_000

    /** One picture or file of one reply */
    data class Ref(val env: String?, val threadId: String, val turnId: String?, val media: T3Media)

    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    /** Pictures drawn lately, by file and size (an eighth of the app's memory) */
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    /** Loads asked for and not done yet: their callers wait together */
    private val waiting = HashMap<String, MutableList<(Bitmap?) -> Unit>>()

    @Volatile private var pruned = false

    fun dir(context: Context): File = File(context.applicationContext.filesDir, "t3-reply-media").apply { mkdirs() }

    private fun file(context: Context, ref: Ref, variant: T3ReplyMedia.Variant) =
        File(dir(context), T3ReplyMedia.cacheName(ref.env, ref.threadId, ref.turnId, ref.media.source, variant))

    /** The copy kept already: the original, or for a shown picture the small one too */
    fun cached(context: Context, ref: Ref, original: Boolean): File? {
        val variants = if (original) listOf(T3ReplyMedia.Variant.ORIGINAL) else listOf(T3ReplyMedia.Variant.SMALL, T3ReplyMedia.Variant.ORIGINAL)
        for (v in variants) {
            val f = file(context, ref, v)
            if (f.isFile && f.length() > 0) {
                // Used now: the month starts again
                f.setLastModified(System.currentTimeMillis())
                return f
            }
        }
        return null
    }

    /**
     * The file, fetched when not kept yet (blocks: call off the main thread). [original] = not the computer's shrunk copy.
     * [progress] gets 0–100 while it comes (only when its length is known). Throws [T3Failure].
     */
    fun fetch(context: Context, ref: Ref, original: Boolean, progress: ((Int) -> Unit)? = null): File {
        cached(context, ref, original)?.let { return it }
        pruneSoon(context)
        val app = context.applicationContext
        val dir = dir(app)
        val tmp = File(dir, "${UUID.randomUUID()}.tmp")
        var resized = false
        try {
            if (ref.media.web) {
                web(ref.media.source) { length, input -> save(input, tmp, length, WEB_MAX, progress) }
            } else {
                val api = T3Api.from(app) ?: throw T3Failure(401, "Not signed in")
                val shrink = !original && ref.media.kind == T3MediaKind.IMAGE
                fun read(at: T3Api, env: String?) = at.media(env, ref.threadId, ref.turnId, ref.media.source, if (shrink) SMALL_PX else null) { body, input ->
                    resized = body.resized
                    save(input, tmp, body.length, LOCAL_MAX, progress)
                }
                if (ref.threadId == T3Assistant.ROUTE_KEY) T3Backup.call(app) { at, onBackup -> read(at, ref.env.takeIf { !onBackup }) }
                else read(api, ref.env)
            }
            // Not shrunk is the original, whatever was asked
            val target = file(app, ref, if (resized) T3ReplyMedia.Variant.SMALL else T3ReplyMedia.Variant.ORIGINAL)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            return target
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun save(input: InputStream, out: File, length: Long, max: Long, progress: ((Int) -> Unit)?) {
        if (length > max) throw T3Failure(413, "Too large")
        var done = 0L
        var said = -1
        out.outputStream().use { o ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                done += n
                if (done > max) throw T3Failure(413, "Too large")
                o.write(buf, 0, n)
                if (progress != null && length > 0) {
                    val p = (done * 100 / length).toInt()
                    if (p != said) { said = p; progress(p) }
                }
            }
        }
        if (done == 0L) throw T3Failure(0, "Empty")
    }

    /** A web address, without the phone's token; redirects only to http(s) */
    private fun web(address: String, read: (Long, InputStream) -> Unit) {
        var url = URL(address)
        repeat(5) {
            val conn = try { url.openConnection() as HttpURLConnection } catch (e: Exception) { throw T3Failure(0, e.message ?: "Bad address") }
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = CONNECT_MS
                conn.readTimeout = READ_MS
                conn.setRequestProperty("User-Agent", "JLauncher")
                val status = conn.responseCode
                if (status in 300..399) {
                    val next = conn.getHeaderField("Location") ?: throw T3Failure(status, "HTTP $status")
                    url = URL(url, next)
                    if (url.protocol != "http" && url.protocol != "https") throw T3Failure(status, "Bad address")
                    return@repeat
                }
                if (status !in 200..299) throw T3Failure(status, "HTTP $status")
                conn.inputStream.use { read(conn.contentLengthLong, it) }
                return
            } catch (e: T3Failure) {
                throw e
            } catch (e: Exception) {
                throw T3Failure(0, e.message ?: "Can't load")
            } finally {
                conn.disconnect()
            }
        }
        throw T3Failure(0, "Too many redirects")
    }

    /**
     * The picture of [ref] fitted to [maxPx] on its longest side (a GIF's first frame), fetched if need be; [done] runs on the
     * main thread with null when it can't be had (offline, gone, not a picture)
     */
    fun bitmap(context: Context, ref: Ref, maxPx: Int, done: (Bitmap?) -> Unit) {
        val app = context.applicationContext
        val key = ref.env + "|" + ref.threadId + "|" + ref.turnId + "|" + ref.media.source + "|" + maxPx
        memory.get(key)?.let { return done(it) }
        synchronized(waiting) {
            waiting[key]?.let { it += done; return }
            waiting[key] = mutableListOf(done)
        }
        pool.execute {
            val bitmap = runCatching { decode(fetch(app, ref, original = false), maxPx) }.getOrNull()
            if (bitmap != null) memory.put(key, bitmap)
            val callers = synchronized(waiting) { waiting.remove(key).orEmpty() }
            main.post { callers.forEach { it(bitmap) } }
        }
    }

    /** The picture in memory already (no wait, no flash of grey when a page is built again) */
    fun inMemory(ref: Ref, maxPx: Int): Bitmap? =
        memory.get(ref.env + "|" + ref.threadId + "|" + ref.turnId + "|" + ref.media.source + "|" + maxPx)

    /** [ref]'s file (fetched if need be); [done] on the main thread with the file or the failure */
    fun download(context: Context, ref: Ref, original: Boolean, progress: ((Int) -> Unit)?, done: (File?, T3Failure?) -> Unit) {
        val app = context.applicationContext
        pool.execute {
            val result = runCatching { fetch(app, ref, original) { p -> progress?.let { main.post { it(p) } } } }
            main.post {
                val e = result.exceptionOrNull()
                done(result.getOrNull(), e as? T3Failure ?: e?.let { T3Failure(0, it.message ?: "Can't load") })
            }
        }
    }

    fun decode(file: File, maxPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.let { upright(it, file) }
    }

    private fun upright(bitmap: Bitmap, file: File): Bitmap {
        val degrees = runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            .map(::degreesOf).getOrDefault(0f)
        if (degrees == 0f) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
    }

    private fun degreesOf(orientation: Int): Float = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }

    private fun pruneSoon(context: Context) {
        if (pruned) return
        pruned = true
        val app = context.applicationContext
        pool.execute { runCatching { prune(app) } }
    }

    fun prune(context: Context) {
        val files = dir(context).listFiles().orEmpty()
        val now = System.currentTimeMillis()
        // Half-written files left by a crash
        files.filter { it.name.endsWith(".tmp") && now - it.lastModified() > 60 * 60 * 1000L }.forEach { it.delete() }
        val kept = files.filter { it.isFile && !it.name.endsWith(".tmp") }
        val gone = T3ReplyMedia.toPrune(kept.map { T3ReplyMedia.Cached(it.name, it.length(), it.lastModified()) }, now, T3PhoneSettings.mediaMaxAgeMs(context), T3PhoneSettings.mediaMaxBytes(context)).toSet()
        kept.filter { it.name in gone }.forEach { it.delete() }
    }
}
