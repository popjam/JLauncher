package app.olauncher.ui

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import app.olauncher.R
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.NewsletterIssues
import app.olauncher.helper.NewsletterSync

/**
 * The Newsletter's own settings page, Settings › Projects › Newsletter (holding the Newsletter page's
 * header opens it; holding its header goes back): Daily's, Weekly's and the shared settings (each a
 * page of its own, [NewsletterSettingsFragment]), how the reader shows an issue, and the Google Drive
 * folder the issues are read from. Made with the [SettingsFragment] it's on (it registers the folder
 * picker, so it's made when the fragment is).
 */
internal class NewsletterSettingsPage(private val page: SettingsFragment) {

    private val pickFolder = page.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        val context = page.requireContext().applicationContext
        // Write too, so issues deleted on the phone go from Drive as well
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            .onFailure { runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        DeviceTime.setFolder(context, uri)
        if (page.isAdded) page.render()
    }

    fun rows(): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        val known = NewsletterSync.cached(context)?.profiles.orEmpty()
        fun profileRow(profile: String, title: String, about: Int) = SettingRow(
            "nl.$profile", title, context.getString(about), control = Control.Opens, faded = profile !in known,
        ) { Nav.open(page, R.id.newsletterSettingsFragment, bundleOf(NewsletterSettingsFragment.PROFILE to profile)) }
        val paged = NewsletterReaderFragment.paged(context)
        return SettingsBaseFragment.Rows(
            profileRow(NewsletterSync.DAILY, context.getString(R.string.nl_profile_settings, context.getString(R.string.newsletter_daily)),
                R.string.info_nl_profile_settings),
            profileRow(NewsletterSync.WEEKLY, context.getString(R.string.nl_profile_settings, context.getString(R.string.newsletter_weekly)),
                R.string.info_nl_profile_settings),
            profileRow(NewsletterSync.SHARED, context.getString(R.string.nl_shared_settings), R.string.info_nl_shared_settings),
            SettingRow("nl.reader", context.getString(R.string.newsletter_reader_mode), context.getString(R.string.info_newsletter_reader),
                control = Control.Segment(listOf(context.getString(R.string.newsletter_pages), context.getString(R.string.newsletter_scrolling)),
                    if (paged) 0 else 1) { picked ->
                    NewsletterReaderFragment.setPaged(context, picked == 0)
                    page.render()
                }),
            SettingRow("nl.folder", context.getString(R.string.newsletter_drive_folder), context.getString(R.string.info_newsletter_drive_folder),
                value = context.getString(if (NewsletterIssues.hasFolder(context)) R.string.newsletter_folder_set else R.string.newsletter_folder_none),
            ) { pickFolder.launch(null) },
        )
    }
}
