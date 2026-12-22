package app.olauncher.ui.t3ui

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Item
import app.olauncher.ui.t3quiz.MockupRenderer
import kotlin.concurrent.thread

class CardPictures(context: Context, private val host: () -> ViewGroup?, private val changed: () -> Unit) {

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val bitmaps = HashMap<String, Bitmap>()
    private val asked = HashSet<String>()
    private var renderer: MockupRenderer? = null

    fun get(item: T3Item, id: String): Bitmap? {
        val key = "${item.key}|$id"
        bitmaps[key]?.let { return it }
        if (!asked.add(key)) return null
        val api = T3AssistantStore.apiFor(app, item.key) ?: return null.also { asked.remove(key) }
        thread(name = "t3-card-picture") {
            val body = runCatching { api.mockup(item.threadId, item.requestId.orEmpty(), id, item.environmentId) }.getOrNull()
            main.post {
                if (body == null) {
                    asked.remove(key)
                    return@post
                }
                val meta = item.quiz?.mockups?.get(id)
                val type = body.contentType.orEmpty().substringBefore(';').trim().lowercase()
                if (meta?.isHtml != true && type != "text/html" && type != "image/svg+xml") return@post settle(key, MockupRenderer.decodeImage(body.bytes))
                var html = String(body.bytes, Charsets.UTF_8)
                if (type == "image/svg+xml") html = "<!doctype html><html><body style=\"margin:0\">$html</body></html>"
                val drawer = renderer ?: MockupRenderer(app).also { renderer = it }
                drawer.host = host()
                drawer.render(html, meta?.width ?: 360, meta?.height ?: 450) { settle(key, it) }
            }
        }
        return null
    }

    private fun settle(key: String, bitmap: Bitmap?) {
        bitmaps[key] = bitmap ?: return
        changed()
    }
}
