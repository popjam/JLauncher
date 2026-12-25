package app.olauncher.ui

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.NewsletterCustom
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.showToast
import kotlin.concurrent.thread

/**
 * The Custom run, in three steps side by side (swiped between like sibling pages, or with the button at
 * the bottom): 1, the subreddits ([NewsletterCustomSubsFragment]); 2, the run's settings
 * ([NewsletterSettingsFragment] for [NewsletterSync.CUSTOM]); 3, a summary and Run
 * ([NewsletterCustomSummaryFragment]). Each step is a standard page with "n / 3" in its header; pulling
 * down leaves. What's picked is kept as it changes ([NewsletterCustom]), so the next Custom run starts
 * from it; Daily and Weekly are never changed. Run asks the PC and goes back to the Newsletter page.
 */
class NewsletterCustomRunFragment : Fragment() {

    companion object {
        /** Argument: the step shown, 0 to 2, kept current */
        const val STEP = "step"
        const val STEPS = 3

        fun route(context: android.content.Context) =
            NavRoute(R.id.newsletterCustomRunFragment, Bundle(), context.getString(R.string.nl_custom_run_title))
    }

    private var pager: ViewPager2? = null
    private var button: TextView? = null
    private var sending = false
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val pages = ViewPager2(context).apply {
            catchQuickSwipes()
            id = R.id.siblingPager
            offscreenPageLimit = 2
            adapter = object : FragmentStateAdapter(this@NewsletterCustomRunFragment) {
                override fun getItemCount() = STEPS
                override fun createFragment(position: Int): Fragment = when (position) {
                    0 -> NewsletterCustomSubsFragment()
                    1 -> NewsletterSettingsFragment().apply {
                        arguments = bundleOf(NewsletterSettingsFragment.PROFILE to NewsletterSync.CUSTOM,
                            NewsletterSettingsFragment.STEP to context.getString(R.string.nl_custom_step, 2))
                    }
                    else -> if (app.olauncher.helper.Lists.pages(context)) NewsletterCustomSummaryList() else NewsletterCustomSummaryFragment()
                }
            }
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(arguments?.getInt(STEP, 0) ?: 0, false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    (arguments ?: Bundle().also { arguments = it }).putInt(STEP, position)
                    view?.findFocus()?.let { it.clearFocus(); it.hideKeyboard() }
                    refreshStep(position)
                    updateButton()
                }
            })
        }
        pager = pages
        val run = cardButton(context, NewsletterArt.COLOR, getString(R.string.next)) { next() }
        button = run
        // The step's button, always at the bottom
        val bar = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            setPadding(16.dpToPx(), 7.dpToPx(), 16.dpToPx(), 7.dpToPx())
            addView(run, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL))
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            addView(pages, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 56.dpToPx()))
        }
    }

    override fun onResume() {
        super.onResume()
        updateButton()
    }

    override fun onDestroyView() {
        pager = null
        button = null
        super.onDestroyView()
    }

    private val step get() = pager?.currentItem ?: 0

    /** Shows step [position] (0 to 2) */
    internal fun goTo(position: Int) {
        pager?.setCurrentItem(position, true)
    }

    /** Draws step [position] again from the setup as it is now */
    private fun refreshStep(position: Int) {
        when (val page = childFragmentManager.findFragmentByTag("f$position")) {
            is NewsletterCustomSubsFragment -> if (page.view != null) page.rebuild()
            is NewsletterSettingsFragment -> page.refreshStep()
            is NewsletterCustomSummaryFragment -> page.render()
            is NewsletterCustomSummaryList -> page.rebuild()
        }
    }

    /** Next on steps 1 and 2 (faded with nothing ticked), Run on step 3 */
    internal fun updateButton() {
        val run = button ?: return
        val context = context ?: return
        val last = step == STEPS - 1
        run.text = getString(if (last) R.string.newsletter_run else R.string.next)
        val none = NewsletterCustom.current(context).ticked.isEmpty()
        run.alpha = if (none || sending) 0.4f else 1f
    }

    private fun next() {
        val context = requireContext()
        if (NewsletterCustom.current(context).ticked.isEmpty()) return context.showToast(R.string.nl_custom_select_one)
        if (step < STEPS - 1) return goTo(step + 1)
        run()
    }

    /** Asks the PC for the run, then goes back to the Newsletter page, where it shows */
    private fun run() {
        if (sending) return
        val context = requireContext().applicationContext
        val request = NewsletterCustom.request(NewsletterCustom.current(context)) ?: return context.showToast(R.string.nl_custom_select_one)
        sending = true
        updateButton()
        thread {
            val ok = runCatching { NewsletterSync.runCustom(context, request) }.isSuccess
            handler.post {
                sending = false
                if (!ok) {
                    context.showToast(R.string.newsletter_cant_reach)
                    updateButton()
                    return@post
                }
                NewsletterPageFragment.asked()
                if (isAdded) Nav.open(this, NewsletterRunPageFragment.route(requireContext()))
            }
        }
    }
}

