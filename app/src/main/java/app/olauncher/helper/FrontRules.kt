package app.olauncher.helper

object FrontRules {

    data class Window(val pkg: String?, val app: Boolean, val focused: Boolean, val layer: Int, val covers: Boolean)

    data class Front(val pkg: String?, val held: Boolean)

    fun looks(mayBlock: Boolean, seen: String?, own: String, systemOnTop: Boolean, homeInFront: Boolean): Boolean =
        mayBlock || systemOnTop || (seen == null || seen == own) && !homeInFront

    fun hides(top: String?, own: String, homeInFront: Boolean): Boolean = top == null || top == own && !homeInFront

    fun top(windows: List<Window>): String? {
        val apps = windows.filter { it.app }
        return (apps.firstOrNull { it.focused } ?: apps.filter { it.covers }.maxByOrNull { it.layer })?.pkg
    }

    fun front(top: String?, seen: String?, own: String, calling: Boolean, canBlock: (String) -> Boolean): Front = when {
        top == null -> Front(seen, held = calling)
        top == own -> Front(own, held = false)
        canBlock(top) -> Front(top, held = false)
        else -> Front(seen, held = true)
    }
}
