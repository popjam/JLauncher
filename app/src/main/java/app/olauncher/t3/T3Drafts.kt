package app.olauncher.t3

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import app.olauncher.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * The drafts (one per project, `reply:<thread>` per thread replied to) and the hand-set orders (projects, skills), kept in
 * their own prefs file. Every change goes through here, so a file copied in the background and text typed on the page
 * never overwrite each other; listeners hear of each change on the main thread.
 */
object T3Drafts {

    private const val FILE = "t3drafts"
    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(String) -> Unit>()

    fun addListener(l: (String) -> Unit) { listeners += l }
    fun removeListener(l: (String) -> Unit) { listeners -= l }

    private fun prefs(context: Context): SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** A reply's draft key */
    fun replyKey(threadId: String) = "reply:$threadId"

    fun get(context: Context, key: String): T3Draft = synchronized(lock) {
        val all = JSONObject(prefs(context).getString("drafts", "{}") ?: "{}")
        all.optJSONObject(key)?.let { return T3Draft.of(it) }
        // An older build kept the text alone
        T3Draft(text = T3Store(context).draft(key))
    }

    /** Changes [key]'s draft with [change]; the new one */
    fun update(context: Context, key: String, change: (T3Draft) -> T3Draft): T3Draft {
        val next = synchronized(lock) {
            val p = prefs(context)
            val all = JSONObject(p.getString("drafts", "{}") ?: "{}")
            val now = all.optJSONObject(key)?.let { T3Draft.of(it) } ?: T3Draft(text = T3Store(context).draft(key))
            val next = change(now)
            if (next == now && all.has(key)) return now
            if (next.isEmpty) all.remove(key) else all.put(key, next.json())
            p.edit().putString("drafts", all.toString()).apply()
            T3Store(context).let { s -> if (s.draft(key).isNotEmpty()) s.setDraft(key, "") }
            next
        }
        main.post { listeners.forEach { it(key) } }
        // The Added and skills lists show it
        app.olauncher.ui.DataLists.changed()
        return next
    }

    fun dropAll(context: Context, prefix: String) {
        val keys = synchronized(lock) {
            JSONObject(prefs(context).getString("drafts", "{}") ?: "{}").keys().asSequence().filter { it.startsWith(prefix) }.toList()
        }
        keys.forEach { key ->
            T3Files.delete(get(context, key).files)
            update(context, key) { T3Draft() }
        }
    }

    fun allPaths(context: Context): Set<String> = synchronized(lock) {
        val all = JSONObject(prefs(context).getString("drafts", "{}") ?: "{}")
        all.keys().asSequence().flatMap { k -> T3Draft.of(all.optJSONObject(k)).files.mapNotNull { it.path } }.toSet()
    }

    // --- Hand-set orders ---

    fun projectOrder(context: Context): List<String> = strings(prefs(context).getString("projectOrder", null))
    fun setProjectOrder(context: Context, keys: List<String>) = prefs(context).edit().putString("projectOrder", JSONArray(keys).toString()).apply()

    fun skillOrder(context: Context): List<String> = strings(prefs(context).getString("skillOrder", null))
    fun setSkillOrder(context: Context, names: List<String>) = prefs(context).edit().putString("skillOrder", JSONArray(names).toString()).apply()

    private fun strings(json: String?): List<String> = runCatching {
        val a = JSONArray(json ?: "[]")
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    // --- Settings › Projects › T3: Summary cards ---

    /** Summary cards: Per heading (a card per heading of the full text) rather than One card */
    fun perHeading(context: Context): Boolean = prefs(context).getBoolean("summaryPerHeading", false)
    fun setPerHeading(context: Context, on: Boolean) = prefs(context).edit().putBoolean("summaryPerHeading", on).apply()

    // --- Summaries opened: the item kept by key, so the page reads it from here, not from its arguments ---

    fun keepItem(context: Context, item: T3Item) = keepItem(context, item.key, T3ItemJson.of(item))

    /** Keeps [item]'s JSON as the inbox sent it (the last 20) */
    fun keepItem(context: Context, key: String, item: JSONObject) = synchronized(lock) {
        val p = prefs(context)
        val all = runCatching { JSONArray(p.getString("items", "[]")) }.getOrDefault(JSONArray())
        val next = JSONArray()
        for (i in 0 until all.length()) all.optJSONObject(i)?.takeIf { it.optString("k") != key }?.let { next.put(it) }
        next.put(JSONObject().put("k", key).put("item", item))
        val start = (next.length() - 20).coerceAtLeast(0)
        val kept = JSONArray()
        for (i in start until next.length()) kept.put(next.get(i))
        p.edit().putString("items", kept.toString()).apply()
    }

    fun keptItem(context: Context, key: String): T3Item? = synchronized(lock) {
        val all = runCatching { JSONArray(prefs(context).getString("items", "[]")) }.getOrDefault(JSONArray())
        for (i in all.length() - 1 downTo 0) {
            val o = all.optJSONObject(i) ?: continue
            if (o.optString("k") == key) return runCatching { T3Models.item(o.getJSONObject("item")) }.getOrNull()
        }
        null
    }
}

/**
 * The phone's copies of added images and files (`files/t3/`): images shrunk to about 2000 px as JPEG, others copied as
 * they are. Copies no draft or queued send holds are deleted by [sweep]. Everything here blocks: off the main thread.
 */
object T3Files {

