package app.olauncher

import app.olauncher.helper.ReplyBubble
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat
import app.olauncher.data.Prefs
import app.olauncher.helper.AssistantLockdown
import app.olauncher.helper.Behind
import app.olauncher.helper.BehindRules
import app.olauncher.helper.Dictation
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.FilePicking
import app.olauncher.helper.Lockdown
import app.olauncher.helper.OwnIntents
import app.olauncher.helper.ScreenSight
import app.olauncher.t3.SheetRules
import app.olauncher.t3.T3Assistant
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Block
import app.olauncher.t3.T3ChatRequests
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3Pa
import app.olauncher.t3.T3Push
import app.olauncher.t3.T3ProjectOrder
import app.olauncher.t3.T3QuickRules
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.T3SideButton
import app.olauncher.t3.T3Store
import app.olauncher.ui.AssistantPageFragment
import app.olauncher.ui.QuickSheetFragment
import app.olauncher.ui.RowGate
import app.olauncher.ui.T3Gate
import app.olauncher.ui.T3Grace
import app.olauncher.ui.T3PickerHost
import app.olauncher.ui.T3Pickers
import app.olauncher.ui.T3ShareIntent
import app.olauncher.ui.t3ui.AddScreen
import app.olauncher.ui.t3ui.Frost
import app.olauncher.ui.t3ui.SheetStage
import androidx.activity.OnBackPressedCallback
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText

class QuickSheetActivity : AppCompatActivity(), T3PickerHost {

    companion object {
        const val ACTION_PRESS = "app.olauncher.quick.PRESS"
        private const val EXTRA_CARD = "app.olauncher.quick.card"
        private const val SHUT_MS = 2_000L

        fun intent(context: Context, card: Boolean = false): Intent =
            Intent(context, QuickSheetActivity::class.java).putExtra(EXTRA_CARD, card).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun open(context: Context, card: Boolean = false) = context.startActivity(intent(context, card))

        fun fromBubble(context: Context, glass: Boolean): Intent =
            intent(context).putExtra(ReplyBubble.EXTRA_BUBBLE, if (glass) "glass" else "chat")

        private fun held(intent: Intent) = intent.action == Intent.ACTION_ASSIST

        private val OVER_A_PAGE = setOf(QuickSheetActivity::class.java.name, VoiceNoteActivity::class.java.name)

        fun opening(context: Context): Boolean = runCatching {
            context.getSystemService(ActivityManager::class.java).appTasks.any { it.taskInfo.topActivity?.className in OVER_A_PAGE }
        }.getOrDefault(false)
    }

    override val t3Pickers = T3Pickers(this)

    internal val stage by lazy { SheetStage(this, { MyAccessibilityService.service as? MyAccessibilityService }, ReplyBubble::landed) }

    private var shown = false

    var left = false
        private set

    var paused = false
        private set

    private val grace = T3Grace(this, { true }, { locked() }) { state ->
        T3Gate.showBlock(applicationContext, state, pa = chat != null)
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
        applyOverrideConfiguration(app.olauncher.helper.AppLook.overrides(context))
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppCompatDelegate.setDefaultNightMode(Prefs(this).appTheme)
        super.onCreate(savedInstanceState)
        if (phoneLocked()) return finish()
        if (savedInstanceState == null && bubbleAsked(intent) && bubbleRefused()) return finish()
        val opens = opens(intent)
        if (savedInstanceState == null && opens == T3SideButton.VOICE) return voiceNote()
        if (overlayShut(intent) || rowRefuses(opens) || lockdownRefuses(intent, opens)) return finish()
        if (!allowed()) return finish()
        if (savedInstanceState == null && (opens.isChat || opens == T3SideButton.OVERLAY)) AssistantPageFragment.front?.let {
            if (held(intent)) it.type() else if (!bubbleAsked(intent)) it.press()
            return finish()
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        still()
        window.setWindowAnimations(0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = chat?.back() ?: card?.back() ?: finish()
        })
        setContentView(FrameLayout(this).apply { id = R.id.quickSheetHost })
        if (savedInstanceState == null) show(opens, intent, opening = true) else keyboardFor(chat != null || card?.compact == true)
    }

