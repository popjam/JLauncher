package app.olauncher.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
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
import androidx.core.view.doOnPreDraw
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.AssistantList
import app.olauncher.t3.AssistantListsRules
import app.olauncher.t3.AssistantListsStore
import app.olauncher.t3.RelatedMemory
import app.olauncher.t3.T3Store
import app.olauncher.ui.t3ui.T3TextContext
import java.time.LocalDate

class AssistantItemPagerFragment : Fragment(), PageHost {

    private var pager: ViewPager2? = null
    private var order: List<String>? = null
    private val watch = ClosedWatch(this)

    override val scrolls = HashMap<String, Int>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val list = AssistantList.of(arguments?.getString(AssistantListPages.LIST))
        val opened = arguments?.getString(AssistantListPages.ID).orEmpty()
        val brain = arguments?.getBoolean(AssistantListPages.FROM_BRAIN) == true
        val all = order?.takeIf { opened in it }
            ?: AssistantListPages.ids(AssistantListsStore.kept(context), list).takeIf { !brain && opened in it }
            ?: listOf(opened)
        order = all
        val ids = RowGate.unlocked(context, all, opened) { AssistantListPages.itemRoute(list, it) }
        return ViewPager2(context).apply {
            catchQuickSwipes()
            id = R.id.siblingPager
            isSaveEnabled = false
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            neighboursAfterFirstFrame()
            adapter = object : FragmentStateAdapter(childFragmentManager, viewLifecycleOwner.lifecycle) {
                override fun getItemCount() = ids.size
                override fun createFragment(position: Int): Fragment = AssistantItemFragment().apply {
                    arguments = bundleOf(AssistantListPages.LIST to list.wire, AssistantListPages.ID to ids[position], AssistantListPages.FROM_BRAIN to brain)
                }
            }
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(ids.indexOf(opened).coerceAtLeast(0), false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val id = ids.getOrNull(position) ?: return
                    val shown = arguments?.getString(AssistantListPages.ID)
                    if (id != shown && RowGate.refuses(context, R.id.assistantItemFragment, AssistantListPages.itemRoute(list, id).args)) {
                        ids.indexOf(shown).takeIf { it >= 0 }?.let { back -> post { setCurrentItem(back, true) } }
                        return
                    }
                    arguments?.putString(AssistantListPages.ID, id)
                }
            })
            pager = this
        }
    }

    override fun lock(on: Boolean) {
        pager?.isUserInputEnabled = !on
    }

    override fun onResume() {
        super.onResume()
        watch.start()
    }

    override fun onPause() {
        watch.stop()
        super.onPause()
    }

    override fun onDestroyView() {
        pager?.adapter = null
        pager = null
        val pages = childFragmentManager.fragments
        if (pages.isNotEmpty()) childFragmentManager.beginTransaction().apply { pages.forEach { remove(it) } }.commitNowAllowingStateLoss()
        super.onDestroyView()
    }
}

class AssistantItemFragment : Fragment() {

    private val t3Text = T3TextContext()

    override fun getContext(): Context? = super.getContext()?.let { t3Text.of(it) }

    private val list get() = AssistantList.of(arguments?.getString(AssistantListPages.LIST))
    private val id get() = arguments?.getString(AssistantListPages.ID).orEmpty()

    private val fromBrain get() = arguments?.getBoolean(AssistantListPages.FROM_BRAIN) == true

    private var content: LinearLayout? = null
    private var scroller: ScrollView? = null
    private val kept get() = (parentFragment as? ScrollKeeper)?.scrolls
    private var pull: PullDismissLayout? = null
    private var noteOpen = false