    /** A copy made: the item to add, or why it wasn't */
    sealed class Result {
        class Added(val item: T3Added) : Result()
        class Refused(val why: T3AddRefusal) : Result()
        /** [message]: a string resource (never an exception's own text) */
        class Failed(@androidx.annotation.StringRes val message: Int) : Result()
    }

    fun dir(context: Context): File = File(context.applicationContext.filesDir, "t3").apply { mkdirs() }

    /** A new file for a photo the camera takes ([dir], served to the camera through the FileProvider) */
    fun newPhoto(context: Context): File = File(dir(context), "photo-${System.currentTimeMillis()}.jpg")

    /** Copies [uri] for [draft] (images shrunk); refused past the count or size limit */
    fun copy(context: Context, uri: Uri, draft: T3Draft): Result {
        if (draft.files.size >= T3Draft.MAX_FILES) return Result.Refused(T3AddRefusal.TOO_MANY)
        val app = context.applicationContext
        val resolver = app.contentResolver
        var name = "file"
        var size = -1L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        if (uri.scheme == "file") uri.lastPathSegment?.let { name = it }
        val mime = resolver.getType(uri) ?: guessMime(name)
        return try {
            if (T3FileRules.raster(mime)) shrink(app, uri, name, draft)
            else {
                if (size > T3Draft.MAX_FILE_BYTES) return Result.Refused(T3AddRefusal.TOO_LARGE)
                val picture = T3FileRules.picture(mime)
                val out = File(dir(app), "${UUID.randomUUID()}-${safe(name)}")
                // The size may be unknown (or wrong): the copy stops past the limit rather than filling the phone
                val copied = try {
                    resolver.openInputStream(uri)?.use { input -> out.outputStream().use { T3FileRules.copyBounded(input, it, T3Draft.MAX_FILE_BYTES) } }
                } catch (e: Exception) {
                    out.delete()
                    throw e
                } ?: run { out.delete(); return Result.Failed(R.string.t3p_cant_read) }
                if (copied < 0) { out.delete(); return Result.Refused(T3AddRefusal.TOO_LARGE) }
                T3DraftRules.refusal(draft, copied, image = picture)?.let { out.delete(); return Result.Refused(it) }
                Result.Added(T3Added(UUID.randomUUID().toString(), if (picture) T3Added.Kind.IMAGE else T3Added.Kind.FILE,
                    name, out.absolutePath, mime, copied))
            }
        } catch (e: SecurityException) {
            Result.Failed(R.string.t3p_cant_read)
        } catch (e: java.io.IOException) {
            Result.Failed(R.string.t3p_cant_read)
        } catch (e: Exception) {
            Result.Failed(R.string.t3p_cant_add)
        }
    }

    /** A photo the camera wrote to [file]: shrunk like any image (the original is deleted) */
    fun photo(context: Context, file: File, draft: T3Draft): Result {
        val r = copy(context, Uri.fromFile(file), draft)
        file.delete()
        return r
    }

    private fun shrink(context: Context, uri: Uri, name: String, draft: T3Draft): Result {
        val resolver = context.contentResolver
        val imagePx = T3PhoneSettings.imagePx(context)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return Result.Failed(R.string.t3p_not_image)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= imagePx) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: return Result.Failed(R.string.t3p_not_image)
        val rotation = runCatching {
            resolver.openInputStream(uri)?.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }
        }.getOrNull() ?: 1
        val degrees = when (rotation) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val longest = maxOf(decoded.width, decoded.height)
        val scale = if (longest > imagePx) imagePx.toFloat() / longest else 1f
        val m = Matrix().apply { postScale(scale, scale); postRotate(degrees) }
        val bitmap = if (scale != 1f || degrees != 0f) Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true) else decoded
        val base = name.substringBeforeLast('.').ifBlank { "image" }
        val outName = "$base.jpg"
        val out = File(dir(context), "${UUID.randomUUID()}-${safe(outName)}")
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (bitmap !== decoded) bitmap.recycle()
        decoded.recycle()
        val bytes = out.length()
        T3DraftRules.refusal(draft, bytes, image = true)?.let { out.delete(); return Result.Refused(it) }
        return Result.Added(T3Added(UUID.randomUUID().toString(), T3Added.Kind.IMAGE, outName, out.absolutePath, "image/jpeg", bytes))
    }

    private fun safe(name: String) = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(80)

    fun guessMime(name: String): String =
        android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    /** Deletes [items]' copies */
    fun delete(items: List<T3Added>) = items.forEach { a -> a.path?.let { runCatching { File(it).delete() } } }

    /** Deletes copies nothing holds any more, older than a few minutes (one being added right now is kept) */
    fun sweep(context: Context) {
        val keep = T3Drafts.allPaths(context) + T3Outbox.allPaths(context)
        val cutoff = System.currentTimeMillis() - 10 * 60_000L
        dir(context).listFiles()?.forEach { f -> if (f.isFile && f.absolutePath !in keep && f.lastModified() < cutoff) f.delete() }
    }
}
