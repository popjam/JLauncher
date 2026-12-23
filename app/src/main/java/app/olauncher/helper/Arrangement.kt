package app.olauncher.helper

import android.content.Context
import app.olauncher.data.BackupManager

/**
 * How the pages are arranged, picked in Settings or by holding and dragging things into place: what
 * shows by the clock on Home, in which order and row, and where the clock is; which Stats Home cards
 * show and in which order, and where its bubble sits; each kind of stat page's cards. Anything new
 * shows, near where it would have been, until moved or hidden.
 */
object Arrangement {

    // --- By the clock ---

    const val WEATHER = "weather"
    const val SCREEN_TIME = "screenTime"
    const val MONEY = "money"
    const val LOCKDOWN = "lockdown"
    val HOME_ITEMS = listOf(WEATHER, SCREEN_TIME, LOCKDOWN, MONEY)

    /** Which of [HOME_ITEMS] sit in the row under the one beside the clock; money and lockdown do at first */
    fun underClock(context: Context): Set<String> {
        val saved = prefs(context).getString("$HOME.under", null)?.split(',')?.filter { it.isNotEmpty() }?.toSet() ?: return setOf(LOCKDOWN, MONEY)
        // Lockdown came later: it joins money's row unless it's been moved
        return if (LOCKDOWN !in prefs(context).getString("$HOME.order", "").orEmpty().split(',') && MONEY in saved) saved + LOCKDOWN else saved
    }

    fun setUnderClock(context: Context, keys: Set<String>) {
        prefs(context).edit().putString("$HOME.under", keys.joinToString(",")).apply()
        BackupManager.requestSync(context)
    }

    /**
     * Where the widgets by the clock were moved to (Settings › Home screen › Move widgets): the top left
     * of the row beside the clock (of the row under it when that's all there is), as fractions of the
     * home screen's width and height. Null while they sit by the clock.
     */
    fun widgetsAt(context: Context): Pair<Float, Float>? {
        // Kept, as Home reads it on every layout pass
        homeCache?.let { return it.widgetsAt }
        return homeLayout(context).widgetsAt
    }

    /** Home's clock and widget places, read once and dropped whenever the saved arrangement changes */
    private class HomeLayout(val clockAtBottom: Boolean, val widgetsAt: Pair<Float, Float>?)

