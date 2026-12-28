package app.olauncher.ui.t3ui

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.AssistantJob
import app.olauncher.t3.AssistantJobState
import app.olauncher.t3.CardArt
import app.olauncher.t3.CardDrawing
import app.olauncher.t3.T3ChatCards
import app.olauncher.ui.Style

internal object JobCardView {

    private const val GREY = 0xFF3D3D3D.toInt()
    private const val DIM_AMBER = 0xFF7A4F0A.toInt()
    private const val DARK_RED = 0xFF6E2222.toInt()
    private const val ON_STRIP = 0xFFFFFFFF.toInt()
    private const val CHARACTER_DP = 48
    private const val OBJECT_DP = 40
    private const val HAMMER_DP = 24

    fun build(context: Context, job: AssistantJob, fill: Int, ink: Int, accent: Int, character: CardDrawing, tap: (() -> Unit)?): View {
        val art = CardArt.get(context)
        val state = job.state
        val percent = job.percent
        val icon = when (state) {
            AssistantJobState.STARTED, AssistantJobState.WORKING -> "hammer"
            AssistantJobState.WAITING -> "clock"
            AssistantJobState.DONE -> "done"
            AssistantJobState.FAILED -> "failed"
            AssistantJobState.STOPPED -> "stopped"
        }
        val word = context.getString(when (state) {
            AssistantJobState.STARTED -> R.string.t3j_started
            AssistantJobState.WORKING -> R.string.t3j_working
            AssistantJobState.WAITING -> R.string.t3j_waiting
            AssistantJobState.DONE -> R.string.t3j_done
            AssistantJobState.FAILED -> R.string.t3j_failed
            AssistantJobState.STOPPED -> R.string.t3j_stopped
        })
        val strip = CardStrip.strip(context, art, icon, word, ON_STRIP,
            fill = when (state) {
                AssistantJobState.DONE -> DIM_AMBER
                AssistantJobState.FAILED -> DARK_RED
                else -> GREY
            },
            done = if (state == AssistantJobState.WORKING || state == AssistantJobState.WAITING) percent ?: 0 else 0,
            doneFill = DIM_AMBER)
        if (percent != null && (state == AssistantJobState.WORKING || state == AssistantJobState.WAITING))
            strip.count.text = context.getString(R.string.t3j_percent, percent)
        val box = CardStrip.box(context, fill)
        box.addView(strip.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, CardStrip.HIGH_DP.dpToPx()))
        val body = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12.dpToPx(), 8.dpToPx(), 12.dpToPx(), 8.dpToPx())
        }
        val hammering = state == AssistantJobState.STARTED || state == AssistantJobState.WORKING
        val side = CardPixels.size(character, CHARACTER_DP)
        val who = FrameLayout(context)
        who.addView(CardPixels.image(context, character), FrameLayout.LayoutParams(side, side, Gravity.START or Gravity.CENTER_VERTICAL))
        if (hammering) {
            val hammer = CardPixels.size(art.hammer, HAMMER_DP)
            who.addView(CardPixels.image(context, art.hammer), FrameLayout.LayoutParams(hammer, hammer, Gravity.END or Gravity.BOTTOM))
        }
        body.addView(who, LinearLayout.LayoutParams(side + if (hammering) 12.dpToPx() else 0, side))
        val thing = T3ChatCards.jobObject(art, job)
        val size = CardPixels.size(thing, OBJECT_DP)
        body.addView(CardPixels.image(context, thing), LinearLayout.LayoutParams(size, size).apply { marginStart = 6.dpToPx() })
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(CardStrip.words(context, job.title, Style.TEXT_BODY, accent, bold = true).apply {
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        })
        job.note?.takeIf { it.isNotBlank() }?.let {
            texts.addView(CardStrip.words(context, it, Style.TEXT_SMALL, androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 170)).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        body.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 12.dpToPx() })
        box.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.contentDescription = listOfNotNull(word, strip.count.text.toString().takeIf { it.isNotEmpty() }, job.title, job.note).joinToString(", ")
        if (tap != null) {
            box.isFocusable = true
            box.setOnClickListener { tap() }
        }
        return box
    }
}
