package app.olauncher.tama

import android.content.Context
import java.io.File

/**
 * Tools › Log: the live pet's core events (`core/events.h`), drained from the native ring ([TamaNative.drainEvents])
 * whenever the pet is saved, plus the changes made from Tools (category [CATEGORY_TOOLS]), kept newest last in
 * `filesDir/tama/log.tsv`, the newest [KEEP] lines.
 */
object TamaLog {
    /** One event: when (wall clock), the pet's clock then, the core's category and name, and its value */
    data class Event(val wallMs: Long, val petSeconds: Double, val category: String, val name: String, val value: Int)

    /** The Log page's filters (WORDING §1.7): Health and Care by what the event is about, Games and Life by category */
    enum class Filter { ALL, CARE, GAMES, HEALTH, LIFE }

    /** Changes made from the Tools pages (not the core's) */
    const val CATEGORY_TOOLS = "Tools"

    private const val FILE = "log.tsv"
    private const val KEEP = 2000
    private const val TRIM_AT = 2500

    private val HEALTH_WORDS = listOf("sick", "medicine", "recover", "poo", "clean", "care mistake")
    private val GAMES_CATEGORIES = setOf("Games", "Activity", "Points", "Shop", "Items")

    /** Whether [event] shows under [filter] */
    fun matches(event: Event, filter: Filter): Boolean {
        val health = HEALTH_WORDS.any { event.name.contains(it, ignoreCase = true) }
        return when (filter) {
            Filter.ALL -> true
            Filter.HEALTH -> health
            Filter.CARE -> event.category == "Care" && !health
            Filter.GAMES -> event.category in GAMES_CATEGORIES
            Filter.LIFE -> event.category == "Lifecycle"
        }
    }

    /** Lines as [TamaNative.drainEvents] and the file write them: wall ms, pet seconds, category, name, value */
    fun parse(text: String): List<Event> = text.lineSequence().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size < 5) return@mapNotNull null
        val wall = parts[0].toDoubleOrNull()?.toLong() ?: return@mapNotNull null
        Event(wall, parts[1].toDoubleOrNull() ?: 0.0, parts[2], parts[3], parts[4].trim().toIntOrNull() ?: 0)
    }.toList()

    fun line(event: Event) = "${event.wallMs}\t${"%.1f".format(java.util.Locale.ROOT, event.petSeconds)}\t${event.category}\t${event.name.replace('\t', ' ').replace('\n', ' ')}\t${event.value}\n"

    private fun file(context: Context) = File(TamaSaves.dir(context), FILE)

    @Volatile
    private var cached: List<Event>? = null

    /** Moves the native ring's events into the file; call with the live pet loaded */
    @Synchronized
    fun drain(context: Context) {
        val text = runCatching { TamaNative.drainEvents() }.getOrNull().orEmpty()
        if (text.isNotEmpty()) append(context, text)
    }

    /** A change made from Tools ("Make hungry", "Hunger 50"), logged beside the core's events */
    @Synchronized
    fun tool(context: Context, name: String, value: Int = 0) {
        drain(context)
        append(context, line(Event(System.currentTimeMillis(), petSeconds(), CATEGORY_TOOLS, name, value)))
    }

    private fun petSeconds(): Double = runCatching {
        DoubleArray(TamaNative.petFieldCount()).also { TamaNative.petFields(it) }[TamaNative.PET_ELAPSED]
    }.getOrDefault(0.0)

    private fun append(context: Context, text: String) {
        val file = file(context)
        runCatching {
            file.parentFile?.mkdirs()
            file.appendText(text)
            cached = null
            val lines = file.readLines()
            if (lines.size > TRIM_AT) file.writeText(lines.takeLast(KEEP).joinToString("\n", postfix = "\n"))
        }
    }

    /** Every kept event, oldest first */
    @Synchronized
    fun events(context: Context): List<Event> {
        cached?.let { return it }
        val read = runCatching { parse(file(context).readText()) }.getOrDefault(emptyList())
        cached = read
        return read
    }
}
