package app.olauncher.helper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.KeyEvent
import android.widget.Toast
import app.olauncher.QuickSheetActivity
import app.olauncher.R
import app.olauncher.t3.T3QuickStore
import java.util.concurrent.Executors

/**
 * The side key caught by JLauncher's accessibility service, for a phone whose key can't be set to open Personal Assistant's
 * app entry (T3 Mod spec quick assistant, "Getting there"; Settings › Projects › T3 › Personal Assistant › Side key). Key
 * events only reach the service while a key is set or being learned, so nothing is filtered otherwise.
 */
object QuickKey {

    private val main = Handler(Looper.getMainLooper())

    /** Asks for key events only while they're wanted */
    fun apply(service: AccessibilityService) {
        val info = service.serviceInfo ?: return
        val want = T3QuickStore.learning || T3QuickStore.keyCode(service) != 0
        val flags = if (want) info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        else info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
        if (flags == info.flags) return
        info.flags = flags
        service.serviceInfo = info
    }

    /** A key press reaching the service; true when it's taken (the side key, or the key being learned) */
    fun onKey(service: AccessibilityService, event: KeyEvent): Boolean {
        if (T3QuickStore.learning) {
            if (event.action == KeyEvent.ACTION_UP) {
                T3QuickStore.stopLearning()
                T3QuickStore.setKeyCode(service, event.keyCode)
                apply(service)
                main.post { Toast.makeText(service, service.getString(R.string.t3s_key_learned, event.keyCode), Toast.LENGTH_SHORT).show() }
            }
            return true
        }
        val code = T3QuickStore.keyCode(service)
        if (code == 0 || event.keyCode != code) return false
        if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) main.post { press(service) }
        return true
    }

    fun press(context: Context) {
        runCatching {
            context.startActivity(QuickSheetActivity.intent(context).setAction(QuickSheetActivity.ACTION_PRESS))
        }
    }
}

object ScreenGrab {

    sealed class Result {
        class Shot(val bitmap: Bitmap) : Result()
        /** The service is off */
        object Off : Result()
        /** The app on screen protects its window */
        object Protected : Result()
        object Old : Result()
        object Failed : Result()
    }

    private const val TAG = "ScreenGrab"
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "screen-grab") }
    private val main = Handler(Looper.getMainLooper())

    fun take(service: AccessibilityService?, bubble: Boolean = false, first: ((whole: Bitmap, copy: Bitmap) -> Unit)? = null, done: (Result) -> Unit) = if (bubble) grab(service, first, done) else ReplyBubble.aroundPicture { restore ->
        grab(service, first) { result ->
            restore()
            done(result)
        }
    }

    private fun grab(service: AccessibilityService?, first: ((whole: Bitmap, copy: Bitmap) -> Unit)?, done: (Result) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return done(Result.Old)
        service ?: return done(Result.Off)
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(shot: AccessibilityService.ScreenshotResult) {
                    val buffer = shot.hardwareBuffer
                    val copy = runCatching {
                        Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)?.let { hw ->
                            hw.copy(Bitmap.Config.ARGB_8888, false).also { if (first != null && it != null) first(hw, it) else hw.recycle() }
                        }
                    }.onFailure { android.util.Log.w(TAG, "copying the screenshot failed", it) }.getOrNull()
                    if (copy == null) android.util.Log.w(TAG, "no bitmap from the screenshot")
                    buffer.close()
                    main.post { done(copy?.let { Result.Shot(it) } ?: Result.Failed) }
                }

                override fun onFailure(errorCode: Int) {
                    android.util.Log.w(TAG, "takeScreenshot failed: $errorCode")
                    main.post { done(if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) Result.Protected else Result.Failed) }
                }
            })
        } catch (e: Exception) {
            android.util.Log.w(TAG, "takeScreenshot threw", e)
            main.post { done(Result.Failed) }
        }
    }
}
