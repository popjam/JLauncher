package app.olauncher.t3

import app.olauncher.t3.T3Markdown.Block
import app.olauncher.t3.T3Markdown.Kind
import app.olauncher.t3.T3Markdown.MdText
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

/** What a reply shows: a picture, a GIF, a video or a file */
enum class T3MediaKind(val wire: String) {
    IMAGE("image"), GIF("gif"), VIDEO("video"), FILE("file");

    companion object {
        fun of(s: String?): T3MediaKind? = values().firstOrNull { it.wire == s }
    }
}

/**
 * One picture or file a reply shows, from the `media` manifest the owner machine makes of the full reply (Quick sheet wire):
 * [source] is the address exactly as the Markdown writes it (the key for `GET /media` and the phone's cache).
 */
data class T3Media(
    val source: String,
    val kind: T3MediaKind,
    val name: String,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Int? = null,
) {
    val web get() = T3ReplyMedia.isWeb(source)

    /** Shown as a picture (a video as its tile), not a file row */
    val picture get() = kind != T3MediaKind.FILE
}

data class T3ReplyPictures(val turnId: String, val media: List<T3Media>)

/**
 * Pictures and files in replies (pa9): reading the manifest, a fallback for servers without one (web pictures only), and
 * where each goes among a reply's blocks. Pure, so it can be tested.
 */
object T3ReplyMedia {

    /** The most a reply lists */
    const val MAX = 24

    fun isWeb(source: String) = source.startsWith("http://", true) || source.startsWith("https://", true)

