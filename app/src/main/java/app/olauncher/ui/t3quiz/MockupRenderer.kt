package app.olauncher.ui.t3quiz

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream

/**
 * Draws a mockup's HTML (written by an agent, so never trusted) as a still picture. It's loaded in an off-screen
 * WebView with everything switched off: no JavaScript, no file, content or storage access, no network, every
 * sub-request answered empty, every navigation refused. One page is drawn at a time, with a timeout and a cap on
 * the picture's size; it's captured with a software layer once the page says it has been painted. Anything that
 * goes wrong gives null: the option is shown without its picture.
 *
 * Call on the main thread; [done] runs on it too.
 */
class MockupRenderer(context: Context) {

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Job>()
    private var busy = false
    private var hostRef: java.lang.ref.WeakReference<ViewGroup>? = null

    var host: ViewGroup?
        get() = hostRef?.get()
        set(value) { hostRef = value?.let { java.lang.ref.WeakReference(it) } }

    private class Job(val html: String, val widthDp: Int, val heightDp: Int, val done: (Bitmap?) -> Unit)

    /** Draws [html] on a page [widthDp] by [heightDp] CSS pixels; [done] gets the picture, or null */
    fun render(html: String, widthDp: Int, heightDp: Int, done: (Bitmap?) -> Unit) {
        queue.addLast(Job(html, widthDp.coerceIn(MIN_DP, MAX_DP), heightDp.coerceIn(MIN_DP, MAX_DP), done))
        next()
    }

    private fun next() {
        if (busy) return
        val job = queue.removeFirstOrNull() ?: return
        busy = true
        runCatching { draw(job) }.onFailure { finish(job, null, null) }
    }

    private fun finish(job: Job, web: WebView?, bitmap: Bitmap?) {
        // Destroyed after the callback that called this has returned (a WebView can't go from inside its own callback)
        web?.let { w -> main.post { runCatching { (w.parent as? ViewGroup)?.removeView(w); w.stopLoading(); w.destroy() } } }
        busy = false
        job.done(bitmap)
        next()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun draw(job: Job) {
        val scale = scaleFor(job.widthDp, job.heightDp, app.resources.displayMetrics.density)
        val width = (job.widthDp * scale).toInt()
        val height = (job.heightDp * scale).toInt()
        val web = WebView(app)
        var over = false
        val end = { bitmap: Bitmap? -> if (!over) { over = true; main.removeCallbacksAndMessages(web); finish(job, web, bitmap) } }
        web.apply {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            setBackgroundColor(Color.WHITE)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            settings.apply {
                javaScriptEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                domStorageEnabled = false
                @Suppress("DEPRECATION") databaseEnabled = false
                blockNetworkLoads = true
                blockNetworkImage = true
                loadsImagesAutomatically = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setSupportZoom(false)
                builtInZoomControls = false
                setGeolocationEnabled(false)
                @Suppress("DEPRECATION") allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION") allowUniversalAccessFromFileURLs = false
                @Suppress("DEPRECATION") savePassword = false
            }
            setInitialScale((scale * 100).toInt())
            webViewClient = object : WebViewClient() {
                /** Every sub-request (pictures, styles, frames) gets nothing back; the page itself is in memory */
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    if (request.isForMainFrame) null else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

                /** No link, redirect or form takes the page anywhere */
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                override fun onPageFinished(view: WebView, url: String?) {
                    if (over) return
                    // Painted: the capture waits for the page's first visual state
                    runCatching {
                        view.postVisualStateCallback(1L, object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                if (over) return
                                end(capture(view, width, height))
                            }
                        })
                    }.onFailure { end(null) }
                }

                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                    end(null)
                    return true
                }
            }
        }
        val parent = host?.takeIf { it.isAttachedToWindow }
        if (parent != null) parent.addView(web, 0, ViewGroup.LayoutParams(width, height))
        else {
            web.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            web.layout(0, 0, width, height)
        }
        main.postAtTime({ end(null) }, web, android.os.SystemClock.uptimeMillis() + TIMEOUT_MS)
        web.loadDataWithBaseURL("about:blank", job.html, "text/html", "utf-8", null)
    }

    private fun capture(web: WebView, width: Int, height: Int): Bitmap? = runCatching {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        web.draw(Canvas(bitmap))
        if (isBlank(bitmap)) { bitmap.recycle(); null } else bitmap
    }.getOrNull()

    companion object {
        /**
         * The first WebView of the process drops the activity's night mode (the whole launcher goes dark text on dark),
         * so it is made here, before the quiz is drawn, and the caller puts the theme back. True when this call made it.
         */
        fun warmUp(context: Context): Boolean {
            if (warmed) return false
            warmed = true
            runCatching { WebView(context.applicationContext).destroy() }
            return true
        }

        private var warmed = false

        private const val MIN_DP = 120
        private const val MAX_DP = 1600
        private const val TIMEOUT_MS = 8_000L

        /** The most pixels a picture may have (about 16 MB drawn) */
        const val MAX_PIXELS = 4_000_000

        /** The most pixels along one side */
        const val MAX_SIDE = 2400

        /** How much bigger than CSS pixels a [widthDp] by [heightDp] page is drawn: the screen's density up to 2, less to stay under the caps */
        fun scaleFor(widthDp: Int, heightDp: Int, density: Float): Float {
            var scale = density.coerceIn(1f, 2f)
            val bySide = MAX_SIDE.toFloat() / maxOf(widthDp, heightDp)
            val byPixels = Math.sqrt(MAX_PIXELS.toDouble() / (widthDp.toDouble() * heightDp)).toFloat()
            scale = minOf(scale, bySide, byPixels)
            return scale.coerceAtLeast(0.25f)
        }

        fun isBlank(bitmap: Bitmap): Boolean {
            val w = bitmap.width
            val h = bitmap.height
            if (w <= 0 || h <= 0) return true
            val first = bitmap.getPixel(0, 0)
            val steps = 24
            for (i in 0..steps) for (j in 0..steps) {
                val px = bitmap.getPixel(((w - 1) * i) / steps, ((h - 1) * j) / steps)
                if (px != first) return false
            }
            return true
        }

        /** An image body (png, jpg, webp, gif, svg isn't one of them) decoded under the caps; null when it isn't a picture */
        fun decodeImage(bytes: ByteArray): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / sample > MAX_SIDE || bounds.outHeight / sample > MAX_SIDE ||
                bounds.outWidth.toLong() / sample * (bounds.outHeight / sample) > MAX_PIXELS) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }
}
