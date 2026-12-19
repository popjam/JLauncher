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

    private class Job(
        val html: String,
        val widthDp: Int,
        val heightDp: Int,
        val done: (Bitmap?) -> Unit,
        val measured: Boolean = false,
        val crop: IntArray? = null,
    )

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

    private fun finish(job: Job, web: WebView?, bitmap: Bitmap?) = release(web) { job.done(bitmap) }

    private fun release(web: WebView?, then: () -> Unit) {
        web?.let { w -> main.post { runCatching { (w.parent as? ViewGroup)?.removeView(w); w.stopLoading(); w.destroy() } } }
        busy = false
        then()
        next()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun draw(job: Job) {
        val scale = scaleFor(job.widthDp, job.heightDp, app.resources.displayMetrics.density)
        val width = (job.widthDp * scale).toInt()
        val height = (job.heightDp * scale).toInt()
        val web = SizedWebView(app)
        var over = false
        val end = { bitmap: Bitmap? -> if (!over) { over = true; main.removeCallbacksAndMessages(web); finish(job, web, bitmap) } }
        val redo = { again: Job -> if (!over) { over = true; main.removeCallbacksAndMessages(web); release(web) { queue.addFirst(again) } } }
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
                    val sized = view as SizedWebView
                    runCatching {
                        view.postVisualStateCallback(1L, object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                if (over) return
                                val fit = if (job.measured) null else grownSize(
                                    kotlin.math.ceil(sized.contentWidth() / scale).toInt(),
                                    kotlin.math.ceil(sized.contentHeightPx() / scale).toInt(),
                                    job.widthDp, job.heightDp)
                                if (fit != null) return redo(Job(job.html, fit.first, fit.second, job.done, measured = true))
                                val shot = capture(view, width, height)
                                if (shot == null || job.crop != null) return end(shot?.let { cropped(it, job.crop) })
                                val px = IntArray(shot.width * shot.height)
                                shot.getPixels(px, 0, shot.width, 0, 0, shot.width, shot.height)
                                if (!BlankEdges.has(px, SENTINEL)) return end(shot)
                                val area = BlankEdges.content(px, shot.width, shot.height, SENTINEL)
                                shot.recycle()
                                if (area == null) end(null)
                                else redo(Job(job.html, job.widthDp, job.heightDp, job.done, measured = true, crop = area))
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
        if (parent != null) {
            web.translationX = -(width + parent.width + OUT_OF_SIGHT_PX).toFloat()
            parent.addView(web, 0, ViewGroup.LayoutParams(width, height))
        }
        else {
            web.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            web.layout(0, 0, width, height)
        }
        main.postAtTime({ end(null) }, web, android.os.SystemClock.uptimeMillis() + TIMEOUT_MS)
        web.loadDataWithBaseURL("about:blank", withoutMargin(job.html, marked = job.crop == null), "text/html", "utf-8", null)
    }

    private class SizedWebView(context: Context) : WebView(context) {
        fun contentWidth() = computeHorizontalScrollRange()
        fun contentHeightPx() = computeVerticalScrollRange()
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
        private const val GROW_SLACK = 2
        private const val OUT_OF_SIGHT_PX = 100

        const val SENTINEL = 0xFFFE01FD.toInt()

        fun withoutMargin(html: String, marked: Boolean = false): String {
            val doctype = Regex("^\\uFEFF?\\s*<!doctype[^>]*>", RegexOption.IGNORE_CASE).find(html)
            val rest = doctype?.let { html.substring(it.range.last + 1) } ?: html
            val mark = if (marked) "html{background:#fe01fd}" else ""
            return "<!doctype html><meta charset=\"utf-8\"><style>html,body{margin:0}$mark</style>$rest"
        }

        fun cropped(bitmap: Bitmap, area: IntArray?): Bitmap {
            if (area == null) return bitmap
            val l = area[0].coerceIn(0, bitmap.width - 1)
            val t = area[1].coerceIn(0, bitmap.height - 1)
            val r = area[2].coerceIn(l + 1, bitmap.width)
            val b = area[3].coerceIn(t + 1, bitmap.height)
            if (l == 0 && t == 0 && r == bitmap.width && b == bitmap.height) return bitmap
            val out = runCatching { Bitmap.createBitmap(bitmap, l, t, r - l, b - t) }.getOrNull() ?: return bitmap
            if (out !== bitmap) bitmap.recycle()
            return out
        }

        fun grownSize(contentWidth: Int, contentHeight: Int, width: Int, height: Int): Pair<Int, Int>? {
            if (contentWidth <= width + GROW_SLACK && contentHeight <= height + GROW_SLACK) return null
            val w = maxOf(width, contentWidth).coerceAtMost(MAX_DP)
            val h = maxOf(height, contentHeight).coerceAtMost(MAX_DP)
            return if (w == width && h == height) null else w to h
        }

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

object BlankEdges {
    private const val TOLERANCE = 6

    private fun near(a: Int, b: Int): Boolean =
        Math.abs((a ushr 16 and 0xFF) - (b ushr 16 and 0xFF)) <= TOLERANCE &&
            Math.abs((a ushr 8 and 0xFF) - (b ushr 8 and 0xFF)) <= TOLERANCE &&
            Math.abs((a and 0xFF) - (b and 0xFF)) <= TOLERANCE

    fun has(px: IntArray, colour: Int): Boolean = px.any { near(it, colour) }

    private fun rowBlank(px: IntArray, w: Int, y: Int, x0: Int, x1: Int, c: Int): Boolean {
        for (x in x0 until x1) if (!near(px[y * w + x], c)) return false
        return true
    }

    private fun columnBlank(px: IntArray, w: Int, x: Int, y0: Int, y1: Int, c: Int): Boolean {
        for (y in y0 until y1) if (!near(px[y * w + x], c)) return false
        return true
    }

    fun content(px: IntArray, w: Int, h: Int, colour: Int): IntArray? {
        if (w <= 0 || h <= 0 || px.size < w * h) return null
        var top = 0
        var bottom = h
        var left = 0
        var right = w
        while (top < bottom && rowBlank(px, w, top, left, right, colour)) top++
        if (top >= bottom) return null
        while (bottom - 1 > top && rowBlank(px, w, bottom - 1, left, right, colour)) bottom--
        while (left < right && columnBlank(px, w, left, top, bottom, colour)) left++
        while (right - 1 > left && columnBlank(px, w, right - 1, top, bottom, colour)) right--
        return intArrayOf(left, top, right, bottom)
    }
}
