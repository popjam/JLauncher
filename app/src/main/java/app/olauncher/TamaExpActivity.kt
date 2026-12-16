package app.olauncher

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavGraph
import androidx.navigation.fragment.NavHostFragment
import app.olauncher.data.Prefs
import app.olauncher.ui.DataLists
import kotlinx.coroutines.launch

/**
 * Tama's experimental pages (Experimental, Experimental Tools), in the `:tamaexp` process with the experimental core
 * ([app.olauncher.tama.TamaCore]): the folder pages of Tama's tree, rooted on the page asked for ([PATH]) with a small nav
 * graph of its own (`nav_graph_exp`). Pulling down from the first page, or Back, finishes it and returns to the launcher
 * where it was. It never creates [MainViewModel]; the launcher's own pages are not in this graph.
 */
class TamaExpActivity : AppCompatActivity() {

    companion object {
        /** The folder path to open at: `tama/experimental` or `tama/experimental-tools` */
        const val PATH = "path"

        /** The two pages' folder paths (rows 5 and 6 of Projects › Tama in the launcher's tree) */
        const val EXPERIMENTAL = "tama/experimental"
        const val EXPERIMENTAL_TOOLS = "tama/experimental-tools"

        fun intent(context: Context, path: String): Intent = Intent(context, TamaExpActivity::class.java).putExtra(PATH, path)
    }

    override fun attachBaseContext(context: Context) {
        val newConfig = Configuration(context.resources.configuration)
        newConfig.fontScale = Prefs(context).textSizeScale
        applyOverrideConfiguration(newConfig)
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Read only: the launcher's own preferences are never written from this process
        AppCompatDelegate.setDefaultNightMode(Prefs(this).appTheme)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tama_exp)
        window.addFlags(FLAG_LAYOUT_NO_LIMITS)
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.O) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

        val path = intent.getStringExtra(PATH)?.takeIf { it == EXPERIMENTAL || it == EXPERIMENTAL_TOOLS } ?: EXPERIMENTAL
        val navHost = supportFragmentManager.findFragmentById(R.id.tama_exp_nav_host) as NavHostFragment
        val nav = navHost.navController
        nav.setGraph(R.navigation.nav_graph_exp, bundleOf(DataLists.SOURCE to DataLists.FOLDER, DataLists.KEY to path))

        // Pulling down from the first page pops it: nothing is left, so this finishes (Back does at the root by itself)
        lifecycleScope.launch {
            var hadPage = false
            nav.currentBackStack.collect { entries ->
                val pages = entries.count { it.destination !is NavGraph }
                if (pages > 0) hadPage = true
                else if (hadPage) finish()
            }
        }
    }
}
