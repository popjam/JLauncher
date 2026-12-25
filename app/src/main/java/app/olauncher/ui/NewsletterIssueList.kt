package app.olauncher.ui

import android.content.Context
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.NewsletterIssues
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.showToast
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The Shelf's Show more: every Daily, Weekly or Custom issue as a list page ([DataLists] source
 * [SOURCE], keyed by the profile), the three swiped between. Tapping one opens its subreddits
 * (downloading it first if it's only on Drive); holding one offers Delete.
 */
internal object NewsletterIssueList {

    const val SOURCE = "newsletter.issues"

    fun source() = DataLists.Source(
        title = { context, key -> context.getString(R.string.nl_issues_title, NewsletterPageFragment.profileName(context, key)) },
        icon = { _, _ -> StatIcons.BOOK },
        iconColor = { _, _ -> NewsletterArt.COLOR },
        siblings = { _, _ -> NewsletterSync.SHELVES },
        parent = { f, key -> f.context?.let { ProjectFolders.route(it, "newsletter/issues/$key") } },
        settings = { f, _ -> Routes.itemSettings(f, SettingsFragment.PROJECTS, ProjectRegistry.NEWSLETTER) },
        deletes = { f, files -> confirmDelete(f.requireContext(), files.toList()) { (f as? DataListPageFragment)?.reload() } },
        load = { context, key -> rows(context, key) },
    )

    private fun rows(context: Context, profile: String): List<DataRow> {
        val days = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
        return NewsletterPageFragment.issues(context, profile).map { issue ->
            val date = runCatching { LocalDate.parse(issue.date.take(10)) }.getOrNull()
            val onPhone = NewsletterIssues.isDownloaded(context, issue.file)
            DataRow(
                key = issue.file,
                name = date?.format(days) ?: issue.date,
                icon = StatIcons.BOOK,
                // Grey until it's on the phone
                color = if (onPhone) NewsletterArt.COLOR else null,
                value = issue.date.substringAfter(' ', ""),
                onTap = { f -> open(f, issue) },
                actions = listOf(DataAction(context.getString(R.string.action_delete)) { f ->
                    confirmDelete(f.requireContext(), listOf(issue.file)) { (f as? DataListPageFragment)?.reload() }
                    false
                }),
            )
        }
    }

    /** Opens [issue]'s subreddits, downloading it first if it's only on Drive */
    fun open(from: Fragment, issue: NewsletterSync.Issue) {
        val context = from.requireContext()
        if (NewsletterIssues.isDownloaded(context, issue.file)) {
            Nav.open(from, R.id.newsletterSubredditsFragment, NewsletterSubredditsFragment.args(issue.profile, issue.file))
            return
        }
        if (!NewsletterIssues.hasFolder(context)) return context.showToast(R.string.newsletter_pick_folder)
        if (NewsletterIssues.downloads.containsKey(issue.file)) return
        context.showToast(R.string.newsletter_loading)
        NewsletterIssues.download(context, issue.file, issue.size) { ok ->
            if (!from.isResumed) return@download
            if (ok) Nav.open(from, R.id.newsletterSubredditsFragment, NewsletterSubredditsFragment.args(issue.profile, issue.file))
            else context.showToast(R.string.newsletter_not_on_drive)
        }
    }

    /** Asks, then deletes [files] from the phone and Drive (and asks the PC to), then [done] */
    fun confirmDelete(context: Context, files: List<String>, done: () -> Unit) {
        if (files.isEmpty()) return
        Sheet.confirmDelete(context, context.resources.getQuantityString(R.plurals.nl_delete_issues, files.size, files.size),
            context.getString(R.string.nl_delete_detail)) {
            val app = context.applicationContext
            files.forEach { NewsletterIssues.remove(app, it) }
            NewsletterPageFragment.setDeleted(app, NewsletterPageFragment.deleted(app) + files)
            done()
            thread {
                files.forEach { runCatching { NewsletterIssues.deleteFromDrive(app, it) } }
                // The PC deletes them too (whether or not the phone could), and lists the issues again
                if (NewsletterSync.paired(app)) runCatching { NewsletterSync.deleteIssues(app, files) }
            }
        }
    }
}
