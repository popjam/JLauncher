package app.olauncher.helper

import java.text.Normalizer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object NotificationRules {

    enum class State(val wire: String) { SHOWING("showing"), OPENED("opened"), DISMISSED("dismissed"), SNOOZED("snoozed"), GONE("gone") }

    class Message(val time: Long, val sender: String?, val text: String)

    class Raw(
        val pkg: String,
        val app: String,
        val key: String,
        val at: Long,
        val title: String = "",
        val text: String = "",
        val others: List<String> = emptyList(),
        val conversation: String? = null,
        val messages: List<Message> = emptyList(),
        val ongoing: Boolean = false,
        val clearable: Boolean = true,
        val summary: Boolean = false,
        val moving: Boolean = false,
        val category: String? = null,
        val sensitive: Boolean = false,
    )

    data class Entry(
        val id: String,
        val key: String,
        val chat: Boolean,
        val pkg: String,
        val app: String,
        val title: String,
        val text: String,
        val at: Long,
        val updated: Long,
        val state: State = State.SHOWING,
        val goneAt: Long = 0L,
        val hidden: Boolean = false,
    )

    class Piece(val chat: Boolean, val at: Long, val mark: String, val title: String, val text: String, val hidden: Boolean)

    const val KEEP_DAYS = 3
    const val MIN_DAYS = 1
    const val MAX_DAYS = 14
    const val MAX_ENTRIES = 1000
    const val DAY_MS = 24L * 60 * 60_000L
    const val SHARE_AFTER_MS = 30 * 60_000L
    const val SHARE_EVERY_MS = 5 * 60_000L
    const val STILL_HERE_MS = 30 * 60_000L

    fun skipsApp(pkg: String, leftOut: Set<String>) =
        pkg in leftOut || pkg == "app.olauncher" || pkg.startsWith("app.olauncher.") || pkg.startsWith("com.t3tools.")

    fun skips(raw: Raw): Boolean =
        raw.ongoing || !raw.clearable || raw.summary || raw.moving || raw.category in NOISE ||
            raw.messages.isEmpty() && raw.title.isBlank() && raw.text.isBlank()

    fun pieces(raw: Raw): List<Piece> {
        val guarded = raw.sensitive || keepsSecrets(raw.pkg, raw.app)
        if (raw.messages.isEmpty()) {
            val fields = (listOf(raw.title, raw.text) + raw.others).map { plain(it) }
            val all = fields.joinToString("\n")
            val hidden = guarded || isSecret(all) || fields.any { onlyCode(it) }
            return listOf(if (hidden) Piece(false, raw.at, "", "", "", true)
                else Piece(false, raw.at, "", cut(raw.title, MAX_TITLE, all), cut(raw.text, MAX_TEXT, all), false))
        }
        val around = plain((raw.others + raw.conversation.orEmpty()).joinToString("\n"))
        val aroundSecret = guarded || isSecret(around)
        val texts = raw.messages.map { plain(it.text) }
        val codeTalk = CODE_WORD.containsMatchIn(around) || texts.any { CODE_WORD.containsMatchIn(it) }
        return raw.messages.mapIndexed { i, m ->
            val text = texts[i]
            val sender = plain(m.sender.orEmpty())
            val hidden = aroundSecret || isSecret("$sender\n$text") || onlyCode(text) || codeTalk && CODE.containsMatchIn(text)
            val at = m.time.takeIf { it in 1..raw.at } ?: raw.at
            if (hidden) Piece(true, at, "$at", "", "", true)
            else {
                val from = listOfNotNull(raw.conversation?.takeIf { it.isNotBlank() && it != m.sender }, m.sender).joinToString(": ").ifEmpty { raw.title }
                Piece(true, at, "$at|${m.sender}|${m.text}", cut(from, MAX_TITLE, text), cut(m.text, MAX_TEXT, text), false)
            }
        }
    }

    fun merge(known: List<Entry>, raw: Raw, salt: ByteArray): List<Entry> {
        val key = mark(salt, raw.key)
        val pieces = pieces(raw)
        if (pieces.firstOrNull()?.chat == true) return mergeChat(known.filter { it.chat }, pieces, raw, key, salt)
        val p = pieces.first()
        val fresh = Entry(mark(salt, "${raw.key}|${raw.at}|${known.size}"), key, false, raw.pkg, raw.app, p.title, p.text, raw.at, raw.at, hidden = p.hidden)
        val last = known.filter { !it.chat }.maxWithOrNull(compareBy({ it.state == State.SHOWING }, { it.updated })) ?: return listOf(fresh)
        if (last.state != State.SHOWING) {
            val again = !p.hidden && !last.hidden && last.title == p.title && last.text == p.text && raw.at - last.goneAt < REOPEN_MS
            val back = last.state == State.SNOOZED && last.hidden == p.hidden
            return listOf(if (again || back) last.copy(title = p.title, text = p.text, state = State.SHOWING, goneAt = 0L) else fresh)
        }
        val settling = raw.at - last.updated < SETTLE_MS
        if (last.hidden) return if (settling) emptyList() else listOf(last.copy(updated = raw.at))
        val sameTitle = wordsOf(last.title) == wordsOf(cut(raw.title, MAX_TITLE, plain(raw.title)))
        val replaced = last.copy(state = State.GONE, goneAt = raw.at)
        if (p.hidden) return if (sameTitle) listOf(last.copy(title = "", text = "", hidden = true, updated = raw.at)) else listOf(replaced, fresh)
        if (last.title == p.title && last.text == p.text) return emptyList()
        val many = known.count { raw.at - it.at < 60 * 60_000L } >= MANY
        if (!sameTitle && !many) return listOf(replaced, fresh)
        if (sameTitle && settling && wordsOf(last.text) == wordsOf(p.text)) return emptyList()
        return listOf(last.copy(title = p.title, text = p.text, updated = raw.at))
    }

    private fun mergeChat(known: List<Entry>, pieces: List<Piece>, raw: Raw, key: String, salt: ByteArray): List<Entry> {
        val changed = LinkedHashMap<String, Entry>()
        val byId = known.associateBy { it.id }
        pieces.forEach { p ->
            val id = mark(salt, "${raw.key}|${p.mark}")
            val old = byId[id]
            if (old == null) {
                if (id !in changed) changed[id] = Entry(id, key, true, raw.pkg, raw.app, p.title, p.text, p.at, p.at, hidden = p.hidden)
            } else if (old.state == State.GONE || old.state == State.SNOOZED) changed[id] = old.copy(state = State.SHOWING, goneAt = 0L)
        }
        val secrets = pieces.filter { it.hidden }
        val codeTalk = raw.messages.any { CODE_WORD.containsMatchIn(plain(it.text)) }
        known.filter { !it.hidden }.forEach { e ->
            val same = secrets.any { it.at == e.at }
            val partOfCode = (codeTalk || secrets.isNotEmpty()) && CODE.containsMatchIn(e.text) && pieces.any { kotlin.math.abs(it.at - e.at) < TOGETHER_MS }
            if (same || partOfCode) changed[e.id] = (changed[e.id] ?: e).copy(title = "", text = "", hidden = true)
        }
        return changed.values.toList()
    }

    fun texts(messages: List<Pair<Long, Pair<Long, String>>>): List<String?> {
        val texts = messages.map { plain(it.second.second) }
        val codeTalk = messages.indices.filter { CODE_WORD.containsMatchIn(texts[it]) }.groupBy({ messages[it].first }, { messages[it].second.first })
        return messages.indices.map { i ->
            val (thread, message) = messages[i]
            val text = texts[i]
            val near = codeTalk[thread].orEmpty().any { kotlin.math.abs(it - message.first) < TOGETHER_MS }
            if (isSecret(text) || onlyCode(text) || near && CODE.containsMatchIn(text)) null else cut(message.second, MAX_MESSAGE, text)
        }
    }

    fun gone(entry: Entry, state: State, now: Long): Entry? = if (entry.state == State.SHOWING) entry.copy(state = state, goneAt = now) else null

    fun expired(at: Long, now: Long, days: Int) = at < now - days * DAY_MS

    fun retryAfter(failures: Int): Long = when {
        failures <= 0 -> SHARE_AFTER_MS
        failures == 1 -> 60 * 60_000L
        failures == 2 -> 2 * 60 * 60_000L
        else -> 4 * 60 * 60_000L
    }

    fun mark(salt: ByteArray, text: String): String =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(salt, "HmacSHA256")) }.doFinal(text.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }

    fun plain(text: String): String = buildString {
        Normalizer.normalize(text, Normalizer.Form.NFKC).forEach { c ->
            when {
                Character.getType(c) == Character.FORMAT.toInt() -> {}
                c in '0'..'9' -> append(c)
                Character.isDigit(c) -> append(Character.digit(c, 10))
                c == '\u2019' || c == '\u2018' -> append('\'')
                c in '\u2010'..'\u2015' -> append('-')
                else -> append(c)
            }
        }
    }

    fun keepsSecrets(pkg: String, app: String): Boolean = pkg in SECRET_APPS || SECRET_APP_WORDS.containsMatchIn("$pkg $app")

    fun isSecret(text: String): Boolean =
        SIGN_IN.containsMatchIn(text) || CODE_FOR.containsMatchIn(text) || CODE_WORD.containsMatchIn(text) && CODE.containsMatchIn(text)

    fun onlyCode(text: String) = ONLY_CODE.matches(text)

    fun mask(text: String, context: String = text): String {
        val linked = LINK.replace(text) { it.groupValues[1] }
        val calls = !BANK.containsMatchIn(context)
        val landlines = calls && CALL.containsMatchIn(context)
        return NUMBERS.replace(linked) { m ->
            when {
                m.groupValues[1].isNotEmpty() || calls && m.groupValues[2].isNotEmpty() || landlines && m.groupValues[3].isNotEmpty() -> m.value
                else -> HIDDEN
            }
        }
    }

    private fun cut(text: String, max: Int, context: String): String {
        val clean = mask(plain(text), context).replace(SPACES, " ").trim()
        return if (clean.length <= max) clean else clean.take(max - 1).trimEnd() + "…"
    }

    private fun wordsOf(text: String) = text.filter { !it.isDigit() && !it.isWhitespace() && it !in "•+-" }

    private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    private const val HIDDEN = "••"
    private const val MAX_TITLE = 120
    private const val MAX_TEXT = 500
    private const val MAX_MESSAGE = 1000
    private const val MANY = 20
    private const val SETTLE_MS = 60_000L
    private const val REOPEN_MS = 5 * 60_000L
    private const val TOGETHER_MS = 10 * 60_000L

    private val NOISE = setOf("transport", "progress", "service", "stopwatch", "navigation", "location_sharing", "workout")

    private val SECRET_APPS = setOf(
        "com.agilebits.onepassword", "com.onepassword.android", "com.x8bit.bitwarden", "com.lastpass.lpandroid", "com.dashlane",
        "com.callpod.android_apps.keeper", "com.nordpass.android.app.password.manager", "proton.android.pass", "io.enpass.app",
        "com.siber.roboform", "com.google.android.apps.authenticator2", "com.azure.authenticator", "com.authy.authy",
        "com.beemdevelopment.aegis", "com.duosecurity.duomobile", "com.okta.android.auth", "com.okta.android.mobile.oktamobile",
        "com.yubico.yubioath", "io.ente.auth", "com.twofasapp", "au.gov.ato.mygovid.droid", "com.samsung.android.samsungpass",
        "com.samsung.android.samsungpassautofill", "com.rsa.securidapp",
    )

    private val SECRET_APP_WORDS = words("""authenticat|passwor[dt]|passkey|onepassword|bitwarden|lastpass|dashlane|keepass|keepersecurity|nordpass|proton ?pass|enpass|roboform|\bauthy\b|\baegis\b|\bduo mobile\b|\bokta\b|\b2fa\b|\botp\b|\bmygovid\b|\bmyid\b|samsung ?pass\b|\bsecurid\b""")

    private val SIGN_IN = words(
        """\bsign(?:ed|ing|s)?[ -]?(?:in|on|into)\b|\blog(?:ged|ging|s)?[ -]?(?:in|on|into|ins)\b""" +
            """|\bpass[ -]?(?:words?|codes?|keys?|phrases?)\b|\bverif(?:y|ying|ication)\b|\bauthenticat|\bauthori[sz]ation code""" +
            """|\b(?:2fa|mfa|2sv|otp|totp|sso)\b|\b(?:two|2|multi)[ -]?(?:factor|step)\b|\bone[ -]?time (?:code|pass|pin|link|use|security)""" +
            """|\breset (?:your|my|the|link|code|request)\b|\breset\b.{0,30}\baccount\b|\b(?:account|backup) recovery\b|\brecover(?:y)? (?:your |my )?(?:account|codes?|phrase|key|email)\b""" +
            """|\bmagic link\b|\b(?:is|was) (?:this|it|that) you\b|\b(?:it's|it is|that it's) (?:really )?you\b""" +
            """|\bsecurity (?:alert|codes?|key|check|notice|warning|question)\b|\b(?:new|unrecogni[sz]ed|unknown|unfamiliar|unusual) (?:device|browser|activity)\b""" +
            """|\bsuspicious (?:activity|attempt|access)\b|\b(?:approve|confirm|deny) (?:this |the |your )?(?:request|access|identity|account|email)\b""" +
            """|\b(?:seed|recovery|secret) phrase\b|\bprivate key\b|\bcvv\b|\bcvc\b|\bnet ?code\b""" +
            """|\bpasswort|\bkennwort|\banmeld|\bcontrase|\bmot de passe\b""",
    )

    private val CODE_WORD = words("""\b(?!post|bar|area|zip|dress|source)\p{L}*codes?\b|\bpins?\b|\btokens?\b|\btan\b|\bc[oó]digo\b|\bkode\b|验证码|認証""")

    private val CODE = Regex("""\b\d{2,4}[ -]\d{2,4}\b|\b[A-Za-z]{1,3}-\d{3,8}\b|(?<![\d$])\d{4,10}(?!\d)|\b(?=[A-Z0-9]{0,11}\d)(?=[A-Z0-9]{0,11}[A-Z])[A-Z0-9]{4,12}\b|\b\d(?:[ -]\d){3,7}\b""")

    private val CODE_FOR = words("""(?<![\d$])\d{4,8} is (?:your|the)\b|\b(?:use|enter|type|quote) (?:[A-Z]{1,3}-)?\d{3}[ -]?\d{1,5}\b""")

    private val ONLY_CODE = Regex("""\s*(?:[A-Za-z]{1,3}[- ])?(?:\d{4,10}|\d{2,4}[ -]\d{2,4}|\d(?:[ -]\d){3,7})\s*[.!]?\s*""")

    private val LINK = words("""\b(?:https?://|www\.)(?:[^\s/@]*@)?([^\s/?#:]+)[^\s]*""")

    private val BANK = words("""\baccounts?\b|\bacct?\b|\ba/c\b|\bbsb\b|\bcards?\b|\biban\b|\bmember\b|\bcustomer (?:number|no|id)\b|\bmedicare\b|\blicen[cs]e\b|\btfn\b|\bcrn\b|\bpassport\b|\bref(?:erence)?\b|\bpayments?\b|\btransfer""")

    private val CALL = words("""\bcall|\bphone\b|\bring\b|\brang\b|\bmissed\b|\bvoice ?mail\b|\btel\b""")

    private const val AMOUNT = """(?:(?:A|US|NZ)?[$€£]|\b(?:AUD|USD|EUR|GBP)\s?)\s?(?:\d{1,3}(?:,\d{3})+|\d{1,7})(?:\.\d{1,2})?(?!\d|[ -]\d{3})"""
    private const val DATE = """\b(?:19|20)\d\d-[01]\d-[0-3]\d\b|\b[0-3]?\d-[01]?\d-(?:19|20)\d\d\b"""
    private const val MOBILE = """(?<![\d-])(?:\+61[ -]?|0)4(?:[ -]?\d){8}(?![ -]?\d)|\+[1-9]\d{0,2}(?:[ -]?\d){7,12}(?![ -]?\d)"""
    private const val LANDLINE = """(?<![\d-])0[2378](?:[ -]?\d){8}(?![ -]?\d)|(?<![\d-])1[38]00(?:[ -]?\d){6}(?![ -]?\d)"""
    private const val IBAN = """\b[A-Z]{2}\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,3})?\b"""
    private const val LONG = """(?=[\d -]{0,12}\d{3})\d(?:[ -]{0,2}\d){5,}|\d{3,4}(?:[.·/]\d{3,4}){2,}"""
    private const val ENDING = """(?:[•*·]+|\b[xX]+)[ -]?\d{2,}|(?<=\b[Ee]nding )(?:in |with )?\d{2,}|(?<=\b[Aa]ccount )\d{3,}|(?<=\b[Aa]cct )\d{3,}|(?<=\b[Aa]/c )\d{3,}|(?<=\b[Cc]ard )\d{3,}|\d+(?=[•*]{2,})"""
    private val NUMBERS = Regex("($AMOUNT|$DATE)|($MOBILE)|($LANDLINE)|$IBAN|$LONG|$ENDING")
    private val SPACES = Regex("""\s+""")
}