    private val changed: () -> Unit = { draw() }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 48.dpToPx(), 0, 48.dpToPx())
        }
        content = column
        val scroll = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(column)
        }
        scroller = scroll
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            isFocusable = true
            addView(scroll)
        }
        return PullDismissLayout(context).apply {
            addView(page)
            pull = this
            onDismiss = { if (isAdded) findNavController().popBackStack() }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        pull?.pullUpTo(this) { if (fromBrain) ProjectFolders.route(requireContext(), AssistantMenu.BRAIN) else AssistantListPages.route(list) }
        noteOpen = kept?.get("note:$id") == 1
        val scroll = scroller ?: return
        val y = kept?.get("item:$id") ?: 0
        if (y > 0) scroll.doOnPreDraw { scroll.scrollTo(0, y) }
    }

    override fun onStart() {
        super.onStart()
        AssistantListsStore.addListener(changed)
        draw()
    }

    override fun onResume() {
        super.onResume()
        context?.let { AssistantListsStore.refreshSoon(it) }
        draw()
    }

    override fun onStop() {
        AssistantListsStore.removeListener(changed)
        super.onStop()
    }

    override fun onDestroyView() {
        scroller?.let { kept?.put("item:$id", it.scrollY) }
        kept?.put("note:$id", if (noteOpen) 1 else 0)
        scroller = null
        content = null
        pull = null
        super.onDestroyView()
    }

    private fun draw() {
        val column = content ?: return
        val context = context ?: return
        column.removeAllViews()
        if (T3Gate.listsShut(context)) return
        if (fromBrain && !T3Store(context).signedIn) return status(column, R.string.t3_usage_not_signed_in)
        val data = AssistantListsStore.kept(context) ?: run {
            if (fromBrain) status(column, when {
                AssistantListsStore.missing -> R.string.al_needs_update
                AssistantListsStore.offline(context) -> R.string.t3_offline
                else -> R.string.project_loading
            })
            return
        }
        val now = AssistantListsRules.now()
        val today = LocalDate.now().toString()
        val offline = AssistantListsStore.offline(context)
        val found = when (list) {
            AssistantList.MEMORIES -> data.memories.firstOrNull { it.id == id }?.let { m ->
                head(column, m.title, offline)
                if (m.isPage) AssistantListsRules.sections(m.words).forEach { section ->
                    column.addView(assistantHeading(context, section.heading, rule = false))
                    column.addView(words(section.text.split("\n").joinToString("\n") {
                        AssistantListsRules.unbrokenTimes(AssistantListsRules.pageLineShown(it, now))
                    }))
                } else column.addView(words(m.words))
                divider(column)
                column.addView(line(getString(R.string.al_saved), AssistantListsRules.unbroken(AssistantListsRules.listDay(m.saved, today))))
                m.ends?.let {
                    divider(column)
                    column.addView(line(getString(if (m.over(now)) R.string.al_ended else R.string.al_ends), AssistantListsRules.unbroken(AssistantListsRules.endsText(it, today))))
                }
                m.source?.let {
                    divider(column)
                    column.addView(line(getString(R.string.al_source), it))
                }
                note(column, m.note, if (m.isPage) R.string.al_index else R.string.al_full_note)
                related(column, m.related.filter { other -> data.memories.any { it.id == other.id } })
            }
            AssistantList.CHANGES -> data.changes.firstOrNull { it.id == id }?.let { c ->
                head(column, c.title, offline)
                listOf(R.string.al_before to c.before, R.string.al_now to c.now).filter { it.second.isNotEmpty() }.forEach { (label, text) ->
                    column.addView(assistantHeading(context, getString(label), rule = false))
                    column.addView(words(text))
                }
                divider(column)
                val at = AssistantListsRules.local(c.at)
                column.addView(line(getString(R.string.al_changed), at?.let { AssistantListsRules.unbroken(AssistantListsRules.listChanged(it, today)) }.orEmpty()))
                if (c.undone) {
                    divider(column)
                    column.addView(line(getString(R.string.t3a_undone), ""))
                }
            }
            AssistantList.JOBS -> data.jobs.firstOrNull { it.id == id }?.let { j ->
                head(column, j.title, offline)
                column.addView(words(j.words))
                divider(column)
                if (j.whenText.isNotEmpty()) column.addView(line(getString(R.string.al_when), AssistantListsRules.unbrokenTimes(j.whenText)))
                AssistantListsRules.local(j.last)?.let { at ->
                    divider(column)
                    column.addView(line(getString(R.string.al_last), AssistantListsRules.unbroken(AssistantListsRules.listMoment(at, today))))
                }
                j.failed?.let { column.addView(words(it, Style.WARNING)) }
                divider(column)
                val next = if (j.paused) getString(R.string.al_paused) else AssistantListsRules.local(j.next)?.let { AssistantListsRules.unbroken(AssistantListsRules.listMoment(it, today)) }
                next?.let { column.addView(line(getString(R.string.al_next), it)) }
                note(column, j.note)
            }
        }
        if (found == null) {
            if (fromBrain) return status(column, R.string.list_empty, offline)
            if (isResumed) findNavController().popBackStack()
            return
        }
        buttons(column, AssistantActions.of(this, list, id))
    }

    private fun head(column: LinearLayout, title: String, offline: Boolean) {
        val context = requireContext()
        column.addView(TitleText(context, null, 0, R.style.TextLarge).apply {
            text = title
            textSize = Style.TEXT_LARGE
            setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            setPadding(24.dpToPx(), 4.dpToPx(), 24.dpToPx(), 8.dpToPx())
            setOnLongClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                Nav.open(this@AssistantItemFragment, AssistantListPages.settings(this@AssistantItemFragment))
                true
            }
        })
        if (offline) column.addView(small(getString(R.string.t3_offline)).apply { setPadding(24.dpToPx(), 0, 24.dpToPx(), 4.dpToPx()) })
    }

    private fun status(column: LinearLayout, words: Int, offline: Boolean = false) {
        head(column, getString(R.string.al_always), offline)
        column.addView(small(getString(words)).apply { setPadding(24.dpToPx(), 13.dpToPx(), 24.dpToPx(), 13.dpToPx()) })
    }

    private fun small(words: String): TextView = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        text = words
        textSize = Style.TEXT_BODY
        setTextColor(context.getColorFromAttr(R.attr.primaryColor))
        alpha = 0.55f
    }

    private fun words(words: String, color: Int? = null): TextView = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        text = words
        textSize = WORDS_SP
        setTextColor(color ?: context.getColorFromAttr(R.attr.primaryColor))
        setLineSpacing(0f, 1.15f)
        setPadding(24.dpToPx(), 6.dpToPx(), 24.dpToPx(), 6.dpToPx())
    }

    private fun divider(column: LinearLayout) {
        val context = requireContext()
        column.addView(View(context).apply { setBackgroundColor(ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryColor), 36)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpToPx()).apply { setMargins(24.dpToPx(), 6.dpToPx(), 24.dpToPx(), 0) })
    }

    private fun line(label: String, value: String): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = 44.dpToPx()
            setPadding(24.dpToPx(), 6.dpToPx(), 24.dpToPx(), 0)
            addView(small(label))
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = value
                textSize = WORDS_SP
                setTextColor(context.getColorFromAttr(R.attr.primaryColor))
                gravity = Gravity.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 16.dpToPx() })
        }
    }

    private fun note(column: LinearLayout, note: String?, label: Int = R.string.al_full_note) {
        note ?: return
        divider(column)
        column.addView(line(getString(label), if (noteOpen) "▴" else "▾").apply {
            setOnClickListener {
                noteOpen = !noteOpen
                draw()
            }
        })
        if (noteOpen) column.addView(words(note))
    }

    private fun related(column: LinearLayout, related: List<RelatedMemory>) {
        if (related.isEmpty()) return
        val context = requireContext()
        column.addView(assistantHeading(context, getString(R.string.al_related), rule = false))
        related.forEach { other ->
            column.addView(words(other.title).apply {
                minimumHeight = 44.dpToPx()
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { Nav.open(this@AssistantItemFragment, AssistantListPages.itemRoute(AssistantList.MEMORIES, other.id)) }
            })
        }
    }

    private fun buttons(column: LinearLayout, actions: List<AssistantAction>) {
        if (actions.isEmpty()) return
        val context = requireContext()
        val amber = ProjectRegistry.T3_AMBER
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(24.dpToPx(), 24.dpToPx(), 24.dpToPx(), 0)
        }
        actions.forEachIndexed { i, action ->
            row.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = action.label
                gravity = Gravity.CENTER
                maxLines = 1
                setTextColor(amber)
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 10, WORDS_SP.toInt(), 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                setPadding(8.dpToPx(), 0, 8.dpToPx(), 0)
                background = GradientDrawable().apply {
                    cornerRadius = 24.dpToPx().toFloat()
                    setStroke(2.dpToPx(), amber)
                }
                alpha = if (action.enabled) 1f else 0.4f
                isEnabled = action.enabled
                setOnClickListener { action.run() }
            }, LinearLayout.LayoutParams(0, 48.dpToPx(), 1f).apply { if (i > 0) marginStart = 8.dpToPx() })
        }
        column.addView(row)
    }

    private companion object {
        const val WORDS_SP = 16f
    }
}
