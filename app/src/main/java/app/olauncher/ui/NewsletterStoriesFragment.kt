package app.olauncher.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.NewsletterContents
import app.olauncher.helper.NewsletterIssues
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import kotlin.concurrent.thread

/**
 * An issue's stories, a list page per subreddit ([NewsletterStoryListFragment]), swiped left and right
 * through its subreddits in the issue's order. Opened on [SUB]; kept on the one swiped to, so [Nav]
 * knows which is showing.
 */
class NewsletterStoriesFragment : Fragment() {

    companion object {
        const val PROFILE = "profile"
        const val FILE = "file"
        /** The subreddit shown (its name as the issue has it) */
        const val SUB = "sub"

        /** Argument: the subreddits in the order the list shows them (dragged there), which the swipes follow */
        const val ORDER = "order"
        fun args(profile: String, file: String, sub: String, order: List<String> = emptyList()) =
            bundleOf(PROFILE to profile, FILE to file, SUB to sub, ORDER to ArrayList(order))
    }

    private val handler = Handler(Looper.getMainLooper())
    private var pager: ViewPager2? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        return FrameLayout(context).apply { setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor)) }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val args = requireArguments()
        val local = NewsletterIssues.cached(requireContext(), args.getString(FILE).orEmpty())
        thread {
            val subs = NewsletterContents.load(local).orEmpty().map { it.name }
            // In the list's order (as dragged), the issue's own for any it doesn't name
            val order = args.getStringArrayList(ORDER).orEmpty().map { it.lowercase() }
            val names = subs.sortedBy { name -> order.indexOf(name.lowercase()).let { if (it < 0) Int.MAX_VALUE else it } }
            handler.post { if (this.view != null) show(names) }
        }
    }

    private fun show(names: List<String>) {
        val root = view as? FrameLayout ?: return
        val context = requireContext()
        val args = requireArguments()
        val start = names.indexOfFirst { it.equals(args.getString(SUB), ignoreCase = true) }.coerceAtLeast(0)
        val pages = ViewPager2(context).apply {
            catchQuickSwipes()
            neighboursAfterFirstFrame()
            adapter = object : FragmentStateAdapter(this@NewsletterStoriesFragment) {
                override fun getItemCount() = names.size
                override fun createFragment(position: Int): Fragment = NewsletterStoryListFragment().apply {
                    arguments = NewsletterStoryListFragment.args(args.getString(PROFILE).orEmpty(), args.getString(FILE).orEmpty(), names[position])
                }
            }
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(start, false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    names.getOrNull(position)?.let { arguments?.putString(SUB, it) }
                }
            })
        }
        pager = pages
        root.addView(pages)
    }

    override fun onDestroyView() {
        pager = null
        super.onDestroyView()
    }
}

/**
 * One subreddit's stories in an issue, as a list page: each story's title with its score and comments
 * (when the issue says), the ones read faded. Tapping one opens the reader at it. Pulling up goes to
 * the issue's subreddit list.
 */
class NewsletterStoryListFragment : ListPageFragment() {

    companion object {
        fun args(profile: String, file: String, sub: String) = bundleOf(
            NewsletterStoriesFragment.PROFILE to profile, NewsletterStoriesFragment.FILE to file, NewsletterStoriesFragment.SUB to sub)
    }

    private val profile get() = requireArguments().getString(NewsletterStoriesFragment.PROFILE).orEmpty()
    private val file get() = requireArguments().getString(NewsletterStoriesFragment.FILE).orEmpty()
    private val sub get() = requireArguments().getString(NewsletterStoriesFragment.SUB).orEmpty()

    override val title: String get() = "r/$sub"
    override val titleIcon: String get() = NewsletterArt.icon(sub)
    override val titleIconColor: Int get() = NewsletterArt.color(sub)
    override val parentRoute: NavRoute get() = NewsletterSubredditsFragment.route(requireContext(), profile, file)
    override val settingsRoute: NavRoute
        get() = NavRoute(R.id.newsletterSettingsFragment, bundleOf(NewsletterSettingsFragment.PROFILE to profile), getString(R.string.settings))

    private val handler = Handler(Looper.getMainLooper())
    private var contents: List<NewsletterContents.Subreddit>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val local = NewsletterIssues.cached(requireContext(), file)
        thread {
            val read = NewsletterContents.load(local)
            handler.post {
                contents = read.orEmpty()
                if (view != null) rebuild()
            }
        }
    }

    override fun render() {
        val context = requireContext()
        val all = contents ?: return
        val index = all.indexOfFirst { it.name.equals(sub, ignoreCase = true) }
        val subreddit = all.getOrNull(index) ?: return
        // The stories' places in the book: every subreddit's before this one's come first
        val start = all.take(index).sumOf { it.stories.size }
        val read = NewsletterReaderFragment.readPages(context, file)
        val heading = NewsletterSubredditsFragment.issueTitle(context, profile, file)
        subreddit.stories.forEachIndexed { i, story ->
            rows.addView(storyRow(story, faded = start + i in read) {
                Nav.open(this, R.id.newsletterReaderFragment, bundleOf(
                    NewsletterReaderFragment.FILE to file,
                    NewsletterReaderFragment.TITLE to heading,
                    NewsletterReaderFragment.PAGE to story.path,
                    NewsletterReaderFragment.PROFILE to profile,
                    NewsletterReaderFragment.SUB to subreddit.name,
                ))
            })
        }
    }

    /** A story: its title over up to three lines, and its score and comments on the right */
    private fun storyRow(story: NewsletterContents.Story, faded: Boolean, onTap: () -> Unit): View {
        val context = requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
        val value = if (story.score != null && story.comments != null)
            getString(R.string.nl_story_value, NewsletterContents.short(story.score), NewsletterContents.short(story.comments)) else null
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 12.dpToPx(), 24.dpToPx(), 12.dpToPx())
            setBackgroundResource(ripple)
            alpha = if (faded) 0.5f else 1f
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = story.title
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(0f, 1.1f)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (value != null) addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = value
                textSize = Style.TEXT_SMALL
                setTextColor(ink)
                alpha = 0.55f
                isSingleLine = true
                setPadding(12.dpToPx(), 0, 0, 0)
            })
            setOnClickListener { onTap() }
        }
    }
}