    private fun bubbleAsked(intent: Intent) = !held(intent) && intent.hasExtra(ReplyBubble.EXTRA_BUBBLE)

    private fun bubbleRefused(): Boolean {
        RowGate.assistantUntil(this)?.let {
            RowGate.showBlock(applicationContext, it)
            return true
        }
        if (AssistantLockdown.shut(this) != null) {
            T3Gate.showAssistantBlock(applicationContext)
            return true
        }
        T3Lock.lockedFor(this, T3Lock.Surface.QUICK_SHEET, pa = true)?.let {
            T3Gate.showBlock(applicationContext, it, pa = true)
            return true
        }
        T3Block.current(this)?.let {
            Toast.makeText(this, T3Block.words(this, it.until), Toast.LENGTH_SHORT).show()
            return true
        }
        if (T3Gate.cardsOnly(this)) {
            Toast.makeText(this, R.string.lockdown, Toast.LENGTH_SHORT).show()
            return true
        }
        return false
    }

    private fun opens(intent: Intent): T3SideButton {
        val opens = T3QuickRules.opens(
            choice = T3QuickRules.asked(T3QuickStore.sideButton(this), held(intent), bubbleAsked(intent)),
            cardAsked = cardAsked(intent),
            chatUsable = T3AssistantStore.usable(this) && T3Assistant.showsSendBox(T3AssistantStore.chat(this)),
            chatHidden = T3Gate.cardsOnly(this) || T3Lock.locks(T3Lock.current(this), T3Lock.Surface.QUICK_SHEET, pa = true),
        )
        return if (opens == T3SideButton.CARD && T3Block.on(this) && !hasOtherProject() && !T3ShareIntent.isShare(intent)) T3SideButton.CHAT else opens
    }

    private fun cardAsked(intent: Intent) = !held(intent) && (T3ShareIntent.isShare(intent) || intent.getBooleanExtra(EXTRA_CARD, false))

    private fun overlayShut(intent: Intent): Boolean {
        if (held(intent) || cardAsked(intent) || bubbleAsked(intent) || T3QuickStore.sideButton(this) != T3SideButton.OVERLAY) return false
        T3Lock.lockedFor(this, T3Lock.Surface.QUICK_SHEET, pa = true)?.let {
            T3Gate.showBlock(applicationContext, it, pa = true)
            return true
        }
        val block = T3Block.current(this) ?: return false
        Toast.makeText(this, T3Block.words(this, block.until), Toast.LENGTH_SHORT).show()
        return true
    }

    private fun rowRefuses(opens: T3SideButton): Boolean {
        val until = RowGate.assistantUntil(this)
        val waits = until != null && T3ChatRequests.locked(T3AssistantStore.requests(this)).isNotEmpty()
        if (until == null || !T3QuickRules.refuses(true, opens, waits)) return false
        RowGate.showBlock(applicationContext, until)
        return true
    }

    private fun lockdownRefuses(intent: Intent, opens: T3SideButton): Boolean {
        if (opens == T3SideButton.VOICE || AssistantLockdown.shut(this) == null) return false
        if (cardAsked(intent) && (if (T3ShareIntent.isShare(intent)) hasOtherProject() else draftForOtherProject())) return false
        T3Gate.showAssistantBlock(applicationContext)
        return true
    }

    private fun draftForOtherProject(): Boolean {
        val key = T3QuickStore.project(this) ?: return false
        return projects().any { !T3Pa.isPa(it) && T3ProjectOrder.key(it) == key }
    }

    private val watchShut = object : Runnable {
        override fun run() {
            if (!shown || isFinishing) return
            if (!closeShut()) window.decorView.postDelayed(this, SHUT_MS)
        }
    }

    private fun closeShut(): Boolean {
        if (AssistantLockdown.shut(this) == null || busy) return false
        if (chat == null && card?.showingAssistant != true) {
            card?.dropAssistant()
            return false
        }
        T3Gate.showAssistantBlock(applicationContext)
        close()
        return true
    }

