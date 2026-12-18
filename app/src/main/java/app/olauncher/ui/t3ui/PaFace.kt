package app.olauncher.ui.t3ui

import android.content.Context
import app.olauncher.t3.T3PaState
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import app.olauncher.t3.T3PaStates
import app.olauncher.ui.Mascot
import app.olauncher.ui.PixelFaceView

/**
 * Personal Assistant's face: the check-in's happy face in the page's ink (white on black), and its state faces (no animation):
 * idle = happy, working = plain, waiting for you = the mascot's wondering face, failed = worried.
 */
object PaFace {

    fun show(view: PixelFaceView, state: T3PaState, ink: Int) {
        when (state) {
            T3PaState.IDLE -> { view.look = null; view.mood = 0 }
            T3PaState.WORKING -> { view.look = null; view.mood = 2 }
            T3PaState.WAITING -> Mascot.QUESTION.showOn(view, darkPage = true)
            T3PaState.FAILED -> Mascot.WARNING.showOn(view, darkPage = true)
        }
        view.color = ink
        view.contentDescription = state.name.lowercase()
    }

    /** Personal Assistant's state now, from the kept inbox */
    fun state(context: Context): T3PaState {
        if (!T3Store(context).signedIn) return T3PaState.IDLE
        val items = T3Sync.cached(context)
        val running = T3Sync.meta(context).running.count { app.olauncher.t3.T3Pa.isPa(it.iconId, it.projectTitle) }
        return T3PaStates.of(items, running, T3QuickStore.sending(context))
    }
}
