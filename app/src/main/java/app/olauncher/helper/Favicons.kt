package app.olauncher.helper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Websites' icons for the Apps and websites page: each fetched once from the site itself (no third
 * party sees which sites are blocked) and kept on the phone. A site whose icon can't be had is tried
 * again after a week.
 */
object Favicons {

    private const val RETRY_MS = 7L * 24 * 60 * 60 * 1000

    private val memory = ConcurrentHashMap<String, Bitmap>()
    private val fetching = ConcurrentHashMap.newKeySet<String>()

    private fun dir(context: Context) = File(context.filesDir, "favicons").apply { mkdirs() }
    private fun file(context: Context, host: String) = File(dir(context), host.replace(Regex("[^a-z0-9.-]"), "_") + ".png")
    private fun missing(context: Context, host: String) = File(dir(context), host.replace(Regex("[^a-z0-9.-]"), "_") + ".none")

    /** The site's icon if it's been fetched, else null; [then] runs on the main thread once a fetch brings one */
    fun get(context: Context, host: String, then: () -> Unit): Bitmap? {
        memory[host]?.let { return it }
        val file = file(context, host)
        if (file.exists()) BitmapFactory.decodeFile(file.path)?.let { memory[host] = it; return it }
        val none = missing(context, host)
        if (none.exists() && System.currentTimeMillis() - none.lastModified() < RETRY_MS) return null
        if (!fetching.add(host)) return null
        val app = context.applicationContext
        thread {
            try {
                val icon = listOf("https://$host/favicon.ico", "https://www.$host/favicon.ico", "https://$host/apple-touch-icon.png")
                    .firstNotNullOfOrNull { load(it) }
                if (icon != null) {
                    file(app, host).outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    memory[host] = icon
                    android.os.Handler(android.os.Looper.getMainLooper()).post(then)
                } else missing(app, host).writeText("")
            } catch (e: Exception) {
                runCatching { missing(app, host).writeText("") }
            } finally {
                fetching.remove(host)
            }
        }
        return null
    }

    private fun load(url: String): Bitmap? = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.instanceFollowRedirects = true
        try {
            if (connection.responseCode != 200) return null
            val bytes = connection.inputStream.use { it.readBytes() }
            if (bytes.size > 512 * 1024) return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.takeIf { it.width >= 8 }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}
