package app.olauncher.helper

internal class SearchIndexState {

    private var changes = 0
    private var built = -1
    private var building = -1

    val ready: Boolean get() = built >= 0

    fun changed() {
        changes++
    }

    fun starts(): Int? {
        if (building >= 0 || built == changes) return null
        building = changes
        return building
    }

    fun done(kept: Boolean): Boolean {
        val was = building
        building = -1
        if (kept) built = was
        return kept && built != changes
    }
}

internal object SettingsSearch {

    const val BATCH = 20
    private const val VALUE_MAX = 12

    fun shortValue(value: String?): String? = value?.takeIf { it.length <= VALUE_MAX }

    fun text(vararg parts: String?): String = parts.filterNotNull().joinToString("\n").lowercase()

    fun words(query: String): List<String> = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

    fun matches(words: List<String>, text: String): Boolean = words.all { it in text }

    fun next(shown: Int, all: Int): IntRange? = if (shown >= all) null else shown until minOf(shown + BATCH, all)

    fun wantsMore(contentBottom: Int, scrollY: Int, height: Int): Boolean = contentBottom - scrollY - height < height

    enum class Flip { FLIPS, STALE }

    fun flip(shownOn: Boolean, nowOn: Boolean?, enabled: Boolean, locked: Boolean): Flip =
        if (nowOn == null || !enabled || locked || nowOn != shownOn) Flip.STALE else Flip.FLIPS
}
