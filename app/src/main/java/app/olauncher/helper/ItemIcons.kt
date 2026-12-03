package app.olauncher.helper

import android.content.Context
import app.olauncher.data.BackupManager
import java.util.Locale

/**
 * The icons of shops, categories and vibecoding projects, from the place icon set
 * ([app.olauncher.ui.PlaceIcons]'s keys): one picked by hand on the item's page, or else one guessed
 * from words in its name ([auto]). Kept per item in the "item_icons" prefs (backed up).
 */
object ItemIcons {

    /** What an icon belongs to, and the icon it gets when nothing in its name matches */
    enum class Kind(val key: String, val fallback: String) {
        SHOP("shop", "shop"),
        CATEGORY("category", "receipt"),
        PROJECT("project", "code"),
    }

    const val PREFS = "item_icons"

    /** [name]'s icon: the one picked for it, or [auto]'s */
    fun icon(context: Context, kind: Kind, name: String): String =
        prefs(context).getString(prefKey(kind, name), null) ?: auto(kind, name)

    /** Whether [name]'s icon was picked by hand */
    fun picked(context: Context, kind: Kind, name: String): Boolean = prefs(context).contains(prefKey(kind, name))

    /** Keeps [icon] as [name]'s; null goes back to the guessed one */
    fun set(context: Context, kind: Kind, name: String, icon: String?) {
        prefs(context).edit().apply {
            if (icon == null) remove(prefKey(kind, name)) else putString(prefKey(kind, name), icon)
        }.apply()
        BackupManager.requestSync(context)
    }

    private fun prefKey(kind: Kind, name: String) = "${kind.key}:$name"

    /** Words that point to an icon, most telling first. Short ones (4 letters or fewer) must be a whole word (or its plural); longer ones can be part of one. */
    private val KEYWORDS: List<Pair<String, List<String>>> = listOf(
        "terminal" to listOf("cli", "terminal", "shell", "script", "scripts", "bot", "server", "daemon", "backend", "api", "tool"),
        "code" to listOf("app", "code", "coding", "web", "site", "website", "launcher", "dev", "android", "frontend"),
        "cafe" to listOf("cafe", "café", "coffee", "espresso", "starbucks", "barista", "roaster"),
        "bar" to listOf("bar", "pub", "brewery", "brewing", "liquor", "bottle", "bws", "dan murphy", "wine", "beer", "tavern", "cellar"),
        "restaurant" to listOf("dining", "restaurant", "takeaway", "take away", "food", "eats", "pizza", "burger", "sushi", "thai", "kitchen",
            "deliveroo", "menulog", "mcdonald", "kfc", "gelato", "bakery", "bistro", "noodle", "grill", "ramen", "dumpling"),
        "cart" to listOf("grocer", "groceries", "supermarket", "woolworths", "coles", "aldi", "iga", "harris farm", "fresh", "market", "costco"),
        "hospital" to listOf("health", "pharmacy", "chemist", "priceline", "medical", "doctor", "dental", "dentist", "clinic", "hospital", "physio"),
        "train" to listOf("transport", "opal", "train", "metro", "railway", "transit"),
        "bus" to listOf("bus"),
        "car" to listOf("uber", "taxi", "didi", "fuel", "petrol", "parking", "car", "toll", "linkt", "ampol", "shell", "bp"),
        "airport" to listOf("travel", "flight", "flights", "airline", "airlines", "airport", "qantas", "jetstar", "virgin"),
        "hotel" to listOf("hotel", "accommodation", "airbnb", "motel", "hostel"),
        "cinema" to listOf("cinema", "cinemas", "movie", "film", "entertainment", "netflix", "stan", "disney", "streaming", "theatre"),
        "music" to listOf("music", "spotify", "concert", "tickets"),
        "gym" to listOf("gym", "fitness"),
        "climbing" to listOf("climb", "climbing", "boulder", "bouldering"),
        "sports" to listOf("sport", "sports", "rebel"),
        "library" to listOf("book", "books", "library", "kindle", "audible", "news", "magazine"),
        "school" to listOf("education", "school", "course", "uni", "tafe", "tuition", "learn", "learning"),
        "pets" to listOf("pet", "vet", "petbarn"),
        "forest" to listOf("plant", "plants", "garden", "gardening", "nursery"),
        "home" to listOf("rent", "home", "utilities", "electricity", "energy", "gas", "water", "internet", "mobile", "telstra", "optus",
            "bunnings", "hardware", "furniture", "ikea", "household"),
        "card" to listOf("bank", "fee", "transfer", "credit", "card", "interest", "loan", "atm", "cash", "budget", "finance", "money"),
        "receipt" to listOf("bill", "bills", "subscription", "subscriptions", "insurance", "tax", "council", "google one", "icloud"),
        "mall" to listOf("shopping", "clothing", "clothes", "fashion", "kmart", "target", "myer", "david jones", "uniqlo", "jb hi", "electronics", "mall"),
        "heart" to listOf("gift", "gifts", "charity", "donation", "donations"),
    )

    /** An icon for [name] from the words in it; the [kind]'s own icon when none match */
    fun auto(kind: Kind, name: String): String {
        val text = name.lowercase(Locale.ROOT).replace("'", "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        if (text.isEmpty()) return kind.fallback
        val words = text.split(' ')
        // Shops and categories are rarely about code; "Shell" the petrol station isn't a terminal
        val lists = if (kind == Kind.PROJECT) KEYWORDS else KEYWORDS.filter { it.first != "terminal" && it.first != "code" }
        for ((icon, keywords) in lists) {
            if (keywords.any { matches(it, text, words) }) return icon
        }
        return kind.fallback
    }

    private fun matches(keyword: String, text: String, words: List<String>): Boolean = when {
        ' ' in keyword -> " $text ".contains(" $keyword")
        keyword.length <= 4 -> words.any { it == keyword || it == keyword + "s" || it == keyword + "es" }
        else -> words.any { keyword in it }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
