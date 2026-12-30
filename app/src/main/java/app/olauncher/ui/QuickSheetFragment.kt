package app.olauncher.ui

import app.olauncher.t3.ReplyBubbleStore
import app.olauncher.helper.OwnIntents
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import app.olauncher.MainActivity
import app.olauncher.R
import app.olauncher.ui.t3ui.T3Overlay
import app.olauncher.ui.t3ui.OverlayStrip
import app.olauncher.ui.t3ui.OverlayCard
import app.olauncher.ui.t3quiz.SketchPage
import app.olauncher.t3.T3PhoneSettings
import app.olauncher.t3.SightRules
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.ScreenSight
import app.olauncher.helper.FilePicking
import app.olauncher.helper.Dictation
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.VoiceNotes
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Added
import app.olauncher.t3.T3Draft
import app.olauncher.t3.T3DraftRules
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3Inbox
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3OrderSync
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3OutState
import app.olauncher.t3.T3VoiceSend
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3Pa
import app.olauncher.t3.AssistantMessage
import app.olauncher.t3.T3Assistant
import app.olauncher.t3.T3AssistantSend
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3BackupAnswers
import app.olauncher.t3.T3PaState
import app.olauncher.t3.T3Project
import app.olauncher.t3.T3ProjectMachine
import app.olauncher.t3.T3ProjectOrder
import app.olauncher.t3.T3Push
import app.olauncher.t3.T3QuickItem
import app.olauncher.t3.T3QuickMode
import app.olauncher.t3.T3QuickRules
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.T3KeyAction
import app.olauncher.t3.T3KeyState
import app.olauncher.t3.T3ToChat
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3SendOutcome
import app.olauncher.t3.T3Size
import app.olauncher.t3.T3Detect
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import app.olauncher.ui.t3ui.AddScreen
import app.olauncher.ui.t3ui.ComposeBar
import app.olauncher.ui.t3ui.ActionPills
import app.olauncher.ui.t3ui.HoldAction
import app.olauncher.ui.t3ui.ScreenshotAccess
import app.olauncher.ui.t3ui.ScreenshotsPage
import app.olauncher.ui.t3ui.T3AddedPage
import app.olauncher.ui.t3ui.LinkTouch
import app.olauncher.ui.t3ui.MarkdownText
import app.olauncher.ui.t3ui.MediaLinks
import app.olauncher.ui.t3ui.ReplyDetect
import app.olauncher.ui.t3ui.ReplyMediaContext
import app.olauncher.ui.t3ui.ReplyMediaStrip
import app.olauncher.ui.t3ui.SoundRow
import app.olauncher.ui.t3ui.PaFace
import app.olauncher.ui.t3ui.T3Colors
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlin.concurrent.thread

/**
 * The quick Personal Assistant sheet (in [app.olauncher.QuickSheetActivity]): a [Sheet]-look card standing on the keyboard,
 * with the project's face or icon and name, the last exchange (your message in a grey bubble, the reply's short summary; tap =
 * the full reply), a waiting quiz with Answer, the things added as small squares, and New update's box and red arrow. Tap the
 * name = the next project in the shared order; hold it = the project list in the sheet (drag to reorder); hold the face = its
 * settings. Hold the arrow = New update's menu plus Add screen and New message. The draft is the sheet's own
 * ([T3QuickRules.DRAFT_KEY]); sending makes the sheet disappear (or show Working, with Stay open).
 */
class QuickSheetFragment : Fragment() {
    private val t3Text = app.olauncher.ui.t3ui.T3TextContext { it.assistantTextScale }
    override fun getContext(): android.content.Context? = t3Text.of(super.getContext())


    val compact get() = arguments?.getBoolean(COMPACT) == true
    private val key = T3QuickRules.DRAFT_KEY
    private val shotAccess = ScreenshotAccess(this)
    private val handler = Handler(Looper.getMainLooper())

    private var projects: List<T3Project> = emptyList()
    private var icons: List<app.olauncher.t3.T3Icon> = emptyList()

    /** The project a new message goes to ([T3ProjectOrder] key); null = Personal Assistant */
    private var projectKey: String? = null
    private val lockState get() = T3Lock.current(requireContext())
    private val assistantOnly get() = T3Lock.locks(lockState, T3Lock.Surface.QUICK_SHEET) && !T3Lock.locks(lockState, T3Lock.Surface.QUICK_SHEET, pa = true)
    private val assistantLocked get() = app.olauncher.t3.T3Block.on(requireContext()) || T3Lock.locks(lockState, T3Lock.Surface.QUICK_SHEET, pa = true) ||
        app.olauncher.helper.AssistantLockdown.shut(requireContext()) != null
    val showingAssistant: Boolean get() = view == null || isPaShown
    private var mode = T3QuickMode.NEW
    private var reply: T3Item? = null
    /** The reply shows its full text rather than the short summary (Show full / Show short) */
    private var replyFull = false
    private var quiz: T3Item? = null

    /** Stay open: what was sent (its project stays in the header while Working) and the thread waiting for its reply */
    private var workingText: String? = null
    private var working: T3Outgoing? = null
    private var awaiting: String? = null
    private var since = 0L

    /** Stay open: the thread's items from before the send (an old reply or quiz there isn't the answer) */
    private var oldKeys: Set<String> = emptySet()

    /** What [showTalk] last drew */
    private var talkSig: Any? = null

    private var micStarted = false
    private var transcribing = false
    private var sendAfterMic = false
    private var listShown = false
    private var sending = false

    /** Something was done in the sheet since it opened: a reply read late doesn't take its place */
    private var touched = false

    /** Add screen is taking its picture: the activity stays */
    var busy = false
        private set

    private lateinit var root: FrameLayout
    private lateinit var card: OverlayCard
    private var strip: OverlayStrip? = null
    private val unseen by lazy { AddScreen.Unseen(key, handler) }
    private var look: ScreenSight.Look? = null
    private var sketch: SketchPage? = null
    private lateinit var face: PixelFaceView
    private lateinit var assistantFace: app.olauncher.ui.t3ui.AssistantFaceView
    private var assistantReply: AssistantMessage? = null
    private var assistantAwait = false
    private lateinit var icon: ImageView
    private lateinit var name: TextView
    private lateinit var line: TextView
    private lateinit var talk: ScrollView
    private lateinit var talkBody: LinearLayout
    private lateinit var list: ScrollView
    private lateinit var listBody: LinearLayout
    private lateinit var added: TextView
    private lateinit var pills: ActionPills
    private lateinit var bar: ComposeBar
    private val shot by lazy { app.olauncher.ui.t3ui.RecentShotView(requireContext()) }
    private val order = HoldList<String>(onReorder = { keys -> reordered(keys) })

