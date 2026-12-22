package app.olauncher.t3

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import org.json.JSONObject

object T3NotifyRules {

    private val PREFIX = Regex("^[A-Z][A-Za-z ]{0,14}:")

    fun split(title: String): Pair<String?, String> {
        val i = title.indexOf(" · ")
        if (i <= 0 || i + 3 >= title.length) return null to title
        return title.substring(0, i).trim() to title.substring(i + 3).trim()
    }

    fun prefixLength(body: String): Int = PREFIX.find(body)?.value?.length ?: 0

    fun within(enabled: Boolean, start: String, end: String, minutes: Int): Boolean {
        if (!enabled) return false
        val from = T3Clock.minutes(start)
        val to = T3Clock.minutes(end)
        return when {
            from == to -> false
            from < to -> minutes in from until to
            else -> minutes >= from || minutes < to
        }
    }
}

object T3Quiet {

    fun now(settingsJson: String?, minutes: Int = java.time.LocalTime.now().let { it.hour * 60 + it.minute }): Boolean {
        val settings = runCatching { JSONObject(settingsJson ?: return false).optJSONObject("settings") }.getOrNull() ?: return false
        val quiet = settings.optJSONObject("choices")?.optJSONObject("quiet") ?: settings.optJSONObject("quietHours") ?: return false
        return T3NotifyRules.within(quiet.optBoolean("enabled", false), quiet.optString("start").ifBlank { "22:00" }, quiet.optString("end").ifBlank { "07:00" }, minutes)
    }
}

object T3Notify {

    fun split(title: String) = T3NotifyRules.split(title)

    fun styled(body: String): CharSequence {
        val n = T3NotifyRules.prefixLength(body)
        if (n == 0) return body
        return SpannableString(body).apply { setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    fun withReason(context: Context, body: String, kind: T3Kind?): String {
        if (kind == null || T3NotifyRules.prefixLength(body) > 0) return body
        val reason = context.getString(when (kind) {
            T3Kind.DONE -> app.olauncher.R.string.t3_reason_finished
            T3Kind.STOPPED -> app.olauncher.R.string.t3_reason_stopped
            else -> app.olauncher.R.string.t3_reason_needs
        })
        return if (body.isBlank()) reason else "$reason $body"
    }

    fun detail(context: Context, item: T3Item): String =
        (item.summary ?: item.quiz?.title ?: item.quiz?.questions?.firstOrNull()?.question ?: item.threadTitle).take(120)
}
