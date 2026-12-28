package app.olauncher.helper

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.olauncher.R
import app.olauncher.ui.DataLists
import app.olauncher.ui.NewsletterIssueList
import java.io.File

/**
 * The newsletter's issues on the phone: copied from the Newsletter folder the PC fills on Google Drive
 * (inside the JLauncher folder picked for other devices' screen time) to the app's cache, where the
 * reader opens them. The last few are kept.
 */
object NewsletterIssues {

    private const val FOLDER = "Newsletter"
    private const val KEEP = 6
    private const val LISTING_WAIT_MS = 15_000L
    private const val FOLDER_WAIT_MS = 10_000L
    private const val ISSUE_WAIT_MS = 30_000L

    private val NAME = Regex("""^([a-z0-9-]+)_(\d{4}-\d{2}-\d{2})_(\d{2})-(\d{2})\.epub$""")

    /** An issue from its file's name ("daily_2026-11-23_21-40.epub"), or null for another file */
    fun fromName(file: String, size: Long = 0L): NewsletterSync.Issue? = NAME.find(file)?.groupValues?.let { (_, profile, date, h, m) ->
        NewsletterSync.Issue(file, profile, "$date $h:$m", size)
    }

    /** The issues on the phone */
    fun downloaded(context: Context): List<NewsletterSync.Issue> =
        dir(context).listFiles { f -> f.name.endsWith(".epub") }?.mapNotNull { fromName(it.name, it.length()) }.orEmpty()

    fun isDownloaded(context: Context, file: String) = cached(context, file).exists()

    /** Takes the issue off the phone; it stays on Drive */
    fun remove(context: Context, file: String) {
        cached(context, file).delete()
        File(dir(context), NewsletterContents.sidecarName(file)).delete()
    }

    /**
     * Deletes the issue [file] (and its contents JSON) from the Drive folder, if the folder was picked
     * with leave to change it; false if it couldn't (the PC deletes it too when asked). Off the main thread.
     */
    fun deleteFromDrive(context: Context, file: String): Boolean {
        val tree = DeviceTime.folder(context).takeIf { it.isNotEmpty() }?.let(Uri::parse) ?: return false
        val folder = child(context, tree, DocumentsContract.getTreeDocumentId(tree), FOLDER) ?: return false
        child(context, tree, folder.id, NewsletterContents.sidecarName(file))?.let { found ->
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, found.id)) }
        }
        val doc = child(context, tree, folder.id, file) ?: return true
        return runCatching { DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, doc.id)) }.getOrDefault(false)
    }

    /**
     * Downloads under way, by file, with how far each has got (0 to 1, or -1 before there's a size):
     * kept here rather than on a page, so leaving the page and coming back still shows them
     */
    val downloads = java.util.concurrent.ConcurrentHashMap<String, Float>()

    fun download(context: Context, file: String, expected: Long, done: (Fetch) -> Unit) {
        val app = context.applicationContext
        if (downloads.putIfAbsent(file, -1f) != null) return
        redrawLists()
        kotlin.concurrent.thread {
            val result = fetch(app, file) { got, size ->
                val total = if (size > 0) size else expected
                if (total > 0 && got > 0) downloads[file] = (got.toFloat() / total).coerceIn(0f, 1f)
            }
            downloads.remove(file)
            redrawLists()
            android.os.Handler(android.os.Looper.getMainLooper()).post { done(result) }
        }
    }

    private fun redrawLists() = listOf(NewsletterIssueList.SOURCE, DataLists.FOLDER).forEach { DataLists.changed(it) }

    fun hasFolder(context: Context) = DriveFolder.readable(context)

    fun cached(context: Context, file: String) = File(dir(context), file)

    private fun dir(context: Context) = File(context.cacheDir, "newsletter").apply { mkdirs() }

    enum class Fetch(val text: Int) {
        OK(0),
        WRONG_FOLDER(R.string.newsletter_wrong_folder),
        MISSING(R.string.newsletter_not_on_drive),
        FAILED(R.string.newsletter_not_loaded),
    }

    fun fetch(context: Context, file: String, progress: (Long, Long) -> Unit): Fetch {
        val tree = DeviceTime.folder(context).takeIf { it.isNotEmpty() }?.let(Uri::parse) ?: return Fetch.WRONG_FOLDER
        val resolver = context.contentResolver
        val online = !Reach.phoneOff(context)
        val top = DriveListing.find(context, tree, DocumentsContract.getTreeDocumentId(tree), FOLDER, FOLDER_WAIT_MS, askAgain = online)
        val folder = top.found ?: return if (top.sure && online) Fetch.WRONG_FOLDER else Fetch.FAILED
        val inside = DriveListing.find(context, tree, folder.id, file, ISSUE_WAIT_MS, askAgain = online)
        val doc = inside.found ?: return if (inside.sure && online) Fetch.MISSING else Fetch.FAILED
        val size = doc.size
        val target = cached(context, file)
        val part = File(target.path + ".part")
        val copied = runCatching {
            resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, doc.id))?.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        progress(done, size)
                    }
                }
                true
            } ?: false
        }.getOrDefault(false)
        if (!copied || !part.renameTo(target)) {
            part.delete()
            return Fetch.FAILED
        }
        child(context, tree, folder.id, NewsletterContents.sidecarName(file))?.let { found ->
            val json = File(dir(context), NewsletterContents.sidecarName(file))
            runCatching {
                resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, found.id))?.use { input -> json.outputStream().use { input.copyTo(it) } }
            }.onFailure { json.delete() }
        }
        trim(context, keep = file)
        return Fetch.OK
    }

    private fun child(context: Context, tree: Uri, parentId: String, name: String) =
        DriveListing.find(context, tree, parentId, name, LISTING_WAIT_MS, askAgain = false).found

    /** Removes all but the last few issues, never [keep] */
    private fun trim(context: Context, keep: String) {
        dir(context).listFiles { f -> f.name.endsWith(".epub") }?.sortedByDescending { it.lastModified() }
            ?.filter { it.name != keep }?.drop(KEEP - 1)?.forEach { remove(context, it.name) }
    }
}
