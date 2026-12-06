package app.olauncher.helper

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Custom run: a one-off newsletter made from subreddits and settings picked for it on the phone
 * (the wizard, [app.olauncher.ui.NewsletterCustomRunFragment]). Nothing goes into Daily or Weekly; the
 * last setup is kept here, on the phone, as the next one's starting point.
 *
 * A [Setup] is the subreddits offered (Daily's and Weekly's, then any added), the run's settings in a
 * profile's shape (`reddit.subreddits` = the ticked ones, each with any settings of its own, in the
 * offered order; `reddit.defaults`, `reddit.randomizeSubredditOrder`, `epub.title`), and whether to email
 * it to the Kindle. [request] is what goes to the PC.
 */
object NewsletterCustom {

    class Setup(
        /** Every subreddit offered, in order (case as first seen) */
        val names: List<String>,
        /** The run's settings, in a profile's shape; its subreddits are the ticked ones */
        val settings: JSONObject,
        /** Email the issue to the Kindle */
        val send: Boolean = true,
    ) {
        val ticked: List<NewsletterSync.Subreddit> get() = NewsletterSync.subreddits(settings)

        fun isTicked(name: String) = ticked.any { it.name.equals(name, ignoreCase = true) }

        fun withSettings(next: JSONObject) = Setup(names, next, send)
        fun withSend(on: Boolean) = Setup(names, settings, on)
    }

    /** Daily's subreddits, then Weekly's not in Daily, then [extra], each name once whatever its case */
    fun candidates(daily: JSONObject?, weekly: JSONObject?, extra: List<String> = emptyList()): List<String> {
        val out = mutableListOf<String>()
        fun add(name: String) {
            if (out.none { it.equals(name, ignoreCase = true) }) out.add(name)
        }
        daily?.let { NewsletterSync.subreddits(it) }?.forEach { add(it.name) }
        weekly?.let { NewsletterSync.subreddits(it) }?.forEach { add(it.name) }
        extra.forEach { add(it) }
        return out
    }

    /**
     * Where the wizard starts: the [saved] setup (offering Daily's and Weekly's subreddits now as well),
     * or the first time, Daily's settings with Daily's subreddits ticked
     */
    fun start(saved: Setup?, daily: JSONObject?, weekly: JSONObject?): Setup {
        if (saved != null) return Setup(candidates(daily, weekly, saved.names + saved.ticked.map { it.name }), JSONObject(saved.settings.toString()), saved.send)
        val settings = daily?.let { JSONObject(it.toString()) } ?: NewsletterSync.withSubreddits(JSONObject(), emptyList())
        return Setup(candidates(daily, weekly), settings)
    }

    /** [setup] with [name] ticked ([on]) or not; a ticked one keeps its place in the offered order, a new name is offered last */
    fun tick(setup: Setup, name: String, on: Boolean): Setup {
        val names = if (setup.names.any { it.equals(name, ignoreCase = true) }) setup.names else setup.names + name
        val subs = setup.ticked
        val next = when {
            !on -> subs.filterNot { it.name.equals(name, ignoreCase = true) }
            subs.any { it.name.equals(name, ignoreCase = true) } -> subs
            else -> {
                val order = names.map { it.lowercase() }
                (subs + NewsletterSync.Subreddit(name, JSONObject())).sortedBy { s -> order.indexOf(s.name.lowercase()).let { if (it < 0) Int.MAX_VALUE else it } }
            }
        }
        return Setup(names, NewsletterSync.withSubreddits(setup.settings, next), setup.send)
    }

    /** The subreddits offered that match [query] (any part of the name, any case); all when it's blank */
    fun filter(names: List<String>, query: String): List<String> {
        val q = query.trim().removePrefix("r/").removePrefix("/r/").trim()
        return if (q.isEmpty()) names else names.filter { it.contains(q, ignoreCase = true) }
    }

    /** The name to offer adding for [query] ([NewsletterSync.cleanName]), when it's a name and not offered already */
    fun addable(names: List<String>, query: String): String? {
        val name = NewsletterSync.cleanName(query) ?: return null
        return if (names.any { it.equals(name, ignoreCase = true) }) null else name
    }

    /**
     * What the PC is asked: `{type: "run", profile: "custom", send, settings: {reddit: {subreddits,
     * defaults, randomizeSubredditOrder}, epub: {title}}}` (only what a profile may set; the PC checks it
     * again). Null with no subreddit ticked.
     */
    fun request(setup: Setup): JSONObject? {
        val subs = setup.ticked
        if (subs.isEmpty()) return null
        val s = setup.settings
        val reddit = JSONObject()
        reddit.put("subreddits", JSONArray().apply {
            subs.forEach { sub -> put(if (sub.own.length() == 0) sub.name else JSONObject(sub.own.toString()).put("name", sub.name)) }
        })
        s.optJSONObject("reddit")?.let { r ->
            r.optJSONObject("defaults")?.let { reddit.put("defaults", JSONObject(it.toString())) }
            if (r.has("randomizeSubredditOrder")) reddit.put("randomizeSubredditOrder", r.optBoolean("randomizeSubredditOrder"))
        }
        val settings = JSONObject().put("reddit", reddit)
        s.optJSONObject("epub")?.optString("title")?.takeIf { it.isNotBlank() }?.let { settings.put("epub", JSONObject().put("title", it)) }
        return JSONObject()
            .put("type", "run")
            .put("profile", NewsletterSync.CUSTOM)
            .put("send", setup.send)
            .put("settings", settings)
    }

    // --- Kept on the phone ---

    fun toJson(setup: Setup): JSONObject = JSONObject()
        .put("names", JSONArray(setup.names))
        .put("settings", setup.settings)
        .put("send", setup.send)

    fun fromJson(text: String?): Setup? {
        val o = text?.trim()?.takeIf { it.startsWith("{") }?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val names = o.optJSONArray("names")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { n -> n.isNotEmpty() } } }.orEmpty()
        val settings = o.optJSONObject("settings") ?: return null
        return Setup(names, settings, o.optBoolean("send", true))
    }

    private const val PREFS = "newsletter_custom"

    /** The setup now: the last one kept (or Daily's, the first time), offering Daily's and Weekly's subreddits as last read */
    fun current(context: Context): Setup = start(saved(context),
        NewsletterSync.settingsOf(context, NewsletterSync.DAILY), NewsletterSync.settingsOf(context, NewsletterSync.WEEKLY))

    fun saved(context: Context): Setup? =
        fromJson(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("setup", null))

    fun save(context: Context, setup: Setup) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("setup", toJson(setup).toString()).apply()
    }
}
