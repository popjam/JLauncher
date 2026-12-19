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

    fun isScreenshotFolder(path: String?): Boolean = path?.split('/')?.any { it.equals("Screenshots", ignoreCase = true) } == true

    private fun base(name: String) = name.substringBeforeLast('.').lowercase()
}
