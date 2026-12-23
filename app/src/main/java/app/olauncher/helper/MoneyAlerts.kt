package app.olauncher.helper

object MoneyAlerts {

    enum class Direction(val id: String) {
        PURCHASE("purchase"), IN("in"), SENT("sent"), OWN("own"), UNKNOWN("unknown");

        companion object {
            fun of(id: String): Direction? = entries.firstOrNull { it.id == id.trim().lowercase() }
        }
    }

    class Read(val direction: Direction, val cents: Long, val kind: String? = null, val who: String? = null)

    fun read(raw: String): Read? {
        val text = raw.replace('’', '\'')
        val cents = amount(text) ?: return null
        if (CODE.containsMatchIn(text) || FAILED.containsMatchIn(text)) return null
        if (CARD_SPEND.containsMatchIn(text)) return Read(Direction.PURCHASE, cents)
        val direction = if ((LATER.containsMatchIn(text) && !DONE.containsMatchIn(text)) || PROMO.containsMatchIn(text)) Direction.UNKNOWN else direction(text)
        return Read(direction, cents, kind(direction, text), who(direction, text))
    }

    private fun direction(text: String): Direction {
        if (isOwn(text)) return Direction.OWN
        val came = CAME.containsMatchIn(text)
        val youSent = YOU_SENT.containsMatchIn(text)
        val billed = BILLED.containsMatchIn(text)
        val went = youSent || billed || WENT.containsMatchIn(text)
        val card = CARD.containsMatchIn(text) || (PAID.containsMatchIn(text) && AT_SHOP.containsMatchIn(text))
        if (came) return when {
            !went && !card -> Direction.IN
            youSent -> Direction.SENT.takeIf { !YOU_GOT.containsMatchIn(text) } ?: Direction.UNKNOWN
            YOU_GOT.containsMatchIn(text) || REFUND.containsMatchIn(text) -> Direction.IN
            else -> Direction.UNKNOWN
        }
        return when {
            card && !billed && !TRANSFER.containsMatchIn(text) -> Direction.PURCHASE
            went -> Direction.SENT
            else -> Direction.UNKNOWN
        }
    }

    private fun isOwn(text: String): Boolean {
        if (BETWEEN.containsMatchIn(text)) return true
        val from = FROM_ACCOUNT.containsMatchIn(text)
        val to = TO_ACCOUNT.containsMatchIn(text)
        if (from && to) return true
        val others = PARTY_FROM.findAll(text).any { !ACCOUNT_ONLY.containsMatchIn(it.groupValues[1]) } ||
            PARTY_TO.findAll(text).any { !ACCOUNT_ONLY.containsMatchIn(it.groupValues[1]) }
        if (others) return false
        return (to && YOU_SENT.containsMatchIn(text)) || (MOVED.containsMatchIn(text) && SAVER.containsMatchIn(text))
    }

    private fun kind(direction: Direction, text: String): String? {
        val lower = text.lowercase()
        return when (direction) {
            Direction.IN -> when {
                REFUND.containsMatchIn(text) -> "refund"
                CENTRELINK.containsMatchIn(text) -> "centrelink"
                "interest" in lower -> "interest"
                PAY.containsMatchIn(text) -> "pay"
                TRANSFER.containsMatchIn(text) || "payid" in lower -> "transfer"
                else -> "deposit"
            }
            Direction.SENT -> when {
                "direct debit" in lower -> "direct debit"
                "bpay" in lower -> "bpay"
                WITHDRAWN.containsMatchIn(text) -> "withdrawal"
                TRANSFER.containsMatchIn(text) || "payid" in lower -> "transfer"
                else -> "payment"
            }
            else -> null
        }
    }

    private fun who(direction: Direction, text: String): String? {
        val found = when (direction) {
            Direction.IN -> PARTY_FROM.findAll(text).map { it.groupValues[1] } + SENDER.findAll(text).map { it.groupValues[1] } + PARTY_BY.findAll(text).map { it.groupValues[1] }
            Direction.SENT -> PARTY_TO.findAll(text).map { it.groupValues[1] } + PARTY_BY.findAll(text).map { it.groupValues[1] }
            else -> emptySequence()
        }
        val name = found.map { mask(it).trim().trim('.', ',', ':', '-').trim() }
            .firstOrNull { it.any(Char::isLetter) && !NOT_NAME.containsMatchIn(it) && !AMOUNT.containsMatchIn(it) }
        return name?.take(MAX_WHO) ?: "Centrelink".takeIf { direction == Direction.IN && CENTRELINK.containsMatchIn(text) }
    }

