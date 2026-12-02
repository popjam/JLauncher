package app.olauncher.helper

/**
 * Which shop names count as one shop. Names that start the same are grouped by themselves ("Milkrun Bella
 * Vista" and "Milkrun Newtown" are "Milkrun"), after case, punctuation and trailing store numbers, states
 * and "Pty Ltd" are set aside. On top of that, names merged by hand go with the shop they were merged into,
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
            return auto[name] ?: name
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

    /** [name] as compared: lower case, no punctuation, without trailing store numbers, states, "Pty Ltd" and the like */
    fun normalise(name: String): String = words(name).joinToString(" ") { it.key }

    /** A word of a name: as compared, and as written */
    private class Word(val key: String, val written: String)

    private fun words(name: String): List<Word> {
        val list = name.trim().split(Regex("\\s+")).mapNotNull { written ->
            val key = written.lowercase().replace("&", "and").filter { it.isLetterOrDigit() }
            if (key.isEmpty()) null else Word(key, written)
        }.toMutableList()
        while (list.size > 1 && isNoise(list.last().key)) list.removeAt(list.lastIndex)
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

    /** Words many different shops start with, so they don't group shops on their own */
    private val COMMON = setOf(
        "the", "a", "an", "cafe", "caffe", "coffee", "bar", "pub", "hotel", "restaurant", "pizza", "sushi", "kitchen", "bakery", "shop",
        "store", "market", "markets", "my", "mr", "mrs", "dr", "st", "saint", "new", "old", "big", "little", "top", "best", "royal",
        "grand", "golden", "red", "blue", "green", "black", "white", "house", "club", "bistro", "express", "city", "north", "south",
        "east", "west", "central", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "sp", "sq", "paypal",
        "eftpos", "visa", "the", "thai", "indian", "chinese", "italian", "japanese", "korean", "vietnamese", "asian", "fresh", "good",
    )
}
