package app.olauncher.helper

object DbKey {

    private const val REFUSED = "%.$#[]/"

    fun of(name: String): String = buildString {
        name.forEach { c ->
            if (c in REFUSED || c < ' ' || c == '\u007f') append('%').append("%02X".format(java.util.Locale.ROOT, c.code)) else append(c)
        }
    }.ifEmpty { "%20" }
}
