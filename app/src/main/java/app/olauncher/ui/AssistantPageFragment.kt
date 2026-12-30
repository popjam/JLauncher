package app.olauncher.ui

import app.olauncher.t3.ReplyBubbleStore
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.QuickSheetActivity
import app.olauncher.R
import app.olauncher.helper.Away
import app.olauncher.helper.Dictation
import app.olauncher.helper.Reach
import app.olauncher.helper.copyToClipboard
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.openUrl
import app.olauncher.helper.showToast
import app.olauncher.t3.GlassLook
import app.olauncher.t3.GlassRules
import app.olauncher.ui.t3ui.Frost
import app.olauncher.ui.t3ui.FrostDrawable
import app.olauncher.ui.t3ui.GlassBackdrop
import app.olauncher.ui.t3ui.SheetStage
import app.olauncher.ui.t3ui.StillView
import app.olauncher.t3.SheetRules
import app.olauncher.t3.T3Added
import app.olauncher.helper.ReplyBubble
import app.olauncher.t3.T3Quote
import app.olauncher.t3.T3Held
import app.olauncher.t3.AssistantChat
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.AssistantHeader
import app.olauncher.t3.T3AssistantLooks
import app.olauncher.t3.T3AssistantStyles
import app.olauncher.t3.AssistantMessage
import app.olauncher.t3.AssistantThreadLink
import app.olauncher.t3.AssistantJob
import app.olauncher.t3.T3CardAct
import app.olauncher.t3.T3CardFolds
import app.olauncher.t3.CardDrawing
import app.olauncher.t3.AssistantJobState
import app.olauncher.t3.T3Inbox
import app.olauncher.t3.T3Lock
import app.olauncher.helper.Lockdown
import app.olauncher.t3.T3ChatCards
import app.olauncher.t3.T3ChatAct
import app.olauncher.t3.T3ChatRequests
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Links
import app.olauncher.t3.T3Markdown
import app.olauncher.t3.T3Live
import app.olauncher.t3.T3LiveEvent
import app.olauncher.t3.T3LiveLine
import app.olauncher.t3.T3Media
import app.olauncher.t3.T3Sound
import app.olauncher.t3.T3Assistant
import app.olauncher.t3.T3AssistantSend
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3BackupAnswers
import app.olauncher.t3.T3Block
import app.olauncher.t3.T3Draft
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3OutState
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3KeyAction
import app.olauncher.t3.T3KeyState
import app.olauncher.t3.T3QuickRules
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.T3ReplySuggestions
import app.olauncher.t3.T3RowDiff
import app.olauncher.t3.T3RowId
import app.olauncher.t3.T3SendOutcome
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3VoiceSend
import app.olauncher.ui.t3ui.ActionPills
import app.olauncher.ui.t3ui.AssistantCardView
import app.olauncher.ui.t3ui.CardPixels
import app.olauncher.ui.t3ui.JobCardView
import app.olauncher.ui.t3ui.HoldFrame
import app.olauncher.ui.t3ui.MessageHold
import app.olauncher.ui.t3ui.AssistantDots
import app.olauncher.ui.t3ui.AssistantFaceView
import app.olauncher.ui.t3ui.AssistantHeaderViews
import app.olauncher.ui.t3ui.ComposeBar
import app.olauncher.helper.ScreenSight
import app.olauncher.t3.SightRules
import app.olauncher.helper.VoiceNotes
import app.olauncher.ui.t3ui.AddScreen
import app.olauncher.ui.t3ui.HoldAction
import app.olauncher.ui.t3ui.HoldMenu
import app.olauncher.ui.t3ui.ReplyMediaViewer
import app.olauncher.ui.t3ui.T3Overlay
import app.olauncher.ui.t3ui.T3AddedPage
import app.olauncher.ui.t3ui.MarkdownView
import app.olauncher.ui.t3ui.PictureView
import app.olauncher.ui.t3ui.QuoteStrip
import app.olauncher.ui.t3ui.ReplyMediaContext
import app.olauncher.ui.t3ui.ReplyMediaViews
import app.olauncher.ui.t3ui.ReplySuggestionsView
import app.olauncher.ui.t3ui.SoundRow
import app.olauncher.ui.t3ui.ScreenshotAccess
import app.olauncher.ui.t3ui.ScreenshotsPage
import app.olauncher.ui.t3ui.T3Colors
import java.io.File
import java.util.Date
import java.util.UUID
import kotlin.concurrent.thread

class AssistantPageFragment : Fragment() {
    private val t3Text = app.olauncher.ui.t3ui.T3TextContext { it.assistantTextScale }
    override fun getContext(): android.content.Context? = t3Text.of(super.getContext())

    companion object {
        private const val TOP_DP = 20
        private const val SAVE_DELAY_MS = 600L
        private const val SLOW_MS = 10_000L
        private const val SHUT_MS = 2_000L
        private const val FAST_MS = 3_000L
        private const val KEY = T3AssistantSend.DRAFT_KEY

        private const val OVER_APP = "overApp"
        private const val GLASS = "glass"
        private const val AROUND_DP = 10
        private const val FLING_MS = 120L
        private const val PANEL_TOP = 0.24f
        private const val PANEL_STRIP_DP = 48
        private const val GLASS_EDGE = 0x40FFFFFF
        private const val HIDE_MS = 120L
        private const val SENT_PICTURE_TALL = 0.4f
        private const val ADDED_WIDE = 0.45f
        private const val SUGGESTIONS_TOP_DP = 7
        private const val SUGGESTIONS_BOTTOM_DP = 6
        private const val WHY_MS = 6_000L
        private const val HIDE_WITH_KEYBOARD_MS = 250L
        private const val PULL = "pull"

        private val PENDING = T3Added("", T3Added.Kind.IMAGE, "")

        private var onScreen: java.lang.ref.WeakReference<AssistantPageFragment>? = null

        internal fun takesSideButton(context: android.content.Context) =
            front != null && T3QuickStore.sideButton(context).let { it.isChat || it == app.olauncher.t3.T3SideButton.OVERLAY }

        internal val front: AssistantPageFragment? get() = onScreen?.get()?.takeIf { it.started && !it.early && it.view != null && !it.cardsOnly && it.blockedUntil == null }

        internal fun overApp(glass: Boolean = false) = AssistantPageFragment().apply { arguments = bundleOf(OVER_APP to true, GLASS to glass) }

        internal fun route() = NavRoute(R.id.assistantFragment, bundleOf(), "assistant")

        internal fun settingsPath() = T3SettingsLists.groupPath("assist")
    }

    private lateinit var bar: ComposeBar
    private lateinit var line: TextView
    private lateinit var quoted: QuoteStrip
    private lateinit var addedRow: LinearLayout
    private lateinit var pills: ActionPills
    private var pillsShown: Boolean? = null
    private lateinit var face: AssistantFaceView
    private lateinit var header: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var page: FrameLayout
    private var style = T3AssistantStyles.DEFAULT
    private var pageInk = 0
    private var headerSig: Any? = null
    private var headerMode = AssistantHeader.FULL
    private var keyboard = false
    private var dots: AssistantDots? = null
    private val changeLook = Runnable { if (view != null) render() }
    private val hideWhy = Runnable { if (view != null) showWhy(false) }
    private lateinit var why: TextView
    private var watch: AvatarWatch? = null
    private var listening = false
    private val checkRecording = Runnable { if (view != null && listening != bar.recording) render() }
    private val onRecording: () -> Unit = { handler.post(checkRecording) }
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var composeHost: View
    private lateinit var iconsHost: FrameLayout
    private var icons: HoldMenu? = null
    private var keyboardWasDown = false
    private var opening = false
    private var waitingToSend = false
    var busy = false
        private set
    private val overApp get() = arguments?.getBoolean(OVER_APP) == true
    val glass get() = arguments?.getBoolean(GLASS) == true
    private val frost = Frost()
    private var backdrop: GlassBackdrop? = null
    private var still: StillView? = null
    private var adding = false
    private var keysAway = false
    private val stage: SheetStage? get() = (activity as? QuickSheetActivity)?.stage
    private val unshown get() = unseen.hidden || stage?.still == true
    private var glassLook = GlassLook.MESSAGES
    private var see = false
    private var scrolledAt = 0L
    private var stoppedFling = false
    private lateinit var cardView: AssistantCardView
    private var cardsOnly = false
    private var shut = false
    private val watchShut = object : Runnable {
        override fun run() {
            if (view == null || !started) return
            if (T3Gate.cardsOnly(requireContext().applicationContext) != shut) render()
            handler.postDelayed(this, SHUT_MS)
        }
    }
    private var editing: String? = null
    private var cardItems: List<T3Item> = emptyList()
    private var cardShown: T3Item? = null
    private var lineItems: List<T3Item> = emptyList()
    val cardOpen get() = ::cardView.isInitialized && cardView.open
    private val redrawCards = Runnable { if (view != null) render() }
    private var blockedUntil: Long? = null
    private lateinit var lockView: LinearLayout
    private lateinit var lockWords: TextView
    private val unblock = Runnable {
        if (view == null) return@Runnable
        render()
        if (started) restartPoll()
    }
    private val shotAccess = ScreenshotAccess(this)
    private var shotView: app.olauncher.ui.t3ui.RecentShotView? = null
    private var sending = false
    private val unseen by lazy { AddScreen.Unseen(KEY, handler) }
    private var look: ScreenSight.Look? = null
    private var savedText: String? = null
    private var started = false
    private var early = false
    private var phoneOff = false
    private var shownSig: Any? = null
    private var stick = false
    private val handler = Handler(Looper.getMainLooper())
    private val saveSoon = Runnable { saveText() }
    private val onLateWords: (String) -> Boolean = { words ->
        if (view == null || sending) false
        else {
            bar.append(words)
            saveText()
            true
        }
    }
    private val onDraft: (String) -> Unit = { k -> if (k == KEY && view != null) showDraft() }
    private val onStore: () -> Unit = { if (view != null) render() }
    private var pollGen = 0
    private var looking = false
    private var lookAgain = false
    private var liveLine: T3LiveLine? = null
    private var live: T3Live.Kept? = null
    private var liveView: TextView? = null
    private val liveDone = HashSet<String>()
    private var wasAnswering = false
    private var liveDrawnAt = 0L
    private val drawLive = Runnable {
        val words = live?.live?.words.orEmpty()
        val drawn = liveView
        if (drawn != null && words.isNotBlank() && drawn.text.toString() != words) {
            drawn.text = words
            liveDrawnAt = android.os.SystemClock.uptimeMillis()
        }
    }
    private val liveEnds = Runnable { if (view != null) render() }
    private val liveListener = object : T3LiveLine.Listener {
        override fun onEvent(event: T3LiveEvent) {
            if (view == null) return
            when (event) {
                T3LiveEvent.Changed -> chatChanged()
                is T3LiveEvent.Live -> showLive(event.live)
            }
        }

        override fun onDown() {
            if (view == null) return
            showLive(null)
            if (!looking) {
                handler.removeCallbacks(poll)
                handler.postDelayed(poll, FAST_MS)
            }
        }
    }
    private val poll = object : Runnable {
        override fun run() {
            if (!started || early) return
            val gen = pollGen
            val app = context?.applicationContext ?: return
            looking = true
            thread(name = "t3-assistant-poll") {
                val result = T3AssistantStore.refresh(app)
                handler.post {
                    if (view == null || gen != pollGen) return@post
                    looking = false
                    if (result !is T3AssistantStore.Result.Fresh) render()
                    val chat = T3AssistantStore.chat(app)
                    val quick = chat?.answering == true || chat?.chat?.any { it.fromUser && it.answer == "waiting" } == true || T3Outbox.list(app).any { it.assistant && it.state != T3OutState.NOT_SENT }
                    handler.removeCallbacks(this)
                    if (lookAgain) {
                        lookAgain = false
                        handler.post(this)
                    } else handler.postDelayed(this, if (quick && liveLine?.connected != true) FAST_MS else SLOW_MS)
                }
            }
        }
    }

