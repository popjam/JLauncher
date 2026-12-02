package app.olauncher.helper

/**
 * Which shop names count as one shop. Names that start the same are grouped by themselves ("Milkrun Bella
 * Vista" and "Milkrun Newtown" are "Milkrun"), after case, punctuation and trailing store numbers, states,
 * "Pty Ltd" and suburbs are set aside, so a shop seen at one branch is "Milkrun" too. On top of that, names merged by hand go with the shop they were merged into,
 * and names split apart by hand stay on their own. No Android in here, so it's unit-tested.
 */
object ShopGroups {

    /**
     * Each of [names] with the shop it counts as: [merges] (a name to another name of the shop it was merged
     * into) first, then the names that start the same, except those kept [apart].
     */
    fun resolve(names: Collection<String>, merges: Map<String, String> = emptyMap(), apart: Set<String> = emptySet()): Map<String, String> {
        val distinct = names.distinct()
        val auto = autoGroups(distinct.filter { it !in apart })
        fun groupOf(name: String, seen: Set<String>): String {
            val into = merges[name]
            if (into != null && into != name && into !in seen) return groupOf(into, seen + name)
            return auto[name] ?: if (name in apart) name else ownName(name)
        }
        return distinct.associateWith { groupOf(it, emptySet()) }
    }

    /** Each of [names] with the shop it's grouped into by how it starts; one that starts like no other stays as it is */
    fun autoGroups(names: Collection<String>): Map<String, String> {
        val words = names.distinct().associateWith { words(it) }.filterValues { it.isNotEmpty() }
        val result = mutableMapOf<String, String>()
        val keys = words.mapValues { (name, own) ->
            // The fewest words it shares with another name, if that's enough to tell a shop by
            val others = words.filterKeys { it != name }.values
            (1..own.size).firstOrNull { k ->
                val prefix = own.take(k)
                others.any { it.size >= k && it.take(k).map { w -> w.key } == prefix.map { w -> w.key } } &&
                    tellsShop(prefix.map { it.key }, words.values.any { it.map { w -> w.key } == prefix.map { w -> w.key } })
            }?.let { k -> own.take(k).map { it.key } }
        }
        keys.entries.filter { it.value != null }.groupBy({ it.value!! }, { it.key }).forEach { (prefix, members) ->
            val name = displayName(prefix, members, words)
            members.forEach { result[it] = name }
        }
        return result
    }

    /** A shop on its own: [name] without its suburb ("Aldi Marrickville" is "Aldi"), else as it is */
    private fun ownName(name: String): String {
        val short = words(name)
        if (short.isEmpty() || short.size == words(name, dropSuburb = false).size) return name
        return short.joinToString(" ") { it.written }.trimEnd(',', '.', '-')
    }

    /** [name] as compared: lower case, no punctuation, without trailing store numbers, states, "Pty Ltd" and the like */
    fun normalise(name: String): String = words(name).joinToString(" ") { it.key }

    /** A word of a name: as compared, and as written */
    private class Word(val key: String, val written: String)

    private fun words(name: String, dropSuburb: Boolean = true): List<Word> {
        val list = name.trim().split(Regex("\\s+")).mapNotNull { written ->
            val key = written.lowercase().replace("&", "and").filter { it.isLetterOrDigit() }
            if (key.isEmpty()) null else Word(key, written)
        }.toMutableList()
        while (list.size > 1 && isNoise(list.last().key)) list.removeAt(list.lastIndex)
        // A branch's suburb at the end goes too, when what's left still tells the shop
        for (n in minOf(3, list.size - 1) downTo 1) {
            val tail = list.takeLast(n).joinToString("") { it.key }
            val rest = list.dropLast(n)
            if (dropSuburb && tail in SUBURB_KEYS && tellsShop(rest.map { it.key }, true)) return rest
        }
        return list
    }

    private fun isNoise(word: String) = word.all { it.isDigit() } || word in NOISE || (word.length > 1 && word[0] == 'n' && word.drop(1).all { it.isDigit() })

    /** Whether shops sharing [prefix] are one shop: two words, or one that isn't a common word */
    private fun tellsShop(prefix: List<String>, isWholeName: Boolean): Boolean {
        if (prefix.size >= 2) return true
        val word = prefix.single()
        if (word in COMMON || word.all { it.isDigit() }) return false
        return word.length >= 4 || (isWholeName && word.length >= 2)
    }

