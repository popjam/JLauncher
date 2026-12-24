package app.olauncher.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.Lists
import app.olauncher.helper.NewsletterCustom
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.NewsletterSync.Kind
import app.olauncher.helper.NewsletterSync.Setting
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * A newsletter profile's settings, as the PC sent them: its subreddits, posts, comments and title. For
 * [NewsletterSync.SHARED], what both newsletters share instead: images, where posts are read from and
 * the book's look. With [SUBREDDIT], one subreddit's own settings. Each change
 * goes to the PC, which writes it into the profile's file there; the email and Reddit logins never
 * leave the PC.
 *
 * For [NewsletterSync.CUSTOM], the Custom run's settings ([NewsletterCustom], kept on the phone, never
 * sent until the run), with its subreddits' own settings at the bottom; with [STEP] it's the Custom run
 * wizard's step 2 ([NewsletterCustomRunFragment]).
 */
class NewsletterSettingsFragment : CardPageFragment() {

    companion object {
        const val PROFILE = "profile"
        const val SUBREDDIT = "subreddit"
        /** Argument: shown as a wizard's step, "2 / 3" at the header's end */
        const val STEP = "step"
    }

    private lateinit var cardList: LinearLayout
    override val cards: LinearLayout get() = cardList

    private val profile by lazy { requireArguments().getString(PROFILE) ?: NewsletterSync.DAILY }
    private val custom get() = profile == NewsletterSync.CUSTOM
    private var subIndex = -1

