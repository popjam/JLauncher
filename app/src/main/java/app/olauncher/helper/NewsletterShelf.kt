package app.olauncher.helper

/**
 * What the Newsletter page's cards show, worked out without views: which profile each card is on (each
 * card has its own toggle, so changing one never changes another) and which issues the Shelf shows.
 */
object NewsletterShelf {

    /** How many books the Shelf card shows; the rest are on its Show more list */
    const val SHOWN = 3

    /** The cards with a toggle of their own, and the choices each has */
    enum class CardKind(val key: String, val options: List<String>) {
        SCHEDULE("schedule", NewsletterSync.PROFILES),
        SUBREDDITS("subreddits", NewsletterSync.PROFILES),
        SHELF("shelf", NewsletterSync.SHELVES),
    }

    /** The prefs key [card]'s choice is kept under */
    fun prefKey(card: CardKind) = "card_${card.key}"

    /** [card]'s profile from what was [stored] for it: that, if it's one of the card's choices, else its first (Daily) */
    fun profileOf(card: CardKind, stored: String?): String = stored?.takeIf { it in card.options } ?: card.options.first()

    /**
     * [profile]'s issues on the shelf: Drive's list ([onDrive]) and any on the phone ([onPhone]) it doesn't
     * list, newest first, leaving out those [deleted] here
     */
    fun issues(onDrive: List<NewsletterSync.Issue>, onPhone: List<NewsletterSync.Issue>, deleted: Set<String>, profile: String): List<NewsletterSync.Issue> {
        val phone = onPhone.filter { p -> onDrive.none { it.file == p.file } }
        return (onDrive + phone).filter { it.profile == profile && it.file !in deleted }
            .distinctBy { it.file }
            .sortedByDescending { it.date }
    }

    /** The books the card shows (the newest few) and whether there are more for Show more */
    fun shelf(issues: List<NewsletterSync.Issue>, shown: Int = SHOWN): Pair<List<NewsletterSync.Issue>, Boolean> =
        issues.take(shown) to (issues.size > shown)
}