    /** The group's name: a member that's just the shared words, else those words as one of them writes them */
    private fun displayName(prefix: List<String>, members: List<String>, words: Map<String, List<Word>>): String {
        val exact = members.filter { words.getValue(it).map { w -> w.key } == prefix }
        val pick = exact.minWithOrNull(compareBy({ it.isShouting() }, { it.length }, { it }))
        if (pick != null) return words.getValue(pick).joinToString(" ") { it.written }.trimEnd(',', '.', '-')
        val source = members.minWithOrNull(compareBy({ it.isShouting() }, { it.length }, { it }))!!
        return words.getValue(source).take(prefix.size).joinToString(" ") { it.written }.trimEnd(',', '.', '-')
    }

    private fun String.isShouting() = any { it.isLetter() } && none { it.isLowerCase() }

    /** Words at the end of a shop's name that only say which branch or company it is */
    private val NOISE = setOf(
        "nsw", "vic", "qld", "wa", "sa", "tas", "act", "nt", "au", "aus", "australia", "pty", "ltd", "limited", "inc", "co", "online",
    )

    /** Suburbs and cities a branch is often named after (Sydney's most), as compared: lower case, no spaces */
    private val SUBURB_KEYS = listOf(
        "Sydney", "Melbourne", "Brisbane", "Perth", "Adelaide", "Hobart", "Canberra", "Darwin", "Newcastle", "Wollongong", "Gold Coast",
        "CBD", "Sydney CBD", "Town Hall", "Wynyard", "Martin Place", "Circular Quay", "Central", "Haymarket", "The Rocks", "Darling Harbour",
        "Barangaroo", "Pyrmont", "Ultimo", "Chippendale", "Redfern", "Waterloo", "Zetland", "Alexandria", "Rosebery", "Mascot",
        "Surry Hills", "Darlinghurst", "Potts Point", "Kings Cross", "Paddington", "Woollahra", "Edgecliff", "Double Bay", "Rose Bay",
        "Bondi", "Bondi Junction", "Bondi Beach", "Bronte", "Coogee", "Randwick", "Kensington", "Kingsford", "Maroubra", "Eastgardens",
        "Newtown", "Enmore", "Erskineville", "St Peters", "Sydenham", "Tempe", "Marrickville", "Dulwich Hill", "Petersham", "Stanmore",
        "Camperdown", "Glebe", "Annandale", "Leichhardt", "Lilyfield", "Rozelle", "Balmain", "Drummoyne", "Five Dock", "Haberfield",
        "Ashfield", "Summer Hill", "Lewisham", "Burwood", "Strathfield", "Concord", "Rhodes", "Homebush", "Olympic Park", "Ashbury",
        "Canterbury", "Campsie", "Earlwood", "Bankstown", "Hurstville", "Kogarah", "Rockdale", "Arncliffe", "Wolli Creek", "Sutherland",
        "Miranda", "Cronulla", "Caringbah", "Parramatta", "Westmead", "Merrylands", "Auburn", "Lidcombe", "Granville", "Blacktown",
        "Penrith", "Liverpool", "Campbelltown", "Castle Hill", "Bella Vista", "Baulkham Hills", "Norwest", "Rouse Hill", "Kellyville",
        "Epping", "Eastwood", "Ryde", "Top Ryde", "Macquarie Park", "Macquarie Centre", "Chatswood", "North Sydney", "Crows Nest",
        "St Leonards", "Neutral Bay", "Mosman", "Cremorne", "Lane Cove", "Artarmon", "Willoughby", "Hornsby", "Wahroonga", "Pymble",
        "Gordon", "Lindfield", "Roseville", "Manly", "Dee Why", "Brookvale", "Warringah", "Mona Vale", "Fitzroy", "Collingwood",
        "Carlton", "Richmond", "South Yarra", "St Kilda", "Fortitude Valley", "South Bank", "Fremantle", "Salamanca", "Battery Point",
    ).map { it.lowercase().filter { c -> c.isLetterOrDigit() } }.toSet()

    /** Words many different shops start with, so they don't group shops on their own */
    private val COMMON = setOf(
        "the", "a", "an", "cafe", "caffe", "coffee", "bar", "pub", "hotel", "restaurant", "pizza", "sushi", "kitchen", "bakery", "shop",
        "store", "market", "markets", "my", "mr", "mrs", "dr", "st", "saint", "new", "old", "big", "little", "top", "best", "royal",
        "grand", "golden", "red", "blue", "green", "black", "white", "house", "club", "bistro", "express", "city", "north", "south",
        "east", "west", "central", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "sp", "sq", "paypal",
        "eftpos", "visa", "the", "thai", "indian", "chinese", "italian", "japanese", "korean", "vietnamese", "asian", "fresh", "good",
    )
}
