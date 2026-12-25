package app.olauncher.ui

import android.content.Context
import android.os.Process
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.data.Constants
import app.olauncher.data.Prefs
import app.olauncher.helper.HomeLook.Part

internal object WidgetOpens {

    private fun flag(part: Part): Int? = when (part) {
        Part.CLOCK -> Constants.FLAG_SET_CLOCK_APP
        Part.DATE -> Constants.FLAG_SET_CALENDAR_APP
        Part.SCREEN_TIME -> Constants.FLAG_SET_SCREEN_TIME_APP
        else -> null
    }

    fun has(part: Part): Boolean = flag(part) != null

    fun value(context: Context, part: Part): String? {
        val prefs = Prefs(context)
        val pkg = when (part) {
            Part.CLOCK -> prefs.clockAppPackage
            Part.DATE -> prefs.calendarAppPackage
            Part.SCREEN_TIME -> prefs.screenTimeAppPackage
            else -> ""
        }
        return pkg.takeIf { it.isNotEmpty() }?.let { AppNames.own(context, it, Process.myUserHandle()) }?.takeIf { it.isNotEmpty() }
    }

    fun pick(from: Fragment, part: Part) {
        val flag = flag(part) ?: return
        val viewModel by from.activityViewModels<MainViewModel>()
        viewModel.refreshAppList(false)
        Nav.open(from, R.id.appListFragment, bundleOf(Constants.Key.FLAG to flag))
    }
}