    private val saveSoon = Runnable { saveText() }
    private val onDraft: (String) -> Unit = { k -> if (k == key && view != null) render() }
    private val onInbox: () -> Unit = { if (view != null) showFace() }
    private val onDictation: () -> Unit = {
        if (micStarted && !Dictation.active) {
            micStarted = false
            transcribing = true
            if (view != null) showLine()
        }
        handler.post { if (view != null) showFace() }
    }
    private var faceWatch: AvatarWatch? = null
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = hideList()
    }

    private val draft: T3Draft get() = T3Drafts.get(requireContext(), key)
    private val ink get() = requireContext().getColorFromAttr(R.attr.primaryColor)

    // --- Building it ---

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val ink = ink
        val cardColor = context.getColorFromAttr(R.attr.primaryInverseColor)
        face = PixelFaceView(context).apply {
            setOnLongClickListener { haptic(it); openSettings(); true }
        }
        assistantFace = app.olauncher.ui.t3ui.AssistantFaceView(context, "sheet").apply {
            this.ink = ink
            visibility = View.GONE
            setOnClickListener { openAssistantPage() }
            setOnLongClickListener { haptic(it); openSettings(); true }
        }
        icon = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER; visibility = View.GONE }
        name = TextView(context, null, 0, R.style.TextLarge).apply {
            textSize = Style.TEXT_TITLE
            setTextColor(ink)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(14.dpToPx(), 6.dpToPx(), 8.dpToPx(), 6.dpToPx())
            setOnClickListener { nextProject() }
            setOnLongClickListener {
                if (bar.recording || assistantOnly) return@setOnLongClickListener true
                haptic(it)
                if (listShown) hideList() else showList()
                true
            }
        }
        fun faces() = FrameLayout(context).apply {
            addView(face, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(assistantFace, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        if (compact) face.setOnClickListener { openAssistantPage() }
        val head = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            if (compact) return@apply
            addView(faces(), LinearLayout.LayoutParams(34.dpToPx(), 34.dpToPx()))
            addView(icon, LinearLayout.LayoutParams(34.dpToPx(), 34.dpToPx()))
            addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(shot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        shot.bind(this, shotAccess, { key }, { if (view != null) render() })
        line = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_SMALL
            setTextColor(T3Colors.AMBER)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(2.dpToPx(), 2.dpToPx(), 0, 0)
        }
        talkBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        talk = ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(talkBody) }
        listBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        list = ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(listBody); visibility = View.GONE }
        added = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(T3Colors.AMBER)
            setPadding(2.dpToPx(), 0, 8.dpToPx(), 0)
            minHeight = 36.dpToPx()
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            visibility = View.GONE
            setOnClickListener { addedHere() }
        }
        pills = ActionPills(context) { pill -> quickActions().firstOrNull { it.key == pill.action }?.run?.invoke() }
        bar = ComposeBar(context).apply {
            setPadding(0, 4.dpToPx(), 0, 0)
            micHost = this@QuickSheetFragment
            onMic = { touched = true; startMic() }
            onClear = { clear() }
            onTextChanged = {
                touched = true
                handler.removeCallbacks(saveSoon)
                handler.postDelayed(saveSoon, 400)
                refreshClear()
            }
            onLeft = { endRecording() }
            onSend = { whenAdded { send() } }
            onStopAndSend = { whenAdded { if (bar.recording) stopAndSend() } }
            actions = { holdActions() }
            onMenuClosed = { if (view != null && !listShown && !compact) focusBox() }
        }
        if (compact) {
            bar.setPadding(0, 0, 0, 0)
            bar.canClear = { bar.text.isNotEmpty() || draft.files.isNotEmpty() }
            bar.onBackDiscarded = { close() }
            strip = OverlayStrip(context, quickActions(), onOpen = { openAdded(it) }, onRemove = { remove(it) })
        }
        card = OverlayCard(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                setColor(cardColor)
                setStroke((0.8f * resources.displayMetrics.density).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(ink, 128))
            }
            isClickable = true
            keepsDrag = { x, y -> !compact || bar.menu?.isShowing == true || boxScrolls(x, y) }
            onSwipeUp = { openAssistantPage() }
            if (compact) {
                gravity = Gravity.BOTTOM
                setPadding(12.dpToPx(), 6.dpToPx(), 12.dpToPx(), 10.dpToPx())
                clipChildren = false
                addView(LinearLayout(context).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                    clipChildren = false
                    addView(strip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { topMargin = 4.dpToPx() })
                    addView(shot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 4.dpToPx() })
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(LinearLayout(context).apply {
                    gravity = Gravity.BOTTOM
                    addView(FrameLayout(context).apply {
                        setOnClickListener { openAssistantPage() }
                        setOnLongClickListener { haptic(it); openSettings(); true }
                        addView(faces(), FrameLayout.LayoutParams(36.dpToPx(), 36.dpToPx(), Gravity.CENTER_VERTICAL))
                    }, LinearLayout.LayoutParams(44.dpToPx(), ComposeBar.ARROW_DP.dpToPx()))
                    addView(bar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8.dpToPx() })
                addView(strip!!.buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8.dpToPx() })
                return@apply
            }
            setPadding(20.dpToPx(), 18.dpToPx(), 16.dpToPx(), 14.dpToPx())
            addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(talk, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(added, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(pills, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root = FrameLayout(context).apply {
            if (!compact) setBackgroundColor(Style.SHADE_DIM)
            addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                val side = if (compact) 8 else 12
                setMargins(side.dpToPx(), 12.dpToPx(), side.dpToPx(), if (compact) 8.dpToPx() else Sheet.GAP.dpToPx())
            })
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_UP && !unshown) {
                    if (compact && bar.recording) bar.throwAway(keyboard = false) { close() }
                    else {
                        if (bar.recording) Dictation.cancel(context)
                        close()
                    }
                }
                true
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        if (stage?.waiting == true) card.alpha = 0f else slideIn()
        return root
    }

    private val stage get() = (activity as? app.olauncher.QuickSheetActivity)?.stage
    private val unshown get() = unseen.hidden || stage?.still == true

    private fun slideIn() {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return
        card.translationY = 600.dpToPx().toFloat()
        card.post { card.translationY = card.height.toFloat(); card.animate().translationY(0f).setDuration(if (compact) 120 else 200).setInterpolator(DecelerateInterpolator()).start() }
    }

    private fun boxScrolls(x: Float, y: Float): Boolean {
        val at = IntArray(2).also { bar.box.getLocationOnScreen(it) }
        val inside = x >= at[0] && x < at[0] + bar.box.width && y >= at[1] && y < at[1] + bar.box.height
        return inside && !bar.recording && (bar.box.canScrollVertically(1) || bar.box.canScrollVertically(-1))
    }

    private var pending: Pair<Intent, Boolean>? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        pending?.let { (intent, opening) ->
            pending = null
            arrived(intent, opening, look)
        }
    }

    override fun onStart() {
        super.onStart()
        T3Drafts.addListener(onDraft)
        T3Sync.addListener(onInbox)
        Dictation.addListener(onDictation)
        T3VoiceSend.showing(key, onLateWords)
        if (!Dictation.active && Dictation.onEnded !== micEnded) {
            micStarted = false
            transcribing = false
            sendAfterMic = false
        }
        if (view != null) {
            if (!sending) bar.text = draft.text
            render()
            if (!compact) shot.refresh()
        }
    }

    override fun onDestroyView() {
        // The mic's end mustn't call into a sheet that's gone
        if (Dictation.onEnded === micEnded) Dictation.onEnded = null
        micEnded = null
        stopAwaitingAssistant()
        super.onDestroyView()
    }

    override fun onStop() {
        if (activity?.isFinishing != true) saveText()
        if (!busy && !FilePicking.active && activity?.isChangingConfigurations != true) {
            unseen.cancel()
            endRecording()
            dropAutoShot()
        }
        T3VoiceSend.gone(key, onLateWords)
        T3Drafts.removeListener(onDraft)
        T3Sync.removeListener(onInbox)
        Dictation.removeListener(onDictation)
        handler.removeCallbacks(poll)
        handler.removeCallbacks(assistantPoll)
        app.olauncher.t3.T3Sound.stop()
        super.onStop()
    }

    private val onAssistantLook: () -> Unit = {
        if (view != null && assistantFace.visibility == View.VISIBLE) {
            assistantFace.portrait = AvatarNow.portrait(requireContext(), listeningToAssistant())
            assistantFace.motion.look = if (assistantFace.portrait == null) T3AssistantStore.look(requireContext()) else null
        }
    }

    override fun onPause() {
        T3AssistantStore.removeListener(onAssistantLook)
        faceWatch?.on(false)
        if (view != null) assistantFace.motion.running = false
        saveText()
        order.end()
        if (activity?.isFinishing == true) endRecording()
        super.onPause()
    }

    private fun dropRecording(): Boolean {
        val how = T3QuickRules.toChat(recording = bar.recording, writingOut = transcribing, sendAsked = sendAfterMic)
        if (how == T3ToChat.STAY) return false
        val ended = micEnded
        micStarted = false
        transcribing = false
        micEnded = null
        if (ended != null && Dictation.onEnded === ended) Dictation.onEnded = null
        if (how == T3ToChat.CANCEL) Dictation.cancel(requireContext())
        if (how == T3ToChat.DROP_WRITING) ended?.let(Dictation::dropWritingOut)
        return true
    }

    private fun endRecording() {
        if (!bar.recording) return
        micStarted = false
        if (Dictation.onEnded === micEnded) Dictation.onEnded = null
        micEnded = null
        val short = (Dictation.recorder?.recordedMs ?: 0L) < T3PhoneSettings.discardAskMs(requireContext())
        if (compact && short) Dictation.cancel(requireContext())
        else T3VoiceSend.left(requireContext(), key)
    }

    private val onLateWords: (String) -> Boolean = { words ->
        if (view == null || sending || activity?.isFinishing != false) false
        else {
            bar.append(words)
            saveText()
            true
        }
    }

    override fun onResume() {
        super.onResume()
        T3AssistantStore.addListener(onAssistantLook)
        (faceWatch ?: AvatarWatch(requireContext()) { if (view != null) showFace() }.also { faceWatch = it }).on(true)
        assistantFace.motion.running = true
        onAssistantLook()
        bar.comeBack()
        markReplyRead()
        if (awaiting != null) handler.post(poll)
        if (assistantAwait) {
            handler.removeCallbacks(assistantPoll)
            handler.post(assistantPoll)
        }
    }

    // --- Arriving: opened, a press of the key, a share ---

    /** The activity got [intent]: [opening] = the sheet wasn't on screen (a fresh open), else a press of the key in it */
    fun arrived(intent: Intent, opening: Boolean, sight: ScreenSight.Look? = null) {
        look = sight
        noMic = intent.action == Intent.ACTION_ASSIST
        if (view == null) {
            pending = intent to opening
            return
        }
        if (T3ShareIntent.isShare(intent)) {
            if (opening) open(fresh = false)
            share(intent)
            return
        }
        if (compact) { if (opening) openCompact() else press() }
        else if (opening) {
            dropAutoShot()
            open(fresh = true, looking = look.also { look = null })
        } else press()
    }

    private var noMic = false

    private fun openCompact() {
        val app = requireContext().applicationContext
        dropAutoShot()
        mode = T3QuickMode.NEW
        reply = null
        quiz = null
        projectKey = null
        T3QuickStore.setProject(app, null)
        T3Drafts.update(app, key) { d -> T3Draft(text = d.text, added = d.files, quote = d.quote) }
        val kept = draft.text.isNotBlank()
        T3QuickStore.setWordsWaiting(app, false)
        bar.text = draft.text
        render()
        val records = !noMic && !kept && T3QuickStore.recordOnOpen(app) && !Dictation.active && T3QuickStore.micAllowed(app)
        showSeen(app, look.also { look = null }, card, records)
    }

    private fun showSeen(app: android.content.Context, looking: ScreenSight.Look?, shown: View, records: Boolean) {
        val asksMic = records && !VoiceNotes.canRecord(app)
        val held = stage?.waiting == true
        if (held) shown.alpha = 0f
        val show = {
            if (view != null) {
                val seen = {
                    shown.alpha = 1f
                    card.alpha = 1f
                    if (held) slideIn()
                    if (asksMic) startMic()
                }
                stage?.go(!records, bar.box, seen) {} ?: seen()
                if (!records && !held) focusBox()
            }
        }
        val hid = unseen.take(app, looking, hide = {}, show = { show() })
        if (records && !asksMic) startMic()
        if (!hid) show()
    }

    private fun dropAutoShot() {
        context?.let { AddScreen.drop(it, key) }
    }

    private fun whenAdded(action: () -> Unit) = T3Pickers.whenAdded(key) { if (view != null) action() }

    private fun quickActions(): List<HoldAction> {
        val pickers = (activity as? T3PickerHost)?.t3Pickers
        return listOf(
            HoldAction(getString(R.string.t3s_add_screen), QuickIcons.SCREEN, key = "addScreen") { addScreen() },
            HoldAction(getString(R.string.t3p_screenshots), T3PageIcons.SCREENSHOT, key = "screenshots") { screenshotsHere() },
            HoldAction(getString(R.string.t3p_take_photo), T3PageIcons.CAMERA, key = "takePhoto") { leaving { pickers?.takePhoto(key) } },
            HoldAction(getString(R.string.t3p_attach_image), T3PageIcons.IMAGE, key = "attachImage") { leaving { pickers?.pickImages(key) } },
            HoldAction(getString(R.string.t3p_attach_file), T3PageIcons.PAPERCLIP, key = "attachFile") { leaving { pickers?.pickFiles(key) } },
        )
    }

    private fun leaving(open: () -> Unit) {
        saveText()
        bar.goAway()
        open()
        if (!FilePicking.active) bar.comeBack()
    }

    private fun remove(a: T3Added) {
        val app = requireContext().applicationContext
        if (T3QuickStore.autoShot(app) == a.id) T3QuickStore.setAutoShot(app, null)
        T3Drafts.update(app, key) { it.minus(a.id) }
        T3Files.delete(listOf(a))
    }

    private fun openAdded(a: T3Added) {
        val path = a.path ?: return
        if (a.kind != T3Added.Kind.IMAGE) return leaving { openAddedFile(a) }
        thread(name = "t3-sketch-open") {
            val picture = OverlayStrip.read(path, SKETCH_PX)
            handler.post { if (view != null && sketch == null && picture != null) sketch(a, picture) }
        }
    }

    private fun sketch(a: T3Added, picture: android.graphics.Bitmap) {
        val app = requireContext().applicationContext
        var close: () -> Unit = {}
        val page = SketchPage(requireContext(), picture) { bytes ->
            if (bytes != null) thread(name = "t3-sketch-save") {
                val name = a.name.substringBeforeLast('.') + ".jpg"
                val file = File(T3Files.dir(app), "${UUID.randomUUID()}.jpg")
                if (runCatching { file.writeBytes(bytes) }.isFailure) return@thread
                val drawn = T3Added(UUID.randomUUID().toString(), T3Added.Kind.IMAGE, name, file.absolutePath, "image/jpeg", bytes.size.toLong())
                var there = false
                T3Drafts.update(app, key) { d ->
                    there = d.added.any { it.id == a.id }
                    d.copy(added = d.added.map { if (it.id == a.id) drawn else it })
                }
                T3Files.delete(listOf(if (there) a else drawn))
                handler.post { close() }
            } else close()
        }
        sketch = page
        val frame = T3Overlay.frame(requireContext(), page).apply {
            pullDown = false
            setBackgroundColor(Color.BLACK)
        }
        close = T3Overlay.show(this, frame) {
            sketch = null
            afterSketch?.let { afterSketch = null; it() }
        }
    }

    private var afterSketch: (() -> Unit)? = null

    private fun open(fresh: Boolean, looking: ScreenSight.Look? = null) {
        val app = requireContext().applicationContext
        touched = false
        loadKept()
        decide(app)
        render()
        val kept = T3QuickStore.wordsWaiting(app) && draft.text.isNotBlank()
        T3QuickStore.setWordsWaiting(app, false)
        val records = fresh && !noMic && !kept && !assistantLocked && mode == T3QuickMode.NEW && !T3QuickStore.stayOpen(app) && T3QuickStore.recordOnOpen(app) && !Dictation.active && T3QuickStore.micAllowed(app)
        showSeen(app, looking, root, records)
        // Fresh copies of the inbox and the projects; a reply that was missed takes over only while nothing was done yet
        thread(name = "t3-quick-open") {
            val signedIn = T3Store(app).signedIn
            val fresh = if (signedIn) runCatching { T3Lists.projects(app) }.getOrNull() else null
            if (signedIn) runCatching { T3Sync.refresh(app) }
            if (signedIn) runCatching { T3OrderSync.refresh(app) }
            handler.post {
                if (view == null) return@post
                if (fresh != null) loadKept()
                if (!touched && mode == T3QuickMode.NEW && draft.isEmpty && bar.text.isEmpty()) decide(app)
                render()
            }
        }
        if (!fresh) touched = true
    }

    private fun loadKept() {
        val context = requireContext()
        val json = T3Store(context).projectsJson
        val all = json?.let { runCatching { T3Models.projects(it) }.getOrNull() }.orEmpty()
        val only = assistantOnly
        val without = assistantLocked
        projects = T3ProjectOrder.apply(all, T3Drafts.projectOrder(context))
            .filter { if (only) T3Pa.isPa(it) else !without || !T3Pa.isPa(it) }
        icons = json?.let { runCatching { T3Inbox.icons(org.json.JSONObject(it).optJSONArray("icons")) }.getOrNull() }.orEmpty()
    }

    fun dropAssistant() {
        if (view == null || projects.none { T3Pa.isPa(it) }) return
        loadKept()
        render()
    }

    private fun decide(app: android.content.Context) {
        val d = draft
        val signedIn = T3Store(app).signedIn
        val items = if (signedIn) T3Sync.cached(app) else emptyList()
        val unread: T3Item? = null
        val waiting: T3Item? = null
        mode = T3QuickMode.NEW
        projectKey = if (!d.isEmpty) T3QuickStore.project(app) else null
        reply = null
        quiz = null
        when (mode) {
            T3QuickMode.REPLY -> showReply(unread!!)
            T3QuickMode.QUIZ -> quiz = waiting
            T3QuickMode.NEW -> {}
        }
    }

    /** The sheet on [item]: its exchange, read now (on every device); the reply box continues it */
    private fun showReply(item: T3Item) {
        val app = requireContext().applicationContext
        mode = T3QuickMode.REPLY
        if (reply?.key != item.key) replyFull = false
        reply = item
        quiz = null
        workingText = null
        assistantReply = null
        working = null
        awaiting = null
        stopAwaitingAssistant()
        T3QuickStore.setLastShownAt(app, T3Inbox.millis(item.at) ?: System.currentTimeMillis())
        T3Drafts.keepItem(app, item)
        thread(name = "t3-quick-read") { T3Sync.markRead(app, item.threadId, item.turnId, item.environmentId, item.key) }
    }

    /** A press of the side key in the open sheet */
    fun press() {
        if (view == null || unshown) return
        sketch?.let {
            afterSketch = { if (view != null) press() }
            return it.finish()
        }
        touched = true
        val state = T3KeyState(overlay = bar.menu?.isShowing == true || listShown, listening = Dictation.active, transcribing = transcribing, mode = mode)
        when (T3QuickRules.press(state)) {
            T3KeyAction.CLOSE_OVERLAY -> {
                bar.menu?.dismiss()
                if (listShown) hideList()
            }
            T3KeyAction.START_MIC -> startMic()
            T3KeyAction.STOP_AND_SEND -> whenAdded { if (bar.recording) stopAndSend(byKey = true) }
            T3KeyAction.NEW_CHAT -> newMessage()
            T3KeyAction.NOTHING -> {}
        }
    }

    /** Shared from another app: onto Personal Assistant's new message, the text into the box and the files added */
    private fun share(intent: Intent) {
        val app = requireContext().applicationContext
        val (uris, text) = T3ShareIntent.read(intent)
        dropAutoShot()
        touched = true
        saveText()
        mode = T3QuickMode.NEW
        reply = null
        quiz = null
        projectKey = null
        T3QuickStore.setProject(app, null)
        T3Drafts.update(app, key) { T3QuickRules.moved(it).let { d -> if (text.isNotBlank()) d.withText(text) else d } }
        render()
        if (uris.isNotEmpty()) thread(name = "t3-quick-share") {
            T3Pickers.report(app, uris.map { uri -> T3Files.copy(app, uri, T3Drafts.get(app, key)).also { T3Pickers.add(app, key, it) } })
        }
    }

    // --- Drawing ---

    private fun render() {
        if (view == null) return
        strip?.show(draft.files)
        showHeader()
        showTalk()
        showLine()
        showFiles()
        val d = draft
        if (d.text != bar.text && !bar.box.hasFocus()) bar.text = d.text
        else if (d.text != bar.text && bar.text.isEmpty()) bar.text = d.text
        bar.hint = if (compact) "" else getString(if (mode == T3QuickMode.REPLY) R.string.t3p_reply_hint else R.string.t3s_message_hint)
        bar.refreshClear()
        bar.menu?.refresh()
        markReplyRead()
    }

    private var readReply: String? = null

    private fun markReplyRead() {
        val id = assistantReply?.id ?: return
        if (!isResumed || talk.visibility != View.VISIBLE || mode != T3QuickMode.NEW || workingText != null || readReply == id) return
        val app = requireContext().applicationContext
        if (!T3Assistant.onlyUnread(T3AssistantStore.chat(app)?.chat.orEmpty(), id)) return
        readReply = id
        thread(name = "t3-assistant-read") { T3AssistantStore.markRead(app, id) }
    }

    /** The project shown: the reply's, else (Working) the one sent to, else the one picked, else Personal Assistant */
    private fun shown(): T3Project? {
        val w = working
        return when {
            mode == T3QuickMode.REPLY -> reply?.let { r -> projects.firstOrNull { p -> p.iconId != null && p.iconId == r.iconId } ?: projects.firstOrNull { it.title == r.projectTitle } }
            w != null -> projects.firstOrNull { p -> p.iconId != null && p.iconId == w.iconId } ?: projects.firstOrNull { it.title == w.projectTitle }
            projectKey != null -> projects.firstOrNull { T3ProjectOrder.key(it) == projectKey } ?: T3QuickRules.home(projects)
            else -> T3QuickRules.home(projects)
        }
    }

    private val isPaShown: Boolean
        get() = when {
            compact -> true
            mode == T3QuickMode.REPLY -> reply?.let { T3Pa.isPa(it) } ?: true
            working != null -> working!!.let { T3Pa.isPa(it.iconId, it.projectTitle) }
            else -> shown()?.let { T3Pa.isPa(it) } ?: true
        }

    private fun showHeader() {
        val p = shown()
        name.text = when {
            mode == T3QuickMode.REPLY -> reply?.projectTitle?.ifBlank { null } ?: p?.title
            working != null -> working?.projectTitle?.ifBlank { null } ?: p?.title
            else -> p?.title
        } ?: getString(R.string.pa_app_name)
        if (isPaShown && assistantHere()) name.text = T3AssistantStore.name(requireContext())
        if (isPaShown) {
            face.visibility = View.VISIBLE
            icon.visibility = View.GONE
            showFace()
        } else {
            face.visibility = View.GONE
            assistantFace.visibility = View.GONE
            icon.visibility = View.VISIBLE
            val (grid, color) = iconOf(p, reply?.iconId ?: working?.iconId, reply?.projectTitle ?: working?.projectTitle)
            icon.setImageDrawable(StatIcons.drawable(grid, color, 26.dpToPx()))
        }
    }

    private fun listeningToAssistant() = bar.recording && isPaShown

    private fun assistantHere(): Boolean = T3AssistantStore.usable(requireContext())

    private fun showFace() {
        if (view == null || icon.visibility == View.VISIBLE) return
        face.visibility = View.VISIBLE
        val own = if (assistantHere()) T3AssistantStore.face(requireContext()) else null
        assistantFace.visibility = if (own != null) View.VISIBLE else View.GONE
        assistantFace.portrait = if (own != null) AvatarNow.portrait(requireContext(), listeningToAssistant()) else null
        assistantFace.motion.look = if (own != null && assistantFace.portrait == null) T3AssistantStore.look(requireContext()) else null
        if (own != null) {
            assistantFace.face = own
            face.visibility = View.INVISIBLE
            return
        }
        val state = if (awaiting != null || workingText != null) T3PaState.WORKING else PaFace.state(requireContext())
        PaFace.show(face, state, ink)
    }

    /** A project's pixel icon and colour: the shared set's, else JLauncher's own, else a folder */
    private fun iconOf(p: T3Project?, iconId: String? = null, title: String? = null): Pair<String, Int> {
        val shared = T3Inbox.resolve(icons, p?.iconId ?: iconId, p?.title ?: title)
        val own = (p?.title ?: title)?.let { ProjectRegistry.upgraded(it) }
        val color = shared?.color ?: own?.color ?: ProjectRegistry.T3_AMBER
        // White icons are drawn in the page's ink (dark on a light theme)
        return (shared?.grid ?: own?.icon ?: StatIcons.FOLDER) to (if (color == Color.WHITE) ink else color)
    }

    /** The exchange, the waiting quiz or Working */
    private fun showTalk() {
        val r = reply
        val q = quiz
        // Built again only when what it shows changes (not on every draft save), so pictures and found links stay put
        val sig = listOf(workingText, working?.id, mode, r, q, replyFull, assistantReply)
        if (sig == talkSig && talkBody.childCount > 0) {
            talk.visibility = if (listShown) View.GONE else View.VISIBLE
            return
        }
        talkSig = sig
        talkBody.removeAllViews()
        val context = requireContext()
        val ink = ink
        when {
            workingText != null -> {
                bubble(workingText!!)
                talkBody.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = getString(R.string.t3s_working)
                    textSize = Style.TEXT_BODY
                    setTextColor(ColorUtils.setAlphaComponent(ink, 170))
                    setPadding(2.dpToPx(), 12.dpToPx(), 0, 4.dpToPx())
                })
            }
            assistantReply != null && mode == T3QuickMode.NEW && workingText == null -> {
                val said = assistantReply!!
                if (said.text.isNotBlank()) talkBody.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = said.text
                    textSize = Style.TEXT_BODY
                    setTextColor(ink)
                    setLineSpacing(0f, 1.15f)
                    maxLines = 12
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(2.dpToPx(), 12.dpToPx(), 0, 4.dpToPx())
                    setOnClickListener { openAssistantPage() }
                })
                if (said.pictures.isNotEmpty()) {
                    val env = T3AssistantStore.chat(context)?.environmentId
                    val media = ReplyMediaContext(env, T3Assistant.ROUTE_KEY, said.id, said.pictures) { file, _ -> askAbout(file) }
                    talkBody.addView(ReplyMediaStrip(context).apply { bind(media, T3Colors.AMBER, ink, 56) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8.dpToPx() })
                }
                if (said.sounds.isNotEmpty()) {
                    val media = ReplyMediaContext(T3AssistantStore.chat(context)?.environmentId, T3Assistant.ROUTE_KEY, said.id, said.sounds) { file, _ -> askAbout(file) }
                    said.sounds.forEach { sound ->
                        talkBody.addView(SoundRow(context, media, sound, T3Colors.AMBER, ink),
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 4.dpToPx() })
                    }
                }
            }
            mode == T3QuickMode.REPLY && r != null -> {
                (r.userMessage ?: T3QuickStore.sentText(context, r.threadId))?.let { bubble(it) }
                // A summary switches to the full reply and back, as on the summary page
                val hasShort = !r.shortMessage.isNullOrBlank() && !r.message.isNullOrBlank() && r.shortMessage != r.message
                val shownText = if (replyFull && hasShort) r.message else r.summaryText
                val replyText = shownText?.takeIf { it.isNotBlank() } ?: r.reason.orEmpty()
                // Links work (a tap beside them still opens the full reply); numbers, addresses and dates are found too
                val media = ReplyMediaContext.of(r) { file, _ -> askAbout(file) }
                val built = MarkdownText.of(context, replyText, ink, T3Colors.AMBER, links = true)
                talkBody.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    this.text = if (built is android.text.Spanned) MediaLinks.swap(built, media) else built
                    textSize = Style.TEXT_BODY
                    setTextColor(ink)
                    setLineSpacing(0f, 1.15f)
                    setPadding(2.dpToPx(), 12.dpToPx(), 0, 4.dpToPx())
                    setOnClickListener { openItem(r) }
                    setOnTouchListener(LinkTouch)
                    ReplyDetect.run(this, T3Detect.sentAt(r.at), T3Colors.AMBER)
                })
                if (hasShort) talkBody.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = getString(if (replyFull) R.string.t3p_show_short else R.string.t3p_show_full)
                    textSize = Style.TEXT_BODY
                    setTextColor(T3Colors.AMBER)
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply { cornerRadius = Style.radiusSmall; setStroke(2.dpToPx(), T3Colors.AMBER) }
                    setPadding(18.dpToPx(), 8.dpToPx(), 18.dpToPx(), 8.dpToPx())
                    setOnClickListener {
                        replyFull = !replyFull
                        showTalk()
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8.dpToPx() })
                // The reply's pictures and files as small squares
                if (media.media.isNotEmpty()) talkBody.addView(ReplyMediaStrip(context).apply { bind(media, T3Colors.AMBER, ink, 56) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8.dpToPx() })
            }
            mode == T3QuickMode.QUIZ && q != null -> {
                val qz = q.quiz
                val words = qz?.title?.takeIf { it.isNotBlank() }
                    ?: qz?.questions?.filter { !it.isFollowUp }?.let { qs -> if (qs.size == 1) qs[0].question else resources.getQuantityString(R.plurals.t3s_questions, qs.size, qs.size) }
                    ?: q.threadTitle
                talkBody.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = MarkdownText.of(context, words, ink, T3Colors.AMBER)
                    textSize = Style.TEXT_BODY
                    setTextColor(ink)
                    maxLines = 6
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(2.dpToPx(), 12.dpToPx(), 0, 0)
                })
                talkBody.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = getString(R.string.t3s_answer)
                    textSize = Style.TEXT_BODY
                    setTextColor(T3Colors.ON_AMBER)
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply { cornerRadius = Style.radiusSmall; setColor(T3Colors.AMBER) }
                    setPadding(22.dpToPx(), 10.dpToPx(), 22.dpToPx(), 10.dpToPx())
                    setOnClickListener { openItem(q) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 12.dpToPx() })
            }
        }
        talk.visibility = if (talkBody.childCount == 0 || listShown) View.GONE else View.VISIBLE
    }

    /** Your message: a grey bubble on the right */
    private fun bubble(text: String) {
        val context = requireContext()
        val ink = ink
        val view = TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = text.trim()
            textSize = Style.TEXT_BODY
            setTextColor(ColorUtils.setAlphaComponent(ink, 225))
            maxLines = 4
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = GradientDrawable().apply { cornerRadius = 14.dpToPx().toFloat(); setColor(ColorUtils.setAlphaComponent(ink, 38)) }
            setPadding(14.dpToPx(), 9.dpToPx(), 14.dpToPx(), 9.dpToPx())
        }
        talkBody.addView(FrameLayout(context).apply {
            setPadding((resources.displayMetrics.widthPixels * 0.14f).toInt(), 12.dpToPx(), 0, 0)
            addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END))
        })
    }

    /** The amber line: choices that aren't the default and the skills; "Writing it out" while the mic's words are written */
    private fun showLine() {
        val context = requireContext()
        val d = draft
        val text = if (transcribing) getString(R.string.t3s_writing_out) else {
            val p = shown()
            val m = machineOf(d, p)
            val machine = m?.machine?.takeIf { d.environmentId != null && d.environmentId != p?.defaultMachine?.environmentId }
            val choices = T3DraftRules.line(d.copy(added = emptyList()), machine, d.model?.name, t3LineWords(context))
            listOfNotNull(choices, d.skills.takeIf { it.isNotEmpty() }?.joinToString(" ") { "\$$it" }).joinToString(" · ").ifBlank { null }
        }
        line.text = text
        line.visibility = if (text == null || listShown) View.GONE else View.VISIBLE
    }

    private fun showFiles() {
        val n = draft.files.size
        added.text = getString(R.string.t3p_added, n)
        added.visibility = if (n == 0 || listShown) View.GONE else View.VISIBLE
        if (compact) return
        val context = requireContext()
        pills.show(if (listShown) emptyList() else T3QuickRules.cardPills(T3QuickStore.pills(context), T3QuickStore.pillsOff(context)), T3QuickStore.pillStyle(context), ink, T3Colors.AMBER)
    }

    private fun addedHere() {
        val app = requireContext().applicationContext
        saveText()
        bar.box.hideKeyboard()
        T3AddedPage.open(this, key, { a -> leaving { openAddedFile(a) } }) { a ->
            T3Drafts.update(app, key) { d -> d.minus(a.id) }
            T3Files.delete(listOf(a))
        }
    }

    // --- Projects ---

    private fun currentKey(): String? = shown()?.let { T3ProjectOrder.key(it) }

    /** Tap on the name: the next project in the shared order, at once (wrapping round) */
    private fun nextProject() {
        touched = true
        if (projects.isEmpty() || assistantOnly) return
        T3QuickRules.next(projects, currentKey())?.let { switchTo(it) }
    }

    /** Onto [p]: the text and files come along; machine and agent go back to the default there, skills it lacks go */
    private fun switchTo(p: T3Project) {
        val app = requireContext().applicationContext
        saveText()
        if (mode != T3QuickMode.NEW) {
            mode = T3QuickMode.NEW
            reply = null
            quiz = null
        }
        workingText = null
        assistantReply = null
        working = null
        awaiting = null
        stopAwaitingAssistant()
        projectKey = if (T3Pa.isPa(p)) null else T3ProjectOrder.key(p)
        T3QuickStore.setProject(app, projectKey)
        T3Drafts.update(app, key) { T3QuickRules.moved(it) }
        render()
        dropMissingSkills(p)
    }

    private fun dropMissingSkills(p: T3Project) {
        val app = requireContext().applicationContext
        val m = p.defaultMachine ?: return
        if (draft.skills.isEmpty()) return
        thread(name = "t3-quick-skills") {
            val have = runCatching { T3MachineInfo.skills(app, m.environmentId, m.projectId) }.getOrNull() ?: return@thread
            T3Drafts.update(app, key) { d ->
                val missing = T3DraftRules.skillsMissing(d, have)
                if (missing.isEmpty()) d else d.copy(added = d.added.filterNot { it.isSkill && it.name in missing })
            }
        }
    }

    /** Hold on the name: the project list in the sheet (the box makes way, the keyboard closes) */
    private fun showList() {
        touched = true
        if (projects.isEmpty()) {
            requireContext().showToast(getString(if (T3Store(requireContext()).signedIn) R.string.t3_cant_reach else R.string.t3_sign_in))
            return
        }
        bar.menu?.dismiss()
        listShown = true
        back.isEnabled = true
        bar.box.hideKeyboard()
        buildList()
        list.visibility = View.VISIBLE
        bar.visibility = View.GONE
        showTalk()
        showLine()
        showFiles()
    }

    private fun hideList() {
        if (!listShown) return
        order.end()
        listShown = false
        back.isEnabled = false
        list.visibility = View.GONE
        bar.visibility = View.VISIBLE
        render()
        focusBox()
    }

    private fun buildList() {
        val context = requireContext()
        val ink = ink
        listBody.removeAllViews()
        order.attach(listBody, list)
        val current = currentKey()
        for (p in projects) {
            val k = T3ProjectOrder.key(p)
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 9.dpToPx(), 0, 9.dpToPx())
            }
            if (T3Pa.isPa(p)) row.addView(PixelFaceView(context).also { PaFace.show(it, PaFace.state(context), ink) }, LinearLayout.LayoutParams(26.dpToPx(), 26.dpToPx()))
            else {
                val (grid, color) = iconOf(p)
                row.addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER; setImageDrawable(StatIcons.drawable(grid, color, 22.dpToPx())) },
                    LinearLayout.LayoutParams(26.dpToPx(), 26.dpToPx()))
            }
            row.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = p.title
                textSize = Style.TEXT_BODY + 2
                setTextColor(if (k == current) ink else ColorUtils.setAlphaComponent(ink, 210))
                if (k == current) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(16.dpToPx(), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            listBody.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            order.item(row, k, label = p.title, selectable = false, onHold = {}, onTap = {
                switchTo(p)
                hideList()
            })
        }
    }

    /** Dragged in the list: the one order everywhere */
    private fun reordered(keys: List<String>) {
        val app = context?.applicationContext ?: return
        T3OrderSync.dragged(app, projects, keys)
        projects = T3ProjectOrder.apply(projects, T3Drafts.projectOrder(app))
    }

    // --- Machine and agent ---

    private fun machineOf(d: T3Draft, p: T3Project?): T3ProjectMachine? =
        d.environmentId?.let { env -> p?.machines?.firstOrNull { it.environmentId == env } } ?: p?.defaultMachine

    // --- The hold menu ---

    private fun holdActions(): List<HoldAction> {
        touched = true
        if (listShown) return emptyList()
        val context = requireContext()
        val app = context.applicationContext
        saveText()
        val empty = draft.isEmpty && bar.text.isBlank()
        val items = T3QuickRules.menu(mode, empty, assistantOnly)
        val pickers = (activity as? T3PickerHost)?.t3Pickers
        fun update(change: (T3Draft) -> T3Draft) {
            T3Drafts.update(app, key, change)
            render()
        }
        val machineLabel = {
            val m = machineOf(draft, shown())
            val name = m?.machine?.ifBlank { null } ?: "T3"
            getString(R.string.t3p_machine, if (m != null && !m.online) getString(R.string.t3p_machine_offline, name) else name)
        }
        val all = listOf(
            T3QuickItem.NEW_MESSAGE to HoldAction(getString(R.string.t3s_new_message), QuickIcons.PLUS, key = "newMessage") { newMessage() },
            T3QuickItem.ADD_SCREEN to HoldAction(getString(R.string.t3s_add_screen), QuickIcons.SCREEN, key = "addScreen") { addScreen() },
            T3QuickItem.QUIZ_FIRST to HoldAction({ getString(R.string.t3p_quiz_first) }, T3Icons.QUESTION, keepOpen = true, on = { draft.quizFirst }, key = "quizFirst") {
                update { it.copy(quizFirst = !it.quizFirst) }
            },
            T3QuickItem.ATTACH_FILE to HoldAction(getString(R.string.t3p_attach_file), T3PageIcons.PAPERCLIP, key = "attachFile") { leaving { pickers?.pickFiles(key) } },
            T3QuickItem.TAKE_PHOTO to HoldAction(getString(R.string.t3p_take_photo), T3PageIcons.CAMERA, key = "takePhoto") { leaving { pickers?.takePhoto(key) } },
            T3QuickItem.ATTACH_IMAGE to HoldAction(getString(R.string.t3p_attach_image), T3PageIcons.IMAGE, key = "attachImage") { leaving { pickers?.pickImages(key) } },
            T3QuickItem.SCREENSHOTS to HoldAction(getString(R.string.t3p_screenshots), T3PageIcons.SCREENSHOT, key = "screenshots") { screenshotsHere() },
            T3QuickItem.MACHINE to HoldAction(machineLabel, StatIcons.LAPTOP, keepOpen = true, key = "machine") { cycleMachine() },
            T3QuickItem.AGENT to HoldAction({ agentLabel() }, T3PageIcons.AGENT, key = "agent") { pickAgentHere() },
            T3QuickItem.SIZE to HoldAction({ getString(R.string.t3p_size, sizeLabel(context, draft.size)) }, T3PageIcons.SIZE, keepOpen = true, key = "size") {
                update { it.copy(size = it.size.next) }
            },
            T3QuickItem.SKILLS to HoldAction(getString(R.string.t3p_skills), T3PageIcons.SKILL, key = "skills") { pickSkills() },
        )
        return all.filter { it.first in items }.map { it.second }
    }

    /** Where a send or the menu's lists go: the reply's thread's machine, else the project's chosen or default machine */
    private fun target(): Pair<String?, String?> {
        val r = reply
        if (mode == T3QuickMode.REPLY && r != null) return r.environmentId to r.projectId
        val p = shown()
        val m = machineOf(draft, p)
        return m?.environmentId to (m?.projectId ?: p?.id)
    }

    private fun agentLabel(): String {
        val d = draft
        val (env, pid) = target()
        val name = d.model?.name ?: (if (mode == T3QuickMode.REPLY) reply?.model?.name else null) ?: T3MachineInfo.cachedModels(env, pid)?.default?.name
        return if (name == null) getString(R.string.t3p_agent) else getString(R.string.t3p_agent_is, T3DraftRules.agentName(name))
    }

    private fun cycleMachine() {
        val p = shown() ?: return
        val list = p.machines
        if (list.size < 2) return
        val app = requireContext().applicationContext
        val now = machineOf(draft, p)
        val next = list[(list.indexOfFirst { it.environmentId == now?.environmentId } + 1) % list.size]
        val env = next.environmentId.takeIf { it != p.defaultMachine?.environmentId }
        T3Drafts.update(app, key) { it.copy(environmentId = env, model = null) }
        render()
        thread(name = "t3-quick-skills") {
            val have = runCatching { T3MachineInfo.skills(app, next.environmentId, next.projectId) }.getOrNull() ?: return@thread
            T3Drafts.update(app, key) { d ->
                val missing = T3DraftRules.skillsMissing(d, have)
                if (missing.isEmpty()) d else d.copy(added = d.added.filterNot { it.isSkill && it.name in missing })
            }
        }
    }

    private fun pickAgentHere() {
        val (env, pid) = target()
        pid ?: return
        val m = machineOf(draft, shown())
        val base = if (mode == T3QuickMode.REPLY) reply?.model else null
        pickAgent(env, pid, draft.model, reply?.machine ?: m?.machine.orEmpty(), base) { picked ->
            if (view == null) return@pickAgent
            T3Drafts.update(requireContext(), key) { it.copy(model = picked) }
            render()
            focusBox()
        }
    }

    /** The machine's skills, ticked when in the draft (the New update page's list is a page; here it's a sheet) */
    private fun pickSkills() {
        val (env, pid) = target()
        val app = requireContext().applicationContext
        thread(name = "t3-quick-skills") {
            val list = runCatching { T3MachineInfo.skills(app, env, pid) }.getOrNull()
            handler.post {
                if (view == null) return@post
                if (list == null) return@post app.showToast(getString(R.string.t3_cant_reach))
                val skills = T3DraftRules.ordered(list.skills, T3Drafts.skillOrder(app)) { it.name }
                if (skills.isEmpty()) return@post app.showToast(getString(R.string.t3p_no_skills))
                val have = draft.skills.toSet()
                Sheet(requireContext()).setMascot(Mascot.QUESTION).setTitle(R.string.t3p_skills)
                    .setMultiChoiceItems(skills.map { "\$${it.name}" }.toTypedArray(), skills.map { it.name in have }.toBooleanArray()) { _, i, on ->
                        val s = skills[i].name
                        T3Drafts.update(app, key) { d ->
                            val there = d.added.firstOrNull { it.isSkill && it.name == s }
                            when {
                                on && there == null -> d.plus(T3Added(UUID.randomUUID().toString(), T3Added.Kind.SKILL, s))
                                !on && there != null -> d.minus(there.id)
                                else -> d
                            }
                        }
                    }
                    .setPositiveButton(R.string.okay) { _, _ -> focusBox() }
                    .show()
            }
        }
    }

    /** A new message on Personal Assistant (what's typed stays) */
    private fun newMessage() {
        touched = true
        saveText()
        mode = T3QuickMode.NEW
        reply = null
        quiz = null
        workingText = null
        assistantReply = null
        working = null
        awaiting = null
        stopAwaitingAssistant()
        handler.removeCallbacks(poll)
        projectKey = null
        T3QuickStore.setProject(requireContext(), null)
        T3Drafts.update(requireContext(), key) { T3QuickRules.moved(it) }
        render()
        focusBox()
    }

    /** The X: everything goes (text, things added, choices), back to Personal Assistant */
    private fun clear() {
        touched = true
        val app = requireContext().applicationContext
        handler.removeCallbacks(saveSoon)
        T3Files.delete(draft.files)
        T3Drafts.update(app, key) { T3Draft() }
        bar.text = ""
        mode = T3QuickMode.NEW
        reply = null
        quiz = null
        workingText = null
        assistantReply = null
        working = null
        awaiting = null
        stopAwaitingAssistant()
        projectKey = null
        T3QuickStore.setProject(app, null)
        render()
    }

    // --- The mic ---

    private fun startMic() {
        if (Dictation.active || transcribing) return
        saveText()
        val app = requireContext().applicationContext
        val started = bar.record { words ->
            if (view != null) bar.append(words.trim())
            else T3Drafts.update(app, key) { it.copy(text = listOf(it.text.trimEnd(), words.trim()).filter { w -> w.isNotEmpty() }.joinToString(" ")) }
        }
        if (!started) return
        micStarted = true
        val ended: (Boolean) -> Unit = { withText ->
            micEnded = null
            transcribing = false
            val now = sendAfterMic
            sendAfterMic = false
            if (view != null) {
                saveText()
                showLine()
                if (withText && now) send()
            }
        }
        micEnded = ended
        Dictation.onEnded = ended
    }

    private fun stopAndSend(byKey: Boolean = false) {
        val app = requireContext().applicationContext
        if (!T3VoiceSend.on(app) || !compact && T3QuickStore.stayOpen(app) || mode != T3QuickMode.NEW || !T3Store(app).signedIn) {
            bar.holdArrow()
            sendAfterMic = true
            Dictation.done(app)
            return
        }
        saveText()
        val before = draft
        val shot = T3QuickStore.autoShot(app)
        val needsWords = SightRules.needsWords(before, shot, byKey)
        val p = shown()
        if (p == null && !compact) {
            bar.holdArrow()
            sendAfterMic = true
            Dictation.done(app)
            return
        }
        val m = machineOf(before, p)
        val out = if (compact || p == null || T3Pa.isPa(p) && assistantHere()) assistantOut(before) else T3Outgoing(
            id = UUID.randomUUID().toString(), reply = false, draftKey = key, title = p.title, draft = before,
            environmentId = m?.environmentId, machine = m?.machine.orEmpty(), projectId = m?.projectId ?: p.id,
            projectTitle = p.title, iconId = p.iconId, at = System.currentTimeMillis(), fromSheet = true,
        )
        val pa = out.assistant || T3Pa.isPa(out.iconId, out.projectTitle)
        T3QuickStore.setProject(app, null)
        T3QuickStore.setAutoShot(app, null)
        micStarted = false
        if (Dictation.onEnded === micEnded) Dictation.onEnded = null
        T3VoiceSend.send(app, out, page = null, beforeSend = { if (pa) T3QuickStore.setSending(app) }, needsWords = needsWords, autoShot = shot) { o, outcome, failure ->
            when (outcome) {
                T3SendOutcome.SENT -> {}
                T3SendOutcome.WAIT -> app.showToast(T3QueueRows.waitingWords(app, o))
                T3SendOutcome.REFUSED -> app.showToast(failure?.message?.takeIf { failure.status != 0 } ?: app.getString(R.string.t3_cant_reach))
            }
        }
        finishNow()
    }

    private var micEnded: ((Boolean) -> Unit)? = null

    /** Ask about it on a reply's picture or file: added to the sheet's draft, the box ready to type the question */
    private fun askAbout(file: File) {
        val app = requireContext().applicationContext
        touched = true
        saveText()
        thread(name = "t3-quick-ask") {
            val result = T3Files.copy(app, Uri.fromFile(file), T3Drafts.get(app, key))
            T3Pickers.add(app, key, result)
            T3Pickers.report(app, listOf(result))
        }
        focusBox()
    }

    // --- Add screen ---

    private fun addScreen() {
        val context = requireContext()
        val app = context.applicationContext
        val service = AddScreen.service(context) ?: return
        saveText()
        busy = true
        bar.box.hideKeyboard()
        val window = activity?.window
        window?.let { WindowCompat.getInsetsController(it, bar.box).hide(WindowInsetsCompat.Type.ime()) }
        root.background = null
        card.visibility = View.INVISIBLE
        root.postOnAnimation {
            handler.postDelayed({
                AddScreen.take(app, key, service) {
                    busy = false
                    if (view != null) {
                        if (!compact) root.setBackgroundColor(Style.SHADE_DIM)
                        card.visibility = View.VISIBLE
                        if (!compact && !bar.recording) focusBox()
                    }
                }
            }, 250)
        }
    }

    // --- Sending ---

    private fun saveText() {
        handler.removeCallbacks(saveSoon)
        if (view == null || sending) return
        val text = bar.text
        T3Drafts.update(requireContext(), key) { if (it.text == text) it else it.copy(text = text) }
        T3QuickStore.setProject(requireContext(), projectKey)
    }

    /** The arrow: the draft goes (a reply continues the thread shown); the sheet disappears, or shows Working with Stay open */
    private fun send() {
        if (sending) return
        touched = true
        saveText()
        val context = requireContext()
        val app = context.applicationContext
        val d = draft
        if (!d.canSend) return
        if (!T3Store(app).signedIn) return t3SignIn { if (view != null) render() }
        val r = reply
        val out = if (mode == T3QuickMode.REPLY && r != null) T3Outgoing(
            id = UUID.randomUUID().toString(), reply = true, draftKey = key, title = r.title, draft = d.copy(size = T3Size.AUTO, environmentId = null),
            environmentId = r.environmentId, machine = r.machine, projectTitle = r.projectTitle, iconId = r.iconId, threadId = r.threadId, itemKey = r.key,
            at = System.currentTimeMillis(), fromSheet = true,
        ) else {
            val p = shown()
            if (p == null && !compact) return app.showToast(getString(R.string.t3_cant_reach))
            val m = machineOf(d, p)
            if (compact || p == null || T3Pa.isPa(p) && assistantHere()) assistantOut(d) else T3Outgoing(
                id = UUID.randomUUID().toString(), reply = false, draftKey = key, title = p.title, draft = d,
                environmentId = m?.environmentId, machine = m?.machine.orEmpty(), projectId = m?.projectId ?: p.id,
                projectTitle = p.title, iconId = p.iconId, at = System.currentTimeMillis(), fromSheet = true,
            )
        }
        val pa = if (out.assistant) true else if (out.reply) r?.let { T3Pa.isPa(it) } == true else T3Pa.isPa(out.iconId, out.projectTitle)
        val stay = !compact && T3QuickStore.stayOpen(app)
        // Stay open: what's in the inbox now isn't the answer
        if (stay) {
            since = System.currentTimeMillis()
            oldKeys = T3Sync.cached(app).map { it.key }.toSet()
        }
        T3Drafts.update(app, key) { T3Draft() }
        T3QuickStore.setProject(app, null)
        T3QuickStore.setAutoShot(app, null)
        if (pa) T3QuickStore.setSending(app)
        sending = true
        T3Outbox.send(app, out, unreachableWaits = true) { outcome, failure -> sent(app, out, outcome, failure, stay) }
        if (!stay) return finishNow()
        // Stay open: your message and Working until the reply comes
        bar.text = ""
        workingText = d.text.trim().ifBlank { null } ?: out.title
        working = out
        mode = T3QuickMode.NEW
        reply = null
        quiz = null
        projectKey = null
        render()
    }

    private fun assistantOut(d: T3Draft): T3Outgoing {
        val chat = T3AssistantStore.chat(requireContext())
        val id = UUID.randomUUID().toString()
        ReplyBubbleStore.sentFromSide(requireContext(), id)
        return T3AssistantSend.outgoing(id, d.text, chat?.machine.orEmpty(), chat?.environmentId, d, fromSheet = true)
            .copy(draftKey = key, state = T3OutState.SENDING, title = T3AssistantStore.name(requireContext()))
    }

    private fun stopAwaitingAssistant() {
        assistantAwait = false
        handler.removeCallbacks(assistantPoll)
    }

    private val assistantPoll: Runnable = object : Runnable {
        override fun run() {
            if (!assistantAwait) return
            val app = context?.applicationContext ?: return
            val again = this
            val from = since
            if (System.currentTimeMillis() - from > ASSISTANT_WAIT_MS) {
                stopAwaitingAssistant()
                workingText = null
                working = null
                return render()
            }
            thread(name = "t3-quick-assistant") {
                T3AssistantStore.refresh(app)
                val message = T3AssistantStore.chat(app)?.chat?.lastOrNull { !it.fromUser && it.at >= from - T3QuickRules.CLOCK_SLACK_MS }
                handler.post {
                    if (view == null || !assistantAwait || since != from) return@post
                    if (message == null) return@post run { if (isResumed) handler.postDelayed(again, POLL_MS) }
                    assistantAwait = false
                    assistantReply = message
                    if (T3AssistantStore.chat(app)?.backupFor != null) T3BackupAnswers.seen(app, message.id)
                    workingText = null
                    working = null
                    render()
                }
            }
        }
    }

    private fun sent(app: android.content.Context, out: T3Outgoing, outcome: T3SendOutcome, failure: T3Failure?, stay: Boolean) {
        sending = false
        when (outcome) {
            T3SendOutcome.SENT -> if (stay && view != null && out.assistant) {
                assistantAwait = true
                handler.removeCallbacks(assistantPoll)
                handler.postDelayed(assistantPoll, POLL_MS)
            } else if (stay && view != null) {
                awaiting = out.threadId ?: T3QuickStore.lastSent(app)
                handler.removeCallbacks(poll)
                handler.postDelayed(poll, POLL_MS)
            }
            T3SendOutcome.WAIT -> {
                app.showToast(T3QueueRows.waitingWords(app, out))
                if (stay && view != null) finishNow()
            }
            T3SendOutcome.REFUSED -> {
                // The draft is back in the sheet's draft
                app.showToast(failure?.message?.takeIf { failure.status != 0 } ?: app.getString(R.string.t3_cant_reach))
                if (view != null) {
                    workingText = null
                    assistantReply = null
                    working = null
                    render()
                    if (failure?.unauthorized == true) t3SignIn { if (view != null) render() }
                }
            }
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            val tid = awaiting ?: return
            val app = context?.applicationContext ?: return
            val again = this
            thread(name = "t3-quick-poll") {
                runCatching { T3Sync.refresh(app, force = true) }
                val item = T3QuickRules.stayOpenAnswer(T3Sync.cached(app), tid, since, oldKeys)
                handler.post {
                    if (view == null || awaiting != tid) return@post
                    when {
                        item == null -> handler.postDelayed(again, POLL_MS)
                        T3Lock.lockedFor(app, T3Lock.Surface.REPLY, pa = T3Pa.isPa(item)) != null -> {
                            workingText = null
                            assistantReply = null
                            working = null
                            awaiting = null
                            render()
                        }
                        item.kind == T3Kind.QUIZ -> {
                            mode = T3QuickMode.QUIZ
                            quiz = item
                            reply = null
                            workingText = null
                            assistantReply = null
                            working = null
                            awaiting = null
                            render()
                        }
                        else -> {
                            showReply(item)
                            render()
                        }
                    }
                }
            }
        }
    }

    private fun finishNow() {
        val host = activity as? app.olauncher.QuickSheetActivity ?: return
        host.leave(covered = false) { root.alpha = 0f }
    }

    fun back() = close()

    private fun close() {
        saveText()
        finishNow()
    }

    // --- Leaving for JLauncher: the full reply, a quiz, settings ---

    /** The item's own page in JLauncher (a quiz's pages, the full reply), the sheet gone first */
    private fun openItem(item: T3Item) {
        val app = requireContext().applicationContext
        saveText()
        finishNow()
        val intent = OwnIntents.marked(app, Intent(app, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(T3Push.EXTRA_OPEN, true).putExtra(T3Push.EXTRA_THREAD, item.threadId).putExtra(T3Push.EXTRA_REQUEST, item.requestId)
            .putExtra(T3Push.EXTRA_TURN, item.turnId).putExtra(T3Push.EXTRA_KEY, item.key).putExtra(T3Push.EXTRA_ENV, item.environmentId)
        runCatching { app.startActivity(intent) }
    }

    private fun openChat() {
        if (sending) return
        val host = activity as? app.olauncher.QuickSheetActivity ?: return
        if (RowGate.refuses(host, R.id.assistantFragment, null) || T3Gate.refuses(host, R.id.assistantFragment, null)) return
        if (T3Gate.cardsOnly(host)) {
            saveText()
            return host.openChat()
        }
        if (!dropRecording()) return
        whenAdded {
            if (!dropRecording()) return@whenAdded
            saveText()
            AddScreen.drop(host, T3AssistantSend.DRAFT_KEY)
            T3QuickStore.setChatShot(host, T3QuickStore.autoShot(host))
            T3QuickStore.setAutoShot(host, null)
            host.openChat()
        }
    }

    private fun openAssistantPage() {
        val app = requireContext().applicationContext
        if (compact) return openChat()
        if (T3Gate.refuses(requireActivity(), R.id.assistantFragment, null)) return
        if (!dropRecording()) return
        saveText()
        finishNow()
        val intent = OwnIntents.marked(app, Intent(app, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(T3Push.EXTRA_OPEN, true).putExtra(T3Push.EXTRA_PAGE, R.id.assistantFragment).putExtra(T3Push.EXTRA_PAGE_ARGS, Bundle())
        runCatching { app.startActivity(intent) }
    }

    /** Settings › Projects › T3 › Personal Assistant */
    private fun openSettings() {
        if (assistantOnly) return
        val app = requireContext().applicationContext
        saveText()
        finishNow()
        val intent = OwnIntents.marked(app, Intent(app, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(T3Push.EXTRA_OPEN, true).putExtra(T3Push.EXTRA_SETTINGS, T3SettingsLists.groupPath("side"))
        runCatching { app.startActivity(intent) }
    }

    // --- Small things ---

    private fun screenshotsHere() {
        saveText()
        ScreenshotsPage.open(this, shotAccess, key)
        bar.box.post {
            bar.box.post {
                activity?.window?.let { WindowCompat.getInsetsController(it, bar.box).hide(WindowInsetsCompat.Type.ime()) }
            }
        }
    }

    private fun focusBox() {
        if (view == null || listShown) return
        stage?.takeKeys()
        bar.box.requestFocus()
        bar.box.post {
            activity?.window?.let { WindowCompat.getInsetsController(it, bar.box).show(WindowInsetsCompat.Type.ime()) }
        }
    }

    private fun haptic(v: View) = v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

    companion object {
        private const val COMPACT = "compact"
        private const val SKETCH_PX = 1000

        fun overlay() = QuickSheetFragment().apply { arguments = Bundle().apply { putBoolean(COMPACT, true) } }

        private const val POLL_MS = 3_000L
        private const val ASSISTANT_WAIT_MS = 10 * 60_000L
    }
}

/** The sheet's own pixel icons (11 by 11, as [StatIcons]) */
internal object QuickIcons {
    private fun icon(vararg rows: String) = rows.joinToString("\n")

    /** A phone's screen */
    val SCREEN = icon(
        "..XXXXXXX..",
        "..X.....X..",
        "..X.....X..",
        "..X.....X..",
        "..X.....X..",
        "..X.....X..",
        "..X.....X..",
        "..X.....X..",
        "..XXXXXXX..",
        "..X..X..X..",
        "..XXXXXXX..",
    )

    /** A plus */
    val PLUS = icon(
        "...........",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        ".XXXXXXXXX.",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        "...........",
    )
}