/** The Custom run's way back: the Newsletter page */
private fun Fragment.newsletterRoute() = NewsletterRunPageFragment.route(requireContext())

/**
 * The Custom run's step 1: every subreddit in Daily and Weekly (and any added), ticked to be in the run
 * (Daily's at first, then as last left); the box at the top finds one, or adds any other subreddit.
 */
class NewsletterCustomSubsFragment : ListPageFragment() {

    override val title: String get() = getString(R.string.nl_subreddits)
    override val titleIcon = NewsletterArt.ICON
    override val titleIconColor: Int = NewsletterArt.COLOR
    override val headerEnd: String get() = getString(R.string.nl_custom_step, 1)
    override val parentRoute: NavRoute get() = newsletterRoute()

    private var query = ""
    private var box: EditText? = null
    private var addRow: View? = null
    private var addName: String? = null
    /** Each subreddit's row and its tick, by name */
    private val shown = linkedMapOf<String, Pair<View, TextView>>()

    override fun onDestroyView() {
        box = null
        addRow = null
        shown.clear()
        super.onDestroyView()
    }

    override fun render() {
        val context = requireContext()
        val setup = NewsletterCustom.current(context)
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val field = box ?: searchBox().also { box = it; KeptText.bind(it, "newsletter.custom", lasting = false) }
        (field.parent as? ViewGroup)?.removeView(field)
        rows.addView(FrameLayout(context).apply {
            setPadding(16.dpToPx(), 0, 16.dpToPx(), 8.dpToPx())
            addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        addRow = row("", NewsletterArt.ADD, ink, null, faded = true) { addName?.let { add(it) } }.also { rows.addView(it) }
        shown.clear()
        setup.names.forEach { name ->
            val tick = tickView(setup.isTicked(name))
            val row = row(name, NewsletterArt.icon(name), NewsletterArt.color(name), null) { toggle(name) }
            (row as? ViewGroup)?.addView(tick, LinearLayout.LayoutParams(24.dpToPx(), 24.dpToPx()).apply { marginStart = 12.dpToPx() })
            row.contentDescription = name
            rows.addView(row)
            shown[name] = row to tick
        }
        filter()
    }

    private fun searchBox(): EditText = EditText(requireContext(), null, 0, R.style.TextSmall).apply {
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        hint = getString(R.string.nl_custom_search)
        textSize = Style.TEXT_BODY
        setTextColor(ink)
        setHintTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 110))
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        background = GradientDrawable().apply {
            cornerRadius = Style.radiusLarge
            setColor(Style.panel(androidx.core.graphics.ColorUtils.calculateLuminance(ink) > 0.5))
        }
        setPadding(18.dpToPx(), 11.dpToPx(), 18.dpToPx(), 11.dpToPx())
        // Built without the usual text box style, so it has to be told it can take focus from a tap
        isFocusable = true
        isFocusableInTouchMode = true
        isCursorVisible = true
        setOnClickListener {
            requestFocus()
            (context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(this, 0)
        }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty()
                filter()
            }
        })
        setOnEditorActionListener { v, _, _ ->
            addName?.let { add(it) }
            v.clearFocus()
            v.hideKeyboard()
            true
        }
    }

    /** A tick in the newsletter's colour, or an empty ring */
    private fun tickView(on: Boolean) = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        gravity = Gravity.CENTER
        textSize = 13f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        showTick(this, on)
    }

    private fun showTick(view: TextView, on: Boolean) {
        val ink = view.context.getColorFromAttr(R.attr.primaryColor)
        view.text = if (on) "✓" else ""
        view.setTextColor(onColor(NewsletterArt.COLOR))
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (on) setColor(NewsletterArt.COLOR) else setStroke((1.5f * view.resources.displayMetrics.density).toInt(), androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 150))
        }
        view.contentDescription = if (on) "✓" else null
    }

    /** Shows the subreddits the box finds, and Add r/… when it's a name not among them */
    private fun filter() {
        val names = NewsletterCustom.filter(shown.keys.toList(), query).toSet()
        shown.forEach { (name, views) -> views.first.visibility = if (name in names) View.VISIBLE else View.GONE }
        addName = NewsletterCustom.addable(shown.keys.toList(), query)
        addRow?.let { row ->
            row.visibility = if (addName != null) View.VISIBLE else View.GONE
            ((row as? ViewGroup)?.getChildAt(1) as? TextView)?.text = addName?.let { getString(R.string.nl_custom_add_sub, it) }
        }
    }

    private fun toggle(name: String) {
        val context = requireContext()
        val setup = NewsletterCustom.current(context)
        val on = !setup.isTicked(name)
        NewsletterCustom.save(context, NewsletterCustom.tick(setup, name, on))
        shown[name]?.second?.let { showTick(it, on) }
        (parentFragment as? NewsletterCustomRunFragment)?.updateButton()
    }

    /** Adds [name] to the subreddits offered, ticked */
    private fun add(name: String) {
        val context = requireContext()
        NewsletterCustom.save(context, NewsletterCustom.tick(NewsletterCustom.current(context), name, true))
        query = ""
        box?.setText("")
        rebuild()
        (parentFragment as? NewsletterCustomRunFragment)?.updateButton()
    }
}

