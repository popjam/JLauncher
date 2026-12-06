package app.olauncher.helper

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The Reddit newsletter, run on the PC by its JLauncher bridge (jlauncher-bridge.js in the
 * Reddit-Newsletter project), which emails it to the Kindle and copies it to Google Drive.
 *
 * It goes through lockdown's Firebase database, under the same pairing key, in /lockdown/<key>/newsletter:
 * - requests/<id>: what this phone asks for (run a profile, stop, change a profile's settings), each
 *   done once by the PC and removed;
 * - status: the run going or the last one, with how far it's got;
 * - profiles/<name>: each profile's settings (never the email or Reddit logins, which stay on the PC),
 *   and under [SHARED] what both share (images, the source, the book's look);
 * - issues: the issues on Drive, newest first;
 * - bridge: when the PC was last heard from;
 * - schedule/<profile>: when the PC runs it by itself ([NewsletterSchedule]).
 *
 * Nothing stays connected: the page reads it when it's opened, and every few seconds while a run is
 * going and the page is showing.
 */
object NewsletterSync {

    const val DAILY = "daily"
    const val WEEKLY = "weekly"
    val PROFILES = listOf(DAILY, WEEKLY)
    /** A one-off run with settings picked for it on the phone (the Custom run); never kept as a profile */
    const val CUSTOM = "custom"
    /** Every kind of issue on the shelf, in its order */
    val SHELVES = listOf(DAILY, WEEKLY, CUSTOM)
    /** The settings both newsletters share; changed like a profile's, but never run */
    const val SHARED = "shared"

    /** How long before the PC counts as not running the bridge; it says it's there every 5 minutes */
    const val PC_AWAY_MS = 15 * 60_000L

    /** What can be set for a profile, and for one subreddit: each setting's key and kind */
    enum class Kind { INT, BOOL, CHOICE, TEXT }

    class Setting(val key: String, val kind: Kind, val choices: List<String> = emptyList())

    val SORTS = listOf("hot", "new", "top", "rising", "controversial")
    val TIMEFRAMES = listOf("hour", "day", "week", "month", "year", "all")
    val COMMENT_STYLES = listOf("threaded", "nested", "html")
    val SOURCE_MODES = listOf("html", "rss", "json", "auto")
    val IMAGE_PRESETS = listOf("default", "aggressive", "extreme")
    val ARTICLE_IMAGES = listOf("all", "top", "none")

    /** How choice [value] of setting [key] reads; the stored value stays the JSON key */
    fun choiceLabel(context: Context, key: String, value: String): String {
        val res = when (value) {
            "hot" -> app.olauncher.R.string.nl_choice_hot
            "new" -> app.olauncher.R.string.nl_choice_new
            "top" -> if (key == "articleImages") app.olauncher.R.string.nl_choice_lead_image else app.olauncher.R.string.nl_choice_top
            "rising" -> app.olauncher.R.string.nl_choice_rising
            "controversial" -> app.olauncher.R.string.nl_choice_controversial
            "hour" -> app.olauncher.R.string.nl_choice_hour
            "day" -> app.olauncher.R.string.nl_choice_day
            "week" -> app.olauncher.R.string.nl_choice_week
            "month" -> app.olauncher.R.string.nl_choice_month
            "year" -> app.olauncher.R.string.nl_choice_year
            "all" -> if (key == "timeframe") app.olauncher.R.string.nl_choice_all_time else app.olauncher.R.string.nl_choice_all
            "threaded" -> app.olauncher.R.string.nl_choice_threaded
            "nested" -> app.olauncher.R.string.nl_choice_nested
            "html" -> if (key == "sourceMode") app.olauncher.R.string.nl_choice_web_pages else app.olauncher.R.string.nl_choice_html
            "rss" -> app.olauncher.R.string.nl_choice_rss
            "json" -> app.olauncher.R.string.nl_choice_json
            "auto" -> app.olauncher.R.string.nl_choice_auto
            "default" -> app.olauncher.R.string.nl_choice_normal
            "aggressive" -> app.olauncher.R.string.nl_choice_high
            "extreme" -> app.olauncher.R.string.nl_choice_maximum
            "none" -> app.olauncher.R.string.nl_choice_none
            else -> return value
        }
        return context.getString(res)
    }

    /** The settings every subreddit has, which one subreddit can set its own way */
    val SUBREDDIT_SETTINGS = listOf(
        Setting("postsPerSubreddit", Kind.INT),
        Setting("sort", Kind.CHOICE, SORTS),
        Setting("timeframe", Kind.CHOICE, TIMEFRAMES),
        Setting("commentsPerPost", Kind.INT),
        Setting("commentStyle", Kind.CHOICE, COMMENT_STYLES),
        Setting("maxCommentDepth", Kind.INT),
        Setting("minCommentLength", Kind.INT),
        Setting("skipAutoModerator", Kind.BOOL),
        Setting("showNestedCommentGuideLines", Kind.BOOL),
        Setting("includeInternalLinks", Kind.BOOL),
        Setting("includeVideoContent", Kind.BOOL),
        Setting("skipImageAndGalleryPosts", Kind.BOOL),
        Setting("allowImagePostsIfCantFindOtherPosts", Kind.BOOL),
        Setting("skipUnfetchableArticles", Kind.BOOL),
    )

    class Status(
        val state: String,
        val profile: String?,
        val stage: String?,
        val index: Int?,
        val total: Int?,
        val subreddit: String?,
        val percent: Int,
        val startedAt: Long,
        val finishedAt: Long,
        val message: String?,
        val issue: String?,
        /** The run is done but its issue waits on the PC for Google Drive (not running there) to copy it */
        val waitingForDrive: Boolean = false,
        /** A finished run was emailed to the Kindle (false: made without emailing it) */
        val emailed: Boolean = true,
    ) {
        val running get() = state == "running"
    }

    /** An issue on Drive: its file name, profile, and when it was made, "2026-11-23 21:40" */
    data class Issue(val file: String, val profile: String, val date: String, val size: Long)

    class Snapshot(
        val status: Status?,
        val profiles: Map<String, JSONObject>,
        val issues: List<Issue>,
        val pcSeen: Long,
        /** Each profile's schedule, by profile (a profile with none set isn't there) */
        val schedules: Map<String, NewsletterSchedule> = emptyMap(),
    )

    // --- Reading what's there ---

    fun parse(text: String?): Snapshot {
        val root = text?.trim()?.takeIf { it.startsWith("{") }?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        val status = root.optJSONObject("status")?.let { s ->
            Status(
                state = s.optString("state", "idle"),
                profile = s.str("profile"),
                stage = s.str("stage"),
                index = s.int("index"),
                total = s.int("total"),
                subreddit = s.str("subreddit"),
                percent = s.optInt("percent", 0).coerceIn(0, 100),
                startedAt = s.optLong("startedAt", 0L),
                finishedAt = s.optLong("finishedAt", 0L),
                message = s.str("message"),
                issue = s.str("issue"),
                waitingForDrive = s.optBoolean("waitingForDrive", false),
                emailed = s.optBoolean("emailed", true),
            )
        }
        val profiles = root.optJSONObject("profiles")?.let { p ->
            p.keys().asSequence().mapNotNull { name -> p.optJSONObject(name)?.optJSONObject("settings")?.let { name to it } }.toMap()
        } ?: emptyMap()
        val schedules = root.optJSONObject("schedule")?.let { p ->
            p.keys().asSequence().mapNotNull { name -> p.optJSONObject(name)?.let { name to NewsletterSchedule.parse(it) } }.toMap()
        } ?: emptyMap()
        return Snapshot(status, profiles, issues(root.opt("issues")), root.optJSONObject("bridge")?.optLong("seen", 0L) ?: 0L, schedules)
    }

    /** Firebase gives a list back as an object when it has gaps */
    internal fun list(value: Any?): List<Any> = when (value) {
        is JSONArray -> (0 until value.length()).mapNotNull { value.opt(it)?.takeIf { v -> v != JSONObject.NULL } }
        is JSONObject -> value.keys().asSequence().filter { k -> k.all { it.isDigit() } }.sortedBy { it.toInt() }.mapNotNull { value.opt(it) }.toList()
        else -> emptyList()
    }

    private fun issues(value: Any?): List<Issue> = list(value).mapNotNull { o ->
        (o as? JSONObject)?.let {
            val file = it.str("file") ?: return@let null
            Issue(file, it.optString("profile"), it.optString("date"), it.optLong("size", 0L))
        }
    }

    private fun JSONObject.str(key: String) = if (isNull(key)) null else optString(key).ifEmpty { null }
    private fun JSONObject.int(key: String) = if (isNull(key) || !has(key)) null else optInt(key)

    // --- A profile's settings ---

    /** The subreddits as names, with any settings of their own */
    class Subreddit(val name: String, val own: JSONObject)

    fun subreddits(settings: JSONObject): List<Subreddit> =
        list(settings.optJSONObject("reddit")?.opt("subreddits")).mapNotNull { entry ->
            when (entry) {
                is String -> Subreddit(entry, JSONObject())
                is JSONObject -> entry.optString("name").takeIf { it.isNotEmpty() }?.let { name ->
                    Subreddit(name, JSONObject(entry.toString()).apply { remove("name") })
                }
                else -> null
            }
        }

    /** The list back as the program reads it: a plain name, or the name with its own settings */
    fun withSubreddits(settings: JSONObject, subs: List<Subreddit>): JSONObject {
        val copy = JSONObject(settings.toString())
        val reddit = copy.optJSONObject("reddit") ?: JSONObject().also { copy.put("reddit", it) }
        reddit.put("subreddits", JSONArray().apply {
            subs.forEach { sub -> put(if (sub.own.length() == 0) sub.name else JSONObject(sub.own.toString()).put("name", sub.name)) }
        })
        return copy
    }

    /** A subreddit's name as Reddit takes it, from what was typed ("r/AskReddit", a link...), or null */
    fun cleanName(typed: String): String? {
        val name = typed.trim().substringAfterLast("/r/").removePrefix("r/").removePrefix("/").substringBefore('/').substringBefore('?').trim()
        return name.takeIf { it.matches(Regex("[A-Za-z0-9_]{2,40}")) }
    }

    // --- How far a run has got ---

    /** Which subreddit it's on, as (name, 1-based number, how many), while fetching */
    fun fetching(status: Status): Triple<String, Int, Int>? =
        if (status.stage == "subreddits" && status.subreddit != null && status.total != null && status.index != null)
            Triple(status.subreddit, status.index + 1, status.total) else null

    // --- Talking to the database ---

    private fun base(context: Context): String? {
        val url = LockdownSync.url(context)
        val key = LockdownSync.key(context)
        return if (url.isEmpty() || key.isEmpty()) null else "$url/lockdown/$key/newsletter"
    }

    /** Whether the phone has a database and key to use (set up with the Mac in Lockdown) */
    fun paired(context: Context) = base(context) != null

    /** Everything there now, kept for [cached]; off the main thread */
    fun fetch(context: Context): Snapshot {
        val base = base(context) ?: error("Not paired")
        val text = request("GET", "$base.json", null)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(LAST_KEY, text).apply()
        return parse(text)
    }

    /** What the last [fetch] got, or null before the first */
    fun cached(context: Context): Snapshot? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LAST_KEY, null)?.let { parse(it) }

    private const val PREFS = "newsletter_sync"
    private const val LAST_KEY = "last"

    // --- Settings changed here, before the PC has them back ---

    /** Each profile's settings as last changed on this phone, and when */
    private val recent = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    private const val RECENT_MS = 10 * 60_000L

    /** [profile]'s settings changed here in the last 10 minutes, which win over the PC's until it has caught up */
    fun recentSettings(profile: String): JSONObject? =
        recent[profile]?.takeIf { System.currentTimeMillis() - it.first < RECENT_MS }?.second

    fun remember(profile: String, settings: JSONObject) {
        recent[profile] = System.currentTimeMillis() to settings
    }

    /** [profile]'s settings as best known: changed here lately, else from [snapshot] (or the last fetch) */
    fun settingsOf(context: Context, profile: String, snapshot: Snapshot? = null): JSONObject? =
        recentSettings(profile) ?: (snapshot ?: cached(context))?.profiles?.get(profile)

    /** Changes [profile]'s settings: kept here at once, sent to the PC in the background; [failed] on the main thread if it can't be */
    fun change(context: Context, profile: String, settings: JSONObject, failed: () -> Unit = {}) {
        remember(profile, settings)
        val app = context.applicationContext
        kotlin.concurrent.thread {
            if (runCatching { saveSettings(app, profile, settings) }.isFailure) android.os.Handler(android.os.Looper.getMainLooper()).post(failed)
            // Read again, so pages opened later start from the change
            else runCatching { fetch(app) }
        }
    }

    // --- A line for the newsletter's row in Projects ---

    /** Where the newsletter's at, in short: a run's progress, or how the last one went */
    sealed class Summary {
        /** Fetching subreddit [n] of [total] */
        data class Progress(val n: Int, val total: Int) : Summary()
        /** Running, past the subreddits (making the book, sending) */
        data class Percent(val percent: Int) : Summary()
        data class Sent(val at: java.time.LocalDateTime) : Summary()
        object Failed : Summary()
        object Stopped : Summary()
    }

    /**
     * The row's summary from [status]: while running, "n of total" (or the percent once past the
     * subreddits); otherwise how the last run ended, or with no run known, when the newest of [issues]
     * was made. Null with nothing to go on.
     */
    fun summary(status: Status?, issues: List<Issue>, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Summary? {
        if (status?.running == true) {
            fetching(status)?.let { (_, n, of) -> return Summary.Progress(n, of) }
            return Summary.Percent(status.percent)
        }
        val newest = issues.mapNotNull { runCatching { java.time.LocalDateTime.parse(it.date.trim().replace(' ', 'T')) }.getOrNull() }.maxOrNull()
        return when (status?.state) {
            "sent" -> if (status.finishedAt > 0) Summary.Sent(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(status.finishedAt), zone))
                else newest?.let { Summary.Sent(it) }
            "failed", "expired" -> Summary.Failed
            "stopped" -> Summary.Stopped
            else -> newest?.let { Summary.Sent(it) }
        }
    }

    fun run(context: Context, profile: String) = send(context, JSONObject().put("type", "run").put("profile", profile))

    /** Asks the PC for a Custom run: [request] as [NewsletterCustom.request] makes it */
    fun runCustom(context: Context, request: JSONObject) = send(context, JSONObject(request.toString()))

    // --- Scheduling (read by the PC; see [NewsletterSchedule]) ---

    /** Sets [profile]'s repeat (off, daily or weekly, its day and time), keeping its one-offs */
    fun saveRepeat(context: Context, profile: String, schedule: NewsletterSchedule) {
        val base = base(context) ?: error("Not paired")
        request("PATCH", "$base/schedule/$profile.json", schedule.repeatJson(System.currentTimeMillis()).toString())
    }

    /** Adds a one-off run of [profile] at [at] (epoch ms); returns its id */
    fun addOnce(context: Context, profile: String, at: Long): String {
        val base = base(context) ?: error("Not paired")
        val reply = request("POST", "$base/schedule/$profile/once.json", at.toString())
        return runCatching { JSONObject(reply).optString("name") }.getOrDefault("").ifEmpty { error("No id") }
    }

    fun removeOnce(context: Context, profile: String, id: String) {
        val base = base(context) ?: error("Not paired")
        request("DELETE", "$base/schedule/$profile/once/$id.json", null)
    }

    /** Asks the PC to delete [files] (issues) from the Drive folder; it lists the issues again after */
    fun deleteIssues(context: Context, files: Collection<String>) =
        send(context, JSONObject().put("type", "delete").put("files", JSONArray(files.toList())))

    fun stop(context: Context) = send(context, JSONObject().put("type", "stop"))

    fun saveSettings(context: Context, profile: String, settings: JSONObject) {
        send(context, JSONObject().put("type", "settings").put("profile", profile).put("settings", settings))
        // What the page shows until the PC sends them back
        val base = base(context) ?: return
        runCatching { request("PUT", "$base/profiles/$profile/settings.json", settings.toString()) }
    }

    private fun send(context: Context, request: JSONObject) {
        val base = base(context) ?: error("Not paired")
        request("POST", "$base/requests.json", request.put("at", System.currentTimeMillis()).toString())
    }

    private fun request(method: String, url: String, body: String?): String {
        val connection = URL(if (method == "PATCH") "$url?x-http-method-override=PATCH" else url).openConnection() as HttpURLConnection
        try {
            // HttpURLConnection has no PATCH; Firebase takes it this way
            connection.requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
