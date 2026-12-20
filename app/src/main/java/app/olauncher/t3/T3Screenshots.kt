package app.olauncher.t3

object T3Screenshots {
    const val PAGE_MAX = 30

    data class Shot(val id: Long, val name: String, val takenMs: Long)

    fun page(shots: List<Shot>, addedNames: Collection<String>): List<Shot> {
        val added = addedNames.map(::base).toSet()
        return shots.asSequence()
            .sortedByDescending { it.takenMs }
            .filter { base(it.name) !in added }
            .take(PAGE_MAX)
            .toList()
    }

    const val FRESH_MS = 5 * 60_000L

    fun recent(shots: List<Shot>, addedNames: Collection<String>, now: Long, freshMs: Long = FRESH_MS): Shot? {
        val added = addedNames.map(::base).toSet()
        return shots.maxByOrNull { it.takenMs }?.takeIf { now - it.takenMs in 0 until freshMs && base(it.name) !in added }
    }

    const val BURST_MS = 60_000L

    fun burst(shots: List<Shot>, addedNames: Collection<String>, now: Long, freshMs: Long = FRESH_MS, burstMs: Long = BURST_MS): List<Shot> {
        val newest = recent(shots, addedNames, now, freshMs) ?: return emptyList()
        val added = addedNames.map(::base).toSet()
        return shots.asSequence()
            .filter { it.takenMs <= newest.takenMs && newest.takenMs - it.takenMs < burstMs && base(it.name) !in added }
            .distinctBy { it.id }
            .sortedBy { it.takenMs }
            .toList()
    }

    fun isRecentFolder(path: String?): Boolean =
        isScreenshotFolder(path) || path?.split('/')?.any { it.equals("DCIM", ignoreCase = true) || it.equals("Camera", ignoreCase = true) } == true

    fun isScreenshotFolder(path: String?): Boolean = path?.split('/')?.any { it.equals("Screenshots", ignoreCase = true) } == true

    private fun base(name: String) = name.substringBeforeLast('.').lowercase()
}
