package app.olauncher.helper

import org.json.JSONObject
import java.io.File

/**
 * What's in an issue, for its list pages: its subreddits in the book's order, each with its stories
 * (title, score and comment count when known, and the story's page in the EPUB).
 *
 * Read from the JSON the PC writes beside each issue (`<issue>.json`: `{subreddits: [{name, stories:
 * [{title, score, comments, path}]}]}`, path being the page's path in the zip), or, for older issues
 * without one, from the EPUB's contents (titles only).
 */
object NewsletterContents {

    data class Story(val title: String, val path: String, val score: Int? = null, val comments: Int? = null)

    data class Subreddit(val name: String, val stories: List<Story>)

    /** The issue's subreddits from the JSON beside it, or null when it isn't that */
    fun fromJson(text: String?): List<Subreddit>? {
        val root = text?.trim()?.takeIf { it.startsWith("{") }?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val subs = root.optJSONArray("subreddits") ?: return null
        return (0 until subs.length()).mapNotNull { i ->
            val sub = subs.optJSONObject(i) ?: return@mapNotNull null
            val name = sub.optString("name").trim().removePrefix("r/").ifEmpty { return@mapNotNull null }
            val stories = sub.optJSONArray("stories")?.let { list ->
                (0 until list.length()).mapNotNull { j ->
                    val s = list.optJSONObject(j) ?: return@mapNotNull null
                    val path = s.optString("path").ifEmpty { return@mapNotNull null }
                    Story(s.optString("title").ifEmpty { path }, path,
                        s.optInt("score", -1).takeIf { it >= 0 }, s.optInt("comments", -1).takeIf { it >= 0 })
                }
            }.orEmpty()
            if (stories.isEmpty()) null else Subreddit(name, stories)
        }
    }

    /** The issue's subreddits from its book's contents: each part a subreddit, each page a story */
    fun fromBook(book: Epub.Book): List<Subreddit> = book.sections
        .filter { it.pages.isNotEmpty() }
        .map { s -> Subreddit(s.title.trim().removePrefix("r/"), s.pages.map { Story(it.title, it.path) }) }

    /** The JSON beside the issue [file] on the phone */
    fun sidecar(issue: File): File = File(issue.parentFile, issue.name.removeSuffix(".epub") + ".json")

    /** An issue's file name's JSON's name: "daily_2026-11-23_21-40.json" */
    fun sidecarName(file: String) = file.removeSuffix(".epub") + ".json"

    private val cache = object : LinkedHashMap<String, List<Subreddit>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Subreddit>>?) = size > 4
    }

    /**
     * The contents of the issue at [issue] (on the phone): from its JSON if there, else from the
     * book. Kept for the last few issues opened. Off the main thread; null when it can't be read.
     */
    fun load(issue: File): List<Subreddit>? {
        val key = "${issue.path}:${issue.lastModified()}:${sidecar(issue).lastModified()}"
        synchronized(cache) { cache[key]?.let { return it } }
        val fromJson = sidecar(issue).takeIf { it.exists() }?.let { runCatching { fromJson(it.readText()) }.getOrNull() }
        val subs = fromJson ?: runCatching { Epub.Opened(issue).use { fromBook(it.book) } }.getOrNull() ?: return null
        synchronized(cache) { cache[key] = subs }
        return subs
    }

    /** "1.2k" for a score or count */
    fun short(n: Int): String = when {
        n >= 100_000 -> "${n / 1000}k"
        n >= 1000 -> "%.1fk".format(java.util.Locale.ROOT, n / 1000f).replace(".0k", "k")
        else -> n.toString()
    }

    // --- The profile's subreddits, as the issue's list moves them ---

    /**
     * The profile's subreddit order ([profile], names as the settings have them) after the issue's
     * subreddits were dragged into [moved]: the places the moved ones held in [profile] are filled
     * with them in their new order, and every other subreddit stays put. Names match whatever their
     * case (the book has them in lower case); names [profile] doesn't have are ignored. A subreddit in
     * [profile] twice (with different settings) moves by its first entry.
     */
    fun <T> reorder(profile: List<T>, moved: List<String>, name: (T) -> String): List<T> {
        val firsts = moved.map { it.lowercase() }.distinct()
            .mapNotNull { m -> profile.indexOfFirst { name(it).lowercase() == m }.takeIf { it >= 0 } }
        val slots = firsts.sorted()
        val result = profile.toMutableList()
        slots.forEachIndexed { k, slot -> result[slot] = profile[firsts[k]] }
        return result
    }

    fun reorder(profile: List<String>, moved: List<String>): List<String> = reorder(profile, moved) { it }
}
