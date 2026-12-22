package app.olauncher.ui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.Changelog
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.MeowfiaData
import app.olauncher.helper.OwnUse
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.Transcript
import app.olauncher.helper.VibeProjects
import app.olauncher.helper.WebCache
import app.olauncher.helper.dpToPx
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

// Pieces the project card pages share

/**
 * A card that's only a title, opening [onTap] when tapped (a link to a site, another page), with ›
 * or ↗ after it.
 */
internal fun CardPageFragment.linkCard(title: String, external: Boolean, onTap: () -> Unit): CardPageFragment.Card {
    val card = Card(title)
    card.titleLook(TitleStyle.PLAIN)
    card.scene.isVisible = false
    (card.root.getChildAt(0).layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin = 0
    card.root.updatePadding(bottom = 16.dpToPx())
    card.headerEnd.addView(card.textView(Style.TEXT_BODY, 170).apply { text = if (external) "↗" else "›" })
    // Only a link: tapping anywhere opens it (its title isn't a handle to move it by)
    card.titleView.setOnTouchListener(null)
    card.titleView.isClickable = false
    card.root.setOnClickListener { onTap() }
    return card
}

/** Opens [url] in the browser */
internal fun CardPageFragment.openUrl(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

internal class PercentBar(context: Context, private val color: Int, private val track: Int, private val percent: Int, private val before: Int? = null) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        paint.color = track
        box.set(0f, 0f, width.toFloat(), h)
        canvas.drawRoundRect(box, h / 2, h / 2, paint)
        if (before != null && before > percent) hatch(canvas, width * percent.coerceIn(0, 100) / 100f, width * before.coerceIn(0, 100) / 100f, h)
        if (percent <= 0) return
        paint.color = color
        box.set(0f, 0f, maxOf(h, width * percent.coerceIn(0, 100) / 100f), h)
        canvas.drawRoundRect(box, h / 2, h / 2, paint)
    }

    private fun hatch(canvas: Canvas, from: Float, to: Float, h: Float) {
        canvas.save()
        canvas.clipRect((from - h / 2).coerceAtLeast(0f), 0f, to, h)
        paint.color = color
        paint.strokeWidth = h * 0.6f
        var x = from - 2 * h
        while (x < to + h) {
            canvas.drawLine(x, h, x + h, 0f, paint)
            x += h * 1.4f
        }
        canvas.restore()
    }
}
