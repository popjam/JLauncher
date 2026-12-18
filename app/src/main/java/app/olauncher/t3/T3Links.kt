package app.olauncher.t3

/**
 * Which links in T3 text may be opened: web addresses (http, https) and mail (mailto) only. An address without a scheme
 * ("example.com/x", "localhost:8080") is taken as https; any other scheme (javascript:, intent:, file:, content:, a custom
 * app's) is refused.
 */
object T3Links {

    private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*):(.*)$", RegexOption.DOT_MATCHES_ALL)
    private val PORT = Regex("^[0-9]+([/?#].*)?$", RegexOption.DOT_MATCHES_ALL)
    private val ALLOWED = setOf("http", "https", "mailto")

    /** The address to open for [url], or null when it mustn't be opened */
    fun safe(url: String): String? {
        val u = url.trim()
        if (u.isEmpty() || u.any { it.isISOControl() }) return null
        if (u.startsWith("//")) return "https:$u"
        val m = SCHEME.matchEntire(u) ?: return "https://$u"
        val scheme = m.groupValues[1].lowercase()
        val rest = m.groupValues[2]
        // "example.com:8080/x" and "localhost:3000" are a host and port, not a scheme
        if ((scheme.contains('.') || scheme == "localhost") && PORT.matches(rest)) return "https://$u"
        if (scheme !in ALLOWED) return null
        if (scheme == "mailto") return if (rest.isNotBlank()) u else null
        return if (rest.trimStart('/').isNotBlank()) u else null
    }
}