    private fun amount(text: String): Long? {
        val all = AMOUNT.findAll(text).toList()
        val match = all.firstOrNull { m -> !TOTAL_BEFORE.containsMatchIn(text.substring(0, m.range.first)) } ?: all.firstOrNull() ?: return null
        val dollars = match.groupValues[1].replace(",", "").toLongOrNull() ?: return null
        return (dollars * 100 + (match.groupValues[2].toLongOrNull() ?: 0)).takeIf { it > 0 }
    }

    fun mask(text: String): String {
        val out = StringBuilder()
        var at = 0
        AMOUNT.findAll(text).forEach { m ->
            out.append(maskPart(text.substring(at, m.range.first))).append(m.value)
            at = m.range.last + 1
        }
        return out.append(maskPart(text.substring(at))).toString()
    }

    private fun maskPart(text: String) = listOf(EMAIL, LONG_NUMBER, NUMBER, CARD_END).fold(text) { t, r -> r.replace(t, HIDDEN) }

    fun maskCard(text: String) = CARD_END.replace(text, HIDDEN)

    private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    private const val HIDDEN = "••"
    private const val MAX_WHO = 40
    private const val MONEY = """(?:A?\$|\bAUD)\s?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{2})?"""
    private const val OWN_ACCOUNT = """(?:your|my)\s(?:(?!\b(?:to|into|in|from)\b)[^.$·]){0,30}?\b(?:accounts?|savers?|savings|access|streamline|offset)\b"""
    private const val NAMED = """((?:(?!\s(?:to|into|in|from|on|at|via|using|with|for|has|have|was|is|by|ref|reference)\b|\.\s|\.$|\s·\s|[,!;\n]).){1,60})"""

    val AMOUNT = words("""(?:A?\$|\bAUD)\s?(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d{2}))?""")
    private val TOTAL_BEFORE = words("""(?:balance|available|so far|total|limit)\b[^$]{0,50}$""")
    private val CODE = words("""\bnet ?code\b|\b(?:security|verification|one[- ]time|access) (?:code|passcode|password)\b|\bpasscode\b|\bcode is\b|\bcode:?\s?\d""")
    private val FAILED = words("""\bdeclined\b|\bunsuccessful|\bcouldn't\b|\bcould not\b|\bfailed\b|\bnot (?:be )?(?:processed|made|sent|completed)\b|\bwasn't\b|\bcancell?ed\b|\bblocked\b|\binsufficient\b|\bdishonou?red\b""")
    private val CARD_SPEND = words("""(?:^|\s·\s|[.!]\s+)\s*$MONEY\s+(?:was\s+)?spent at\s""")
    private val LATER = words("""\bwill\b|\bscheduled\b|\bupcoming\b|\bdue\b|\brequest|\bremind|\btomorrow\b|\bexpect|\bpending\b|\bon hold\b|\babout to\b|\boverdue\b|\bsoon\b|\breceive\b""")
    private val DONE = words("""\b(?:has been|have been|was|were)\s+(?:\w+\s+)?(?:sent|paid|made|processed|completed|transferred|deposited|credited|received|debited)\b|(?<!un)\bsuccessful|\b(?:gone|went) out\b""")
    private val PROMO = words("""\boffers?\b|\brewards?\b|\bbonus\b|\bchance\b|\bwin\b|\bsave (?:up|$MONEY)|\bearn\b|\bcash ?back\b|\bup to $MONEY|%""")

    private val BETWEEN = words("""\bbetween (?:your|my)\b|\bown accounts?\b|\bto yourself\b""")
    private val FROM_ACCOUNT = words("""\bfrom\s+$OWN_ACCOUNT""")
    private val TO_ACCOUNT = words("""\b(?:to|into)\s+$OWN_ACCOUNT""")
    private val SAVER = words("""\b(?:to|into|from)\s+(?:your\s+|my\s+)?(?:netbank\s?saver|goal\s?saver|savings)\b""")
    private val ACCOUNT_ONLY = words("""^(?:your|my)\b|\b(?:netbank\s?saver|goal\s?saver|savings|smart access|streamline|everyday offset|complete access)\b""")
    private val MOVED = words("""\btransfer|\bmoved\b""")