    @Volatile private var homeCache: HomeLayout? = null
    private var watching = false
    /** Kept here: the preferences only hold listeners weakly */
    private val dropCache = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> homeCache = null }

    private fun homeLayout(context: Context): HomeLayout {
        val prefs = prefs(context)
        synchronized(this) {
            if (!watching) {
                watching = true
                prefs.registerOnSharedPreferenceChangeListener(dropCache)
            }
        }
        val at = if (!prefs.contains("$HOME.widgetsX")) null else prefs.getFloat("$HOME.widgetsX", 0f) to prefs.getFloat("$HOME.widgetsY", 0f)
        return HomeLayout(prefs.getBoolean("$HOME.clockBottom", false), at).also { homeCache = it }
    }

    fun setWidgetsAt(context: Context, at: Pair<Float, Float>?) {
        homeCache = null
        prefs(context).edit().apply {
            if (at == null) remove("$HOME.widgetsX").remove("$HOME.widgetsY")
            else putFloat("$HOME.widgetsX", at.first).putFloat("$HOME.widgetsY", at.second)
        }.apply()
        homeCache = null
        BackupManager.requestSync(context)
    }

    fun drawingAt(context: Context): Pair<Float, Float>? {
        val prefs = prefs(context)
        return if (!prefs.contains("$HOME.drawingX")) null else prefs.getFloat("$HOME.drawingX", 0f) to prefs.getFloat("$HOME.drawingY", 0f)
    }

    fun setDrawingAt(context: Context, at: Pair<Float, Float>?) {
        prefs(context).edit().apply {
            if (at == null) remove("$HOME.drawingX").remove("$HOME.drawingY")
            else putFloat("$HOME.drawingX", at.first).putFloat("$HOME.drawingY", at.second)
        }.apply()
        BackupManager.requestSync(context)
    }

    /** The clock at the bottom of the home screen rather than the top */
    fun clockAtBottom(context: Context): Boolean {
        homeCache?.let { return it.clockAtBottom }
        return homeLayout(context).clockAtBottom
    }

    fun setClockAtBottom(context: Context, bottom: Boolean) {
        homeCache = null
        prefs(context).edit().putBoolean("$HOME.clockBottom", bottom).apply()
        homeCache = null
        BackupManager.requestSync(context)
    }

    // --- Stats Home ---

    const val DAILY = "daily"
    const val TRENDS = "trends"
    const val REMEMBER = "remember"
    const val INSIGHTS = "insights"
    const val THIS_WEEK = "thisWeek"
    const val COMPARE = "compare"
    val STATS_HOME_CARDS = listOf(DAILY, TRENDS, REMEMBER, INSIGHTS, THIS_WEEK, COMPARE)

    /** Where Stats Home's bubble sits: bottom (0) or top (1), and start, centre or end */
    class Spot(val top: Boolean, val side: Int)

    val BUBBLE_SPOTS = listOf(false, true).flatMap { top -> (0..2).map { Spot(top, it) } }

    fun bubbleSpot(context: Context): Int = prefs(context).getInt("$STATS_HOME.bubble", 1).coerceIn(0, BUBBLE_SPOTS.lastIndex)

    fun setBubbleSpot(context: Context, spot: Int) {
        prefs(context).edit().putInt("$STATS_HOME.bubble", spot).apply()
        BackupManager.requestSync(context)
    }

    // --- Any list ---

    /** [all]'s keys in the order picked for [name], with any not placed yet near where they'd be in [all] */
    fun order(context: Context, name: String, all: List<String>): List<String> =
        merge(all, prefs(context).getString("$name.order", null)?.split(',').orEmpty())

    private fun saved(context: Context, name: String): List<String> =
        prefs(context).getString("$name.order", null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

    fun savedOrder(context: Context, name: String): List<String> = saved(context, name)

    fun saveDragged(context: Context, name: String, keys: List<String>) =
        save(context, name, dragged(saved(context, name), keys), hidden(context, name))

    fun dragged(saved: List<String>, keys: List<String>): List<String> = keys + saved.filter { it !in keys }

    fun hidden(context: Context, name: String): Set<String> =
        prefs(context).getString("$name.hidden", null)?.split(',')?.filter { it.isNotEmpty() }?.toSet().orEmpty()

    /** [all] in order without the hidden ones */
    fun shown(context: Context, name: String, all: List<String>) = hidden(context, name).let { h -> order(context, name, all).filter { it !in h } }

    fun save(context: Context, name: String, order: List<String>, hidden: Set<String>) {
        prefs(context).edit().putString("$name.order", order.joinToString(",")).putString("$name.hidden", hidden.joinToString(",")).apply()
        BackupManager.requestSync(context)
    }

    /**
     * Keeps the [saved] order of [natural]'s keys, dropping ones that are gone; one not in it yet goes
     * just after the key it follows in [natural] (or first), so new things turn up where they'd be.
     */
    fun merge(natural: List<String>, saved: List<String>): List<String> {
        val result = saved.filter { it in natural }.distinct().toMutableList()
        natural.forEachIndexed { i, key ->
            if (key in result) return@forEachIndexed
            val previous = natural.subList(0, i).lastOrNull { it in result }
            result.add(if (previous == null) 0 else result.indexOf(previous) + 1, key)
        }
        return result
    }

    /** Moves [key] in [order] to just before [before], or to the end for null */
    fun moved(order: List<String>, key: String, before: String?): List<String> {
        val rest = order.filter { it != key }.toMutableList()
        val at = before?.let { rest.indexOf(it) }?.takeIf { it >= 0 } ?: rest.size
        rest.add(at, key)
        return rest
    }

    /** Sets what's hidden in [name], keeping its order */
    fun setHidden(context: Context, name: String, hidden: Set<String>) {
        prefs(context).edit().putString("$name.hidden", hidden.joinToString(",")).apply()
        BackupManager.requestSync(context)
    }

    /** Every list's hidden keys, by the list's name; lists with nothing hidden are left out */
    fun allHidden(context: Context): Map<String, Set<String>> = hiddenByName(prefs(context).all)

    /** [allHidden] from the prefs' entries */
    fun hiddenByName(entries: Map<String, *>): Map<String, Set<String>> = entries.entries
        .filter { it.key.endsWith(".hidden") }
        .associate { (key, value) -> key.removeSuffix(".hidden") to (value as? String).orEmpty().split(',').filter { it.isNotEmpty() }.toSet() }
        .filterValues { it.isNotEmpty() }

    /** Puts every arrangement back as it first was */
    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
        BackupManager.requestSync(context)
    }

    const val HOME = "home"
    const val STATS_HOME = "statsHome"

    /** The stats list's rows (stats, Supplements, Projects, by id): only which are hidden is kept here */
    const val STATS_LIST = "statsList"

    const val LISTS_FOLDER = "folder.stats/lists"

    val LISTS = listOf("days", "places", "people", "shops", "categories")

    /** Supplements' page's cards, kept among the stat pages' */
    val SUPPLEMENTS_PAGE = statPage("SUPPLEMENTS")

    /** A kind of stat page's cards, by their titles */
    fun statPage(kind: String) = "statPage.$kind"

    const val PREFS = "arrangement"

    /** Cards renamed since their place was saved: (list, old key, new key) */
    private val RENAMED = listOf(Triple(statPage("MONEY"), "This month", "30 days"))

    @Volatile private var renamesDone = false

    /** A saved list [csv] with [old] as [new]; null when there's nothing to change */
    fun renamedKey(csv: String?, old: String, new: String): String? {
        val keys = csv?.split(',') ?: return null
        if (old !in keys) return null
        return keys.map { if (it == old) new else it }.distinct().joinToString(",")
    }

    fun applyRenames(context: Context) {
        if (renamesDone) return
        renamesDone = true
        moveLists(context)
        val prefs = context.getSharedPreferences(app.olauncher.tama.TamaCore.current.arrangementFile, Context.MODE_PRIVATE)
        val edit = prefs.edit()
        var changed = false
        RENAMED.forEach { (name, old, new) ->
            listOf("$name.order", "$name.hidden").forEach { key ->
                renamedKey(prefs.getString(key, null), old, new)?.let { edit.putString(key, it); changed = true }
            }
        }
        if (changed) {
            edit.apply()
            BackupManager.requestSync(context)
        }
    }

    fun moveLists(context: Context) {
        if (app.olauncher.tama.TamaCore.current.arrangementFile != PREFS) return
        val old = context.getSharedPreferences("list_pages", Context.MODE_PRIVATE)
        val (order, off) = ListOrder.moved(old.getString("order", null), old.getString("off", null), LISTS) ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains("$LISTS_FOLDER.order") && !prefs.contains("$LISTS_FOLDER.hidden")) {
            prefs.edit().putString("$LISTS_FOLDER.order", order.joinToString(",")).putString("$LISTS_FOLDER.hidden", off.joinToString(",")).commit()
        }
        old.edit().clear().apply()
        BackupManager.requestSync(context)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(app.olauncher.tama.TamaCore.current.arrangementFile, Context.MODE_PRIVATE).also { applyRenames(context) }
}
