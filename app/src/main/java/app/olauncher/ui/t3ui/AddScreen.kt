package app.olauncher.ui.t3ui

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import app.olauncher.R
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.ScreenGrab
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3ScreenRules
import app.olauncher.ui.T3Pickers
import java.io.File

internal object AddScreen {

    private const val CHECK_WIDTH = 120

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
        val dir = File(app.cacheDir, "screen-${System.currentTimeMillis()}").apply { mkdirs() }
        val file = File(dir, app.getString(R.string.t3s_screen_name))
        runCatching { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        bitmap.recycle()
        val result = T3Files.copy(app, Uri.fromFile(file), T3Drafts.get(app, key))
        dir.deleteRecursively()
        listOf(result)
    }
}
