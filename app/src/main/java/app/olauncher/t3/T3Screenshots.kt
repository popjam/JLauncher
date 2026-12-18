package app.olauncher.t3

/**
 * Which of the phone's screenshots the strip above a T3 box shows (pure; the query is `ui/t3ui/ScreenshotStrip`).
 * Recent: from the last [RECENT_MS], at most [RECENT_MAX]. All (the Screenshots hold action): the newest [ALL_MAX], any age.
 * Never one already in the draft (same name, either extension: pictures are added as .jpg) or one just tapped.
 */
object T3Screenshots {
    const val RECENT_MS = 10 * 60_000L
    const val RECENT_MAX = 6
    const val ALL_MAX = 12

    /** One screenshot: its MediaStore [id], file [name] and when it was taken ([takenMs]) */
    data class Shot(val id: Long, val name: String, val takenMs: Long)

    fun shown(shots: List<Shot>, nowMs: Long, all: Boolean, addedNames: Collection<String>, tapped: Set<Long> = emptySet()): List<Shot> {
        val added = addedNames.map(::base).toSet()
        return shots.asSequence()
            .sortedByDescending { it.takenMs }
            .filter { it.id !in tapped && base(it.name) !in added }
            .filter { all || nowMs - it.takenMs in 0..RECENT_MS }
            .take(if (all) ALL_MAX else RECENT_MAX)
            .toList()
    }

    /** Whether a MediaStore relative path or file path is a screenshots folder */
    fun isScreenshotFolder(path: String?): Boolean = path?.split('/')?.any { it.equals("Screenshots", ignoreCase = true) } == true

    private fun base(name: String) = name.substringBeforeLast('.').lowercase()
}
