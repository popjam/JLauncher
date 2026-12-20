package app.olauncher

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat
import app.olauncher.data.Prefs
import app.olauncher.helper.Dictation
import app.olauncher.helper.FilePicking
import app.olauncher.helper.Lockdown
import app.olauncher.t3.T3QuickStore
import app.olauncher.ui.QuickSheetFragment
import app.olauncher.ui.T3PickerHost
import app.olauncher.ui.T3Pickers

/**
 * Personal Assistant's quick sheet over whatever app is on screen (T3 Mod spec t3-phone-revamp-quick-assistant.md): JLauncher's
 * second app entry, "Personal Assistant", for the phone's side key. One instance in its own task ([singleTask]), so each
 * press of the key while it's open arrives in [onNewIntent] as a press ([QuickSheetFragment.press]). Locked phone: nothing.
 * Lockdown: opens unless Settings says to follow it. Android's Share to JLauncher opens it too, with the item added.
 *
 * It hosts the pickers itself, stays while a picker, dictation or a screenshot is going, and otherwise ends when it's left
 * (the draft is kept).
 */
class QuickSheetActivity : AppCompatActivity(), T3PickerHost {

    companion object {
        /** A press of the side key caught by the accessibility service (else every launch of the entry is one) */
        const val ACTION_PRESS = "app.olauncher.quick.PRESS"

        /** Opens the sheet (from JLauncher: Settings' header hold, a queued send tapped in the Inbox) */
        fun open(context: Context) {
            context.startActivity(Intent(context, QuickSheetActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override val t3Pickers = T3Pickers(this)

    /** Between onStart and onStop: a launch now is a press in the open sheet */
    private var shown = false

    private val sheet: QuickSheetFragment? get() = supportFragmentManager.findFragmentById(R.id.quickSheetHost) as? QuickSheetFragment

    override fun attachBaseContext(context: Context) {
        val config = Configuration(context.resources.configuration)
        config.fontScale = Prefs(context).textSizeScale
        applyOverrideConfiguration(config)
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppCompatDelegate.setDefaultNightMode(Prefs(this).appTheme)
        super.onCreate(savedInstanceState)
        if (!allowed()) return finish()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        setContentView(FrameLayout(this).apply { id = R.id.quickSheetHost })
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(R.id.quickSheetHost, QuickSheetFragment()).commitNow()
            sheet?.arrived(intent, opening = true)
        }
    }

    /** Never over the lock screen; in lockdown only when Settings says so */
    private fun allowed(): Boolean {
        if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return false
        if (!T3QuickStore.openInLockdown(this) && Lockdown.isActive(this)) {
            Toast.makeText(this, R.string.lockdown, Toast.LENGTH_SHORT).show()
            return false
        }
        app.olauncher.t3.T3Lock.lockedFor(this, app.olauncher.t3.T3Lock.Surface.QUICK_SHEET)?.let { state ->
            app.olauncher.ui.T3Gate.showBlock(applicationContext, state)
            return false
        }
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!shown && !allowed()) return finish()
        sheet?.arrived(intent, opening = !shown)
    }

    override fun onStart() {
        super.onStart()
        shown = true
    }

    override fun onStop() {
        shown = false
        super.onStop()
        // Left (another app, Home, the screen off): gone, its draft kept; not while a picker, the mic or Add screen is busy
        if (!isChangingConfigurations && !isFinishing && !FilePicking.active && !Dictation.active && sheet?.busy != true) finish()
    }

    override fun onResume() {
        super.onResume()
        FilePicking.active = false
    }
}
