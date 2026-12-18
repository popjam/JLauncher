package app.olauncher.ui.t3ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ClickableSpan
import android.text.style.TypefaceSpan
import android.view.View
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextClassifier
import android.view.textclassifier.TextLinks
import android.widget.TextView
import app.olauncher.R
import app.olauncher.t3.T3Detect
import app.olauncher.t3.T3Media
import java.time.ZonedDateTime
import java.util.concurrent.Executors

/**
 * Phone numbers, addresses and dates in a reply's prose get the link underline (no icons): tap = the dialler with the number
 * (never a call), Maps at the address (`geo:0,0?q=`), or a new calendar event at that time. Found off the main thread by the
 * phone's TextClassifier (Android 9 and up) and [T3Detect]'s patterns, never inside code, links or path-like tokens.
 */
object ReplyDetect {

    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun run(tv: TextView, sent: ZonedDateTime, accent: Int) {
        val text = tv.text as? Spanned ?: return
        val plain = text.toString()
        if (plain.isBlank()) return
        // Code, links and pictures are never looked in
        val excluded = (text.getSpans(0, text.length, ClickableSpan::class.java).toList() + text.getSpans(0, text.length, TypefaceSpan::class.java).toList())
            .map { text.getSpanStart(it) until text.getSpanEnd(it) }
        val app = tv.context.applicationContext
        pool.execute {
            val found = (classify(app, plain) + T3Detect.find(plain))
                .filter { T3Detect.allowed(plain, it) && !T3Detect.overlaps(it, excluded) }
            val merged = T3Detect.merge(found)
            if (merged.isEmpty()) return@execute
            main.post {
                // Still the same text (not rebuilt meanwhile)
                if (tv.text?.toString() != plain) return@post
                val out = SpannableStringBuilder(tv.text)
                merged.forEach { f -> out.setSpan(DetectSpan(f.type, f.text(plain), sent, accent), f.start, f.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                tv.text = out
                tv.setOnTouchListener(LinkTouch)
            }
        }
    }

    /** What the phone's own classifier finds (none before Android 9, or when it can't) */
    private fun classify(context: Context, text: String): List<T3Detect.Found> {
        if (Build.VERSION.SDK_INT < 28) return emptyList()
        return runCatching {
            val classifier = context.getSystemService(TextClassificationManager::class.java)?.textClassifier ?: return emptyList()
            if (classifier === TextClassifier.NO_OP) return emptyList()
            val limit = classifier.maxGenerateLinksTextLength
            if (text.length > limit) return emptyList()
            val types = listOf(TextClassifier.TYPE_PHONE, TextClassifier.TYPE_ADDRESS, TextClassifier.TYPE_DATE, TextClassifier.TYPE_DATE_TIME)
            val request = TextLinks.Request.Builder(text).setEntityConfig(TextClassifier.EntityConfig.createWithExplicitEntityList(types)).build()
            classifier.generateLinks(request).links.mapNotNull { link ->
                val entity = (0 until link.entityCount).map { link.getEntity(it) }.maxByOrNull { link.getConfidenceScore(it) } ?: return@mapNotNull null
                if (link.getConfidenceScore(entity) < 0.5f) return@mapNotNull null
                val type = when (entity) {
                    TextClassifier.TYPE_PHONE -> T3Detect.Type.PHONE
                    TextClassifier.TYPE_ADDRESS -> T3Detect.Type.ADDRESS
                    TextClassifier.TYPE_DATE, TextClassifier.TYPE_DATE_TIME -> T3Detect.Type.DATE
                    else -> return@mapNotNull null
                }
                T3Detect.Found(link.start, link.end, type)
            }
        }.getOrDefault(emptyList())
    }
}

/** A detected number, address or date: underlined in the page's colour like a link */
class DetectSpan(val type: T3Detect.Type, val text: String, private val sent: ZonedDateTime, private val color: Int) : ClickableSpan() {

    override fun onClick(widget: View) {
        val context = widget.context
        val intent = when (type) {
            T3Detect.Type.PHONE -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(T3Detect.dialable(text))))
            T3Detect.Type.ADDRESS -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(text.replace('\n', ' '))))
            T3Detect.Type.DATE -> Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
                T3Detect.dateOf(text, sent)?.let { w ->
                    putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, w.start.toInstant().toEpochMilli())
                    if (w.allDay) putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                    else putExtra(CalendarContract.EXTRA_EVENT_END_TIME, w.start.plusHours(1).toInstant().toEpochMilli())
                }
            }
        }
        ReplyMediaViews.view(context, intent)
    }

    override fun updateDrawState(ds: TextPaint) {
        ds.color = color
        ds.isUnderlineText = true
    }
}

/** Links in a reply's text to its own pictures and files: they open them (full screen, or in the phone's app), not a browser */
object MediaLinks {

    fun swap(text: Spanned, rc: ReplyMediaContext): CharSequence {
        val bySource = rc.media.associateBy { it.source }
        val links = text.getSpans(0, text.length, LinkSpan::class.java).filter { bySource.containsKey(it.url) }
        if (links.isEmpty()) return text
        val out = SpannableStringBuilder(text)
        for (l in links) {
            val a = out.getSpanStart(l)
            val b = out.getSpanEnd(l)
            out.removeSpan(l)
            out.setSpan(MediaLinkSpan(rc, bySource.getValue(l.url), l.color), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return out
    }
}

class MediaLinkSpan(private val rc: ReplyMediaContext, private val media: T3Media, private val color: Int) : ClickableSpan() {
    override fun onClick(widget: View) = ReplyMediaViews.open(widget, rc, media)

    override fun updateDrawState(ds: TextPaint) {
        ds.color = color
        ds.isUnderlineText = true
    }
}