/**
 * The Custom run's step 3: what it will be (subreddits, posts, sort, comments, images) and whether it's
 * emailed to the Kindle; Run is the button at the bottom. Tapping a line goes to the step that sets it.
 */
class NewsletterCustomSummaryFragment : CardPageFragment() {

    private lateinit var cardList: LinearLayout
    override val cards: LinearLayout get() = cardList
    private var headerHolder: LinearLayout? = null

    override val parentRoute: NavRoute get() = newsletterRoute()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        cardList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(bottom = 24.dpToPx())
        }
        val header = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        headerHolder = header
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = 48.dpToPx())
            addView(header)
            addView(cardList)
        }
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(ScrollView(context).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                isVerticalScrollBarEnabled = false
                addView(content)
            })
        }
        return PullDismissLayout(context).apply {
            addView(page)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            pullUpTo(this@NewsletterCustomSummaryFragment) { parentRoute }
        }
    }

    override fun onStart() {
        super.onStart()
        render()
    }

    override fun onDestroyView() {
        headerHolder = null
        super.onDestroyView()
    }

    private val wizard get() = parentFragment as? NewsletterCustomRunFragment

    internal fun render() {
        if (view == null) return
        val context = requireContext()
        headerHolder?.removeAllViews()
        headerHolder?.addView(pageHeader(context, NewsletterArt.ICON, getString(R.string.nl_custom_run_title), RowLooks.page(this)) { findNavController().popBackStack() }.apply {
            (this as? LinearLayout)?.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = getString(R.string.nl_custom_step, 3)
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                alpha = 0.6f
                setPadding(12.dpToPx(), 0, 0, 0)
            })
        })
        cardList.removeAllViews()
        val setup = NewsletterCustom.current(context)
        val defaults = setup.settings.optJSONObject("reddit")?.optJSONObject("defaults")
        val shared = NewsletterSync.settingsOf(context, NewsletterSync.SHARED)?.optJSONObject("reddit")
        fun choice(key: String) = defaults?.optString(key)?.takeIf { it.isNotEmpty() }?.let { NewsletterSync.choiceLabel(context, key, it) }
        val sort = defaults?.optString("sort").orEmpty()
        val sortText = listOfNotNull(choice("sort"), if (sort == "top" || sort == "controversial") choice("timeframe") else null).joinToString(" · ")
        fun number(key: String) = defaults?.takeIf { it.has(key) }?.optInt(key)?.toString()
        val toSettings = { wizard?.goTo(1); Unit }
        val items = listOf(
            SettingLabel(getString(R.string.nl_custom_summary_title)),
            SettingRow("subs", getString(R.string.nl_subreddits), getString(R.string.info_nl_custom_subreddits),
                value = setup.ticked.size.toString()) { wizard?.goTo(0) },
            SettingRow("posts", getString(R.string.nl_stories), getString(R.string.info_nl_posts), value = number("postsPerSubreddit"), onTap = toSettings),
            SettingRow("sort", getString(R.string.newsletter_set_sort), getString(R.string.info_nl_sort), value = sortText.ifEmpty { null }, onTap = toSettings),
            SettingRow("comments", getString(R.string.newsletter_comments), getString(R.string.info_nl_comments), value = number("commentsPerPost"), onTap = toSettings),
            SettingRow("images", getString(R.string.newsletter_images), getString(R.string.info_nl_download_images),
                value = shared?.takeIf { it.has("downloadImages") }?.let { getString(if (it.optBoolean("downloadImages")) R.string.on else R.string.off) }),
            SettingRow("send", getString(R.string.nl_custom_email_kindle), getString(R.string.info_nl_custom_email),
                control = Control.Switch(setup.send) { on ->
                    NewsletterCustom.save(context, NewsletterCustom.current(context).withSend(on))
                    render()
                }),
        )
        cardList.addView(settingsList(items).view)
    }
}

