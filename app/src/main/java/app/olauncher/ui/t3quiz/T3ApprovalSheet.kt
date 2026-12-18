package app.olauncher.ui.t3quiz

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Sync
import app.olauncher.ui.Mascot
import app.olauncher.ui.Sheet
import app.olauncher.ui.Style
import app.olauncher.ui.t3ui.MarkdownView
import kotlin.concurrent.thread

/**
 * Asking leave to run something: the warning face, the project as the title, the update's name, the action in monospace,
 * then Allow, Deny and (when the server offers it) Always allow. The answer goes out as the sheet closes; one that
 * was answered somewhere else first says so.
 */
object T3ApprovalSheet {

    fun show(activity: Activity, item: T3Item) {
        val requestId = item.requestId ?: return
        val ink = activity.getColorFromAttr(R.attr.primaryColor)
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        if (item.threadTitle.isNotBlank()) column.addView(TextView(activity, null, 0, R.style.TextSmall).apply {
            text = item.threadTitle
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            alpha = 0.75f
            setPadding(0, 0, 0, 10.dpToPx())
        })
        val action = item.summary?.takeIf { it.isNotBlank() }
        val detail = item.detail?.takeIf { it.isNotBlank() && it != action }
        if (action != null) column.addView(TextView(activity, null, 0, R.style.TextSmall).apply {
            text = action
            typeface = Typeface.MONOSPACE
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            maxLines = 8
            ellipsize = TextUtils.TruncateAt.END
            setPadding(12.dpToPx(), 10.dpToPx(), 12.dpToPx(), 10.dpToPx())
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setColor(QuizStyle.faint(ink, 24))
                setStroke(1.dpToPx(), QuizStyle.faint(ink, 60))
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = if (detail == null) 14.dpToPx() else 8.dpToPx() })
        // The prose detail is Markdown; the command above stays literal
        if (detail != null) column.addView(MarkdownView(activity).apply {
            this.ink = ink
            accent = QuizStyle.AMBER
            textSizeSp = Style.TEXT_SMALL
            alpha = 0.75f
            setMarkdown(detail)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14.dpToPx() })
        var sheet: Sheet? = null
        fun answer(decision: String) {
            val app = activity.applicationContext
            val main = Handler(Looper.getMainLooper())
            thread(name = "t3-approve") {
                var offline = false
                val message = try {
                    T3Api.from(app)?.approve(item.threadId, requestId, decision, item.environmentId) ?: throw T3Failure(0, "Not signed in")
                    R.string.t3q_approval_sent
                } catch (e: T3Failure) {
                    if (e.unauthorized) T3Sync.signedOut(app)
                    offline = e.ownerOffline
                    if (e.answered) R.string.t3q_already else R.string.t3q_send_failed
                }
                if (message != R.string.t3q_send_failed) {
                    T3Sync.dropRequest(app, item.threadId, requestId)
                    T3Sync.refresh(app, force = true)
                }
                // The item's machine is offline: it stays in the Inbox, to answer once it's back
                val text = if (offline) item.machine.takeIf { it.isNotBlank() }?.let { app.getString(R.string.t3_machine_offline, it) }
                    ?: app.getString(R.string.t3_offline) else app.getString(message)
                main.post { app.showToast(text) }
            }
        }
        val tiles = mutableListOf(
            Tile(activity.getString(R.string.t3q_allow), selected = { true }) { answer("allow") },
            Tile(activity.getString(R.string.t3q_deny)) { answer("deny") },
        )
        if (item.canAlwaysAllow) tiles += Tile(activity.getString(R.string.t3q_always_allow), wide = true) { answer("always") }
        column.addView(TileGrid(activity, tiles) { sheet?.dismiss() })
        sheet = Sheet(activity)
            .setMascot(Mascot.WARNING)
            .setTitle(item.projectTitle.ifBlank { item.threadTitle })
            .setView(column)
            .show()
    }
}