    private val closeBlockedCard: () -> Unit = {
        if (card?.view != null && (card?.showingAssistant == true && T3Block.on(this) || RowGate.assistantLocked(this))) close()
    }

    private fun keyboardFor(chat: Boolean) {
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            if (chat) WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN else WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }

    private fun show(what: T3SideButton, intent: Intent, opening: Boolean) {
        if (bubbleAsked(intent) && what.isChat) return openChat(intent.getStringExtra(ReplyBubble.EXTRA_BUBBLE) == "glass")
        ReplyBubble.stepAside()
        if (!shown) stage.hold()
        val wantsChat = what.isChat
        val glass = what == T3SideButton.GLASS
        val overlay = what == T3SideButton.OVERLAY
        val fits = if (wantsChat) chat?.glass == glass else card?.compact == overlay
        val frost = glass && T3QuickStore.glassLook(this).frosted
        val sight = if (cardAsked(intent)) null else ScreenSight.look(this, frost || held(intent))
        if (!stage.waiting) keyboardFor(wantsChat || overlay || sight != null)
        val page = { early: AddScreen.Early? ->
            if (!fits) supportFragmentManager.beginTransaction()
                .replace(R.id.quickSheetHost, if (wantsChat) AssistantPageFragment.overApp(glass) else if (overlay) QuickSheetFragment.overlay() else QuickSheetFragment()).commitNowAllowingStateLoss()
            if (wantsChat) chat?.opened(mic = !held(intent), sight = early?.look ?: sight, typing = held(intent), early = early)
            else card?.arrived(intent, opening = opening || !fits, sight = sight)
            cover()
        }
        val service = MyAccessibilityService.service
        val typesAtOnce = held(intent) && wantsChat && !fits && stage.waiting && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !T3Block.on(this) && !T3Gate.cardsOnly(this)
        if (!typesAtOnce || sight == null || service == null) return page(null)
        val blur = if (frost) T3QuickStore.glassLook(this).blur else null
        keysFirst(sight, AddScreen.Early(service, blur?.let { { shot -> Frost.whole(applicationContext, shot, it) } }), page)
    }

    private fun keysFirst(sight: ScreenSight.Look, shot: AddScreen.Early, page: (AddScreen.Early?) -> Unit) {
        stage.blankFirst { if (!isFinishing && !isDestroyed) page(shot) }
        shot.start(sight, cover = stage::cover)
    }

    private fun cover(again: Boolean = false) {
        if (!shown || chat?.glass == false) return
        val service = MyAccessibilityService.service as? MyAccessibilityService
        val front = service?.behind()
        if (front == null) {
            Behind.unseen = { cover(again = true) }
            if (again && service?.mayBlockNow == true) close()
            return
        }
        Behind.unseen = if (front == packageName) ({ cover(again = true) }) else null
        BehindRules.counts(front, packageName)?.let { Behind.begin(this, it) { runOnUiThread { close() } } }
    }

