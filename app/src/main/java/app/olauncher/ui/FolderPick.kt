package app.olauncher.ui

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.DriveFolder
import app.olauncher.helper.FilePicking
import app.olauncher.helper.NewsletterIssues
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.showToast

internal interface FolderPicked {
    fun folderPicked()
}

internal class FolderPick : Fragment() {

    private val issue get() = arguments?.getString(FILE)?.let { NewsletterIssues.fromName(it, requireArguments().getLong(SIZE)) }

    private var asked = false
    private var picked = false

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult leave()
        val app = requireContext().applicationContext
        DriveFolder.picked(app, uri)
        val page = parentFragment
        Thread {
            DriveFolder.refresh(app, uri)
            page?.view?.post { tell(page) }
        }.start()
        if (issue == null) {
            tell(page)
            leave()
        } else picked = true
    }

    private val look = Runnable { fetch() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asked = savedInstanceState?.getBoolean(ASKED) == true
        picked = savedInstanceState?.getBoolean(PICKED) == true
    }

    override fun onStart() {
        super.onStart()
        if (asked) return
        asked = true
        FilePicking.active = true
        Toast.makeText(requireContext().applicationContext, R.string.newsletter_pick_folder, Toast.LENGTH_LONG).show()
        runCatching { pick.launch(null) }.onFailure {
            FilePicking.active = false
            requireContext().showToast(R.string.folder_no_picker)
            leave()
        }
    }

    override fun onResume() {
        super.onResume()
        if (picked) fetch()
    }

    override fun onDestroy() {
        parentFragment?.view?.removeCallbacks(look)
        super.onDestroy()
    }

    private fun fetch() {
        val issue = issue ?: return leave()
        val page = parentFragment ?: return
        if (!isResumed) return
        val context = requireContext()
        when {
            NewsletterIssues.isDownloaded(context, issue.file) -> done(page, issue, NewsletterIssues.Fetch.OK)
            NewsletterIssues.downloads.containsKey(issue.file) -> page.view?.postDelayed(look, LOOK_MS)
            else -> {
                context.showToast(R.string.newsletter_loading)
                NewsletterIssues.download(context, issue.file, issue.size) { if (isResumed) done(page, issue, it) }
            }
        }
    }

    private fun done(page: Fragment, issue: NewsletterSync.Issue, result: NewsletterIssues.Fetch) {
        if (!picked) return
        picked = false
        leave()
        tell(page)
        NewsletterIssueList.fetched(page, issue, result)
    }

    private fun tell(page: Fragment?) {
        if (page?.view == null) return
        if (page is FolderPicked) page.folderPicked() else (page as? ListPageFragment)?.reload()
    }

    private fun leave() {
        if (isAdded) parentFragmentManager.beginTransaction().remove(this).commitAllowingStateLoss()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(ASKED, asked)
        outState.putBoolean(PICKED, picked)
    }

    companion object {
        private const val ASKED = "asked"
        private const val PICKED = "picked"
        private const val FILE = "file"
        private const val SIZE = "size"
        private const val LOOK_MS = 300L

        fun open(page: Fragment) = open(page, null)

        fun open(page: Fragment, issue: NewsletterSync.Issue?) {
            val context = page.context ?: return
            DriveFolder.pickerBlock(context)?.let { block ->
                Sheet(context).setMascot(Mascot.RESTRICTIVE).setTitle(R.string.folder_locked)
                    .setMessage(block.until?.let { context.getString(R.string.lockdown_until, LockdownGate.time(context, it)) })
                    .setPositiveButton(R.string.close, null).show()
                return
            }
            val fragment = FolderPick()
            if (issue != null) fragment.arguments = bundleOf(FILE to issue.file, SIZE to issue.size)
            page.childFragmentManager.beginTransaction().add(fragment, null).commit()
        }
    }
}
