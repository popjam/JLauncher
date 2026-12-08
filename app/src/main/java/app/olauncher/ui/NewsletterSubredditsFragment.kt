package app.olauncher.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.os.bundleOf
import app.olauncher.R
import app.olauncher.helper.NewsletterContents
import app.olauncher.helper.NewsletterIssues
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

/**
 * A newsletter's subreddits as a list page, each with its own pixel icon and colour.
 *
 * Opened with an issue ([FILE]): the issue's subreddits in its order with how many stories each has;
 * tapping one opens its stories ([NewsletterStoriesFragment]). Opened for a profile alone (the
 * Subreddits bubble): the profile's subreddits; tapping one opens its settings.
 *
 * Either way it edits the profile's future issues ([PROFILE]): dragging a row moves the subreddit
 * for every run to come, holding one opens its settings ([NewsletterSubredditSheet]), and Add
 * subreddit at the bottom adds one. Pulling up goes to the Newsletter page.
 */
class NewsletterSubredditsFragment : ListPageFragment() {

    companion object {
        const val PROFILE = "profile"
        const val FILE = "file"

        fun args(profile: String, file: String?) = bundleOf(PROFILE to profile, FILE to file)

        /** "Daily · Sat 5 Dec" for an issue */
        fun issueTitle(context: android.content.Context, profile: String, file: String): String {
            val date = NewsletterIssues.fromName(file)?.date?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val day = date?.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())) ?: file
            return "${NewsletterSubredditSheet.profileName(context, profile)} · $day"
        }

        /** The issue [file]'s list, as the page above its stories */
        fun route(context: android.content.Context, profile: String, file: String) =
            NavRoute(R.id.newsletterSubredditsFragment, args(profile, file), issueTitle(context, profile, file))
    }

    private val profile get() = requireArguments().getString(PROFILE) ?: NewsletterSync.DAILY
    private val file get() = requireArguments().getString(FILE)

    override val title: String get() = file?.let { issueTitle(requireContext(), profile, it) } ?: getString(R.string.nl_subreddits)
    override val titleIcon = NewsletterArt.ICON
    override val titleIconColor: Int = NewsletterArt.COLOR
    override val parentRoute: NavRoute
        get() = ProjectFolders.route(requireContext(), if (file != null) "newsletter/issues/$profile" else "newsletter/subreddits/$profile")
    override val settingsRoute: NavRoute
        get() = NavRoute(R.id.newsletterSettingsFragment, bundleOf(NewsletterSettingsFragment.PROFILE to profile),
            getString(R.string.nl_profile_settings, NewsletterSubredditSheet.profileName(requireContext(), profile)))

    private val handler = Handler(Looper.getMainLooper())

    /** The issue's contents, once read */
    private var contents: List<NewsletterContents.Subreddit>? = null
    private var unreadable = false

    /** The issue's subreddits in the order they were last dragged to here (the issue's own order until then) */
    private var shownOrder: List<String>? = null

    private val subs = holdList<String>(onReorder = { keys -> moved(keys) })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadContents()
    }

    private fun loadContents() {
        val name = file ?: return
        val local = NewsletterIssues.cached(requireContext(), name)
        thread {
            val read = NewsletterContents.load(local)
            handler.post {
                contents = read
                unreadable = read == null
                if (view != null) rebuild()
            }
        }
    }

    override fun render() {
        val context = requireContext()
        // Pinned at the top, outside the dragged rows
        rows.addView(row(getString(R.string.action_add_subreddit), ADD_ICON, NewsletterArt.COLOR, null, faded = true) {
            NewsletterSubredditSheet.add(this, profile) { if (view != null) rebuild() }
        })
        val list = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.VERTICAL }
        rows.addView(list)
        subs.attach(list, scroll)
        if (file != null) renderIssue(list) else renderProfile(list)
        if (file == null && NewsletterSync.settingsOf(context, profile) == null) rows.addView(note(getString(R.string.nl_no_settings)))
    }

    /** The issue's subreddits: stories in each (read ones counted off), tapped for its stories */
    private fun renderIssue(rows: android.widget.LinearLayout) {
        val context = requireContext()
        val issue = file ?: return
        val list = contents
        if (list == null) {
            rows.addView(note(getString(if (unreadable) R.string.newsletter_cant_open else R.string.newsletter_loading)))
            return
        }
        val read = NewsletterReaderFragment.readPages(context, issue)
        val last = NewsletterReaderFragment.lastPage(context, issue)
        // Where each subreddit's stories start in the book
        val starts = list.runningFold(0) { at, s -> at + s.stories.size }
        val byName = list.withIndex().associateBy { it.value.name.lowercase() }
        val order = shownOrder?.filter { it.lowercase() in byName } ?: list.map { it.name }
        // The profile's spelling of each name (the book has them in lower case)
        val spelled = NewsletterSync.settingsOf(context, profile)?.let { NewsletterSync.subreddits(it) }.orEmpty()
            .associate { it.name.lowercase() to it.name }
        order.forEach { key ->
            val (i, sub) = byName[key.lowercase()] ?: return@forEach
            val start = starts[i]
            val count = sub.stories.size
            val readHere = (start until start + count).count { it in read }
            val reading = last != null && last in start until start + count
            val value = if (reading) "${last!! - start + 1} / $count" else count.toString()
            val name = spelled[sub.name.lowercase()] ?: sub.name
            val view = row(name, NewsletterArt.icon(name), NewsletterArt.color(name), value, faded = readHere == count && !reading)
            rows.addView(view)
            subs.item(view, sub.name, label = name, onHold = { NewsletterSubredditSheet.show(this, profile, name) { if (this.view != null) rebuild() } }, onTap = {
                Nav.open(this, R.id.newsletterStoriesFragment, NewsletterStoriesFragment.args(profile, issue, sub.name, shownOrder ?: order))
            })
        }
    }

    /** The profile's subreddits, tapped or held for their settings */
    private fun renderProfile(rows: android.widget.LinearLayout) {
        val settings = NewsletterSync.settingsOf(requireContext(), profile) ?: return
        NewsletterSync.subreddits(settings).forEach { sub ->
            val view = row(sub.name, NewsletterArt.icon(sub.name), NewsletterArt.color(sub.name), ownSummary(sub.own))
            rows.addView(view)
            val open = { NewsletterSubredditSheet.show(this, profile, sub.name) { if (this.view != null) rebuild() } }
            subs.item(view, sub.name, label = sub.name, onHold = open, onTap = open)
        }
    }

    /** What a subreddit sets its own way, shortly: "top · day · 10" */
    private fun ownSummary(own: org.json.JSONObject): String? = listOfNotNull(
        own.optString("sort").ifEmpty { null }, own.optString("timeframe").ifEmpty { null },
        if (own.has("postsPerSubreddit")) own.optInt("postsPerSubreddit").toString() else null,
    ).joinToString(" · ").ifEmpty { null }

    /** The rows were dragged into [keys]: the profile's future issues take that order */
    private fun moved(keys: List<String>) {
        val context = context ?: return
        if (file != null) shownOrder = keys
        val settings = NewsletterSync.settingsOf(context, profile) ?: return
        val list = NewsletterSync.subreddits(settings)
        val next = NewsletterContents.reorder(list, keys) { it.name }
        if (next.map { it.name } == list.map { it.name }) return
        NewsletterSync.change(context, profile, NewsletterSync.withSubreddits(settings, next)) {
            context.showToast(R.string.newsletter_cant_reach)
        }
    }

    private fun note(text: String) = android.widget.TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_BODY
        alpha = 0.6f
        setTextColor(context.getColorFromAttr(R.attr.primaryColor))
        setPadding(24.dpToPx(), 12.dpToPx(), 24.dpToPx(), 12.dpToPx())
    }
}