class NewsletterCustomSummaryList : ListPageFragment() {

    override val title: String get() = getString(R.string.nl_custom_run_title)
    override val titleIcon = NewsletterArt.ICON
    override val titleIconColor: Int = NewsletterArt.COLOR
    override val headerEnd: String get() = getString(R.string.nl_custom_step, 3)
    override val parentRoute: NavRoute get() = newsletterRoute()

    override fun render() {
        val context = requireContext()
        val setup = NewsletterCustom.current(context)
        val defaults = setup.settings.optJSONObject("reddit")?.optJSONObject("defaults")
        val shared = NewsletterSync.settingsOf(context, NewsletterSync.SHARED)?.optJSONObject("reddit")
        fun choice(key: String) = defaults?.optString(key)?.takeIf { it.isNotEmpty() }?.let { NewsletterSync.choiceLabel(context, key, it) }
        fun number(key: String) = defaults?.takeIf { it.has(key) }?.optInt(key)?.toString()
        fun onOff(on: Boolean) = getString(if (on) R.string.on else R.string.off)
        fun step(name: Int, icon: String, value: String?, to: Int) {
            rows.addView(row(getString(name), icon, NewsletterArt.COLOR, value) { (parentFragment as? NewsletterCustomRunFragment)?.goTo(to) })
        }
        val sort = defaults?.optString("sort").orEmpty()
        step(R.string.nl_subreddits, StatIcons.NEWSPAPER, setup.ticked.size.toString(), 0)
        step(R.string.nl_stories, FolderIcons.CARDS, number("postsPerSubreddit"), 1)
        step(R.string.newsletter_set_sort, FolderIcons.LIST,
            listOfNotNull(choice("sort"), if (sort == "top" || sort == "controversial") choice("timeframe") else null).joinToString(" · ").ifEmpty { null }, 1)
        step(R.string.newsletter_comments, StatIcons.CHAT, number("commentsPerPost"), 1)
        rows.addView(row(getString(R.string.newsletter_images), T3PageIcons.IMAGE, NewsletterArt.COLOR,
            shared?.takeIf { it.has("downloadImages") }?.let { onOff(it.optBoolean("downloadImages")) }).apply { isClickable = false })
        rows.addView(row(getString(R.string.nl_custom_email_kindle), StatIcons.BOOK, NewsletterArt.COLOR, onOff(setup.send)) {
            NewsletterCustom.save(context, NewsletterCustom.current(context).withSend(!setup.send))
            rebuild()
        })
    }
}
