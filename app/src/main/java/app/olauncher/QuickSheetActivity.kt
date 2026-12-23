package app.olauncher

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat
import app.olauncher.data.Prefs
import app.olauncher.helper.Dictation
import app.olauncher.helper.FilePicking
import app.olauncher.helper.Lockdown
import app.olauncher.helper.OwnIntents
import app.olauncher.t3.T3Assistant
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3Pa
import app.olauncher.t3.T3Push
import app.olauncher.t3.T3QuickRules
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.T3SideButton
import app.olauncher.t3.T3Store
import app.olauncher.ui.AssistantPageFragment
import app.olauncher.ui.QuickSheetFragment
import app.olauncher.ui.T3Gate
import app.olauncher.ui.T3Grace
import app.olauncher.ui.T3PickerHost
import app.olauncher.ui.T3Pickers
import app.olauncher.ui.T3ShareIntent

class QuickSheetActivity : AppCompatActivity(), T3PickerHost {

    companion object {
        const val ACTION_PRESS = "app.olauncher.quick.PRESS"
        private const val EXTRA_CARD = "app.olauncher.quick.card"

        fun intent(context: Context, card: Boolean = false): Intent =
            Intent(context, QuickSheetActivity::class.java).putExtra(EXTRA_CARD, card).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun open(context: Context, card: Boolean = false) = context.startActivity(intent(context, card))
    }

    override val t3Pickers = T3Pickers(this)

    private var shown = false

    private val grace = T3Grace(this, { true }, { locked() }) { state ->
        T3Gate.showBlock(applicationContext, state)
        finish()
    }

    private val host get() = supportFragmentManager.findFragmentById(R.id.quickSheetHost)
    private val card: QuickSheetFragment? get() = host as? QuickSheetFragment
    private val chat: AssistantPageFragment? get() = host as? AssistantPageFragment
    private val busy get() = card?.busy == true || chat?.busy == true

    private fun locked(): T3Lock.State? =
        if (chat != null) T3Lock.lockedFor(this, T3Lock.Surface.QUICK_SHEET, pa = true) ?: T3Gate.lockedPage(this, R.id.assistantFragment, null)
        else T3Lock.lockedFor(this, T3Lock.Surface.QUICK_SHEET, pa = card?.showingAssistant ?: true)

    override fun attachBaseContext(context: Context) {
        val config = Configuration(context.resources.configuration)
        config.fontScale = Prefs(context).textSizeScale
        applyOverrideConfiguration(config)
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppCompatDelegate.setDefaultNightMode(Prefs(this).appTheme)
        super.onCreate(savedInstanceState)
        if (phoneLocked()) return finish()
        val opens = opens(intent)
        if (savedInstanceState == null && opens == T3SideButton.VOICE) return voiceNote()
        if (!allowed()) return finish()
        if (savedInstanceState == null && opens == T3SideButton.CHAT) AssistantPageFragment.front?.let {
            it.press()
            return finish()
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        setContentView(FrameLayout(this).apply { id = R.id.quickSheetHost })
        if (savedInstanceState == null) show(opens, intent, opening = true) else keyboardFor(chat != null)
    }

    private fun opens(intent: Intent): T3SideButton = T3QuickRules.opens(
        choice = T3QuickStore.sideButton(this),
        cardAsked = T3ShareIntent.isShare(intent) || intent.getBooleanExtra(EXTRA_CARD, false),
        chatUsable = T3AssistantStore.usable(this) && T3Assistant.showsSendBox(T3AssistantStore.chat(this)),
        chatHidden = T3Gate.cardsOnly(this) || T3Lock.locks(T3Lock.current(this), T3Lock.Surface.QUICK_SHEET, pa = true),
    )

    private fun keyboardFor(chat: Boolean) {
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            if (chat) WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN else WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }

    private fun show(what: T3SideButton, intent: Intent, opening: Boolean) {
        val wantsChat = what == T3SideButton.CHAT
        val fits = if (wantsChat) chat != null else card != null
        keyboardFor(wantsChat)
        if (!fits) supportFragmentManager.beginTransaction()
            .replace(R.id.quickSheetHost, if (wantsChat) AssistantPageFragment.overApp() else QuickSheetFragment()).commitNowAllowingStateLoss()
        if (wantsChat) chat?.opened() else card?.arrived(intent, opening = opening || !fits)
    }

    private fun voiceNote() {
        if (VoiceNoteActivity.showing) Dictation.done(this)
        else startActivity(Intent(this, VoiceNoteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun phoneLocked() = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    private fun allowed(): Boolean {
        if (phoneLocked()) return false
        if (!T3QuickStore.openInLockdown(this) && Lockdown.isActive(this)) {
            Toast.makeText(this, R.string.lockdown, Toast.LENGTH_SHORT).show()
            return false
        }
        val state = T3Lock.current(this)
        val locked = when (T3Lock.sheet(state, T3AssistantStore.usable(this))) {
            T3Lock.Sheet.OPEN, T3Lock.Sheet.ASSISTANT_ONLY -> false
            T3Lock.Sheet.NO_ASSISTANT -> !hasOtherProject()
            T3Lock.Sheet.LOCKED -> true
        }
        if (state != null && locked) {
            T3Gate.showBlock(applicationContext, state)
            return false
        }
        return true
    }

    private fun hasOtherProject(): Boolean = T3Store(this).projectsJson
        ?.let { runCatching { T3Models.projects(it) }.getOrNull() }.orEmpty().any { !T3Pa.isPa(it) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val opens = opens(intent)
        if (shown) {
            val cardAsked = T3ShareIntent.isShare(intent) || intent.getBooleanExtra(EXTRA_CARD, false)
            if (cardAsked) return show(T3SideButton.CARD, intent, opening = false)
            return chat?.press() ?: card?.arrived(intent, opening = false) ?: Unit
        }
        if (phoneLocked()) return finish()
        if (opens == T3SideButton.VOICE) return voiceNote()
        if (!allowed()) return finish()
        show(opens, intent, opening = true)
    }

    fun leaveFor(destination: Int, args: Bundle?) {
        val intent = OwnIntents.marked(this, Intent(this, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(T3Push.EXTRA_OPEN, true).putExtra(T3Push.EXTRA_PAGE, destination).putExtra(T3Push.EXTRA_PAGE_ARGS, args ?: Bundle())
        runCatching { startActivity(intent) }
        close()
    }

    fun close() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onStart() {
        super.onStart()
        shown = true
        grace.start()
    }

    override fun onStop() {
        shown = false
        grace.stop()
        super.onStop()
        if (!isChangingConfigurations && !isFinishing && !FilePicking.active && !busy) finish()
    }

    override fun onResume() {
        super.onResume()
        FilePicking.active = false
    }
}