    private val draft: T3Draft get() = T3Drafts.get(requireContext(), KEY)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        face = AssistantFaceView(context, "chat")
        header = FrameLayout(context).apply {
            clipChildren = false
            setPadding(0, 0, 0, 6.dpToPx())
            setOnLongClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                saveText()
                Nav.open(this@AssistantPageFragment, Routes.itemSettings(this@AssistantPageFragment, SettingsFragment.PROJECTS, settingsPath()))
                true
            }
        }
        headerSig = null
        shownSig = null
        why = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_SMALL
            gravity = Gravity.CENTER
            setPadding(24.dpToPx(), 0, 24.dpToPx(), 6.dpToPx())
            visibility = View.GONE
        }
        keyboard = false
        headerMode = AssistantHeader.FULL
        see = false
        glassLook = T3QuickStore.glassLook(context)
        status = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_SMALL
            gravity = Gravity.CENTER
            setPadding(24.dpToPx(), 0, 24.dpToPx(), 6.dpToPx())
            visibility = View.GONE
        }
        list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(16.dpToPx(), 4.dpToPx(), 16.dpToPx(), 6.dpToPx())
            addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                val before = oldBottom - oldTop
                if (before > 0 && bottom - top > before && before - (scroll.height + scroll.scrollY) < (if (liveView == null) 80 else 8).dpToPx()) toBottom()
            }
        }
        scroll = ScrollView(context).apply {
            isFillViewport = true
            addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnClickListener { if (!see) focusBox() }
            setOnScrollChangeListener { _, _, _, _, _ ->
                scrolledAt = android.os.SystemClock.uptimeMillis()
                if (see) invalidateGlass(list)
                markSeen()
            }
            addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                val before = oldBottom - oldTop
                if (before > 0 && bottom - top < before && list.bottom - (before + scrollY) < 80.dpToPx()) toBottom()
            }
        }
        line = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(T3Colors.AMBER)
            setPadding(24.dpToPx(), 2.dpToPx(), 24.dpToPx(), 8.dpToPx())
            maxLines = 2
            setOnClickListener { showAdded() }
        }
        quoted = QuoteStrip(context, lines = 1) { T3Drafts.update(context, KEY) { it.copy(quote = "") } }.apply { setPadding(24.dpToPx(), 0, 16.dpToPx(), 0) }
        pills = ActionPills(context) { pill -> holdActions().firstOrNull { it.key == pill.action }?.run?.invoke() }
        pillsShown = null
        val shot = app.olauncher.ui.t3ui.RecentShotView(context).also { shotView = it }
        shot.bind(this, shotAccess, { KEY }, {})
        bar = ComposeBar(context).apply {
            onHoldRecording = { openIcons(asked = true) }
            onBack = { putKeysAway() }
            hint = getString(R.string.t3p_reply_hint)
            micHost = this@AssistantPageFragment
            onTextChanged = {
                handler.removeCallbacks(saveSoon)
                handler.postDelayed(saveSoon, SAVE_DELAY_MS)
                if (editing != null && bar.text.isBlank()) {
                    editing = null
                    handler.post { renderNow() }
                }
            }
            onSend = { whenAdded { send() } }
            onStopAndSend = { whenAdded { if (bar.recording) voiceSend() else send() } }
            menuNames = { T3QuickStore.iconNames(context) }
            keepsWords({ KEY }) { R.id.assistantFragment to Bundle() }
            dropsOnLeave = true
            actions = {
                icons?.dismiss()
                holdActions()
            }
        }
        icons = null
        savedText = null
        keyboardWasDown = false
        iconsHost = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(9.dpToPx(), 0, 9.dpToPx(), 6.dpToPx())
            visibility = View.GONE
        }
        composeHost = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(quoted, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(LinearLayout(context).apply {
                addedRow = this
                addView(line, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(shot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 18.dpToPx() })
                addView(pills, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 16.dpToPx() })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(iconsHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        lockWords = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            gravity = Gravity.CENTER
            setPadding(24.dpToPx(), 10.dpToPx(), 24.dpToPx(), 6.dpToPx())
        }
        lockView = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            addView(android.widget.ImageView(context).apply {
                setImageResource(R.drawable.ic_app_lock)
                imageTintList = android.content.res.ColorStateList.valueOf(T3Colors.AMBER)
            }, LinearLayout.LayoutParams(32.dpToPx(), 32.dpToPx()))
            addView(lockWords, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        blockedUntil = null
        cardView = AssistantCardView(context).apply {
            onAct = ::cardAct
            onFold = ::foldCards
            onLine = ::openCard
            onMenu = ::cardMenu
        }
        content = object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                fitHeader(widthMeasureSpec, View.MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, TOP_DP.dpToPx(), 0, 0)
            addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(why, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(lockView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(cardView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(composeHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        content.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            placeBackdrop()
            if (see) invalidateGlass(content)
        }
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val real = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val shownIme = stage?.keysHeight(real) ?: real
            if (shownIme == 0) keysAway = false
            val ime = if (keysAway) 0 else shownIme
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            if (keyboard && ime == 0 && stage?.keys == SheetRules.Keys.PASS) still?.drop()
            keyboard = ime > 0
            view.updatePadding(top = pageTop(top),
                bottom = (maxOf(ime, bars) - (if (ime > 0) 12 else 0).dpToPx()).coerceAtLeast(0))
            keyboard = ime > 0
            if (!keyboard) keyboardWasDown = true
            else if (keyboardWasDown) view.post { icons?.dismiss() }
            still?.bars(top, bars)
            insets
        }
        page = FrameLayout(context).apply {
            isClickable = true
            addView(content)
        }
        dots = null
        liveView = null
        wasAnswering = false
        showDraft()
        bar.quietKeyboard = glass
        if (!overApp) render()
        val pull = PullDismissLayout(context).apply {
            tag = PULL
            addView(page)
            onDismiss = { if (isAdded) close() }
            pullUpTo(this@AssistantPageFragment) { ProjectFolders.route(requireContext(), "t3") }
        }
        if (!glass) return pull
        pull.onTouching = { down -> if (down) stoppedFling = android.os.SystemClock.uptimeMillis() - scrolledAt < FLING_MS }
        pull.tapAway = { x, y -> tappedAway(pull, x, y) }
        val behind = GlassBackdrop(context, frost).apply { visibility = View.GONE }
        backdrop = behind
        val picture = StillView(context)
        still = picture
        return FrameLayout(context).apply {
            addView(picture)
            addView(behind)
            addView(pull)
            viewTreeObserver.addOnPreDrawListener {
                val alpha = page.alpha * pull.alpha
                if (behind.alpha != alpha) behind.alpha = alpha
                true
            }
            addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
                if (!picture.fits(r - l, b - t)) picture.drop()
                if (!frost.fits(r - l, b - t)) {
                    frost.drop()
                    post { if (view != null) dressGlass() }
                }
            }
        }
    }

    private fun pageTop(bars: Int): Int {
        val usual = maxOf(TOP_DP.dpToPx(), bars + 8.dpToPx())
        if (!see || glassLook != GlassLook.PANEL) return usual
        if (keyboard) return bars + PANEL_STRIP_DP.dpToPx()
        return maxOf(bars + PANEL_STRIP_DP.dpToPx(), (resources.displayMetrics.heightPixels * PANEL_TOP).toInt())
    }

    private fun tappedAway(pull: PullDismissLayout, x: Float, y: Float): Boolean {
        if (!see || view == null) return false
        if (!GlassRules.empty(x, y, drawn(pull), AROUND_DP.dpToPx())) return false
        if (HoldRow.close()) return true
        selectingId?.let {
            stopSelecting(it)
            return true
        }
        bar.menu?.let {
            it.dismiss()
            return true
        }
        if (stoppedFling || sending || waitingToSend || busy || bar.transcribing || unshown) return true
        close()
        return true
    }

    private fun drawn(pull: View): List<GlassRules.Box> {
        val here = IntArray(2).also { pull.getLocationInWindow(it) }
        val at = Rect()
        val boxes = ArrayList<GlassRules.Box>()
        fun add(v: View?) {
            if (v == null || !v.isShown || v.width == 0 || v.height == 0 || !v.getGlobalVisibleRect(at)) return
            boxes.add(GlassRules.Box(at.left - here[0], at.top - here[1], at.right - here[0], at.bottom - here[1]))
        }
        fun each(group: View?, action: (View) -> Unit) {
            if (group is ViewGroup) for (i in 0 until group.childCount) action(group.getChildAt(i))
        }
        each(header) { wrapper -> each(wrapper) { group -> each(group) { add(it) } } }
        add(why)
        add(status)
        add(composeHost)
        add(cardView.takeIf { it.visibility == View.VISIBLE && it.childCount > 0 })
        each(list) { row ->
            when {
                row is ReplySuggestionsView -> each(row) { add(it) }
                row is HoldFrame || row is FrameLayout -> each(row) { add(it) }
                else -> add(row)
            }
        }
        return boxes
    }

    private fun invalidateGlass(v: View) {
        v.invalidate()
        if (v is ViewGroup) for (i in 0 until v.childCount) invalidateGlass(v.getChildAt(i))
    }

    private fun base() = ColorUtils.setAlphaComponent(pageInk, 255)

    private fun glassFill(fill: Int?, text: Int, least: Float = glassLook.least): Int {
        if (!glassLook.sheer && fill != null) return ColorUtils.setAlphaComponent(fill, 255)
        return GlassRules.fill(text, fill ?: base(), base(), glassLook.scrim, if (glassLook.sheer) least else 0.75f)
    }

    private fun glassBack(radiusDp: Int = 12, fill: Int? = null) = FrostDrawable(
        frost.takeIf { glassLook.sheer }, glassFill(fill, T3AssistantStyles.readable(pageInk)), radiusDp.dpToPx().toFloat())

    private fun backed(v: TextView, side: Int = 8) {
        v.background = glassBack()
        v.setPadding(side.dpToPx(), 3.dpToPx(), side.dpToPx(), 3.dpToPx())
    }

    private fun backedParams(v: View, top: Int = 0, bottom: Int = 6) {
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = top.dpToPx()
            bottomMargin = bottom.dpToPx()
        }
    }

    private fun dressGlass() {
        if (!see) return
        val ink = T3AssistantStyles.readable(pageInk)
        val bare = !frost.there
        page.background = null
        backdrop?.let {
            it.visibility = View.VISIBLE
            val scrim = GlassRules.alpha(base(), if (bare) glassLook.bare else glassLook.scrim)
            it.show(scrim, if (glassLook == GlassLook.PANEL) 24.dpToPx().toFloat() else 0f, glassLook == GlassLook.FADE, glassLook.frosted && glassLook != GlassLook.MESSAGES)
        }
        status.setTextColor(ink)
        listOf(status, why).forEach {
            backed(it, 10)
            backedParams(it)
        }
        why.setTextColor(ink)
        quoted.background = glassBack()
        iconsHost.background = if (T3QuickStore.iconNames(requireContext())) glassBack() else null
        backed(line)
        val input = style.input
        val words = T3AssistantStyles.textOn(input.text, input.fill ?: base(), pageInk)
        val field = FrostDrawable(frost.takeIf { glassLook.sheer }, glassFill(input.fill, words),
            input.corner.dpToPx().toFloat(), input.border ?: GLASS_EDGE, 1.dpToPx().toFloat())
        bar.glass(field, glassBack(), ColorUtils.setAlphaComponent(words, 220))
        invalidateGlass(page)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (opening) opened(openMic, look, openTyping)
    }

    private var listSeen = View.VISIBLE
    private var openMic = true
    private var openTyping = false

    fun opened(mic: Boolean = true, sight: ScreenSight.Look? = null, typing: Boolean = false) {
        if (view == null) {
            openMic = mic
            openTyping = typing
            look = sight
            opening = true
            return
        }
        opening = false
        look = null
        val app = requireContext().applicationContext
        frost.drop()
        still?.drop()
        val shown = requireView()
        if (T3Block.on(app) || T3Gate.cardsOnly(app)) {
            showDraft()
            stage?.go(false, null, { shown.alpha = 1f }) {}
            return
        }
        if (mic || typing) {
            AddScreen.drop(app, KEY)
            AddScreen.drop(app, T3QuickRules.DRAFT_KEY)
        }
        val kept = (takeCardText(app) || T3QuickStore.wordsWaiting(app, KEY)) && draft.text.isNotBlank()
        showDraft()
        val records = mic && !kept && T3QuickStore.recordOnOpen(app) && !Dictation.active && T3QuickStore.micAllowed(app)
        val asksMic = records && !VoiceNotes.canRecord(app)
        val save = (mic || typing) && T3QuickStore.screenOnOpen(app)
        val keys = stage?.takeIf { it.waiting }?.keysFor(typing) ?: SheetRules.Keys.NONE
        val covers = SheetRules.covered(keys)
        val stands = glass && SheetRules.covers(keys, true, ScreenSight.launcher?.invoke() != null)
        val bubbles = if (mic || typing) emptyList() else ReplyBubble.boxes()
        val frosted: ((android.graphics.Bitmap) -> Unit)? = if (!(glass && glassLook.frosted)) null else { shot ->
            val screen = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            app.getSystemService(android.view.WindowManager::class.java).defaultDisplay.getRealMetrics(screen)
            val tiny = Frost.tiny(shot, screen.widthPixels, screen.heightPixels, glassLook.blur, bubbles)
            handler.post {
                if (view === shown && unshown) {
                    frost.set(tiny)
                    dressGlass()
                }
            }
        }
        val covering = stage
        val whole: ((android.graphics.Bitmap) -> Unit)? = if (!covers) null else { picture ->
            covering?.cover(picture)
            if (stands) handler.post { if (view === shown && covering?.waiting == true) still?.set(picture) }
        }
        shown.alpha = 0f
        if (covers) {
            stage?.prepare(bar.box) { showList() }
            if (stage?.knowsKeys != true) {
                listLater = true
                scroll.visibility = View.GONE
            }
        }
        val show: (Boolean) -> Unit = { added ->
            if (view === shown) {
                adding = added
                showDraft()
                T3Pickers.whenAdded(KEY) {
                    adding = false
                    if (view != null) showDraft()
                }
                shotView?.whenLooked {
                    if (view === shown) {
                        val held = stage?.waiting == true
                        val seen = {
                            showList()
                            shown.alpha = 1f
                            if (asksMic) bar.record()
                        }
                        stage?.go(typing, bar.box, seen) { markWhenDrawn() } ?: seen()
                        if (typing && !held) type()
                    }
                }
            }
        }
        val hid = unseen.take(app, sight, hide = {}, show = show, save = save, frosted = frosted, whole = whole, bubble = bubbles.isNotEmpty())
        if (records && !asksMic) bar.record()
        if (!typing) openIcons()
        if (!hid) show(false)
    }

    private var listLater = false

    private fun showList() {
        if (!listLater) return
        listLater = false
        if (view == null) return
        scroll.visibility = listSeen
        toBottom()
    }

    private fun putKeysAway(): Boolean {
        val stage = stage ?: return false
        if (!keyboard || bar.menu?.isShowing == true) return false
        return stage.hideKeys {
            keysAway = true
            ViewCompat.requestApplyInsets(content)
        }
    }

    private fun takeCardText(app: android.content.Context): Boolean {
        val card = T3Drafts.get(app, T3QuickRules.DRAFT_KEY)
        if (!card.canSend || T3QuickStore.project(app) != null) return false
        val unseen = T3QuickStore.wordsWaiting(app)
        T3Drafts.update(app, KEY) { it.merged(T3Draft(text = card.text, added = card.added)) }
        T3Drafts.update(app, T3QuickRules.DRAFT_KEY) { T3Draft() }
        T3QuickStore.setWordsWaiting(app, false)
        return unseen
    }

    fun type() {
        if (view == null || blockedUntil != null || unshown || bar.recording) return
        stage?.takeKeys()
        bar.type()
    }

    fun press() {
        if (view == null || busy || blockedUntil != null || unshown) return
        val covered = bar.menu?.isShowing == true || HoldRow.showing || ReplyMediaViewer.showing || T3Overlay.showing
        when (T3QuickRules.chatPress(bar.recording, bar.transcribing || waitingToSend, sending, covered)) {
            T3KeyAction.CLOSE_OVERLAY -> {
                bar.menu?.dismiss()
                HoldRow.close()
                ReplyMediaViewer.dismissAll()
                T3Overlay.closeAll()
            }
            T3KeyAction.STOP_AND_SEND ->
                if (SightRules.needsWords(draft, T3QuickStore.chatShot(requireContext()), byKey = true)) whenAdded { if (bar.recording) voiceSend(byKey = true) }
                else bar.send.performClick()
            T3KeyAction.START_MIC -> {
                if (Dictation.active) return requireContext().showToast(getString(R.string.t3_mic_busy))
                bar.record()
                openIcons()
            }
            T3KeyAction.NEW_CHAT, T3KeyAction.NOTHING -> {}
        }
    }

    private fun shownPills(context: android.content.Context) = T3QuickRules.pills(T3QuickStore.pills(context), T3QuickStore.pillsOff(context), overApp)

    private fun showPills() {
        val context = requireContext()
        val shown = shownPills(context)
        val ink = T3AssistantStyles.readable(pageInk)
        pills.show(shown, T3QuickStore.pillStyle(context), ink, T3AssistantStyles.accentOn(T3Colors.AMBER, ink, null, pageInk),
            if (see) glassFill(null, ink) else 0)
        val on = shown.isNotEmpty()
        if (pillsShown == on) return
        pillsShown = on
        if (on) icons?.dismiss()
        line.minHeight = if (on) 36.dpToPx() else 0
        line.gravity = if (on) Gravity.CENTER_VERTICAL else Gravity.TOP or Gravity.START
        addedRow.gravity = if (on) Gravity.CENTER_VERTICAL else Gravity.BOTTOM
        addedRow.setPadding(if (on) 16.dpToPx() else 0, 0, 0, 0)
        line.maxWidth = if (on) (resources.displayMetrics.widthPixels * ADDED_WIDE).toInt() else Int.MAX_VALUE
        if (on || see) line.setPadding(8.dpToPx(), 0, 8.dpToPx(), 0) else line.setPadding(24.dpToPx(), 2.dpToPx(), 24.dpToPx(), 8.dpToPx())
        line.layoutParams = LinearLayout.LayoutParams(if (on || see) ViewGroup.LayoutParams.WRAP_CONTENT else 0, ViewGroup.LayoutParams.WRAP_CONTENT, if (on || see) 0f else 1f)
            .apply { if (see && !on) marginStart = 16.dpToPx() }
        shotView?.let { shot ->
            shot.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = if (on) (-8).dpToPx() else 0
                marginEnd = (if (on) 4 else 18).dpToPx()
            }
        }
    }

    private fun openIcons(asked: Boolean = false) {
        val context = requireContext()
        if (icons != null || !asked && (shownPills(context).isNotEmpty() || !T3QuickStore.iconsOpen(context) || keyboard && keyboardWasDown)) return
        val shown = shownPills(context).map { it.action }
        val actions = holdActions().filter { it.key !in shown }
        if (actions.isEmpty()) return
        iconsHost.visibility = View.VISIBLE
        icons = HoldMenu.pin(iconsHost, actions, T3QuickStore.iconNames(context)) {
            icons = null
            iconsHost.visibility = View.GONE
        }
    }

    private fun whenAdded(action: () -> Unit) {
        if (waitingToSend) return
        waitingToSend = true
        bar.busy = true
        T3Pickers.whenAdded(KEY) {
            waitingToSend = false
            bar.busy = false
            if (view != null && started) action()
        }
    }

    private fun showAdded() {
        saveText()
        if (!overApp) return Nav.open(this, DataLists.route(requireContext(), T3Lists.ADDED, KEY))
        val app = requireContext().applicationContext
        T3AddedPage.open(this, KEY, { a -> leaving { openAddedFile(a) } }) { a ->
            T3Drafts.update(app, KEY) { d -> d.minus(a.id) }
            T3Files.delete(listOf(a))
        }
    }

    private fun leaving(open: () -> Unit) {
        saveText()
        bar.goAway()
        open()
        if (!app.olauncher.helper.FilePicking.active) bar.comeBack()
    }

    private fun addScreen() {
        val app = requireContext().applicationContext
        val service = AddScreen.service(requireContext()) ?: return
        val window = requireActivity().findViewById<View>(android.R.id.content)
        saveText()
        busy = true
        val wait = if (keyboard) HIDE_WITH_KEYBOARD_MS else HIDE_MS
        bar.box.hideKeyboard()
        window.visibility = View.INVISIBLE
        window.postDelayed({
            AddScreen.take(app, KEY, service) {
                busy = false
                window.visibility = View.VISIBLE
                if (!started) activity?.finish()
            }
        }, wait)
    }

    override fun onStart() {
        super.onStart()
        started = true
        early = androidx.fragment.app.OutOfSight.now
        onScreen = java.lang.ref.WeakReference(this)
        if (!early) T3QuickStore.setWordsWaiting(requireContext(), false, KEY)
        app.olauncher.helper.FilePicking.active = false
        if (!overApp) AddScreen.drop(requireContext(), KEY)
        T3Drafts.addListener(onDraft)
        T3VoiceSend.showing(KEY, onLateWords)
        T3AssistantStore.addListener(onStore)
        T3BackupAnswers.watching(true)
        Dictation.addListener(onRecording)
        (watch ?: AvatarWatch(requireContext()) { if (view != null) connectionChanged() }.also { watch = it }).on(true)
        shotView?.refresh()
        showDraft()
        cardView.start()
        render()
        handler.removeCallbacks(watchShut)
        handler.postDelayed(watchShut, SHUT_MS)
        if (!early) restartPoll()
    }

    private fun restartPoll() {
        pollGen++
        looking = false
        lookAgain = false
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    private fun connectionChanged() {
        val off = Reach.phoneOff(requireContext())
        if (phoneOff && !off) restartPoll()
        phoneOff = off
        render()
    }

    private fun chatChanged() {
        if (looking) lookAgain = true else restartPoll()
    }

    private fun syncLine() {
        val context = context ?: return
        val app = context.applicationContext
        val wanted = started && !early && !cardsOnly && blockedUntil == null && T3Store(app).signedIn && T3AssistantStore.chat(app)?.enabled != false
        if (!wanted) return closeLine()
        val open = liveLine
        if (open == null || open.closed) liveLine = T3LiveLine.open(app, liveListener)
    }

    private fun closeLine() {
        liveLine?.close()
        liveLine = null
        live = null
        liveView = null
        handler.removeCallbacks(liveEnds)
    }

    private fun showLive(next: app.olauncher.t3.AssistantLive?) {
        val before = live
        live = T3Live.next(before, next, System.currentTimeMillis(), liveDone)
        handler.removeCallbacks(liveEnds)
        live?.endsAt?.let { handler.postDelayed(liveEnds, (it - System.currentTimeMillis()).coerceAtLeast(0)) }
        val words = live?.live?.words.orEmpty()
        val drawn = liveView?.takeIf { (it.parent?.parent as? View)?.parent === list }
        if (drawn == null || words.isBlank() || before?.live?.id != live?.live?.id) {
            if (words.isNotBlank() || drawn != null) render()
            return
        }
        handler.removeCallbacks(drawLive)
        handler.postDelayed(drawLive, T3Live.drawIn(liveDrawnAt, android.os.SystemClock.uptimeMillis()))
    }

    override fun onStop() {
        started = false
        handler.removeCallbacks(watchShut)
        closeLine()
        if (onScreen?.get() === this) onScreen = null
        pollGen++
        handler.removeCallbacks(poll)
        T3Drafts.removeListener(onDraft)
        T3VoiceSend.gone(KEY, onLateWords)
        T3AssistantStore.removeListener(onStore)
        T3BackupAnswers.watching(false)
        Dictation.removeListener(onRecording)
        watch?.on(false)
        cardView.stop()
        T3Sound.stop()
        if (overApp && !busy && !app.olauncher.helper.FilePicking.active && activity?.isChangingConfigurations != true) {
            unseen.cancel()
            AddScreen.drop(requireContext(), KEY)
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (early) {
            early = false
            T3QuickStore.setWordsWaiting(requireContext(), false, KEY)
            restartPoll()
        }
        bar.comeBack()
        moving(true)
        render()
    }

    override fun onPause() {
        moving(false)
        saveText()
        super.onPause()
    }

    private fun moving(on: Boolean) {
        face.motion.running = on
        dots?.running = on
        if (!on) {
            handler.removeCallbacks(changeLook)
            handler.removeCallbacks(unblock)
            handler.removeCallbacks(redrawCards)
        }
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        frost.drop()
        still?.drop()
        still = null
        backdrop = null
        cardView.drop()
        super.onDestroyView()
    }

    private fun atBottom() = scroll.childCount == 0 || scroll.getChildAt(0).bottom - (scroll.height + scroll.scrollY) < 80.dpToPx()

    private fun toBottom() {
        scroll.doOnPreDraw { scroll.scrollTo(0, (list.bottom - scroll.height).coerceAtLeast(0)) }
        scroll.invalidate()
    }

    private fun focusBox() {
        if (composeHost.visibility != View.VISIBLE) return
        stage?.takeKeys()
        bar.box.requestFocus()
        requireContext().getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(bar.box, 0)
    }

    fun back() = close()

    private fun close() {
        bar.leave()
        saveText()
        (activity as? QuickSheetActivity)?.let { host -> return host.leave(covered = still?.there == true) {
            view?.findViewWithTag<View>(PULL)?.alpha = 0f
            backdrop?.alpha = 0f
        } }
        bar.box.hideKeyboard()
        findNavController().popBackStack()
    }

    private fun showDraft() {
        val d = draft
        if (d.text != savedText && d.text != bar.text) bar.text = d.text
        savedText = d.text
        quoted.show(d.quote)
        val words = t3DraftLine(requireContext(), if (adding && T3QuickStore.chatShot(requireContext()) == null) d.copy(added = d.added + PENDING) else d, null)
        line.text = words
        line.visibility = if (words == null) View.GONE else View.VISIBLE
        bar.menu?.refresh()
        icons?.refresh()
    }

    private fun saveText() {
        handler.removeCallbacks(saveSoon)
        if (view == null || sending) return
        val text = bar.text
        savedText = text
        T3Drafts.update(requireContext(), KEY) { it.copy(text = text) }
    }

    private fun render() {
        val context = context ?: return
        val app = context.applicationContext
        val chat = T3AssistantStore.chat(app)
        face.face = AssistantFace.orDefault(T3AssistantStore.face(app))
        val now = System.currentTimeMillis()
        listening = bar.recording
        face.portrait = AvatarNow.portrait(context, listening)
        face.motion.look = if (face.portrait == null) T3AssistantStore.look(app) else null
        if (why.visibility == View.VISIBLE) showWhy(face.portrait != null)
        handler.removeCallbacks(changeLook)
        if (isResumed) chat?.let { T3AssistantLooks.nextChangeAt(it.states, now) }?.let { handler.postDelayed(changeLook, it - now + 200) }
        dress(chat)
        val block = T3Block.current(app)
        if (block != null && blockedUntil == null) shutBox(app)
        blockedUntil = block?.until
        handler.removeCallbacks(unblock)
        if (block != null && isResumed) handler.postDelayed(unblock, block.until - now + 200)
        val cardsShown = showCards(app)
        val nowSee = glass && cardsShown && block == null && !cardsOnly && !cardView.open
        if (nowSee != see) {
            see = nowSee
            if (!see) {
                backdrop?.visibility = View.GONE
                listOf(status, why, line).forEach { it.background = null }
                quoted.background = null
                iconsHost.background = null
                bar.unglass()
            }
            headerSig = null
            shownSig = null
            pillsShown = null
            dress(chat)
            ViewCompat.requestApplyInsets(content)
        }
        if (!cardsShown) return closeLine()
        timeCards(app, now)
        syncLine()
        val answering = chat?.answering == true
        T3Live.finished(live, chat?.chat.orEmpty())?.let { liveDone.add(it) }
        live = T3Live.current(live, chat?.chat.orEmpty(), wasAnswering && !answering, now)
        wasAnswering = answering
        if (cardsOnly) T3Sound.stop()
        val since = block?.let { if (cardsOnly) emptyList() else T3Block.visible(chat?.chat.orEmpty(), it.startedAt) }
        val shown = since ?: chat?.chat.orEmpty()
        composeHost.visibility = if (block == null && !cardsOnly && T3Assistant.showsSendBox(chat)) View.VISIBLE else View.GONE
        listSeen = when {
            since != null -> if (T3Assistant.visible(since, now).isEmpty()) View.GONE else View.VISIBLE
            cardsOnly -> View.INVISIBLE
            else -> View.VISIBLE
        }
        scroll.visibility = if (listLater) View.GONE else listSeen
        showLock(block)
        placeHeader()
        if (block == null) showStatus(chat) else status.visibility = View.GONE
        val held = if (block == null) T3Outbox.list(app).filter { it.assistant } else emptyList()
        val tappable = jobsOpen(app)
        val poses = if (shown.none { it.jobs.isNotEmpty() }) null else CardPixels.character(context, false) to CardPixels.character(context, true)
        val sig = listOf(tappable, poses, chat?.chat, chat?.environmentId, chat?.answering, chat?.fixing,
            held.map { listOf(it.id, it.state, it.error, T3QueueRows.hint(app, it)) }, style, pageInk, java.time.LocalDate.now(), block?.startedAt, cardsOnly,
            live?.live?.takeIf { it.words.isNotBlank() }?.id, cardOpen, editing)
        val shownLive = live?.live?.words?.takeIf { it.isNotBlank() }
        if (sig == shownSig) {
            liveView?.let { v -> if (shownLive != null && v.text.toString() != shownLive) v.text = shownLive }
            return markWhenDrawn()
        }
        shownSig = sig
        val rows = T3Assistant.rows(shown, held, System.currentTimeMillis()) { java.util.TimeZone.getDefault().getOffset(it).toLong() }
        val first = list.childCount == 0
        val follow = first || atBottom() || stick
        val ink = T3AssistantStyles.readable(pageInk)
        val look = listOf(style, pageInk, see, glassLook)
        val specs = ArrayList<RowSpec>()
        fun row(key: String, vararg drawn: Any?, build: () -> View) = specs.add(RowSpec(T3RowId(key, listOf(look, *drawn)), build))
        rows.forEach { r ->
            when (r) {
                is T3Assistant.Row.Stamp -> if (style.time.shown) {
                    val words = stampWords(r.at)
                    row("time:${r.at}", words) { stamp(words, ink) }
                }
                is T3Assistant.Row.Bubble -> {
                    val m = r.message
                    val again = m.fromUser && m.answer == "failed" && m.text.isNotBlank() && !sentAgain(m)
                    row(T3Assistant.messageRow(m.id), m.fromUser, m.text, m.files, m.threads, m.jobs.map { it.environmentId to it.threadId }, m.pictures, m.sounds, chat?.environmentId, again, blockedUntil == null, m.id == selectingId) {
                        bubble(m, chat?.environmentId, again)
                    }
                    poses?.let { (calm, happy) ->
                        m.jobs.forEach { job ->
                            val character = if (job.state == AssistantJobState.DONE) happy else calm
                            val can = tappable && job.environmentId.isNotBlank() && job.threadId.isNotBlank()
                            row("job:${m.id}:${job.id}", job, character, can) { jobCard(job, character, can, ink) }
                        }
                    }
                }
                is T3Assistant.Row.Held -> {
                    val o = r.out
                    val failed = o.state == T3OutState.NOT_SENT
                    val state = if (failed && !o.error.isNullOrBlank()) getString(R.string.t3_not_sent_why, o.error) else T3QueueRows.hint(context, o)
                    row("held:${o.id}", o.draft.sentText, o.draft.files.map { it.name }, failed, state) { heldBubble(o, state, failed, ink) }
                }
            }
        }
        T3ReplySuggestions.shown(rows, cardOpen, closed = block != null || cardsOnly || !T3Assistant.showsSendBox(chat), writing = shownLive != null, editing = editing)?.let { m ->
            row("suggestions:${m.id}", m.suggestions) { suggestions(m, ink) }
        }
        if (block == null && shownLive != null) {
            dots = null
            row(T3Live.ROW) { liveBubble() }
        } else {
            liveView = null
            if (block == null && chat?.answering == true && style.working.shown) row("working") { working() }
            else dots = null
        }
        if (block == null) chat?.fixing?.takeIf { it.isNotBlank() }?.let { words -> row("fixing", words) { note(words, ink) } }
        show(specs, follow)
        liveView?.let { v -> if (shownLive != null && v.text.toString() != shownLive) v.text = shownLive }
        stick = false
        markWhenDrawn()
    }

    private fun shutBox(app: android.content.Context) {
        saveText()
        bar.leave()
        icons?.dismiss()
        bar.menu?.dismiss()
        bar.box.hideKeyboard()
    }

    private fun showLock(block: T3Block.State?) {
        lockView.visibility = if (block == null) View.GONE else View.VISIBLE
        if (block == null) return
        val context = requireContext()
        val lockdown = cardsOnly && Lockdown.isActive(context)
        val until = if (lockdown) T3Block.later(block.until, Lockdown.activeUntil(context)) else block.until
        lockWords.text = T3Block.words(context, until)
        lockWords.setTextColor(T3AssistantStyles.readable(pageInk))
        val alone = scroll.visibility == View.GONE
        val params = lockView.layoutParams as LinearLayout.LayoutParams
        val height = if (alone) 0 else ViewGroup.LayoutParams.WRAP_CONTENT
        val weight = if (alone) 1f else 0f
        if (params.height != height || params.weight != weight) {
            params.height = height
            params.weight = weight
            lockView.layoutParams = params
        }
    }

    private class RowSpec(val id: T3RowId, val build: () -> View)

    private fun show(specs: List<RowSpec>, follow: Boolean) {
        val old = (0 until list.childCount).map { list.getChildAt(it) }
        val reuse = T3RowDiff.reuse(old.map { it.tag as? T3RowId }, specs.map { it.id })
        val views = specs.mapIndexed { i, spec -> if (reuse[i] >= 0) old[reuse[i]] else spec.build().also { it.tag = spec.id } }
        val staying = views.toHashSet()
        val anchor = if (follow) null else old.firstOrNull { it in staying && it.bottom > scroll.scrollY }
        val offset = anchor?.let { it.top - scroll.scrollY } ?: 0
        for (i in old.indices.reversed()) if (old[i] !in staying) list.removeViewAt(i)
        views.forEachIndexed { i, v ->
            if (list.getChildAt(i) !== v) {
                if (v.parent === list) list.removeView(v)
                list.addView(v, i)
            }
        }
        if (follow) toBottom()
        else if (anchor != null) {
            scroll.doOnPreDraw { if (anchor.parent === list) scroll.scrollTo(0, (anchor.top - offset).coerceAtLeast(0)) }
            scroll.invalidate()
        }
    }

    private fun showCards(app: android.content.Context): Boolean {
        val only = T3Gate.cardsOnly(app)
        val all = T3AssistantStore.requests(app)
        val shown = if (only) T3Gate.cards(app) else all
        if (only && !shut) shutBox(app)
        shut = only
        if (only && shown.isEmpty()) {
            val told = cardsOnly
            composeHost.visibility = View.GONE
            scroll.visibility = View.INVISIBLE
            cardView.clear()
            if (isResumed) handler.post { leaveShut(app, told) }
            return false
        }
        cardsOnly = only
        val now = System.currentTimeMillis()
        val folds = T3AssistantStore.chat(app)?.let { chat ->
            T3CardFolds.kept(T3CardFolds.load(app), AssistantCards.waiting(chat.requests), now).also { T3CardFolds.save(app, it) }
        } ?: T3CardFolds.load(app)
        val byKey = shown.associateBy { it.key }
        val ordered = T3ChatCards.waitingOrder(AssistantCards.waiting(shown), now)
        val unfolded = if (cardsOnly) ordered else ordered.filterNot { T3CardFolds.folded(folds, it, now) }
        val open = unfolded.firstOrNull { it.key == T3CardFolds.last(app) } ?: unfolded.firstOrNull()
        cardItems = ordered.mapNotNull { byKey[it.key] }
        cardShown = open?.let { byKey[it.key] }
        lineItems = if (cardShown == null) cardItems else emptyList()
        val waiting = if (only || cardItems.isNotEmpty()) null else T3AssistantStore.waitingToSend(app).firstOrNull()
        val item = cardShown ?: waiting
        val ink = T3AssistantStyles.readable(pageInk)
        when {
            item != null -> {
                val count = if (cardItems.size > 1) getString(R.string.t3c_count, cardItems.indexOfFirst { it.key == item.key } + 1, cardItems.size)
                else AssistantCards.quizCount(app, item)?.let { getString(R.string.t3j_of, it.answered, it.total) }
                cardView.show(item, T3ChatRequests.card(item, canOpen = item.kind != T3Kind.WAITING || T3Gate.itemLock(app, item) == null), count, ink, pageInk,
                    waiting?.let { T3Held.words(app, it.environmentId) }, foldable = !cardsOnly && waiting == null, held = waiting != null)
            }
            lineItems.isNotEmpty() -> cardView.showFolded(AssistantCards.line(requireContext(), lineItems, now), ink, pageInk)
            else -> cardView.clear()
        }
        return true
    }

    private fun leaveShut(app: android.content.Context, told: Boolean) {
        if (view == null || !isAdded || !isResumed || !T3Gate.pageShut(app, R.id.assistantFragment)) return
        close()
        if (!told && !T3Gate.assistantShut(app)) T3Gate.showAssistantBlock(app)
    }

    private fun foldCards() {
        val app = requireContext().applicationContext
        val now = System.currentTimeMillis()
        cardShown?.let { T3CardFolds.opened(app, it.key) }
        T3CardFolds.save(app, T3CardFolds.all(AssistantCards.waiting(cardItems), now))
        render()
    }

    private fun openCard() {
        val app = requireContext().applicationContext
        val now = System.currentTimeMillis()
        val cards = AssistantCards.waiting(cardItems)
        val next = T3ChatCards.nextCard(cards, T3CardFolds.last(app)) ?: return
        T3CardFolds.save(app, T3CardFolds.load(app) + (next.key to T3ChatCards.cardFold(false, next.snoozedUntil, now)))
        T3CardFolds.opened(app, next.key)
        render()
    }

    private fun cardMenu(anchor: View) {
        val items = cardShown?.let { listOf(it) } ?: lineItems
        if (items.isEmpty()) return
        val remind = T3AssistantStore.chat(requireContext())?.remind ?: T3ChatCards.DEFAULT_REMIND
        AssistantCards.menu(requireContext(), anchor, items, remind)
    }

    private fun timeCards(app: android.content.Context, now: Long) {
        handler.removeCallbacks(redrawCards)
        if (!isResumed) return
        val next = T3AssistantStore.requests(app).flatMap { listOf(it.snoozedUntil, it.closesAt) }
            .mapNotNull { T3Inbox.millis(it) }.filter { it > now }.minOrNull() ?: return
        handler.postDelayed(redrawCards, next - now + 200)
    }

    private fun jobCard(job: AssistantJob, character: CardDrawing, tappable: Boolean, ink: Int): View {
        val fill = ColorUtils.blendARGB(ColorUtils.setAlphaComponent(pageInk, 255), ink, 0.12f)
        val card = JobCardView.build(requireContext(), job, fill, ink, T3AssistantStyles.accentOn(T3Colors.AMBER, ink, fill, pageInk), character,
            if (tappable) ({ openJob(job) }) else null)
        return FrameLayout(requireContext()).apply {
            addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            layoutParams = rowParams()
        }
    }

    private fun jobsOpen(app: android.content.Context) =
        T3Block.current(app) == null && !Lockdown.isActive(app) && T3Lock.current(app) == null

    private fun openJob(job: AssistantJob) {
        if (!jobsOpen(requireContext().applicationContext)) {
            render()
            return
        }
        saveText()
        val update = GoosepipeLists.updates(requireContext()).firstOrNull { it.threadId == job.threadId && (it.environmentId == null || it.environmentId == job.environmentId) }
        if (update != null) Nav.open(this, GoosepipeUpdatePageFragment.route(update.name))
        else T3Open.thread(this, job.environmentId, job.threadId, when (job.state) {
            AssistantJobState.STARTED, AssistantJobState.WORKING, AssistantJobState.WAITING -> R.string.t3j_nothing_yet
            else -> R.string.t3j_nothing
        })
    }

    private fun cardAct(item: T3Item, act: T3CardAct, values: List<String>) {
        when (act) {
            T3CardAct.ANSWER, T3CardAct.OPEN -> {
                saveText()
                T3Open.open(this, item)
            }
            T3CardAct.LINK -> item.url?.let { T3Links.safe(it) }?.let { requireContext().openUrl(it) }
            else -> T3ChatAct.run(requireContext(), item, act, values)
        }
    }

    private fun dress(chat: AssistantChat?) {
        val context = requireContext()
        style = chat?.styleJson?.let { T3AssistantStyles.parse(it) } ?: T3AssistantStyles.DEFAULT
        val shade = context.getColorFromAttr(R.attr.primaryShadeDarkColor)
        val themePage = ColorUtils.compositeColors(shade, ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryInverseColor), 255))
        pageInk = style.pageFill ?: themePage
        if (!see) page.setBackgroundColor(if (overApp) ColorUtils.setAlphaComponent(pageInk, 255) else style.pageFill ?: shade)
        status.setTextColor(ColorUtils.setAlphaComponent(T3AssistantStyles.readable(pageInk), 150))
        T3AssistantStyles.readable(pageInk).let { quoted.dress(it, T3AssistantStyles.accentOn(T3Colors.AMBER, it, null, pageInk)) }
        showPills()
        val input = style.input
        bar.dress(input.fill, T3AssistantStyles.textOn(input.text, input.fill, pageInk), input.border, input.corner)
        dressGlass()
    }

    private var headerWidth = 0

    private fun placeBackdrop() {
        backdrop?.top0 = if (see && glassLook == GlassLook.PANEL) (content.paddingTop + header.height / 2).coerceAtLeast(0) else 0
    }

    private fun fitHeader(widthSpec: Int, height: Int) {
        if (view == null || height == 0) return
        headerWidth = widthSpec
        placeHeader(height)
    }

    private fun tall(v: View): Int {
        if (v.visibility == View.GONE) return 0
        val params = v.layoutParams as LinearLayout.LayoutParams
        v.measure(ViewGroup.getChildMeasureSpec(headerWidth, params.leftMargin + params.rightMargin, params.width), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        return v.measuredHeight
    }

    private fun placeHeader(height: Int = content.height) {
        val name = T3AssistantStore.name(requireContext())
        val full = style.avatar.let { a -> if (a.shown) a.size + 30 else 40 }
        val measuring = height > 0 && headerWidth != 0
        val inner = height - content.paddingTop - content.paddingBottom - (if (measuring) tall(composeHost) else 0)
        val cardWant = if (!measuring || cardView.visibility == View.GONE) 0 else (cardView.getChildAt(0)?.let {
            it.measure(ViewGroup.getChildMeasureSpec(headerWidth, cardView.paddingLeft + cardView.paddingRight, ViewGroup.LayoutParams.MATCH_PARENT),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            it.measuredHeight
        } ?: 0) + cardView.paddingTop + cardView.paddingBottom
        val room = ((inner - cardWant) / resources.displayMetrics.density).toInt()
        headerMode = when {
            blockedUntil != null -> AssistantHeader.HIDDEN
            height == 0 -> AssistantHeader.FULL
            cardWant > 0 && !keyboard && room < full -> if (room >= full / 2) AssistantHeader.HALF else AssistantHeader.HIDDEN
            else -> T3AssistantLooks.header(keyboard, room, full)
        }
        if (see && glassLook == GlassLook.PANEL && headerMode == AssistantHeader.FULL) headerMode = AssistantHeader.HALF
        buildHeader(name)
        if (measuring) {
            val top = if (headerMode == AssistantHeader.HIDDEN) 0 else tall(header)
            val words = tall(status) + (if (blockedUntil == null || scroll.visibility == View.GONE) 0 else tall(lockView))
            cardView.maxHeightPx = (inner - top - words).coerceAtLeast(minOf(96.dpToPx(), inner - words)).coerceAtLeast(0)
        }
    }

    private fun buildHeader(name: String) {
        val sig = listOf(style, name, pageInk, headerMode, see)
        if (sig == headerSig) return
        headerSig = sig
        header.removeAllViews()
        header.visibility = if (headerMode == AssistantHeader.HIDDEN) View.GONE else View.VISIBLE
        if (headerMode == AssistantHeader.HIDDEN) return
        header.addView(AssistantHeaderViews.build(requireContext(), style, face, name, pageInk, headerMode,
            if (see) glassFill(null, T3AssistantStyles.readable(pageInk)) else null),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        (face.parent as? View)?.let { touchAvatar(it) }
    }

    private fun touchAvatar(avatar: View) {
        avatar.setOnClickListener {
            when {
                bar.recording -> bar.stopKeeping()
                face.portrait != null -> showWhy(why.visibility != View.VISIBLE)
            }
        }
        avatar.setOnLongClickListener {
            val played = T3AssistantStore.chat(requireContext())?.avatarHold == true && face.moving.press()
            if (played) it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) else header.performLongClick()
            true
        }
        avatar.setOnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP || event.actionMasked == android.view.MotionEvent.ACTION_CANCEL) face.moving.release()
            false
        }
    }

    private fun showWhy(show: Boolean) {
        handler.removeCallbacks(hideWhy)
        val portrait = face.portrait
        why.visibility = if (show && portrait != null) View.VISIBLE else View.GONE
        if (why.visibility != View.VISIBLE) return
        why.setTextColor(ColorUtils.setAlphaComponent(T3AssistantStyles.readable(pageInk), 200))
        why.text = portrait?.why ?: getString(R.string.avatar_normal)
        handler.postDelayed(hideWhy, WHY_MS)
        hideRepeatedWhy()
    }

    private fun hideRepeatedWhy() {
        if (status.visibility == View.VISIBLE && TextUtils.equals(status.text, why.text)) why.visibility = View.GONE
    }

    private var readSent: String? = null

    private fun markWhenDrawn() {
        if (!isResumed) return
        scroll.doOnPreDraw { markSeen() }
        scroll.invalidate()
    }

    private fun markSeen() {
        if (view == null || !isResumed || busy || unshown || cardsOnly || !scroll.isShown || scroll.height == 0) return
        val app = requireContext().applicationContext
        val chat = T3AssistantStore.chat(app)?.chat ?: return
        val unread = T3Assistant.unreadIds(chat)
        if (unread.isEmpty()) return
        val from = chat.filter { !it.fromUser }.mapTo(HashSet()) { it.id }
        val rows = (0 until list.childCount).map { i ->
            val row = list.getChildAt(i)
            T3Assistant.messageIn((row.tag as? T3RowId)?.key)?.takeIf { it in from } to row.top
        }
        val last = T3Assistant.reached(rows, scroll.scrollY + scroll.height) ?: return
        if (last == readSent || T3Assistant.readWith(chat, last).none { it in unread }) return
        readSent = last
        thread(name = "t3-assistant-read") { T3AssistantStore.markRead(app, last) }
    }

    private fun showStatus(chat: AssistantChat?) {
        val context = requireContext()
        val machine = chat?.machine?.takeIf { it.isNotBlank() }
        val availability = T3Assistant.availabilityNow(chat, System.currentTimeMillis())
        val gone = chat?.backupFor ?: machine
        val away = Reach.away(context)
        val words = when {
            chat?.enabled == false -> getString(R.string.off)
            away == Away.PHONE -> getString(R.string.t3_phone_offline)
            chat?.backupFor != null && away == null -> getString(R.string.t3a_backup, machine.orEmpty())
            availability == "restarting" -> machine?.let { getString(R.string.t3_machine_restarting, it) } ?: getString(R.string.t3_restarting)
            availability == "offline" || away != null -> gone?.let { getString(R.string.t3_machine_offline, it) } ?: getString(R.string.t3_offline)
            else -> null
        }
        status.text = words
        status.visibility = if (words == null) View.GONE else View.VISIBLE
        if (!T3Store(context).signedIn) {
            status.text = getString(R.string.t3_sign_in)
            status.visibility = View.VISIBLE
        }
        hideRepeatedWhy()
    }

    private fun stampWords(at: Long): String {
        val context = requireContext()
        val now = System.currentTimeMillis()
        val offset = { t: Long -> java.util.TimeZone.getDefault().getOffset(t).toLong() }
        val day = when {
            T3Assistant.sameDay(at, now, offset(at), offset(now)) -> getString(R.string.t3a_today)
            T3Assistant.sameDay(at, now - 24L * 60 * 60 * 1000, offset(at), offset(now)) -> getString(R.string.t3a_yesterday)
            else -> DateFormat.format("EEE d MMM", Date(at)).toString()
        }
        val time = app.olauncher.helper.Formats.time(context, at)
        return "$day, $time"
    }

    private fun stamp(words: String, ink: Int): View = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        text = words
        textSize = style.time.size.toFloat()
        gravity = Gravity.CENTER
        setTextColor(style.time.text ?: ColorUtils.setAlphaComponent(ink, 130))
        setPadding(0, 10.dpToPx(), 0, 0)
        layoutParams = rowParams()
        if (see) {
            setTextColor(ink)
            backed(this)
            backedParams(this, style.gap + 4, 0)
        }
    }

    private fun rowParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = style.gap.dpToPx() }

    private fun working(): View {
        dots = null
        val part = style.assistant
        val words = T3AssistantStyles.textOn(part.text, part.fill, pageInk)
        val box = bubbleBox(false)
        if (style.working.kind == "dots") {
            box.addView(AssistantDots(requireContext(), words, style.working.ms).also {
                dots = it
                it.running = isResumed
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            box.contentDescription = style.working.words.ifBlank { getString(R.string.t3s_working) }
        } else box.addView(TextView(requireContext(), null, 0, R.style.TextSmall).apply {
            text = style.working.words.ifBlank { getString(R.string.t3s_working) }
            textSize = part.size.toFloat()
            setTextColor(words)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return wrap(box, false)
    }

    private fun liveBubble(): View {
        val box = bubbleBox(false)
        val view = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
            text = live?.live?.words.orEmpty()
            textSize = style.assistant.size.toFloat()
            setTextColor(inks(false).text)
            setShadowLayer(0f, 0f, 0f, 0)
            setLineSpacing(2.dpToPx().toFloat(), 1f)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_NONE
        }
        liveView = view
        box.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return wrap(box, false)
    }

    private fun note(text: String, ink: Int) = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_SMALL
        setTextColor(ColorUtils.setAlphaComponent(ink, 150))
        setPadding(6.dpToPx(), 10.dpToPx(), 0, 0)
        layoutParams = rowParams()
        if (see) {
            setTextColor(ink)
            backed(this)
            backedParams(this, style.gap, 0)
        }
    }

    private class Inks(val text: Int, val accent: Int)

    private fun inks(user: Boolean): Inks {
        val part = if (user) style.user else style.assistant
        val fill = part.fill ?: if (see) base() else null
        val text = T3AssistantStyles.textOn(part.text, fill, pageInk)
        return Inks(text, T3AssistantStyles.accentOn(T3Colors.AMBER, text, fill, pageInk))
    }

    private fun bubbleBox(user: Boolean): LinearLayout {
        val part = if (user) style.user else style.assistant
        return LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = if (see) FrostDrawable(frost.takeIf { glassLook.sheer }, glassFill(part.fill, inks(user).text),
                part.corner.dpToPx().toFloat(), part.border ?: if (glassLook.sheer) GLASS_EDGE else 0,
                if (part.border != null || glassLook.sheer) 1.dpToPx().toFloat() else 0f)
            else GradientDrawable().apply {
                cornerRadius = part.corner.dpToPx().toFloat()
                setColor(part.fill ?: android.graphics.Color.TRANSPARENT)
                part.border?.let { setStroke(1.dpToPx(), it) }
            }
            val down = (part.pad * 0.75f).toInt()
            setPadding(part.pad.dpToPx(), down.dpToPx(), part.pad.dpToPx(), down.dpToPx())
        }
    }

    private fun wrap(box: View, user: Boolean): HoldFrame {
        val wide = (resources.displayMetrics.widthPixels * 0.14f).toInt()
        return HoldFrame(requireContext()).apply {
            setPadding(if (user) wide else 0, 0, if (user) 0 else wide, 0)
            addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, if (user) Gravity.END else Gravity.START))
            layoutParams = rowParams()
        }
    }

    private fun words(box: LinearLayout, sent: String, user: Boolean, select: Boolean = true): MarkdownView {
        val colors = inks(user)
        val (quote, own) = if (user) T3Quote.split(sent) else "" to sent
        val short = quote.isNotBlank() && own.isNotBlank()
        if (short) box.addView(QuoteStrip(requireContext(), lines = 2).apply {
            dress(colors.text, colors.accent)
            show(T3Markdown.oneLine(quote))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 6.dpToPx() })
        val text = if (short) own else sent
        val words = MarkdownView(requireContext()).apply {
            ink = colors.text
            accent = colors.accent
            textSizeSp = (if (user) style.user else style.assistant).size.toFloat()
            selectable = select
            setMarkdown(text)
        }
        box.addView(words, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return words
    }

    private fun small(text: String, color: Int, top: Int = 6): TextView = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_SMALL
        setTextColor(color)
        setPadding(0, top.dpToPx(), 0, 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun fileNames(box: LinearLayout, names: List<String>, color: Int) = names.forEach { name ->
        box.addView(small(name, color).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
    }

    private fun pictures(box: LinearLayout, m: AssistantMessage, env: String?, colors: Inks) {
        val rc = ReplyMediaContext(env, T3Assistant.ROUTE_KEY, m.id, m.pictures) { file, _ -> askAbout(file) }
        m.pictures.forEach { p ->
            val view = if (m.fromUser) sentPicture(rc, p, colors) else ReplyMediaViews.view(requireContext(), rc, p, colors.accent, colors.text)
            box.addView(view,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    if (box.childCount > 0) topMargin = 8.dpToPx()
                })
        }
    }

    private fun sounds(box: LinearLayout, m: AssistantMessage, env: String?, colors: Inks) {
        if (m.sounds.isEmpty()) return
        val pad = (if (m.fromUser) style.user else style.assistant).pad.dpToPx() * 2
        val width = minOf((resources.displayMetrics.widthPixels * 0.86f).toInt() - list.paddingLeft - list.paddingRight - pad, 300.dpToPx())
        val rc = ReplyMediaContext(env, T3Assistant.ROUTE_KEY, m.id, m.sounds) { file, _ -> askAbout(file) }
        m.sounds.forEach { sound ->
            box.addView(SoundRow(requireContext(), rc, sound, colors.accent, colors.text), LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (box.childCount > 0) topMargin = 4.dpToPx()
            })
        }
    }

    private fun sentPicture(rc: ReplyMediaContext, p: T3Media, colors: Inks): View {
        val picture = PictureView(requireContext(), rc, p, square = false, tall = SENT_PICTURE_TALL)
        val name = small(p.name, colors.accent, 0).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MIDDLE
            visibility = View.GONE
        }
        picture.onFailed = {
            picture.visibility = View.GONE
            name.visibility = View.VISIBLE
        }
        name.setOnClickListener {
            name.visibility = View.GONE
            picture.visibility = View.VISIBLE
            picture.load()
        }
        return FrameLayout(requireContext()).apply {
            addView(picture, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(name, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun askAbout(file: File) {
        val app = requireContext().applicationContext
        saveText()
        if (T3Block.on(app)) return
        T3Pickers.copyInto(app, KEY, "t3-ask") { listOf(T3Files.copy(app, Uri.fromFile(file), T3Drafts.get(app, KEY))) }
        focusBox()
    }

    private fun bubble(m: AssistantMessage, env: String?, again: Boolean): View {
        val colors = inks(m.fromUser)
        val box = bubbleBox(m.fromUser)
        val rows = app.olauncher.helper.Lists.on(requireContext())
        val selecting = m.id == selectingId
        if (m.text.isNotBlank()) {
            val words = words(box, m.text, m.fromUser, select = !rows || selecting)
            if (selecting) words.textViews.firstOrNull()?.let { MessageHold.startSelecting(it) { stopSelecting(m.id) } }
        }
        pictures(box, m, env, colors)
        sounds(box, m, env, colors)
        fileNames(box, T3Assistant.fileNames(m), colors.accent)
        if (blockedUntil == null) m.threads.filterNot { t -> m.jobs.any { it.threadId == t.threadId && it.environmentId == t.environmentId } }.forEach { t ->
            box.addView(small(t.title.ifBlank { t.threadId }, colors.accent, 8).apply { setOnClickListener { openThread(t) } })
        }
        if (again) {
            box.addView(small(getString(R.string.t3a_send_again), colors.accent, 8).apply { setOnClickListener { sendAgain(m) } })
        }
        return wrap(box, m.fromUser).also { v ->
            if (rows) {
                if (m.text.isNotBlank() && !selecting) v.onHold = { anchor -> holdMessage(anchor, m) }
            } else v.setOnLongClickListener {
                if (m.text.isNotBlank()) requireContext().copyToClipboard(m.text)
                true
            }
        }
    }

    private var selectingId: String? = null

    private fun stopSelecting(id: String) {
        if (selectingId != id) return
        selectingId = null
        renderNow()
    }

    private fun holdMessage(anchor: View, m: AssistantMessage) {
        val context = requireContext()
        MessageHold.show(anchor, scroll, listOfNotNull(
            MessageHold.button(context, R.string.copy) { MarkdownView.copy(context, m.text) },
            MessageHold.button(context, R.string.select) {
                selectingId = m.id
                renderNow()
            },
            MessageHold.button(context, R.string.same_share) { leaving { MessageHold.share(context, m.text) } },
            if (canReply()) MessageHold.button(context, R.string.same_reply) { quote(m) } else null,
        ))
    }

    private fun canReply() = blockedUntil == null && !cardsOnly && !bar.recording && composeHost.visibility == View.VISIBLE

    private fun quote(m: AssistantMessage) {
        if (view == null || !canReply()) return
        saveText()
        T3Drafts.update(requireContext(), KEY) { it.copy(quote = T3Quote.of(m.text)) }
        showDraft()
        focusBox()
        bar.box.setSelection(bar.box.length())
    }

    private fun holdWaiting(anchor: View, o: T3Outgoing) {
        val context = requireContext()
        val text = o.draft.sentText
        MessageHold.show(anchor, scroll, listOfNotNull(
            if (text.isBlank()) null else MessageHold.button(context, R.string.copy) { MarkdownView.copy(context, text) },
            if (text.isBlank()) null else MessageHold.button(context, R.string.same_share) { leaving { MessageHold.share(context, text) } },
            MessageHold.button(context, R.string.t3p_cancel_send) { T3QueueRows.confirmCancel(context, o.id) { renderNow() } },
        ))
    }

    private fun heldBubble(o: T3Outgoing, state: String, failed: Boolean, ink: Int): View {
        val box = bubbleBox(true)
        if (!see) box.alpha = 0.6f
        if (o.draft.sentText.isNotBlank()) words(box, o.draft.sentText, true, select = false)
        fileNames(box, o.draft.files.map { it.name }, inks(true).accent)
        val column = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(small(state, if (see) ink else ColorUtils.setAlphaComponent(ink, 170), 4).apply {
                setPadding(0, 4.dpToPx(), 6.dpToPx(), 0)
                if (see) backed(this)
            })
            if (failed) addView(small(getString(R.string.t3a_send_again), T3Colors.AMBER, 0).apply {
                setPadding(16.dpToPx(), 8.dpToPx(), 6.dpToPx(), 8.dpToPx())
                if (see) background = glassBack()
                setOnClickListener {
                    T3Outbox.retry(requireContext(), o.id)
                    renderNow()
                }
            })
        }
        val view = wrap(column, true)
        if (app.olauncher.helper.Lists.on(requireContext())) view.onHold = { anchor -> holdWaiting(anchor, o) }
        else view.setOnLongClickListener {
            T3QueueRows.confirmCancel(requireContext(), o.id) { renderNow() }
            true
        }
        return view
    }

    private fun renderNow() {
        shownSig = null
        if (view != null) render()
    }

    private fun openThread(t: AssistantThreadLink) {
        saveText()
        T3Open.thread(this, t.environmentId, t.threadId)
    }

    private fun againId(m: AssistantMessage) = "again-${m.id}"

    private fun sentAgain(m: AssistantMessage): Boolean {
        val app = requireContext().applicationContext
        val id = againId(m)
        return T3AssistantStore.chat(app)?.chat?.any { it.clientRequestId == id } == true || T3Outbox.get(app, id) != null
    }

    private fun sendAgain(m: AssistantMessage) {
        val app = requireContext().applicationContext
        if (m.files.isNotEmpty()) {
            saveText()
            T3Drafts.update(app, KEY) { T3Quote.again(it, m.text) }
            return focusBox()
        }
        val chat = T3AssistantStore.chat(app)
        val again = againId(m)
        if (overApp) ReplyBubbleStore.sentFromSide(app, again)
        T3Outbox.put(app, T3AssistantSend.outgoing(again, m.text, chat?.machine.orEmpty(), chat?.environmentId).copy(state = T3OutState.WAITING))
        T3Outbox.drainSoon(app)
        stick = true
        renderNow()
    }

    private fun holdActions(): List<HoldAction> {
        val pickers = T3Pickers.of(this)
        saveText()
        return listOfNotNull(
            if (overApp) HoldAction(getString(R.string.t3s_add_screen), QuickIcons.SCREEN, key = "addScreen") { addScreen() } else null,
            HoldAction(getString(R.string.t3p_attach_file), T3PageIcons.PAPERCLIP, key = "attachFile") { leaving { pickers?.pickFiles(KEY) } },
            HoldAction(getString(R.string.t3p_take_photo), T3PageIcons.CAMERA, key = "takePhoto") { leaving { pickers?.takePhoto(KEY) } },
            HoldAction(getString(R.string.t3p_attach_image), T3PageIcons.IMAGE, key = "attachImage") { leaving { pickers?.pickImages(KEY) } },
            HoldAction(getString(R.string.t3p_screenshots), T3PageIcons.SCREENSHOT, key = "screenshots") { saveText(); ScreenshotsPage.open(this, shotAccess, KEY) },
            HoldAction(getString(R.string.t3p_copy_all), T3PageIcons.COPY, key = "copyAll") {
                val text = T3AssistantStore.chat(requireContext())?.let { c -> T3Assistant.visible(c.chat, System.currentTimeMillis()).map { it.text }.filter { it.isNotBlank() }.joinToString("\n\n") }.orEmpty()
                MarkdownView.copy(requireContext(), text)
            },
        )
    }

    private fun outgoing(d: T3Draft): T3Outgoing {
        val app = requireContext().applicationContext
        val chat = T3AssistantStore.chat(app)
        val id = UUID.randomUUID().toString()
        if (overApp) ReplyBubbleStore.sentFromSide(app, id)
        return T3AssistantSend.outgoing(id, d.text, chat?.machine.orEmpty(), chat?.environmentId, d).copy(state = T3OutState.SENDING)
    }

    private fun send() {
        if (sending) return
        saveText()
        val app = requireContext().applicationContext
        val d = draft
        if (!d.canSend) return
        if (!T3Store(app).signedIn) return t3SignIn { }
        val out = outgoing(d)
        T3QuickStore.setChatShot(app, null)
        T3Drafts.update(app, KEY) { T3Draft() }
        sending = true
        T3Outbox.send(app, out, unreachableWaits = true) { outcome, failure ->
            sending = false
            sent(app, out, outcome, failure)
        }
        bar.text = ""
        savedText = ""
        stick = true
        if (closesAfterSending(app)) return close()
        renderNow()
    }

    private fun suggestions(m: AssistantMessage, ink: Int): View = ReplySuggestionsView(requireContext(), m.suggestions, ink, { tapSuggestion(m, it) }, { editSuggestion(m, it) },
        if (see) glassFill(null, ink) else android.graphics.Color.TRANSPARENT).apply {
        val over = spare / 2
        layoutParams = rowParams().apply {
            topMargin = SUGGESTIONS_TOP_DP.dpToPx() - over
            bottomMargin = SUGGESTIONS_BOTTOM_DP.dpToPx() - over
        }
    }

    private fun tapSuggestion(m: AssistantMessage, words: String) {
        if (view == null || sending || !canReply()) return
        val app = requireContext().applicationContext
        if (!T3Store(app).signedIn) return t3SignIn { }
        val chat = T3AssistantStore.chat(app)
        val out = T3AssistantSend.outgoing(UUID.randomUUID().toString(), words, chat?.machine.orEmpty(), chat?.environmentId)
            .copy(state = T3OutState.SENDING, tapped = m.id)
        if (overApp) ReplyBubbleStore.sentFromSide(app, out.id)
        T3Outbox.send(app, out, unreachableWaits = true) { outcome, failure -> sent(app, out, outcome, failure) }
        stick = true
        if (closesAfterSending(app)) return close()
        renderNow()
    }

    private fun editSuggestion(m: AssistantMessage, words: String) {
        if (view == null || sending || !canReply()) return
        bar.append(words)
        saveText()
        editing = m.id
        focusBox()
        bar.box.setSelection(bar.box.length())
        renderNow()
    }

    private fun closesAfterSending(app: android.content.Context) = overApp && !T3QuickStore.stayOpen(app)

    private fun voiceSend(byKey: Boolean = false) {
        val app = requireContext().applicationContext
        if (sending || !T3VoiceSend.on(app) || !T3Store(app).signedIn) return bar.stopThenSend()
        saveText()
        val out = outgoing(draft)
        val page = R.id.assistantFragment to Bundle()
        stick = true
        val shot = T3QuickStore.chatShot(app)
        val needsWords = SightRules.needsWords(out.draft, shot, byKey)
        T3QuickStore.setChatShot(app, null)
        T3VoiceSend.send(app, out, page, needsWords = needsWords, autoShot = shot) { o, outcome, failure ->
            stick = true
            sent(app, o, outcome, failure)
        }
        bar.text = ""
        savedText = ""
        if (closesAfterSending(app)) close()
    }

    private fun sent(app: android.content.Context, out: T3Outgoing, outcome: T3SendOutcome, failure: T3Failure?) {
        when (outcome) {
            T3SendOutcome.SENT -> {}
            T3SendOutcome.WAIT -> if (overApp && view == null) app.showToast(T3QueueRows.waitingWords(app, out))
            T3SendOutcome.REFUSED -> {
                app.showToast(failure?.message?.takeIf { failure.status != 0 } ?: app.getString(R.string.t3_cant_reach))
            }
        }
        renderNow()
        T3AssistantStore.refreshSoon(app)
    }
}
