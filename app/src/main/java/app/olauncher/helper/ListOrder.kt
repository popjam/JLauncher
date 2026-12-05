package app.olauncher.helper

/** The order of the list pages swiped through (Stats, Places, People, …), as pure rules */
object ListOrder {

    /**
     * Every list in [known] (the default order), arranged by [saved] (the order the user dragged them
     * to; ids no longer known are dropped). A list missing from [saved] (new in an update) goes in after
     * the list it follows by default, so it lands near its default place.
     */
    fun arranged(saved: List<String>, known: List<String>): List<String> = Arrangement.merge(known, saved)

    /**
     * The lists swiped through: [arranged], without those turned [off] — except [alwaysOn] (Stats), and
     * only those [available] (built and registered).
     */
    fun shown(saved: List<String>, off: Set<String>, known: List<String>, available: Set<String>, alwaysOn: String): List<String> =
        arranged(saved, known).filter { it in available && (it == alwaysOn || it !in off) }
}
