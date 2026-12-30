package app.olauncher.ui.t3ui

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.olauncher.R
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.ScreenGrab
import app.olauncher.helper.ScreenSight
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.T3ScreenRules
import app.olauncher.ui.T3Pickers
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal object AddScreen {

    private const val CHECK_WIDTH = 120
    private const val SIGHT_MS = 2_000L
    private const val FROST_MS = 1_200L

    private val waiter = Executors.newSingleThreadExecutor { r -> Thread(r, "early-screen") }

    class Early(private val service: AccessibilityService, private val frosting: ((Bitmap) -> Frost.Picture)?) {
        private val main = Handler(Looper.getMainLooper())
        private val answered = CompletableFuture<Boolean>()
        private val taken = CompletableFuture<Pair<Bitmap, Bitmap>?>()
        private val result = CompletableFuture<ScreenGrab.Result>()

        @Volatile var frost: Frost.Picture? = null
            private set

        val look = ScreenSight.Look { then -> waiter.execute { then(runCatching { answered.get(SIGHT_MS, TimeUnit.MILLISECONDS) }.getOrDefault(false)) } }

        fun start(sight: ScreenSight.Look, cover: (Bitmap) -> Unit) = sight.then { yes ->
            answered.complete(yes)
            if (!yes) return@then
            ScreenGrab.take(service, first = { whole, copy ->
                if (!black(copy)) {
                    cover(whole)
                    frost = frosting?.invoke(copy)
                }
                taken.complete(whole to copy)
                result.complete(ScreenGrab.Result.Shot(copy))
            }) {
                taken.complete(null)
                result.complete(it)
            }
        }

        fun then(first: (whole: Bitmap, copy: Bitmap) -> Unit, done: (ScreenGrab.Result) -> Unit) = waiter.execute {
            runCatching { taken.get(SIGHT_MS, TimeUnit.MILLISECONDS) }.getOrNull()?.let { first(it.first, it.second) }
            val shot = runCatching { result.get(SIGHT_MS, TimeUnit.MILLISECONDS) }.getOrDefault(ScreenGrab.Result.Failed)
            main.post { done(shot) }
        }
    }

    class Unseen(private val key: String, private val handler: Handler) {
        @Volatile private var now = 0
        @Volatile var hidden = false
            private set

        fun take(context: Context, looking: ScreenSight.Look?, hide: () -> Unit, save: Boolean = true, frosted: ((Bitmap) -> Unit)? = null,
                 whole: ((Bitmap) -> Unit)? = null, bubble: Boolean = false, early: Early? = null, show: (added: Boolean) -> Unit): Boolean {
            val app = context.applicationContext
            val mine = ++now
            hidden = false
            val service = MyAccessibilityService.service
            if (service == null || looking == null) return false
            fun reveal(added: Boolean = false) {
                if (!hidden || mine != now) return
                hidden = false
                show(added)
            }
            hidden = true
            hide()
            looking.then { yes ->
                if (!yes || !hidden || mine != now) {
                    handler.post { reveal() }
                    return@then
                }
                quietly(app, key, service, wanted = { mine == now }, save = save, frosted = frosted, whole = whole, bubble = bubble, early = early) { added ->
                    if (hidden) reveal(added) else if (mine == now) now++
                }
            }
            handler.postDelayed({ reveal() }, if (save) SIGHT_MS else FROST_MS)
            return true
        }

        fun cancel() {
            now++
            hidden = false
        }
    }

    fun drop(context: Context, key: String) {
        val app = context.applicationContext
        val id = T3QuickStore.shot(app, key) ?: return
        T3QuickStore.setShot(app, key, null)
        val left = T3Drafts.get(app, key).added.filter { it.id == id }
        if (left.isEmpty()) return
        T3Drafts.update(app, key) { it.minus(id) }
        T3Files.delete(left)
    }

    fun service(context: Context): AccessibilityService? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            context.showToast(context.getString(R.string.t3s_screen_old))
            return null
        }
        return MyAccessibilityService.service ?: null.also { context.showToast(context.getString(R.string.t3s_accessibility_off)) }
    }

    fun take(context: Context, key: String, service: AccessibilityService, done: () -> Unit) {
        val app = context.applicationContext
        ScreenGrab.take(service) { result ->
            when (result) {
                is ScreenGrab.Result.Shot -> save(app, key, result.bitmap)
                ScreenGrab.Result.Off -> app.showToast(app.getString(R.string.t3s_accessibility_off))
                ScreenGrab.Result.Protected -> app.showToast(app.getString(R.string.t3s_screen_protected))
                ScreenGrab.Result.Old -> app.showToast(app.getString(R.string.t3s_screen_old))
                ScreenGrab.Result.Failed -> app.showToast(app.getString(R.string.t3s_screen_failed))
            }
            done()
        }
    }

    fun quietly(context: Context, key: String, service: AccessibilityService, wanted: () -> Boolean, save: Boolean = true,
                frosted: ((Bitmap) -> Unit)? = null, whole: ((Bitmap) -> Unit)? = null, bubble: Boolean = false, early: Early? = null, seen: (added: Boolean) -> Unit) {
        val app = context.applicationContext
        val dark = AtomicBoolean()
        val first = { hardware: Bitmap, copy: Bitmap ->
            dark.set(black(copy))
            if (!dark.get() && whole != null && wanted()) whole(hardware) else if (early == null) hardware.recycle()
            if (!dark.get() && wanted()) frosted?.invoke(copy)
        }
        val done = done@{ result: ScreenGrab.Result ->
            val shot = (result as? ScreenGrab.Result.Shot)?.bitmap ?: return@done seen(false)
            if (!wanted()) return@done shot.recycle()
            if (!save) {
                shot.recycle()
                return@done seen(false)
            }
            T3Pickers.copyInto(app, key, "t3-add-screen") {
                val added = if (dark.get()) null.also { shot.recycle() } else file(app, key, shot) as? T3Files.Result.Added
                when {
                    added == null -> emptyList()
                    !wanted() -> emptyList<T3Files.Result>().also { T3Files.delete(listOf(added.item)) }
                    else -> {
                        T3QuickStore.setShot(app, key, added.item.id)
                        listOf(added)
                    }
                }
            }
            seen(!dark.get())
        }
        if (early != null) early.then(first, done) else ScreenGrab.take(service, bubble, first, done)
    }

    private fun black(bitmap: Bitmap): Boolean {
        val height = (CHECK_WIDTH.toLong() * bitmap.height / bitmap.width).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(bitmap, CHECK_WIDTH, height, true)
        val pixels = IntArray(CHECK_WIDTH * height)
        small.getPixels(pixels, 0, CHECK_WIDTH, 0, 0, CHECK_WIDTH, height)
        if (small !== bitmap) small.recycle()
        return T3ScreenRules.blank(pixels, CHECK_WIDTH, height)
    }

    private fun save(app: Context, key: String, bitmap: Bitmap) = T3Pickers.copyInto(app, key, "t3-add-screen") {
        if (black(bitmap)) {
            bitmap.recycle()
            return@copyInto listOf(T3Files.Result.Failed(R.string.t3s_screen_protected))
        }
        listOf(file(app, key, bitmap))
    }

    private fun file(app: Context, key: String, bitmap: Bitmap): T3Files.Result {
        val dir = File(app.cacheDir, "screen-${System.currentTimeMillis()}").apply { mkdirs() }
        val file = File(dir, app.getString(R.string.t3s_screen_name))
        runCatching { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        bitmap.recycle()
        val result = T3Files.copy(app, Uri.fromFile(file), T3Drafts.get(app, key))
        dir.deleteRecursively()
        return result
    }
}
