package app.olauncher.t3

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import org.json.JSONObject

data class T3ShownRef(val key: String?, val requestId: String?, val turnId: String?)

object T3NotifyRules {

    private val PREFIX = Regex("^[A-Z][A-Za-z ]{0,14}:")

    fun split(title: String): Pair<String?, String> {
        val i = title.indexOf(" · ")
        if (i <= 0 || i + 3 >= title.length) return null to title
        return title.substring(0, i).trim() to title.substring(i + 3).trim()
    }

    fun sameItem(shown: T3ShownRef?, gone: T3ShownRef): Boolean {
        shown ?: return true
        val pairs = listOf(shown.key to gone.key, shown.requestId to gone.requestId, shown.turnId to gone.turnId)
            .map { (a, b) -> a?.takeIf { it.isNotEmpty() } to b?.takeIf { it.isNotEmpty() } }
        if (pairs.any { (a, b) -> a != null && a == b }) return true
        val shownSays = pairs.any { it.first != null }
        val goneSays = pairs.any { it.second != null }
        return !shownSays || !goneSays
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

    private fun clock() = java.time.LocalTime.now().let { it.hour * 60 + it.minute }

    fun now(context: Context): Boolean? = now(T3Settings.kept(context), T3Store(context).inboxSettingsJson)

    fun now(settings: T3ServerSettings?, inboxSettingsJson: String?, minutes: Int = clock()): Boolean? =
        served(settings, minutes) ?: kept(inboxSettingsJson, minutes)

    private fun served(settings: T3ServerSettings?, minutes: Int): Boolean? {
        val on = T3ServerSettingsRules.valueOf(settings, "quiet.enabled") as? Boolean ?: return null
        val start = T3ServerSettingsRules.valueOf(settings, "quiet.start") as? String ?: DEFAULT_START
        val end = T3ServerSettingsRules.valueOf(settings, "quiet.end") as? String ?: DEFAULT_END
        return T3NotifyRules.within(on, start, end, minutes)
    }

    private fun kept(json: String?, minutes: Int): Boolean? {
        val settings = runCatching { JSONObject(json ?: return null).optJSONObject("settings") }.getOrNull() ?: return null
        val quiet = settings.optJSONObject("choices")?.optJSONObject("quiet") ?: settings.optJSONObject("quietHours") ?: return null
        return T3NotifyRules.within(quiet.optBoolean("enabled", false), quiet.optString("start").ifBlank { DEFAULT_START }, quiet.optString("end").ifBlank { DEFAULT_END }, minutes)
    }

    private const val DEFAULT_START = "22:00"
    private const val DEFAULT_END = "07:00"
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

    fun needsWords(kinds: List<T3Kind>): Int = when {
        kinds.all { it == T3Kind.QUIZ || it == T3Kind.YESNO } -> app.olauncher.R.string.t3_needs_you_n
        kinds.all { it == T3Kind.APPROVAL } -> app.olauncher.R.string.t3_needs_you_allow
        kinds.all { it == T3Kind.SECRET } -> app.olauncher.R.string.t3_needs_you_passwords
        else -> app.olauncher.R.string.t3_needs_you_requests
    }

    fun detail(context: Context, item: T3Item): String =
        (item.summary ?: item.quiz?.title ?: item.quiz?.questions?.firstOrNull()?.question ?: item.threadTitle).take(120)
}
