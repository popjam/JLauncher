package app.olauncher.t3

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.app.NotificationCompat
import app.olauncher.R
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownSync
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.ScreenGrab
import app.olauncher.helper.isAccessServiceEnabled
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

object T3Screen {

    private const val FILE = "t3screen"
    private const val USED = "used"
    private const val TAG = "t3"
    private val ID = T3ScreenRules.KIND.hashCode()
    private const val SERVICE_WAIT_MS = 5_000L
    private const val SERVICE_POLL_MS = 100L
    private val main = Handler(Looper.getMainLooper())

    var homeInFront: (() -> Boolean)? = null

    fun onPush(context: Context, id: String, sentAt: Long) {
        val app = context.applicationContext
        if (!T3ScreenRules.validId(id) || !T3ScreenRules.fresh(sentAt, System.currentTimeMillis())) return
        if (!firstUse(app, id)) return
        val api = T3Api.from(app) ?: return
        awaitService(app)
        val done = CountDownLatch(1)
        main.post {
            val refused = refusal(app)
            if (refused != null) {
                finish(done) { refuse(api, id, refused) }
            } else ScreenGrab.take(MyAccessibilityService.service) { result ->
                val late = refusal(app)
                finish(done) {
                    when {
                        late != null -> refuse(api, id, late)
                        result is ScreenGrab.Result.Shot -> send(app, api, id, result.bitmap)
                        result is ScreenGrab.Result.Protected -> refuse(api, id, T3ScreenRules.Refusal.PROTECTED)
                        else -> refuse(api, id, T3ScreenRules.Refusal.UNAVAILABLE)
                    }
                }
            }
        }
        if (Looper.myLooper() != Looper.getMainLooper()) done.await(18, TimeUnit.SECONDS)
    }

    private fun awaitService(context: Context) {
        if (Looper.myLooper() == Looper.getMainLooper() || !isAccessServiceEnabled(context)) return
        val end = SystemClock.elapsedRealtime() + SERVICE_WAIT_MS
        while (SystemClock.elapsedRealtime() < end && !serviceReady()) Thread.sleep(SERVICE_POLL_MS)
    }

    private fun serviceReady() = runCatching { MyAccessibilityService.service?.rootInActiveWindow != null }.getOrDefault(false)

    private fun finish(done: CountDownLatch, work: () -> Unit) {
        thread(name = "t3-screen") {
            try {
                runCatching(work)
            } finally {
                done.countDown()
            }
        }
    }

    @Synchronized
    private fun firstUse(context: Context, id: String): Boolean {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val used = prefs.getString(USED, "").orEmpty().split('\n').filter { it.isNotEmpty() }
        if (id in used) return false
        return prefs.edit().putString(USED, T3ScreenRules.remember(used, id).joinToString("\n")).commit()
    }

    private fun refusal(context: Context): T3ScreenRules.Refusal? =
        runCatching { T3ScreenRules.refusal(state(context)) }.getOrDefault(T3ScreenRules.Refusal.UNAVAILABLE)

    private fun state(context: Context): T3ScreenRules.State {
        val service = MyAccessibilityService.service
        val own = context.packageName
        val active = service?.rootInActiveWindow?.packageName?.toString()
        val apps = service?.windows.orEmpty().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .map { it.root?.packageName?.toString() }
        val ours = active == own || own in apps
        val focused = service?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val t3 = T3Lock.current(context)
        return T3ScreenRules.State(
            assistantOn = LockdownSync.assistantOn(context),
            picturesOn = LockdownSync.screenPictures(context),
            screenOn = context.getSystemService(PowerManager::class.java).isInteractive,
            keyguard = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked,
            lockdown = Lockdown.isOn(context) || T3Lock.locks(t3, T3Lock.Surface.REPLY, pa = true) || T3Lock.locks(t3, T3Lock.Surface.QUICK_SHEET),
            service = service != null,
            frontKnown = active != null,
            ownPage = ours && homeInFront?.invoke() != true,
            overlay = (service as? MyAccessibilityService)?.coversScreen == true,
            password = focused != null && (focused.isPassword || passwordType(focused.inputType)),
        )
    }

    private fun passwordType(type: Int): Boolean {
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun send(context: Context, api: T3Api, id: String, shot: Bitmap) {
        val (width, height) = T3ScreenRules.size(shot.width, shot.height)
        val small = if (width == shot.width && height == shot.height) shot else Bitmap.createScaledBitmap(shot, width, height, true)
        val pixels = IntArray(width * height)
        small.getPixels(pixels, 0, width, 0, 0, width, height)
        if (T3ScreenRules.blank(pixels, width, height)) return refuse(api, id, T3ScreenRules.Refusal.PROTECTED)
        val jpeg = T3ScreenRules.QUALITIES.asSequence().map { quality ->
            ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
        }.firstOrNull { it.size < T3ScreenRules.MAX_BYTES } ?: return refuse(api, id, T3ScreenRules.Refusal.UNAVAILABLE)
        api.screen(id, jpeg, "image/jpeg")
        notifyShared(context)
    }

    private fun refuse(api: T3Api, id: String, why: T3ScreenRules.Refusal) =
        api.screen(id, JSONObject().put("refused", why.wire).toString().toByteArray(), "application/json")

    private fun notifyShared(context: Context) {
        val notification = NotificationCompat.Builder(context, T3Push.ensureQuiet(context))
            .setSmallIcon(R.drawable.ic_notify_t3)
            .setContentTitle(context.getString(R.string.assistant_screen_shared, T3AssistantStore.name(context)))
            .setContentText(android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date()))
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setSilent(true)
            .setAutoCancel(true)
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(TAG, ID, notification) }
    }
}
