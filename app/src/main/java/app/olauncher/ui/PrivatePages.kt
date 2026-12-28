package app.olauncher.ui

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import app.olauncher.R
import app.olauncher.data.Constants
import app.olauncher.helper.ScreenSight
import app.olauncher.ui.t3ui.AssistantCardView
import app.olauncher.ui.t3ui.RequestSlot
import app.olauncher.ui.t3ui.SecretField

internal object PrivatePages {

    private val PAGES = setOf(R.id.lockdownFragment, R.id.lockdownSetupFragment, R.id.lockdownPageFragment, R.id.hiddenFragment,
        R.id.t3RequestFragment, R.id.t3QuizFragment)

    private val SETTINGS = setOf(SettingsFragment.LOCKDOWN, SettingsFragment.HIDDEN_APPS)

    fun shown(activity: FragmentActivity, nav: NavController, root: View): Boolean {
        val entry = nav.currentBackStackEntry ?: return true
        return listed(entry.destination.id, WhereIWasPages.argsOf(activity, entry)) || showsSecret(root)
    }

    fun listed(destination: Int, args: Bundle?): Boolean = destination in PAGES ||
        destination == R.id.appListFragment && args?.getInt(Constants.Key.FLAG) == Constants.FLAG_HIDDEN_APPS ||
        destination == R.id.settingsFragment && settings(args?.getString(SettingsFragment.PAGE), args?.getString(SettingsFragment.OPEN))

    fun settings(page: String?, open: String?): Boolean = (page ?: open) in SETTINGS

    private fun showsSecret(view: View): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val secret = view is SecretField || view is RequestSlot || view is AssistantCardView ||
            view is TextView && view.onCheckIsTextEditor() && ScreenSight.passwordType(view.inputType)
        if (secret && view.height > 0 && view.getGlobalVisibleRect(Rect())) return true
        return view is ViewGroup && (0 until view.childCount).any { showsSecret(view.getChildAt(it)) }
    }
}
