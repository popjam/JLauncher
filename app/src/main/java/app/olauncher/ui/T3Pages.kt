package app.olauncher.ui

import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3Pairing
import app.olauncher.t3.T3Sync
import kotlin.concurrent.thread

// T3's own pages: the summary of a finished or stopped update (opened from the Inbox or a notification), and signing in.

/**
 * What a stopped or finished update ended with: one card with the agent's last message and its Needs you list (a stopped one
 * starts with why). Opening it marks the turn read, so it leaves the Inbox, here and on every phone. Everything it shows is in
 * its arguments, so it's still there after it's left the Inbox.
 */
class T3SummaryPageFragment : ProjectCardPageFragment() {

    companion object {
        private const val KIND = "t3Kind"
        private const val THREAD = "t3Thread"
        private const val TURN = "t3Turn"
        private const val TITLE = "t3Title"
        private const val MESSAGE = "t3Message"
        private const val NEEDS = "t3Needs"
        private const val REASON = "t3Reason"
        private const val ENV = "t3Env"
        private const val KEY = "t3Key"

        internal fun route(item: T3Item) = NavRoute(R.id.t3SummaryFragment, bundleOf(
            KIND to item.kind.wire, THREAD to item.threadId, TURN to item.turnId, TITLE to item.title,
            MESSAGE to item.message, NEEDS to item.needsYou, REASON to item.reason, ENV to item.environmentId, KEY to item.key), item.title)
    }

    override val projectId = ProjectRegistry.T3
    override val folderPath = "t3/inbox"
    override val title get() = requireArguments().getString(TITLE).orEmpty()
    override val icon get() = if (requireArguments().getString(KIND) == T3Kind.STOPPED.wire) StatIcons.CROSS else StatIcons.CHECK
    override val arrangeName = "page.t3.summary"
    override val scrollKey: String? get() = requireArguments().getString(THREAD) + "/" + requireArguments().getString(TURN)

    private var markedRead = false

    override fun ownCards() {
        val args = requireArguments()
        val stopped = args.getString(KIND) == T3Kind.STOPPED.wire
        val card = Card(getString(if (stopped) R.string.t3_stopped_card else R.string.t3_summary))
        val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        card.addBody(body)
        fun paragraph(text: String, alpha: Int = 255, top: Int = 0) = body.addView(card.textView(Style.TEXT_BODY, alpha).apply {
            this.text = text
            updatePadding(top = top.dpToPx())
            setLineSpacing(2.dpToPx().toFloat(), 1f)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // The agent's text is Markdown: drawn formatted, selectable
        fun markdown(text: String, top: Int) = body.addView(app.olauncher.ui.t3ui.MarkdownView(requireContext()).apply {
            ink = requireContext().getColorFromAttr(R.attr.primaryColor)
            accent = ProjectRegistry.T3_AMBER
            selectable = true
            setMarkdown(text)
            updatePadding(top = top.dpToPx())
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (stopped) args.getString(REASON)?.let { paragraph(it) }
        args.getString(MESSAGE)?.let { markdown(it, top = if (body.childCount > 0) 10 else 0) }
        args.getString(NEEDS)?.let { needs ->
            paragraph(getString(R.string.t3_needs_you), alpha = 150, top = 14)
            markdown(needs, top = 2)
        }
        if (body.childCount == 0) card.showNote(getString(R.string.t3_no_message))
    }

    // Opened = read: it leaves the Inbox here and on every phone
    override fun onResume() {
        super.onResume()
        if (markedRead) return
        markedRead = true
        val app = requireContext().applicationContext
        val threadId = requireArguments().getString(THREAD) ?: return
        val turnId = requireArguments().getString(TURN)
        val env = requireArguments().getString(ENV)
        val key = requireArguments().getString(KEY)
        thread(name = "t3-read") { T3Sync.markRead(app, threadId, turnId, env, key) }
    }
}

/** Sign in from a page: the pairing link scanned from T3 Mod's QR, or pasted; [done] runs on the main thread once signed in */
internal fun Fragment.t3SignIn(done: () -> Unit) {
    val context = requireContext()
    val field = EditText(context).apply {
        hint = getString(R.string.t3_paste_hint)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
    }
    Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.t3_sign_in).setView(field)
        .setNegativeButton(R.string.cancel, null)
        .setNeutralButton(R.string.t3_scan) { _, _ -> t3Scan(done) }
        .setPositiveButton(R.string.t3_sign_in) { _, _ -> t3Pair(context.applicationContext, field.text.toString(), done) }
        .show()
}

/** Scans the pairing QR with Google's code scanner (no camera permission asked) and signs in with it */
private fun Fragment.t3Scan(done: () -> Unit) {
    val activity = activity ?: return
    val app = activity.applicationContext
    val options = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE).build()
    runCatching {
        com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(activity, options).startScan()
            .addOnSuccessListener { code -> code.rawValue?.let { t3Pair(app, it, done) } }
            .addOnFailureListener { e ->
                // Closing the scanner is a failure too: only a scanner that can't start is worth saying
                if ((e as? com.google.mlkit.common.MlKitException)?.errorCode != com.google.mlkit.common.MlKitException.CODE_SCANNER_CANCELLED)
                    app.showToast(app.getString(R.string.t3_cant_scan))
            }
    }.onFailure { app.showToast(app.getString(R.string.t3_cant_scan)) }
}

/**
 * Signs in with [text] (a pairing link) off the main thread; says if it failed, and asks for the notification permission once in.
 * Takes the app context: after the scanner closes this fragment may no longer be attached.
 */
internal fun Fragment.t3Pair(app: Context, text: String, done: () -> Unit) {
    val main = Handler(Looper.getMainLooper())
    thread(name = "t3-pair") {
        val result = T3Pairing.pair(app, text)
        main.post {
            when (result) {
                T3Pairing.Result.Ok -> {
                    app.showToast(app.getString(R.string.t3_signed_in))
                    askForNotifications()
                    if (isAdded) done()
                }
                T3Pairing.Result.BadLink -> app.showToast(app.getString(R.string.t3_wrong_link))
                is T3Pairing.Result.Failed -> app.showToast(result.message.ifBlank { app.getString(R.string.t3_pairing_failed) })
            }
        }
    }
}

/** Android 13 and up: notifications need asking for */
private fun Fragment.askForNotifications() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !isAdded) return
    if (requireContext().checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
    @Suppress("DEPRECATION")
    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 42)
}
