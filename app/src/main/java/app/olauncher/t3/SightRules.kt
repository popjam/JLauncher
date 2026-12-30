package app.olauncher.t3

object SightRules {

    data class Seen(
        val service: Boolean,
        val covered: Boolean,
        val launcher: Boolean?,
        val own: String,
        val front: String?,
        val apps: List<String?> = emptyList(),
        val password: Boolean = false,
    )

    fun takes(seen: Seen, private: (String) -> Boolean): Boolean = when {
        !seen.service || seen.covered -> false
        seen.launcher != null -> seen.launcher && (seen.front == null || seen.front == seen.own)
        seen.password || seen.apps.isEmpty() || seen.apps.any { it == null } -> false
        else -> seen.apps.filterNotNull().none { it != seen.own && private(it) }
    }

    private val MONEY = Regex(
        """bank|wallet|\bpay|pay\b|paypal|credit ?union|ingdirect|\bing\b|\banz\b|\bnab\b|westpac|stgeorge|st\.? george|macquarie|bendigo|suncorp|""" +
            """\bmoney\b|revolut|transferwise|\bwise\b|monzo|\bn26\b|klarna|venmo|cash ?app|coinbase|binance|crypto|commsec""",
    )
    private val PASSWORDS = Regex("""passwor[dt]|bitwarden|lastpass|dashlane|keepass|callpod|\bkeeper\b|nordpass|proton\.android\.pass|proton pass|enpass|roboform|samsung ?pass""")

    fun found(pkg: String, name: String): Boolean {
        val text = "$pkg $name".lowercase()
        return MONEY.containsMatchIn(text) || PASSWORDS.containsMatchIn(text)
    }

    fun private(pkg: String, name: String, added: Set<String>, removed: Set<String>): Boolean =
        pkg in added || pkg !in removed && found(pkg, name)

    fun list(installed: Map<String, String>, added: Set<String>, removed: Set<String>): Set<String> =
        installed.filter { (pkg, name) -> private(pkg, name, added, removed) }.keys + added

    data class Edits(val added: Set<String>, val removed: Set<String>)

    fun edits(installed: Map<String, String>, wanted: Set<String>, before: Edits): Edits {
        val found = installed.filter { (pkg, name) -> found(pkg, name) }.keys
        return Edits(added = wanted - found, removed = found - wanted + (before.removed - installed.keys - wanted))
    }

    fun bare(draft: T3Draft, autoShot: String?): Boolean =
        autoShot != null && draft.text.isBlank() && draft.quote.isBlank() && draft.added.all { it.id == autoShot }

    fun needsWords(draft: T3Draft, autoShot: String?, byKey: Boolean): Boolean =
        byKey && (bare(draft, autoShot) || !draft.canSend && draft.quote.isBlank())
}