    fun parse(a: JSONArray?): List<T3Media>? {
        if (a == null) return null
        val out = ArrayList<T3Media>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val source = o.optString("source").takeIf { it.isNotBlank() } ?: continue
            val kind = T3MediaKind.of(o.optString("kind")) ?: kindOf(source)
            if (out.any { it.source == source }) continue
            out += T3Media(
                source = source,
                kind = kind,
                name = o.optString("name").takeIf { it.isNotBlank() } ?: nameOf(source),
                mimeType = o.optString("mimeType").takeIf { it.isNotBlank() },
                sizeBytes = if (o.has("sizeBytes")) o.optLong("sizeBytes", -1).takeIf { it >= 0 } else null,
                width = if (o.has("width")) o.optInt("width", 0).takeIf { it > 0 } else null,
                height = if (o.has("height")) o.optInt("height", 0).takeIf { it > 0 } else null,
                durationMs = o.optInt("durationMs", 0).takeIf { it > 0 },
            )
            if (out.size >= MAX) break
        }
        return out
    }

    fun pictures(o: JSONObject?): T3ReplyPictures? {
        val turnId = o?.optString("turnId")?.takeIf { it.isNotBlank() } ?: return null
        val media = parse(o.optJSONArray("media")).orEmpty().filter { it.picture }
        return if (media.isEmpty()) null else T3ReplyPictures(turnId, media)
    }

    fun toJson(pictures: T3ReplyPictures): JSONObject = JSONObject().put("turnId", pictures.turnId).put("media", toJson(pictures.media))

    data class Box(val width: Int, val height: Int)

    fun rowBox(height: Int, room: Int, count: Int, picture: Box?, density: Float): Box {
        val most = if (count > 1) room * PEEK_PERCENT / 100 else room
        val shape = picture?.takeIf { it.width > 0 && it.height > 0 } ?: Box(3, 4)
        val tall = if (picture == null) height else minOf(height, maxOf(1, (shape.height * density).toInt()))
        val wide = (tall.toLong() * shape.width / shape.height).toInt()
        if (wide <= most) return Box(maxOf(1, wide), tall)
        return Box(most, maxOf(1, (most.toLong() * shape.height / shape.width).toInt()))
    }

    private const val PEEK_PERCENT = 78

    fun toJson(media: List<T3Media>): JSONArray = JSONArray().apply {
        media.forEach { m ->
            put(JSONObject().put("source", m.source).put("kind", m.kind.wire).put("name", m.name).apply {
                m.mimeType?.let { put("mimeType", it) }
                m.sizeBytes?.let { put("sizeBytes", it) }
                m.width?.let { put("width", it) }
                m.height?.let { put("height", it) }
                m.durationMs?.let { put("durationMs", it) }
            })
        }
    }

    private val IMAGES = setOf("png", "jpg", "jpeg", "webp", "bmp", "heic", "heif")
    private val VIDEOS = setOf("mp4", "webm", "mov", "m4v", "3gp", "mkv")

    /** The kind a name or address's extension says */
    fun kindOf(source: String): T3MediaKind = when (extension(source)) {
        "gif" -> T3MediaKind.GIF
        in IMAGES -> T3MediaKind.IMAGE
        in VIDEOS -> T3MediaKind.VIDEO
        else -> T3MediaKind.FILE
    }

    fun extension(source: String): String =
        nameOf(source).substringAfterLast('.', "").lowercase(Locale.ROOT)

    /** The file name of a path or address (query and fragment left off) */
    fun nameOf(source: String): String {
        val path = source.substringBefore('?').substringBefore('#').trimEnd('/', '\\')
        val name = path.substringAfterLast('/').substringAfterLast('\\')
        return runCatching { java.net.URLDecoder.decode(name, "UTF-8") }.getOrDefault(name).ifBlank { source }
    }

    /**
     * Without a manifest (a T3 Mod from before it): only web pictures written as `![…](https://…)`, never local paths (the
     * phone can't fetch those without the server saying it may) or links to web pages
     */
    fun fallback(markdown: String?): List<T3Media> {
        if (markdown.isNullOrBlank()) return emptyList()
        val out = LinkedHashMap<String, T3Media>()
        fun visit(text: MdText) = text.styles.filter { it.kind == Kind.IMAGE && it.url != null && isWeb(it.url) }.forEach { s ->
            val kind = kindOf(s.url!!)
            // A web address without a picture's extension is still a picture when it was written as one
            val k = if (kind == T3MediaKind.FILE) T3MediaKind.IMAGE else kind
            if (out.size < MAX) out.getOrPut(s.url) { T3Media(s.url, k, nameOf(s.url)) }
        }
        T3Markdown.parse(markdown).forEach { b ->
            when (b) {
                is Block.Paragraph -> visit(b.text)
                is Block.Heading -> visit(b.text)
                is Block.Quote -> visit(b.text)
                is Block.ListBlock -> b.items.forEach { visit(it.text) }
                else -> {}
            }
        }
        return out.values.toList()
    }

    /** A reply's media: the manifest when the server sent one, else [fallback] */
    fun of(manifest: List<T3Media>?, message: String?): List<T3Media> = manifest ?: fallback(message)

    /** One piece of a reply as drawn: text blocks, or one picture, video or file */
    sealed class Part {
        data class Text(val blocks: List<Block>) : Part()
        data class Media(val media: T3Media) : Part()
    }

    /**
     * Where [media] goes among [blocks]: a picture written as `![…](…)` sits where the text puts it (the paragraph splits
     * round it); one linked as `[label](path)` keeps its link in the text and follows the paragraph or list, as do file rows;
     * text left with nothing but media references goes. Each one is placed once (its first mention); the rest of [media]
     * (listed by the server but not met in the text, e.g. an HTML `<img>`) are [Placed.rest].
     */
    fun place(blocks: List<Block>, media: List<T3Media>): Placed {
        val bySource = media.associateBy { it.source }
        val used = HashSet<String>()
        val parts = ArrayList<Part>()
        val run = ArrayList<Block>()
        fun flush() {
            if (run.isEmpty()) return
            parts += Part.Text(run.toList())
            run.clear()
        }
        fun mediaOf(s: T3Markdown.Style): T3Media? =
            if ((s.kind == Kind.IMAGE || s.kind == Kind.LINK) && s.url != null) bySource[s.url] else null
        fun claim(m: T3Media): Boolean = used.add(m.source)

        /** A text's pieces: text, pictures in place; [after] gets the linked ones */
        fun split(text: MdText, after: MutableList<T3Media>): List<Any> {
            val refs = text.styles.filter { mediaOf(it) != null }
            if (refs.isEmpty()) return listOf(text)
            val out = ArrayList<Any>()
            var from = 0
            for (s in refs) {
                val m = mediaOf(s)!!
                if (s.kind == Kind.IMAGE && m.picture) {
                    if (s.start < from) continue
                    out += slice(text, from, s.start)
                    if (claim(m)) out += m
                    from = s.end
                } else if (claim(m)) after += m
            }
            out += slice(text, from, text.text.length)
            // Text that was only references (and punctuation) goes
            return out.filter { it !is MdText || hasWords(it, bySource) }
        }

        for (b in blocks) {
            when (b) {
                is Block.Paragraph, is Block.Quote -> {
                    val text = if (b is Block.Paragraph) b.text else (b as Block.Quote).text
                    val after = ArrayList<T3Media>()
                    val pieces = split(text, after)
                    for (p in pieces) when (p) {
                        is MdText -> run += if (b is Block.Paragraph) Block.Paragraph(trim(p)) else Block.Quote(trim(p))
                        is T3Media -> { flush(); parts += Part.Media(p) }
                    }
                    if (after.isNotEmpty()) { flush(); after.forEach { parts += Part.Media(it) } }
                }
                is Block.ListBlock -> {
                    val after = ArrayList<T3Media>()
                    val items = b.items.mapNotNull { item ->
                        val pieces = split(item.text, after)
                        // A picture inside an item comes after the list, in order
                        pieces.filterIsInstance<T3Media>().forEach { after += it }
                        val texts = pieces.filterIsInstance<MdText>()
                        if (texts.isEmpty()) null else item.copy(text = trim(join(texts)))
                    }
                    if (items.isNotEmpty()) run += Block.ListBlock(items)
                    if (after.isNotEmpty()) { flush(); after.forEach { parts += Part.Media(it) } }
                }
                else -> run += b
            }
        }
        flush()
        return Placed(parts, media.filter { it.source !in used })
    }

    class Placed(val parts: List<Part>, val rest: List<T3Media>)

    /** Whether [t] has words besides media references: punctuation and spaces alone don't count */
    private fun hasWords(t: MdText, bySource: Map<String, T3Media>): Boolean {
        val refs = t.styles.filter { (it.kind == Kind.IMAGE || it.kind == Kind.LINK) && it.url != null && bySource.containsKey(it.url) }
        return t.text.indices.any { i -> t.text[i].isLetterOrDigit() && refs.none { i >= it.start && i < it.end } }
    }

    /** [t] from [a] to [b], its styles clipped */
    fun slice(t: MdText, a: Int, b: Int): MdText {
        val from = a.coerceIn(0, t.text.length)
        val to = b.coerceIn(from, t.text.length)
        val styles = t.styles.mapNotNull { s ->
            val s0 = maxOf(s.start, from)
            val s1 = minOf(s.end, to)
            if (s1 > s0) s.copy(start = s0 - from, end = s1 - from) else null
        }
        return MdText(t.text.substring(from, to), styles)
    }

    private fun join(texts: List<MdText>): MdText {
        val sb = StringBuilder()
        val styles = ArrayList<T3Markdown.Style>()
        for (t in texts) {
            val at = sb.length
            sb.append(t.text)
            t.styles.forEach { styles += it.copy(start = it.start + at, end = it.end + at) }
        }
        return MdText(sb.toString(), styles)
    }

    /** Spaces and line breaks at either end left by a picture taken out */
    private fun trim(t: MdText): MdText {
        var a = 0
        var b = t.text.length
        while (a < b && t.text[a].isWhitespace()) a++
        while (b > a && t.text[b - 1].isWhitespace()) b--
        return slice(t, a, b)
    }

    // --- The phone's cache ---

    /** Whether a picture is the small copy (shrunk on the computer to about the screen) or the original */
    enum class Variant(val tag: String) { SMALL("s"), ORIGINAL("o") }

    /** The cache file's name for one picture or file of one reply: a hash of where it's from, with its extension */
    fun cacheName(env: String?, threadId: String, turnId: String?, source: String, variant: Variant): String {
        val key = listOf(env.orEmpty(), threadId, turnId.orEmpty(), source, variant.tag).joinToString("\u0000")
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(40)
        val ext = extension(source).filter { it.isLetterOrDigit() }.take(8)
        return if (ext.isEmpty()) hash else "$hash.$ext"
    }

    /**
     * The name a copy for other apps and drafts gets (`cacheDir/t3-share/<shareDir>/<shareName>`): the reply's own name with
     * only plain characters kept, never ".", ".." or empty
     */
    fun shareName(name: String): String {
        val safe = name.replace(Regex("[^A-Za-z0-9._ ()-]"), "_").trim().take(80).trimEnd()
        return if (safe.isEmpty() || safe.all { it == '.' }) "file" else safe
    }

    /** The folder for a cached file's named copy: its hash (so two replies' "image.png" don't overwrite each other) */
    fun shareDir(cacheFileName: String): String =
        cacheFileName.substringBefore('.').filter { it.isLetterOrDigit() }.take(40).ifEmpty { "x" }

    /** A cached file as the pruning sees it */
    data class Cached(val name: String, val bytes: Long, val usedAt: Long)

    /** What to delete from the cache: anything unused for [maxAgeMs], then the least recently used until under [maxBytes] */
    fun toPrune(files: List<Cached>, now: Long, maxAgeMs: Long, maxBytes: Long): List<String> {
        val (old, keep) = files.partition { now - it.usedAt > maxAgeMs }
        val out = old.map { it.name }.toMutableList()
        var total = keep.sumOf { it.bytes }
        for (f in keep.sortedBy { it.usedAt }) {
            if (total <= maxBytes) break
            out += f.name
            total -= f.bytes
        }
        return out
    }

    /** "84 KB", "1.2 MB" */
    fun size(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} KB"
        bytes < 10L * 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)
        else -> "${(bytes + 524288) / 1048576} MB"
    }
}