    private val REFUND = words("""\brefund""")
    private val CAME = words("""\byou(?:'ve| have)? got\b(?! paid)|\breceived\b(?!\s+(?:your|by)\b)|\bdeposit(?:s|ed)?\b|\bcredited\b|\b(?:direct )?credit of\b|\bdirect credit\b|\brefund|\b(?:paid|sent|transferred)\s+(?:$MONEY\s+)?(?:to\s+)?you\b|\b(?:paid|sent|transferred)\s+(?:$MONEY\s+)?(?:to|into)\s+your\b|\binto (?:your|smart access|streamline|everyday offset|complete access)\b|\bmoney in\b|\b(?:has )?(?:arrived|landed)\b|\byou(?:'ve been| have been| were| got) paid\b|\binterest (?:of|paid|earned|payment)\b|\bsalary\b|\bwages\b|\b(?:payment|transfer|payid)\b[^.]{0,30}\bfrom\b(?!\s+(?:your|my)\b)|\bincoming\b""")
    private val YOU_GOT = words("""\byou(?:'ve| have)?(?: just)? received\b|\b(?:paid|sent|transferred)\s+(?:$MONEY\s+)?(?:to\s+)?you\b|\b(?:paid|sent|transferred)\s+(?:$MONEY\s+)?(?:to|into)\s+(?:your|smart access|streamline|everyday offset|complete access)\b|\byou(?:'ve been| have been| were| got) paid\b""")
    private val YOU_SENT = words("""\byou(?:'ve| have)?(?: just| successfully)? (?:sent|paid|transferred|moved|made an? (?:\w+ )?(?:payment|transfer))\b|(?<!received )\byour (?:\w+ )?(?:payment|transfer)\b(?![^.]*\bfrom\b(?!\s+your))""")
    private val WENT = words("""\bsent\b|\btransfer(?:red)?\b[^.]*\bto\b(?!\s+you)|\b(?:paid|payment)\b[^.]*\bto\b(?!\s+you)|\bdebited\b|\bmoney out\b|\b(?:gone|went) out\b|\bcomes? out\b|\bleft your\b|\bwithdr""")
    private val BILLED = words("""\bdirect debit|\bbpay\b""")
    private val CARD = words("""\bspent\b|\bpurchase|\bcharged\b|\bcard (?:payment|transaction)\b|\b(?:cash|atm)\b[^.]*\bwithdr|\bwithdr\w*\b[^.]*\b(?:cash|atm)\b""")
    private val PAID = words("""\bpaid\b|\bpayment\b|\btransaction\b|\bwithdr""")
    private val AT_SHOP = words("""\bat\s+(?!\d{1,2}(?:[:.]\d{2})?\s?(?:am|pm)\b|\d{1,2}:\d{2}|your\b)\S""")
    private val TRANSFER = words("""\btransfer|\bsent\b|\bosko\b""")
    private val WITHDRAWN = words("""\bwithdr""")
    private val PAY = words("""\bsalary\b|\bwages?\b|\bpayroll\b|\bbeen paid\b""")
    private val CENTRELINK = words("""\bcentrelink\b|\bctrlink\b|\bservices australia\b""")

    private val PARTY_FROM = words("""\bfrom\s+$NAMED""")
    private val PARTY_TO = words("""\bto\s+$NAMED""")
    private val PARTY_BY = words("""\bby\s+$NAMED""")
    private val SENDER = words("""(?:^|\s·\s|[.!]\s+)([^.$·]{1,40}?)\s+(?:has\s+|just\s+)*(?:sent|paid|transferred)\s+(?:you\b|$MONEY)""")
    private val NOT_NAME = words("""^(?:your|my|you|we|the|an?|bpay|direct debit|payid|osko|transfer|card)\b""")

    private val EMAIL = Regex("""[\w.+-]+@[\w.-]+\w""")
    private val LONG_NUMBER = Regex("""\+?\d(?:[ -]?\d){5,}""")
    private val NUMBER = Regex("""[xX*•]*\d{3,}""")
    private val CARD_END = Regex("""(?:[•*]+|\b[xX]{2,})\s?\d{2,}|(?<=\bending )(?:in )?\d{2,}|(?<=\bending in )\d{2,}""")
}
