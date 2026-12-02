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
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.Formats
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Projects, opened from their row in the stats list: a list like the stats', a row per project with
 * its icon in its colour. Each opens its own page. Pulling down closes it.
 */
class ProjectsFragment : Fragment() {

    /** A project: its name, icon and colour, where it goes, and the line on the right of its row */
    private class Project(val name: Int, val icon: String, val color: Int, val open: Int, val value: (ProjectsFragment, NewsletterSync.Snapshot?) -> String?)

    private val projects = listOf(
        Project(R.string.newsletter, StatIcons.NEWSPAPER, NEWSLETTER_COLOR, R.id.action_projectsFragment_to_newsletterFragment) { page, snap ->
            page.newsletterText(snap)
        },
    )

    private val values = mutableListOf<TextView>()
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        values.clear()
        projects.forEach { project -> rows.addView(row(getString(project.name), project.icon, project.color) { findNavController().navigate(project.open) }) }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 48.dpToPx(), 0, 48.dpToPx())
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = getString(R.string.projects)
                setTextColor(ink)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.size_large))
                setPadding(0, 4.dpToPx(), 0, 4.dpToPx())
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(24.dpToPx(), 0, 24.dpToPx(), 16.dpToPx())
            })
            addView(rows)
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
        }
    }

    override fun onResume() {
        super.onResume()
        // What was last read straight away, then what's there now
        show(NewsletterSync.cached(requireContext()))
        val context = requireContext().applicationContext
        if (!NewsletterSync.paired(context)) return
        thread {
            val snap = runCatching { NewsletterSync.fetch(context) }.getOrNull() ?: return@thread
            handler.post { if (isResumed) show(snap) }
        }
    }

    private fun show(snap: NewsletterSync.Snapshot?) {
        projects.forEachIndexed { i, project ->
            val view = values.getOrNull(i) ?: return@forEachIndexed
            val text = project.value(this, snap)
            view.text = text
            view.isVisible = text != null
        }
    }

    /** "5/70" while it runs, else "Sent Mon", "Failed" or "Stopped" */
    private fun newsletterText(snap: NewsletterSync.Snapshot?): String? =
        when (val s = NewsletterSync.summary(snap?.status, snap?.issues.orEmpty())) {
            is NewsletterSync.Summary.Progress -> "${s.n}/${s.total}"
            is NewsletterSync.Summary.Percent -> "${s.percent}%"
            is NewsletterSync.Summary.Sent -> getString(R.string.projects_sent, sentWhen(s.at))
            NewsletterSync.Summary.Failed -> getString(R.string.projects_failed)
            NewsletterSync.Summary.Stopped -> getString(R.string.projects_stopped)
            null -> null
        }

    /** The time today, the weekday within the week, else the date */
    private fun sentWhen(at: LocalDateTime): String {
        val today = LocalDate.now()
        val date = at.toLocalDate()
        return when {
            date == today -> Formats.time(requireContext(), at.toLocalTime())
            date > today.minusDays(7) -> at.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))
            else -> at.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
        }
    }

    /** A row as in the stats list: the icon in its colour, the name, and its value on the right */
    private fun row(name: String, icon: String, color: Int, onTap: () -> Unit): View {
        val context = requireContext()
        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 13.dpToPx(), 24.dpToPx(), 13.dpToPx())
            setBackgroundResource(ripple)
            addView(View(context).apply { background = StatIcons.drawable(icon, color, 22.dpToPx()) },
                LinearLayout.LayoutParams(22.dpToPx(), 22.dpToPx()).apply { marginEnd = 18.dpToPx() })
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = name
                textSize = Style.TEXT_TITLE
                setTextColor(context.getColorFromAttr(R.attr.primaryColor))
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                textSize = Style.TEXT_BODY
                setTextColor(context.getColorFromAttr(R.attr.primaryColor))
                alpha = 0.55f
                isSingleLine = true
                setPadding(12.dpToPx(), 0, 0, 0)
                isVisible = false
            }.also { values.add(it) })
            setOnClickListener { onTap() }
        }
    }

    companion object {
        /** The newsletter's newspaper */
        val NEWSLETTER_COLOR = Style.Palette.CORAL
    }
}
