package app.olauncher.ui.t3quiz

import android.os.Handler
import android.os.Looper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.navigation.NavController
import app.olauncher.R
import app.olauncher.helper.Dictation
import app.olauncher.t3.T3Sync
import app.olauncher.ui.DataLists
import app.olauncher.ui.Nav
import app.olauncher.ui.Routes
import app.olauncher.ui.RowGate
import app.olauncher.ui.Sheet
import app.olauncher.ui.T3Gate
import app.olauncher.ui.T3Lists
import java.lang.ref.WeakReference

internal object QuizReturn {

    private const val SETTLE_MS = 400L

    private val main = Handler(Looper.getMainLooper())
    private val ready = LinkedHashSet<QuizSession>()
    private var host: WeakReference<FragmentActivity>? = null
    private var nav: WeakReference<NavController>? = null
    private val look = Runnable { show() }

    val inFront: Boolean get() = host?.get()?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true

    fun watch(activity: FragmentActivity, controller: NavController) {
        host = WeakReference(activity)
        nav = WeakReference(controller)
        controller.addOnDestinationChangedListener { _, _, _ -> lookSoon() }
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                if (QuizSession.awaiting()) T3Sync.refreshSoon(activity, force = true)
                lookSoon()
            }
        })
    }

    fun ready(session: QuizSession) {
        ready += session
        lookSoon()
    }

    private fun lookSoon() {
        if (ready.isEmpty()) return
        main.removeCallbacks(look)
        main.postDelayed(look, SETTLE_MS)
    }

    fun opened(session: QuizSession) { ready -= session }

    private fun calm(activity: FragmentActivity, controller: NavController): Boolean {
        if (!inFront || Sheet.anyShown() || Dictation.active) return false
        val insets = ViewCompat.getRootWindowInsets(activity.window.decorView)
        if (insets?.isVisible(WindowInsetsCompat.Type.ime()) == true) return false
        val entry = controller.currentBackStackEntry ?: return false
        return when (entry.destination.id) {
            R.id.mainFragment, R.id.assistantFragment, R.id.projectListFragment -> true
            R.id.dataListFragment -> when (entry.arguments?.getString(DataLists.SOURCE)) {
                T3Lists.INBOX -> true
                DataLists.FOLDER -> entry.arguments?.getString(DataLists.KEY)?.let { it == "t3" || it.startsWith("t3/") } == true
                else -> false
            }
            else -> false
        }
    }

    private fun show() {
        ready.removeAll { it.phase != QuizPhase.IDLE && it.phase != QuizPhase.FAILED || QuizSession.existing(it.threadId, it.requestId) !== it }
        val activity = host?.get() ?: return
        val controller = nav?.get() ?: return
        if (ready.isEmpty() || !calm(activity, controller)) return
        val session = ready.firstOrNull {
            val route = Routes.t3Quiz(it.threadId, it.requestId)
            T3Gate.itemLock(activity, it.item) == null && T3Gate.lockedPage(activity, route.destination, route.args) == null &&
                !RowGate.locked(activity, route.destination, route.args)
        } ?: return
        ready -= session
        val route = Routes.t3Quiz(session.threadId, session.requestId)
        runCatching { controller.navigate(route.destination, route.args, Nav.FADE) }
    }
}
