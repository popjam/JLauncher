package app.olauncher.helper

import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import app.olauncher.MainActivity
import app.olauncher.RecentsCardActivity
import app.olauncher.data.Prefs
import java.util.concurrent.Executors

object RecentsCard {

    class Page(val picture: Bitmap, val systemBars: Int)

    interface Host {
        fun preparePage(): Page?
        fun forgetPage()
    }

    var host: Host? = null

    private const val EXTRA = "app.olauncher.recentsCard"

    @Volatile private var making = false
    @Volatile private var hidden = false
    @Volatile private var due = false
    @Volatile private var behind = true
    @Volatile private var known: ActivityManager.AppTask? = null
    private var checked = false
    private var touched = 0L
    private var opened = 0L
    private val main = Handler(Looper.getMainLooper())
    private val worker by lazy { Executors.newSingleThreadExecutor() }

    fun set(context: Context, on: Boolean) {
        Prefs(context).recentsCard = on
        checked = false
        due = false
        val app = context.applicationContext
        if (!on) work { remove(app) }
    }

    fun shown(activity: FragmentActivity) {
        checked = false
        due = false
    }

    fun inFront(activity: FragmentActivity) {
        if (hidden) return
        hidden = true
        if (Prefs(activity).recentsCard) work { sync(activity) }
    }

    fun launching() {
        if (!hidden) return
        hidden = false
        val card = known ?: return
        runCatching { card.setExcludeFromRecents(false) }.onFailure { known = null }
    }

    fun left(activity: FragmentActivity) {
        main.removeCallbacksAndMessages(null)
        hidden = false
        val on = Prefs(activity).recentsCard
        if (!on || activity.isChangingConfigurations) return
        val screenOn = activity.getSystemService(PowerManager::class.java).isInteractive
        if (screenOn) behind = true
        work {
            val cards = sync(activity)
            if (RecentsCardRule.leaving(on, due, screenOn, cards) == RecentsCardRule.Step.MAKE) make(activity)
        }
    }

    fun pageShown(activity: FragmentActivity, onPage: () -> Boolean) {
        due = true
        if (checked) return
        opened = SystemClock.uptimeMillis()
        settle(activity, onPage, RecentsCardRule.QUIET_MS)
    }

    fun touched() {
        touched = SystemClock.uptimeMillis()
    }

    private fun settle(activity: FragmentActivity, onPage: () -> Boolean, wait: Long) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed({
            val now = SystemClock.uptimeMillis()
            val more = RecentsCardRule.quietIn(now - opened, now - touched)
            if (more > 0) return@postDelayed settle(activity, onPage, more)
            Looper.myQueue().addIdleHandler {
                settled(activity, onPage())
                false
            }
        }, wait)
    }

    private fun settled(activity: FragmentActivity, onPage: Boolean) {
        val inFront = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        if (checked || !inFront || !onPage) return
        checked = true
        val on = Prefs(activity).recentsCard
        work {
            when (RecentsCardRule.step(on, inFront, onPage, cards(activity).size, behind)) {
                RecentsCardRule.Step.MAKE -> make(activity)
                RecentsCardRule.Step.REMOVE -> remove(activity)
                RecentsCardRule.Step.NONE -> {}
            }
        }
    }

    private fun make(activity: FragmentActivity) {
        remove(activity)
        making = true
        behind = !hidden
        val card = Intent(activity, RecentsCardActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_RETAIN_IN_RECENTS or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (hidden) card.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        runCatching { activity.applicationContext.startActivity(card.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), ActivityOptions.makeTaskLaunchBehind().toBundle()) }
            .onFailure { making = false; behind = true }
        sync(activity)
    }

    private fun sync(context: Context): Int {
        val cards = cards(context)
        known = cards.firstOrNull()
        cards.forEach { it.setExcludeFromRecents(hidden) }
        if (cards.isNotEmpty()) due = true
        return cards.size
    }

    fun takeMaking(): Boolean = making.also { making = false }

    private fun remove(context: Context) {
        known = null
        cards(context).forEach { it.finishAndRemoveTask() }
    }

    private fun cards(context: Context): List<ActivityManager.AppTask> = context.getSystemService(ActivityManager::class.java).appTasks.filter {
        runCatching { RecentsCardRule.isCard(it.taskInfo.baseIntent.component?.className) }.getOrDefault(false)
    }

    private fun work(what: () -> Unit) = worker.execute { runCatching(what) }

    fun openIntent(context: Context): Intent = OwnIntents.marked(context, Intent(context, MainActivity::class.java))
        .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        .putExtra(EXTRA, true)

    fun isOpen(intent: Intent?): Boolean = intent?.getBooleanExtra(EXTRA, false) == true

    fun takeOpen(context: Context, intent: Intent?): Boolean {
        if (intent == null || !isOpen(intent) || !OwnIntents.isOwn(context, intent)) return false
        intent.removeExtra(EXTRA)
        behind = false
        return true
    }
}