    private var settings: JSONObject? = null
    private val handler = Handler(Looper.getMainLooper())
    private var savePending = false
    private val save = Runnable { saveNow() }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        subIndex = requireArguments().getInt(SUBREDDIT, -1)
        cardList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(bottom = 64.dpToPx())
        }
        val header =LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = 48.dpToPx())
            addView(header)
            addView(cardList)
        }
        headerHolder = header
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(ScrollView(context).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                isVerticalScrollBarEnabled = false
                addView(content)
                scroll = this
            })
        }
        return PullDismissLayout(context).apply {
            addView(page)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            pullUpTo(this@NewsletterSettingsFragment) { parentRoute }
        }
    }

    /** Pulling up: Settings › Projects › Newsletter (the Custom run's: the Newsletter page); holding the header: the Newsletter page */
    override val parentRoute: NavRoute
        get() = if (custom) pageRoute else Routes.itemSettings(this, SettingsFragment.PROJECTS, ProjectRegistry.NEWSLETTER)
    override val pageRoute: NavRoute get() = ProjectFolders.route(requireContext(), ProjectRegistry.NEWSLETTER)

    private var headerHolder: LinearLayout? = null
    private var scroll: ScrollView? = null

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onPause() {
        // Anything waiting goes now
        if (savePending) saveNow()
        super.onPause()
    }

    private fun recentSettings(): JSONObject? = NewsletterSync.recentSettings(profile)

    /** Reads the settings again and draws the page (the wizard calls it when its step is shown) */
    internal fun refreshStep() {
        if (!isAdded) return
        if (custom) settings = NewsletterCustom.current(requireContext()).settings
        render()
    }

    private fun load() {
        val context = requireContext().applicationContext
        // The Custom run's are on the phone
        if (custom) return refreshStep()
        if (settings == null) settings = recentSettings()
        render()
        thread {
            val fetched = runCatching { NewsletterSync.fetch(context).profiles[profile] }.getOrNull()
            handler.post {
                if (!isAdded) return@post
                if (fetched == null) context.showToast(R.string.newsletter_cant_reach)
                // A change made here lately wins over what the PC has, until it's caught up
                if (fetched != null && !savePending) {
                    val next = recentSettings() ?: fetched
                    settings = next
                }
                render()
            }
        }
    }

    private fun changed(next: JSONObject, redraw: Boolean = true) {
        settings = next
        if (custom) {
            NewsletterCustom.save(requireContext(), NewsletterCustom.current(requireContext()).withSettings(next))
            if (redraw) render()
            return
        }
        NewsletterSync.remember(profile, next)
        savePending = true
        handler.removeCallbacks(save)
        handler.postDelayed(save, 1_200L)
        if (redraw) render()
    }

    private fun saveNow() {
        handler.removeCallbacks(save)
        savePending = false
        if (custom) return
        val s = settings ?: return
        val context = context?.applicationContext ?: return
        thread {
            if (runCatching { NewsletterSync.saveSettings(context, profile, s) }.isFailure)
                handler.post { context.showToast(R.string.newsletter_cant_reach) }
        }
    }

    private fun render() {
        if (!isAdded) return
        val context = requireContext()
        val s = settings
        val subs = s?.let { NewsletterSync.subreddits(it) }
        val sub = subs?.getOrNull(subIndex)
        headerHolder?.removeAllViews()
        val title = when {
            subIndex >= 0 -> sub?.let { "r/${it.name}" } ?: ""
            custom -> getString(R.string.nl_custom_settings_title)
            profile == NewsletterSync.WEEKLY -> getString(R.string.newsletter_weekly)
            profile == NewsletterSync.SHARED -> getString(R.string.newsletter_shared)
            else -> getString(R.string.newsletter_daily)
        }
        val top = if (Lists.on(context)) plainHeader(title) else pageHeader(context, StatIcons.BOOK, title) { findNavController().popBackStack() }
        headerHolder?.addView(top.also { header ->
            holdForSettings(header)
            arguments?.getString(STEP)?.let { step -> (header as? LinearLayout)?.addView(stepText(step)) }
        })
        cardList.removeAllViews()
        if (s == null) return
        if (subIndex >= 0) {
            if (sub != null && subs != null) cardList.addView(settingsList(dressed(context, subredditPage(s, subs, subIndex))).view)
            return
        }
        if (profile == NewsletterSync.SHARED) {
            cardList.addView(settingsList(dressed(context, sharedPage(s))).view)
            return
        }
        val items = (if (custom) mutableListOf() else subredditsSection(s, subs.orEmpty()).toMutableList())
        items += section(R.string.newsletter_posts, s, listOf(
            "defaults" to Setting("postsPerSubreddit", Kind.INT),
            "defaults" to Setting("sort", Kind.CHOICE, NewsletterSync.SORTS),
            "defaults" to Setting("timeframe", Kind.CHOICE, NewsletterSync.TIMEFRAMES),
            "reddit" to Setting("randomizeSubredditOrder", Kind.BOOL),
            "defaults" to Setting("includeInternalLinks", Kind.BOOL),
            "defaults" to Setting("includeVideoContent", Kind.BOOL),
            "defaults" to Setting("skipImageAndGalleryPosts", Kind.BOOL),
            "defaults" to Setting("allowImagePostsIfCantFindOtherPosts", Kind.BOOL),
            "defaults" to Setting("skipUnfetchableArticles", Kind.BOOL),
        ))
        items += section(R.string.newsletter_comments, s, listOf(
            "defaults" to Setting("commentsPerPost", Kind.INT),
            "defaults" to Setting("commentStyle", Kind.CHOICE, NewsletterSync.COMMENT_STYLES),
            "defaults" to Setting("maxCommentDepth", Kind.INT),
            "defaults" to Setting("minCommentLength", Kind.INT),
            "defaults" to Setting("skipAutoModerator", Kind.BOOL),
            "defaults" to Setting("showNestedCommentGuideLines", Kind.BOOL),
        ))
        items += section(R.string.newsletter_book, s, listOf(
            "epub" to Setting("title", Kind.TEXT),
        ))
        if (custom) items += overridesSection(subs.orEmpty())
        cardList.addView(settingsList(dressed(context, items)).view)
    }

    /** The Custom run's subreddits, each tapped for its own settings ([NewsletterSubredditSheet]); "Custom" on those with some */
    private fun overridesSection(subs: List<NewsletterSync.Subreddit>): List<SettingItem> =
        listOf(SettingLabel(getString(R.string.nl_custom_overrides))) + subs.map { sub ->
            SettingRow("own.${sub.name}", "r/${sub.name}", getString(R.string.info_newsletter_own),
                value = if (sub.own.length() > 0) getString(R.string.nl_custom_overridden) else null, control = Control.Opens) {
                NewsletterSubredditSheet.show(this, NewsletterSync.CUSTOM, sub.name) { refreshStep() }
            }
        }

    private fun plainHeader(title: String) = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding(24.dpToPx(), 4.dpToPx(), 24.dpToPx(), 20.dpToPx())
        addView(View(context).apply { background = StatIcons.drawable(StatIcons.NEWSPAPER, cardColor(), 24.dpToPx()) },
            LinearLayout.LayoutParams(24.dpToPx(), 24.dpToPx()).apply { marginEnd = 14.dpToPx() })
        addView(android.widget.TextView(context, null, 0, R.style.TextLarge).apply {
            text = title
            textSize = Style.TEXT_LARGE
            setTextColor(ink)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun stepText(step: String) = android.widget.TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        text = step
        textSize = Style.TEXT_BODY
        setTextColor(ink)
        alpha = 0.6f
        setPadding(12.dpToPx(), 0, 0, 0)
    }

    // --- What both share ---

    private fun sharedPage(s: JSONObject): List<SettingItem> =
        section(R.string.newsletter_images, s, listOf(
            "reddit" to Setting("downloadImages", Kind.BOOL),
            "reddit" to Setting("imageOptimizationPreset", Kind.CHOICE, NewsletterSync.IMAGE_PRESETS),
            "reddit" to Setting("galleryFirstImageOnly", Kind.BOOL),
            "reddit" to Setting("articleImages", Kind.CHOICE, NewsletterSync.ARTICLE_IMAGES),
        )) + section(R.string.newsletter_posts, s, listOf(
            "reddit" to Setting("sourceMode", Kind.CHOICE, NewsletterSync.SOURCE_MODES),
        )) + section(R.string.newsletter_book, s, listOf(
            "epub" to Setting("generateDatedCover", Kind.BOOL),
            "epub" to Setting("hierarchicalTOC", Kind.BOOL),
            "epub" to Setting("simplifiedTOC", Kind.BOOL),
        ))

    // --- The profile ---

    /** The subreddits are on their own list page (moved, set and removed there) */
    private fun subredditsSection(s: JSONObject, subs: List<NewsletterSync.Subreddit>): List<SettingItem> =
        listOf(SettingLabel(getString(R.string.newsletter_subreddits_count, subs.size)),
            SettingRow("subs", getString(R.string.nl_subreddits), getString(R.string.info_newsletter_subreddit_item),
                value = subs.size.toString(), control = Control.Opens) {
                Nav.open(this, R.id.newsletterSubredditsFragment, NewsletterSubredditsFragment.args(profile, null))
            })

    /** A group of settings under [title], each read from and written to [place]: "reddit", "defaults" or "epub" */
    private fun section(title: Int, s: JSONObject, settings: List<Pair<String, Setting>>): List<SettingItem> =
        listOf(SettingLabel(getString(title))) + settings.map { (place, setting) ->
            rowFor(setting, holder(s, place).opt(setting.key), allowDefault = false) { value ->
                val next = JSONObject((settings ?: s).toString())
                holder(next, place).apply { if (value == null) remove(setting.key) else put(setting.key, value) }
                changed(next)
            }
        }

    private fun holder(s: JSONObject, place: String): JSONObject {
        fun child(o: JSONObject, key: String) = o.optJSONObject(key) ?: JSONObject().also { o.put(key, it) }
        return when (place) {
            "epub" -> child(s, "epub")
            "reddit" -> child(s, "reddit")
            else -> child(child(s, "reddit"), "defaults")
        }
    }

    // --- One subreddit ---

    private fun subredditPage(s: JSONObject, subs: List<NewsletterSync.Subreddit>, index: Int): List<SettingItem> {
        val sub = subs[index]
        val defaults = holder(s, "defaults")
        return listOf(SettingLabel(getString(R.string.newsletter_own_settings))) + NewsletterSync.SUBREDDIT_SETTINGS.map { setting ->
            val own = sub.own.opt(setting.key)
            rowFor(setting, own, allowDefault = true, defaultValue = defaults.opt(setting.key)) { picked ->
                val ownNext = JSONObject(sub.own.toString()).apply { if (picked == null) remove(setting.key) else put(setting.key, picked) }
                changed(NewsletterSync.withSubreddits(s, subs.mapIndexed { i, x -> if (i == index) NewsletterSync.Subreddit(x.name, ownNext) else x }))
            }
        }
    }

    // --- Changing one setting ---

    /**
     * [setting]'s row, showing [current]: on/off as a switch, a few choices side by side, four or five
     * tapped through, and more, or a number or text, in a dialog. With [allowDefault] (a subreddit's
     * own settings) Default is one of the choices, and [defaultValue] is what that means. [onPicked]
     * gets the new value; null means the default.
     */
    private fun rowFor(setting: Setting, current: Any?, allowDefault: Boolean, defaultValue: Any? = null, onPicked: (Any?) -> Unit): SettingItem {
        if (Lists.on(requireContext())) inRow(setting, current, allowDefault, defaultValue, onPicked)?.let { return it }
        val key = setting.key
        val title = label(key)
        val about = getString(about(key)) + if (allowDefault) "\n\n" + getString(R.string.info_newsletter_own) else ""
        val default = getString(R.string.newsletter_default)
        return when (setting.kind) {
            Kind.BOOL -> if (!allowDefault) SettingRow(key, title, about, control = Control.Switch(current == true) { onPicked(it) })
                else SettingRow(key, title, about, control = Control.Segment(listOf(default, getString(R.string.on), getString(R.string.off)),
                    when (current) { true -> 1; false -> 2; else -> 0 }) { onPicked(if (it == 0) null else it == 1) })
            Kind.CHOICE -> {
                val options = (if (allowDefault) listOf(default) else emptyList()) +
                    setting.choices.map { NewsletterSync.choiceLabel(requireContext(), key, it) }
                val at = setting.choices.indexOf(current as? String)
                val selected = if (allowDefault) at + 1 else at
                fun pick(which: Int) = onPicked(setting.choices.getOrNull(if (allowDefault) which - 1 else which))
                when {
                    options.size <= 3 -> SettingRow(key, title, about, control = Control.Segment(options, selected) { pick(it) })
                    options.size <= 5 -> SettingRow(key, title, about, control = Control.Cycle(options, selected.coerceAtLeast(0)) { pick(it) })
                    else -> SettingRow(key, title, about, value = shownOrDefault(setting, current, allowDefault, defaultValue), faded = allowDefault && current == null) {
                        choose(title, options, selected) { pick(it) }
                    }
                }
            }
            Kind.INT, Kind.TEXT -> SettingRow(key, title, about, value = shownOrDefault(setting, current, allowDefault, defaultValue),
                faded = allowDefault && current == null) { edit(setting, current, allowDefault, onPicked) }
        }
    }

    private fun inRow(setting: Setting, current: Any?, allowDefault: Boolean, defaultValue: Any?, onPicked: (Any?) -> Unit): SettingItem? {
        val key = setting.key
        val about = getString(about(key))
        val value = shownOrDefault(setting, current, allowDefault, defaultValue)
        return when (setting.kind) {
            Kind.BOOL -> null
            Kind.CHOICE -> {
                val options = (if (allowDefault) listOf(value.takeIf { current == null } ?: getString(R.string.newsletter_default)) else emptyList()) +
                    setting.choices.map { NewsletterSync.choiceLabel(requireContext(), key, it) }
                val at = setting.choices.indexOf(current as? String).let { if (allowDefault) it + 1 else it }
                if (at < 0) null else SettingRow(key, label(key), about, control = Control.Cycle(options, at) { onPicked(setting.choices.getOrNull(if (allowDefault) it - 1 else it)) })
            }
            Kind.INT -> SettingRow(key, label(key), about, value = value, control = Control.Number((current as? Number)?.toDouble(), 0.0, 1000.0, 0,
                if (allowDefault) ({ onPicked(null) }) else null) { onPicked(it.toInt()) })
            Kind.TEXT -> if (allowDefault) null else textRow(TextRow(key, label(key), current?.toString().orEmpty(), about, icon = StatIcons.BOOK) { text ->
                if (text.isNotBlank()) typed(text.trim())
            })
        }
    }

    private fun typed(title: String) {
        val next = JSONObject((settings ?: return).toString())
        holder(next, "epub").put("title", title)
        changed(next, redraw = false)
    }

    /** The value, or for a subreddit going by the newsletter's: "Default (10)" */
    private fun shownOrDefault(setting: Setting, current: Any?, allowDefault: Boolean, defaultValue: Any?) =
        if (allowDefault && current == null) getString(R.string.newsletter_as_default, shown(setting, defaultValue)) else shown(setting, current)

    /** Asks for a number or text setting's new value and gives it to [onPicked]; null means the default */
    private fun edit(setting: Setting, current: Any?, allowDefault: Boolean, onPicked: (Any?) -> Unit) {
        val context = requireContext()
        when (setting.kind) {
            Kind.BOOL, Kind.CHOICE -> {}
            Kind.INT, Kind.TEXT -> {
                val number = setting.kind == Kind.INT
                val field = field(if (number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                    current?.toString().orEmpty())
                val dialog = Sheet(context)
                    .setMascot(Mascot.SETTINGS)
                    .setTitle(label(setting.key))
                    .setView(field)
                    .showKeyboard()
                    .setPositiveButton(R.string.save) { _, _ ->
                        val text = field.text.toString().trim()
                        if (number) text.toIntOrNull()?.takeIf { it in 0..1000 }?.let(onPicked) ?: context.showToast(R.string.newsletter_bad_number)
                        else if (text.isNotEmpty()) onPicked(text)
                    }
                    .setNegativeButton(R.string.cancel, null)
                if (allowDefault) dialog.setNeutralButton(R.string.newsletter_default) { _, _ -> onPicked(null) }
                dialog.show()
            }
        }
    }

    private fun choose(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        Sheet(requireContext())
            .setMascot(Mascot.SETTINGS)
            .setTitle(title)
            .setSingleChoiceItems(options.toTypedArray(), selected) { dialog, which ->
                dialog.dismiss()
                onPick(which)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun about(key: String): Int = when (key) {
        "postsPerSubreddit" -> R.string.info_nl_posts
        "sort" -> R.string.info_nl_sort
        "timeframe" -> R.string.info_nl_timeframe
        "randomizeSubredditOrder" -> R.string.info_nl_random
        "includeInternalLinks" -> R.string.info_nl_internal
        "includeVideoContent" -> R.string.info_nl_video
        "skipImageAndGalleryPosts" -> R.string.info_nl_skip_images
        "allowImagePostsIfCantFindOtherPosts" -> R.string.info_nl_images_if_short
        "skipUnfetchableArticles" -> R.string.info_nl_skip_unfetchable
        "sourceMode" -> R.string.info_nl_source
        "commentsPerPost" -> R.string.info_nl_comments
        "commentStyle" -> R.string.info_nl_comment_style
        "maxCommentDepth" -> R.string.info_nl_depth
        "minCommentLength" -> R.string.info_nl_min_length
        "skipAutoModerator" -> R.string.info_nl_automod
        "showNestedCommentGuideLines" -> R.string.info_nl_guides
        "downloadImages" -> R.string.info_nl_download_images
        "imageOptimizationPreset" -> R.string.info_nl_image_quality
        "galleryFirstImageOnly" -> R.string.info_nl_gallery_first
        "articleImages" -> R.string.info_nl_article_images
        "title" -> R.string.info_nl_title
        "generateDatedCover" -> R.string.info_nl_cover
        "hierarchicalTOC" -> R.string.info_nl_toc_grouped
        "simplifiedTOC" -> R.string.info_nl_toc_simple
        else -> R.string.info_newsletter_profile
    }

    private fun shown(setting: Setting, value: Any?): String = when {
        value == null || value == JSONObject.NULL -> getString(R.string.none)
        setting.kind == Kind.BOOL -> getString(if (value == true) R.string.on else R.string.off)
        setting.kind == Kind.CHOICE -> NewsletterSync.choiceLabel(requireContext(), setting.key, value.toString())
        else -> value.toString()
    }

    private fun label(key: String): String = getString(when (key) {
        "postsPerSubreddit" -> R.string.newsletter_set_posts
        "sort" -> R.string.newsletter_set_sort
        "timeframe" -> R.string.newsletter_set_timeframe
        "randomizeSubredditOrder" -> R.string.newsletter_set_random
        "includeInternalLinks" -> R.string.newsletter_set_internal
        "includeVideoContent" -> R.string.newsletter_set_video
        "skipImageAndGalleryPosts" -> R.string.newsletter_set_skip_images
        "allowImagePostsIfCantFindOtherPosts" -> R.string.newsletter_set_images_if_short
        "skipUnfetchableArticles" -> R.string.newsletter_set_skip_unfetchable
        "sourceMode" -> R.string.newsletter_set_source
        "commentsPerPost" -> R.string.newsletter_set_comments
        "commentStyle" -> R.string.newsletter_set_comment_style
        "maxCommentDepth" -> R.string.newsletter_set_depth
        "minCommentLength" -> R.string.newsletter_set_min_length
        "skipAutoModerator" -> R.string.newsletter_set_automod
        "showNestedCommentGuideLines" -> R.string.newsletter_set_guides
        "downloadImages" -> R.string.newsletter_set_download_images
        "imageOptimizationPreset" -> R.string.newsletter_set_image_quality
        "galleryFirstImageOnly" -> R.string.newsletter_set_gallery_first
        "articleImages" -> R.string.newsletter_set_article_images
        "title" -> R.string.newsletter_set_title
        "generateDatedCover" -> R.string.newsletter_set_cover
        "hierarchicalTOC" -> R.string.newsletter_set_toc_grouped
        "simplifiedTOC" -> R.string.newsletter_set_toc_simple
        else -> R.string.settings
    })

    // --- Pieces ---

    private fun field(type: Int, text: String) = EditText(requireContext()).apply {
        inputType = type
        setText(text)
        setSelection(this.text.length)
        isSingleLine = true
    }


}