    fun openChat(glass: Boolean = false) {
        if (shown) ReplyBubble.stepAside() else stage.hold()
        val sight = if (glass && T3QuickStore.glassLook(this).frosted) ScreenSight.look(this, true) else null
        if (!stage.waiting) keyboardFor(true)
        supportFragmentManager.beginTransaction().replace(R.id.quickSheetHost, AssistantPageFragment.overApp(glass)).commitNowAllowingStateLoss()
        chat?.opened(mic = false, sight = sight)
        cover()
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
        val sheet = T3Lock.sheet(state, T3AssistantStore.usable(this))
        val locked = when (sheet) {
            T3Lock.Sheet.OPEN, T3Lock.Sheet.ASSISTANT_ONLY -> false
            T3Lock.Sheet.NO_ASSISTANT -> !hasOtherProject()
            T3Lock.Sheet.LOCKED -> true
        }
        if (state != null && locked) {
            T3Gate.showBlock(applicationContext, state, pa = true)
            return false
        }
        val block = T3Block.current(this)
        if (block != null && T3ShareIntent.isShare(intent) && T3Block.sheet(sheet, true).let { it == T3Lock.Sheet.LOCKED || !hasOtherProject() }) {
            Toast.makeText(this, T3Block.words(this, block.until), Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun projects() = T3Store(this).projectsJson?.let { runCatching { T3Models.projects(it) }.getOrNull() }.orEmpty()

    private fun hasOtherProject(): Boolean = projects().any { !T3Pa.isPa(it) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (stage.closing) {
            close()
            return startActivity(intent)
        }
        if (bubbleAsked(intent)) return fromBubbleAgain(intent)
        val opens = opens(intent)
        val cardAsked = cardAsked(intent)
        val asked = if (cardAsked || shown && card != null) T3SideButton.CARD
            else if (shown && chat != null) (if (chat?.glass == true) T3SideButton.GLASS else T3SideButton.CHAT) else opens
        if (rowRefuses(asked)) {
            if (!shown || chat == null) finish()
            return
        }
        if (shown) {
            if (lockdownRefuses(intent, asked)) return close()
            if (cardAsked) return show(T3SideButton.CARD, intent, opening = false)
            if (held(intent)) return heldAgain(opens)
            return chat?.press() ?: card?.arrived(intent, opening = false) ?: Unit
        }
        if (phoneLocked()) return finish()
        if (overlayShut(intent)) return finish()
        if (opens == T3SideButton.VOICE) return voiceNote()
        if (lockdownRefuses(intent, opens)) return finish()
        if (!allowed()) return finish()
        show(opens, intent, opening = true)
    }

    private fun heldAgain(opens: T3SideButton) {
        chat?.let { return it.type() }
        if (card?.compact == true && opens.isChat && allowed()) show(opens, intent, opening = true)
    }

    private fun fromBubbleAgain(intent: Intent) {
        if (phoneLocked() || bubbleRefused()) {
            if (!shown) finish()
            return
        }
        if (shown && chat != null) return
        if (!allowed()) return finish()
        if (shown) return openChat(intent.getStringExtra(ReplyBubble.EXTRA_BUBBLE) == "glass")
        show(opens(intent), intent, opening = true)
    }

    fun leaveFor(destination: Int, args: Bundle?) {
        val intent = OwnIntents.marked(this, Intent(this, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(T3Push.EXTRA_OPEN, true).putExtra(T3Push.EXTRA_PAGE, destination).putExtra(T3Push.EXTRA_PAGE_ARGS, args ?: Bundle())
        runCatching { startActivity(intent) }
        close()
    }

    fun close() {
        finish()
        still()
    }

    fun leave(covered: Boolean, vanish: () -> Unit) = stage.leave(covered, vanish) { close() }

    private fun still() {
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun finish() {
        ReplyBubble.landed()
        stage.drop()
        super.finish()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (stage.still) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN && stage.keys == SheetRules.Keys.BENEATH && box(window.decorView, event.rawX, event.rawY)) stage.takeKeys()
        return super.dispatchTouchEvent(event)
    }

    private fun box(view: View, x: Float, y: Float): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val at = IntArray(2).also { view.getLocationOnScreen(it) }
        if (x < at[0] || y < at[1] || x >= at[0] + view.width || y >= at[1] + view.height) return false
        return view is EditText || view is ViewGroup && (0 until view.childCount).any { box(view.getChildAt(it), x, y) }
    }

    override fun onStart() {
        super.onStart()
        shown = true
        left = false
        grace.start()
        T3AssistantStore.addListener(closeBlockedCard)
        window.decorView.post(watchShut)
        cover()
    }

    override fun onStop() {
        shown = false
        if (!isChangingConfigurations) left = true
        Behind.end(this)
        grace.stop()
        T3AssistantStore.removeListener(closeBlockedCard)
        window.decorView.removeCallbacks(watchShut)
        super.onStop()
        if (!isChangingConfigurations && !isFinishing && !FilePicking.active && !busy) finish()
    }

    override fun onPause() {
        paused = true
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        paused = false
        FilePicking.active = false
    }
}
