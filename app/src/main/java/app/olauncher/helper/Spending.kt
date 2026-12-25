package app.olauncher.helper

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import app.olauncher.data.MoodStore
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

object Spending {

    const val COMMBANK = "com.commbank.netbank"
    const val WALLET = "com.google.android.apps.walletnfcrel"

    /**
     * A purchase, or one added by hand ([manual]; a refund has negative [cents]). [mark] is it set by hand
     * as essential or not, and [groupRule] the same for everything in its [group]; without either, it's
     * essential when its category or shop reads like a need. [brandName] is the shop it counts as once
     * names that start the same, and ones merged by hand, are put together ([ShopGroups]).
     */
    class Purchase(
        val time: Long,
        val cents: Long,
        val source: String,
        val text: String,
        val key: String,
        val mark: Boolean? = null,
        val groupRule: Boolean? = null,
        /** A manual entry's category, if it was given one */
        val manualCategory: String? = null,
        val brandName: String? = null,
        from: Read? = null,
    ) {
        class Read(time: Long, manual: Boolean, text: String, manualCategory: String?) {
            val date: LocalDate by lazy(LazyThreadSafetyMode.PUBLICATION) { Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate() }

            val parsed: Pair<String, String?> by lazy(LazyThreadSafetyMode.PUBLICATION) {
                if (manual) text to manualCategory?.takeIf { it.isNotBlank() } else parseShop(text)
            }

            val usuallyEssential: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
                val words = listOfNotNull(parsed.second, parsed.first).joinToString(" ").lowercase()
                ESSENTIAL.any { it in words }
            }
        }

        private val read = from ?: Read(time, source == MANUAL, text, manualCategory)

        val date: LocalDate get() = read.date

        /** Added by hand rather than read from a notification */
        val manual: Boolean get() = source == MANUAL

        val merchant: String get() = read.parsed.first

        val category: String? get() = read.parsed.second

        /** The shop it counts as: [merchant], or the group it's in */
        val brand: String get() = brandName ?: merchant

        /** What a set of rules goes by: its category, or the shop when there isn't one */
        val group: String get() = category ?: merchant

        val usuallyEssential: Boolean get() = read.usuallyEssential

        /** Spent on needs, so left out of Money spent's total: as marked, else as its group is, else by its words */
        val essential: Boolean get() = mark ?: groupRule ?: usuallyEssential

        /** The same purchase as [other] (each is kept by its notification's key and time) */
        fun same(other: Purchase) = key == other.key && time == other.time

        internal fun copy(mark: Boolean? = this.mark, groupRule: Boolean? = this.groupRule, brandName: String? = this.brandName) =
            Purchase(time, cents, source, text, key, mark, groupRule, manualCategory, brandName, read)
    }

    /**
     * The shop and category in a notification's text. CommBank's "$12.45 spent at eBay on Shopping. So far
     * this month you've spent…" is "eBay" and "Shopping" (only the sentence it's in; its last " on " starts
     * the category); Google Wallet's "Milkrun Bella Vista · $12.34" is "Milkrun Bella Vista".
     */
    internal fun parseShop(text: String): Pair<String, String?> {
        SPENT_AT.find(text)?.let { at ->
            val rest = sentence(text.substring(at.range.last + 1))
            val on = rest.lastIndexOf(" on ", ignoreCase = true)
            val shop = (if (on > 0) rest.substring(0, on) else rest).trim()
            val category = if (on > 0) rest.substring(on + 4).trim().takeIf { it.isNotEmpty() } else null
            if (shop.isNotEmpty()) return shop to category
        }
        // Google Wallet: the shop is the title, the amount (and card) the text
        val parts = text.split(" · ").map { it.trim() }.filter { it.isNotEmpty() && it.lowercase() !in APP_NAMES }
        parts.firstOrNull { !AMOUNT.containsMatchIn(it) }?.let { return sentence(it) to null }
        parts.firstNotNullOfOrNull { AT_SHOP.find(it) }?.let { match -> sentence(match.groupValues[1]).takeIf { it.isNotEmpty() }?.let { return it to null } }
        return (parts.firstOrNull() ?: text).trim() to null
    }

    /** [text] up to the end of its first sentence, without the full stop */
    private fun sentence(text: String): String {
        val end = SENTENCE_END.find(text)?.range?.first ?: text.length
        return text.substring(0, end).trim().trimEnd('.').trim()
    }

    /**
     * What the old reading of [texts] called their groups and shops that the fixed one calls something
     * else ("Shopping. So far this month…" is now "Shopping"), old to new, so rules and subscription marks
     * saved under the old names can move: (groups, shops).
     */
    internal fun renames(texts: Collection<String>): Pair<Map<String, String>, Map<String, String>> {
        val groups = mutableMapOf<String, String>()
        val shops = mutableMapOf<String, String>()
        texts.distinct().forEach { text ->
            val match = OLD_SPENT_AT.find(text)
            val oldShop = match?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
                ?: text.split(" · ").filterNot { it.equals("CommBank", ignoreCase = true) }.joinToString(" · ").ifEmpty { text }
            val oldCategory = match?.groupValues?.get(2)?.trim()?.takeIf { it.isNotEmpty() }
            val (shop, category) = parseShop(text)
            if (oldShop != shop) shops[oldShop] = shop
            val oldGroup = oldCategory ?: oldShop
            val group = category ?: shop
            if (oldGroup != group) groups[oldGroup] = group
        }
        return groups to shops
    }

    /** [map]'s keys renamed by [renames], keeping one already under its new name */
    internal fun <V> renamed(map: Map<String, V>, renames: Map<String, String>): Map<String, V> {
        val result = map.filterKeys { it !in renames }.toMutableMap()
        map.filterKeys { it in renames }.forEach { (old, value) -> result.putIfAbsent(renames.getValue(old), value) }
        return result
    }

    fun moneyStat(data: MoodStore.Data): MoodStore.Stat? =
        data.stats.firstOrNull { stat -> NAMES.any { stat.name.contains(it, ignoreCase = true) } }

    fun isEnabled(context: Context) = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    /** Android's notification access list, where JLauncher can be switched on. */
    fun openSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** Whether the purchases have been read into memory, so reading them again is quick */
    fun isLoaded(): Boolean = parsedJson != null

    /** Newest first, from the last [KEEP_DAYS] days. */
    fun purchases(context: Context): List<Purchase> = synchronized(LOCK) {
        migrateNames(context)
        val prefs = prefs(context)
        val json = prefs.getString(KEY, null) ?: return emptyList()
        val rulesJson = prefs.getString(GROUP_RULES, null)
        val mergesJson = prefs.getString(MERGES, null)
        val apartJson = prefs.getString(APART, null)
        // Read once for each time they're saved: the same strings come back until they change
        if (json === parsedJson && rulesJson === parsedRules && mergesJson === parsedMerges && apartJson === parsedApart) return parsedPurchases
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val rules = groupRules(rulesJson)
        val read = List(array.length()) { array.getJSONObject(it) }.map {
            val base = Purchase(it.getLong("time"), it.getLong("cents"), it.getString("source"), it.optString("text"), it.optString("key"),
                if (it.has("essential")) it.getBoolean("essential") else null, null, it.optString("category").takeIf { c -> c.isNotEmpty() })
            base.copy(groupRule = rules[base.group])
        }
        val brands = ShopGroups.resolve(read.map { it.merchant }, merges(mergesJson), apart(apartJson))
        parsedPurchases = read.map { it.copy(brandName = brands[it.merchant]) }.sortedByDescending { it.time }
        parsedJson = json
        parsedRules = rulesJson
        parsedMerges = mergesJson
        parsedApart = apartJson
        return parsedPurchases
    }

    private var parsedJson: String? = null
    private var parsedRules: String? = null
    private var parsedMerges: String? = null
    private var parsedApart: String? = null
    private var parsedPurchases: List<Purchase> = emptyList()

    private var namesMigrated = false

    /** After restoring a backup from before the names were fixed: its rules and marks are moved over too */
    fun redoNameMigration(context: Context) {
        prefs(context).edit().remove(NAMES_FIXED).apply()
        namesMigrated = false
    }

    /**
     * Once: moves essential rules and subscription marks saved under the names the old reading leaked
     * ("Shopping. So far this month…") to the fixed names.
     */
    private fun migrateNames(context: Context) {
        if (namesMigrated) return
        namesMigrated = true
        val prefs = prefs(context)
        if (prefs.getBoolean(NAMES_FIXED, false)) return
        val array = prefs.getString(KEY, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
        val texts = array?.let { a -> List(a.length()) { a.getJSONObject(it) }.filter { it.optString("source") != MANUAL }.map { it.optString("text") } }.orEmpty()
        val (groups, shops) = renames(texts)
        val edit = prefs.edit().putBoolean(NAMES_FIXED, true)
        if (groups.isNotEmpty()) {
            val rules = groupRules(prefs.getString(GROUP_RULES, null))
            edit.putString(GROUP_RULES, JSONObject(renamed(rules, groups) as Map<*, *>).toString())
        }
        if (shops.isNotEmpty()) {
            prefs.getString(Subscriptions.MARKS, null)?.let { runCatching { JSONObject(it) }.getOrNull() }?.let { marks ->
                val map = marks.keys().asSequence().associateWith { marks.get(it) }
                edit.putString(Subscriptions.MARKS, JSONObject(renamed(map, shops) as Map<*, *>).toString())
            }
            prefs.getString(Subscriptions.DISMISSED, null)?.let { runCatching { JSONArray(it) }.getOrNull() }?.let { a ->
                val dismissed = List(a.length()) { a.getString(it) }.map { shops[it] ?: it }.distinct()
                edit.putString(Subscriptions.DISMISSED, JSONArray(dismissed).toString())
            }
        }
        edit.apply()
    }

    // --- Shops: names put together by hand, and kept apart ---

    private fun merges(json: String?): Map<String, String> {
        val o = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        return o.keys().asSequence().associateWith { o.getString(it) }
    }

    private fun apart(json: String?): Set<String> {
        val a = json?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptySet()
        return List(a.length()) { a.getString(it) }.toSet()
    }

    /** The shop names that count as [brand] */
    fun names(context: Context, brand: String): List<String> =
        purchases(context).filter { it.brand == brand }.map { it.merchant }.distinct().sorted()

    /** [names] count as the shop [into] is in from now on, under its name */
    fun mergeShops(context: Context, into: String, names: Collection<String>) {
        synchronized(LOCK) {
            val prefs = prefs(context)
            val merges = merges(prefs.getString(MERGES, null)).toMutableMap()
            // What was merged into one of them goes along
            val moving = names.toSet()
            merges.keys.filter { merges[it] in moving }.forEach { merges[it] = into }
            moving.filter { it != into }.forEach { merges[it] = into }
            prefs.edit().putString(MERGES, JSONObject(merges as Map<*, *>).toString())
                .putString(APART, JSONArray(apart(prefs.getString(APART, null)) - moving).toString()).apply()
        }
        app.olauncher.data.BackupManager.requestSync(context)
    }

    /** Each of [names] counts as a shop of its own again: not merged, nor grouped by how it starts */
    fun splitShops(context: Context, names: Collection<String>) {
        synchronized(LOCK) {
            val prefs = prefs(context)
            val set = names.toSet()
            val merges = merges(prefs.getString(MERGES, null)).filter { (name, into) -> name !in set && into !in set }
            prefs.edit().putString(MERGES, JSONObject(merges as Map<*, *>).toString())
                .putString(APART, JSONArray(apart(prefs.getString(APART, null)) + set).toString()).apply()
        }
        app.olauncher.data.BackupManager.requestSync(context)
    }

    // --- Deleting, and adding by hand ---

    /** A deleted purchase, kept so the notification showing it again doesn't bring it back */
    private class Deleted(val key: String, val time: Long, val cents: Long)

    private fun deleted(context: Context): List<Deleted> {
        val a = prefs(context).getString(DELETED, null)?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return List(a.length()) { a.getJSONObject(it) }.map { Deleted(it.optString("key"), it.getLong("time"), it.getLong("cents")) }
    }

    private fun saveDeleted(context: Context, list: List<Deleted>) {
        val cutoff = System.currentTimeMillis() - KEEP_DAYS * DAY_MS
        val array = JSONArray()
        list.filter { it.time >= cutoff }.forEach { array.put(JSONObject().put("key", it.key).put("time", it.time).put("cents", it.cents)) }
        prefs(context).edit().putString(DELETED, array.toString()).apply()
    }

    /** Whether a notification for [cents] (kept as [key], at [time], from [source]) is one deleted before */
    internal fun wasDeleted(deleted: List<Triple<String, Long, Long>>, key: String, time: Long, cents: Long): Boolean =
        deleted.any { (k, t, c) -> c == cents && (k == key || abs(t - time) < SAME_PURCHASE_MS) }

    fun delete(context: Context, purchase: Purchase) {
        synchronized(LOCK) {
            save(context, purchases(context).filterNot { it.same(purchase) })
            if (!purchase.manual) saveDeleted(context, deleted(context) + Deleted(purchase.key, purchase.time, purchase.cents))
        }
        apply(context, purchase.date, evenIfNone = true)
        app.olauncher.data.BackupManager.requestSync(context)
    }

    /** Puts a [delete]d purchase back */
    fun restore(context: Context, purchase: Purchase) {
        synchronized(LOCK) {
            val all = purchases(context)
            if (all.none { it.same(purchase) }) save(context, all + purchase)
            saveDeleted(context, deleted(context).filterNot { it.key == purchase.key && it.time == purchase.time })
        }
        apply(context, purchase.date)
        app.olauncher.data.BackupManager.requestSync(context)
    }

    /**
     * Adds [cents] spent (or, below 0, refunded) at [time] by hand, called [title] and in [category] if
     * given. It counts like any purchase. Returns it.
     */
    fun addManual(context: Context, cents: Long, title: String, category: String?, time: Long): Purchase {
        val purchase = Purchase(time, cents, MANUAL, title.take(MAX_TEXT), "manual:" + java.util.UUID.randomUUID(), manualCategory = category?.takeIf { it.isNotBlank() })
        synchronized(LOCK) { save(context, purchases(context) + purchase) }
        apply(context, purchase.date)
        app.olauncher.data.BackupManager.requestSync(context)
        return purchase
    }

    /** Every category purchases have had, the most spent first */
    fun categories(context: Context): List<String> =
        purchases(context).filter { it.category != null }.groupBy { it.category!! }.entries
            .sortedByDescending { (_, list) -> list.sumOf { it.cents } }.map { it.key }

    private fun groupRules(json: String?): Map<String, Boolean> {
        val rules = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        return rules.keys().asSequence().associateWith { rules.getBoolean(it) }
    }

    /** Marks one purchase as essential or not, or (null) back to how its group goes; its day's total follows */
    fun setEssential(context: Context, purchase: Purchase, essential: Boolean?) {
        synchronized(LOCK) {
            save(context, purchases(context).map {
                if (it.same(purchase)) it.copy(mark = essential) else it
            })
        }
        apply(context, purchase.date)
        app.olauncher.data.BackupManager.requestSync(context)
    }

    fun setGroupEssential(context: Context, group: String, essential: Boolean?) {
        synchronized(LOCK) {
            val rules = groupRules(prefs(context).getString(GROUP_RULES, null)).toMutableMap()
            if (essential == null) rules.remove(group) else rules[group] = essential
            prefs(context).edit().putString(GROUP_RULES, JSONObject(rules as Map<*, *>).toString()).apply()
        }
        val store = MoodStore(context)
        moneyStat(store.load())?.let { stat ->
            val all = purchases(context)
            val spent = all.filter { !it.essential }.groupBy { it.date }.mapValues { (_, bought) -> bought.sumOf { it.cents } }
            val dates = all.filter { it.group == group }.map { it.date }.distinct()
            store.setFaces(stat.id, dates.associateWith { faceFor(stat, spent[it] ?: 0L) }, sendIfSame = true)
        }
        app.olauncher.data.BackupManager.requestSync(context)
    }

    fun groupRules(context: Context): Map<String, Boolean> =
        prefs(context).getString(GROUP_RULES, null)?.let { text -> rulesCache.get(text) { groupRules(it) } }.orEmpty()

    private val rulesCache = ParsedCache<Map<String, Boolean>>()

    private fun noteUnread(context: Context, time: Long) = synchronized(LOCK) {
        val prefs = prefs(context)
        val times = prefs.getString(UNREAD, null)?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()
        if (time in times) return
        val kept = (times + time).filter { it > System.currentTimeMillis() - 14 * DAY_MS }.takeLast(30)
        prefs.edit().putString(UNREAD, kept.joinToString(",")).apply()
    }

    /** How many CommBank notifications with amounts couldn't be read as purchases since [time] */
    fun unreadSince(context: Context, time: Long) =
        prefs(context).getString(UNREAD, null)?.split(',')?.mapNotNull { it.toLongOrNull() }?.count { it >= time } ?: 0

    fun groupRule(context: Context, group: String): Boolean? = groupRules(context)[group]

    /** What [date] went on things that aren't essentials, which is what Money spent counts */
    fun totalCents(context: Context, date: LocalDate) = purchases(context).filter { it.date == date && !it.essential }.sumOf { it.cents }

    /** Each day's non-essential spending, from the purchases kept */
    fun dailyCents(context: Context): Map<LocalDate, Long> =
        purchases(context).filter { !it.essential }.groupBy { it.date }.mapValues { (_, list) -> list.sumOf { it.cents } }

    /** Since when purchases have been read: the oldest one kept, or null before any */
    fun trackedSince(context: Context): LocalDate? = purchases(context).minOfOrNull { it.date }

    fun record(context: Context, sbn: StatusBarNotification) {
        if (sbn.packageName !in SOURCES) return
        val notification = sbn.notification ?: return
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        read(context, sbn.packageName, listOf(title, body).filter { it.isNotBlank() }.joinToString(" · "), sbn.key, sbn.postTime)
    }

    internal fun read(context: Context, source: String, text: String, key: String, time: Long) {
        if (source == COMMBANK) {
            val alert = MoneyAlerts.read(text) ?: return
            if (alert.direction != MoneyAlerts.Direction.PURCHASE) {
                val lower = text.lowercase()
                if (alert.direction == MoneyAlerts.Direction.UNKNOWN && SKIP.none { it in lower }) noteUnread(context, time)
                MoneyMoves.record(context, alert, text, key, time, purchases(context).filter { it.source == WALLET }.map { it.cents to it.time })
                return
            }
        }
        val cents = purchaseCents(source, text) ?: return
        val purchase = Purchase(time, cents, source, MoneyAlerts.maskCard(text).take(MAX_TEXT), key)

        val date = synchronized(LOCK) {
            val all = purchases(context)
            if (all.any { it.key == purchase.key && it.cents == cents }) return
            if (all.any { it.source != purchase.source && it.cents == cents && abs(it.time - purchase.time) < SAME_PURCHASE_MS }) return
            if (wasDeleted(deleted(context).map { Triple(it.key, it.time, it.cents) }, purchase.key, purchase.time, cents)) return
            val cutoff = System.currentTimeMillis() - KEEP_DAYS * DAY_MS
            save(context, (all + purchase).filter { it.time >= cutoff })
            purchase.date
        }
        if (source == WALLET) MoneyMoves.dropPaidByCard(context, cents, time)
        apply(context, date)
    }

    fun apply(context: Context, date: LocalDate, evenIfNone: Boolean = false) {
        val store = MoodStore(context)
        val stat = moneyStat(store.load()) ?: return
        val bought = purchases(context).filter { it.date == date }
        if (!evenIfNone && bought.isEmpty()) return
        store.setFace(date, stat.id, dayFace(stat, bought))
    }

    internal fun dayFace(stat: MoodStore.Stat, bought: List<Purchase>): Int? =
        if (bought.isEmpty()) null else faceFor(stat, bought.filter { !it.essential }.sumOf { it.cents })

    /**
     * The face for spending [cents]. With a number in every label ("$0", "<$20", "$20–50", "$100+"), the
     * label whose range it falls in: "<" (or "under") labels end there, the rest start there. Without,
     * $0 is the happiest face and more steps down at [DEFAULT_STEPS] (a medicine's run left to right).
     */
    fun faceFor(stat: MoodStore.Stat, cents: Long): Int {
        val amount = cents / 100.0
        val row = MoodStore.facesFor(stat.scale).let { if (stat.inverted) it.reversed() else it }
        val numbers = stat.labels.map { NUMBER.find(it.replace(",", ""))?.value?.toDoubleOrNull() }
        if (stat.labels.size == row.size && numbers.all { it != null }) {
            val places = row.indices.sortedBy { numbers[it]!! }
            var chosen = places.first()
            places.forEachIndexed { rank, place ->
                val label = stat.labels[place].lowercase()
                val matches = if (UP_TO.any { it in label }) {
                    if (rank == 0) true
                    else {
                        val previous = places[rank - 1]
                        val before = numbers[previous]!!
                        // After an exact amount like "$0" it starts just above it, otherwise at it
                        if (isExact(stat.labels[previous])) amount > before else amount >= before
                    }
                } else amount >= numbers[place]!!
                if (matches) chosen = place
            }
            return row[chosen]
        }
        val leastFirst = if (stat.medicine) row else row.sorted()
        val steps = DEFAULT_STEPS.getValue(row.size)
        return leastFirst[steps.indexOfLast { amount >= it }.coerceAtLeast(0)]
    }

    private fun isExact(label: String): Boolean {
        val lower = label.lowercase()
        return UP_TO.none { it in lower } && '+' !in lower && NUMBER.findAll(label.replace(",", "")).count() == 1 && "-" !in lower && "–" !in lower
    }

    internal fun purchaseCents(source: String, text: String): Long? {
        if (source == COMMBANK) return MoneyAlerts.read(text)?.takeIf { it.direction == MoneyAlerts.Direction.PURCHASE }?.cents
        val lower = text.lowercase()
        if (SKIP.any { it in lower }) return null
        val match = AMOUNT.find(text) ?: return null
        val dollars = match.groupValues[1].replace(",", "").toLongOrNull() ?: return null
        val cents = match.groupValues[2].takeIf { it.isNotEmpty() }?.toLongOrNull() ?: 0
        return (dollars * 100 + cents).takeIf { it > 0 }
    }

    private fun save(context: Context, purchases: List<Purchase>) {
        val array = JSONArray()
        purchases.forEach {
            val entry = JSONObject().put("time", it.time).put("cents", it.cents).put("source", it.source).put("text", it.text).put("key", it.key)
            it.mark?.let { mark -> entry.put("essential", mark) }
            it.manualCategory?.let { category -> entry.put("category", category) }
            array.put(entry)
        }
        // In memory at once (so the totals worked out next read it), on disk soon after
        prefs(context).edit().putString(KEY, array.toString()).apply()
    }

    /** The most to spend a week (from the day weeks start on, leaving out essentials), or 0 for none */
    fun weekLimitCents(context: Context) = prefs(context).getLong(WEEK_LIMIT, 0L)

    fun setWeekLimitCents(context: Context, cents: Long) = prefs(context).edit().putLong(WEEK_LIMIT, cents.coerceAtLeast(0)).apply()

    /** Whether a week's leftover (or overspend) is added to (or taken from) the next week's limit */
    fun carryOver(context: Context) = prefs(context).getBoolean(CARRY, false)

    /** Turning it on starts counting from this week, so weeks before don't bring a surplus or debt with them */
    fun setCarryOver(context: Context, on: Boolean) {
        if (on == carryOver(context)) return
        prefs(context).edit().putBoolean(CARRY, on)
            .putString(CARRY_SINCE, app.olauncher.helper.Week.start(LocalDate.now()).toString()).apply()
    }

    /** Counts the carry-over from this week, after the week's start day has changed */
    fun restartCarry(context: Context) {
        if (carryOver(context)) prefs(context).edit().putString(CARRY_SINCE, Week.start(LocalDate.now()).toString()).apply()
    }

    /** Whether what's left this week shows on the home screen, under the mood */
    fun showOnHome(context: Context) = prefs(context).getBoolean(ON_HOME, true)

    fun setShowOnHome(context: Context, on: Boolean) = prefs(context).edit().putBoolean(ON_HOME, on).apply()

    /** The non-essential spending in the week from [monday] */
    fun weekSpentCents(daily: Map<LocalDate, Long>, monday: LocalDate) = (0..6L).sumOf { daily[monday.plusDays(it)] ?: 0L }

    /**
     * What the week from [monday] can spend: the limit, and with [carryOver] plus what each week before
     * left unspent, or less what it went over by.
     */
    fun allowanceCents(context: Context, monday: LocalDate, daily: Map<LocalDate, Long> = dailyCents(context)): Long {
        val since = if (carryOver(context)) prefs(context).getString(CARRY_SINCE, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } else null
        return allowanceCents(weekLimitCents(context), since, monday, daily)
    }

    /**
     * The week from [monday]'s allowance: [limit], and when carrying over since the week of [carrySince],
     * plus each week's leftover before it (or less what it went over by).
     */
    fun allowanceCents(limit: Long, carrySince: LocalDate?, monday: LocalDate, daily: Map<LocalDate, Long>): Long {
        if (carrySince == null) return limit
        var allowance = limit
        var week: LocalDate = carrySince
        while (week < monday) {
            allowance = limit + allowance - weekSpentCents(daily, week)
            week = week.plusWeeks(1)
        }
        return allowance
    }

    /** This week's allowance and what's left of it (below 0 when over), or null without a limit */
    fun thisWeek(context: Context): Pair<Long, Long>? {
        if (weekLimitCents(context) <= 0) return null
        val daily = dailyCents(context)
        val monday = app.olauncher.helper.Week.start(LocalDate.now())
        val allowance = allowanceCents(context, monday, daily)
        return allowance to allowance - weekSpentCents(daily, monday)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val LOCK = Any()
    private const val PREFS = "spending"
    private const val KEY = "purchases"
    private const val WEEK_LIMIT = "week_limit"
    private const val GROUP_RULES = "group_rules"
    private const val UNREAD = "unread"
    private const val CARRY = "carry_over"
    private const val CARRY_SINCE = "carry_since"
    private const val ON_HOME = "on_home"
    private const val MERGES = "shop_merges"
    private const val APART = "shop_apart"
    private const val DELETED = "deleted"
    internal const val NAMES_FIXED = "names_fixed"
    const val MANUAL = "manual"
    private const val KEEP_DAYS = 400L
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val SAME_PURCHASE_MS = 15 * 60 * 1000L
    private const val MAX_TEXT = 140
    private val SOURCES = setOf(COMMBANK, WALLET)
    private val NAMES = listOf("money", "spen")
    private val ESSENTIAL = listOf("grocer", "supermarket", "health", "medical", "pharmac", "chemist", "doctor", "dental", "woolworths", "coles", "aldi", "iga")
    private val AMOUNT = Regex("""\$\s?(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d{2}))?""")
    private val SPENT_AT = Regex("""\bspent at\s+""", RegexOption.IGNORE_CASE)
    /** How shops were read before: it kept what followed the shop's sentence */
    private val OLD_SPENT_AT = Regex("""spent at (.+?)(?: on (.+?))?\.?$""", RegexOption.IGNORE_CASE)
    private val AT_SHOP = Regex("""\$\s?[\d,]+(?:\.\d{2})?\s+at\s+(.+)""", RegexOption.IGNORE_CASE)
    /** A full stop before more words (or at the end), or the " · " between a notification's title and text */
    private val SENTENCE_END = Regex("""\.(?=\s|$)|\s·\s|[!\n]""")
    private val APP_NAMES = setOf("commbank", "google wallet", "wallet", "google pay")
    private val NUMBER = Regex("""\d+(?:\.\d+)?""")
    private val UP_TO = listOf("<", "under", "less", "up to")

    private val SKIP = listOf(
        "refund", "received", "receive", "deposit", "credited", "credit of", "declined", "unsuccessful", "failed",
        "reversed", "reversal", "cashback", "cash back", "offer", "reward", "bonus", "interest", "salary",
        "sent you", "paid you", "into your", "save ", "saving", "win ", "chance",
    )

    /** Where each step up in spending starts, in dollars, for 2, 3 and 5 faces */
    private val DEFAULT_STEPS = mapOf(
        2 to listOf(0.0, 0.01),
        3 to listOf(0.0, 0.01, 50.0),
        5 to listOf(0.0, 0.01, 20.0, 50.0, 100.0),
    )
}

class SpendingListener : NotificationListenerService() {

    companion object {
        @Volatile private var ref: java.lang.ref.WeakReference<SpendingListener>? = null
        var running: SpendingListener?
            get() = ref?.get()
            private set(value) {
                ref = value?.let { java.lang.ref.WeakReference(it) }
            }
    }

    private var music: MusicTracker? = null
    private var wifi: WifiWatcher? = null
    private var steps: StepWatcher? = null
    private var places: PlaceWatcher? = null
    private var battery: BatteryWatcher? = null

    private val worker = InOrder(java.util.concurrent.Executors.newSingleThreadExecutor())

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        NotificationCounts.changed()
        val key = sbn?.key ?: return
        val context = applicationContext
        if (sbn.isOngoing || !NotificationHistory.on(context)) return
        worker.run({ NotificationHistory.removed(context, key, reason) })
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        NotificationCounts.changed()
        val context = applicationContext
        worker.run({
            Workload.track(context, Workload.NOTIFICATIONS) {
                runCatching { Spending.record(context, sbn) }
                runCatching { People.record(context, sbn) }
                runCatching { NotificationHistory.posted(context, sbn, rankingMap) }
            }
        })
    }

    override fun onListenerConnected() {
        running = this
        Week.load(applicationContext)
        Tracking.listenerConnected(applicationContext)
        NotificationCounts.source = { activeNotifications }
        val context = applicationContext
        val showing = runCatching { activeNotifications.orEmpty().toList() }.getOrNull()
        if (showing != null) {
            val ranking = runCatching { currentRanking }.getOrNull()
            worker.each(showing) { Spending.record(context, it) }
            worker.run({ NotificationHistory.connected(context, showing, ranking) })
        }
        music?.stop()
        music = MusicTracker(applicationContext, ComponentName(this, SpendingListener::class.java)).also { it.start() }
        stopWifi()
        wifi = WifiWatcher(applicationContext).also { watcher -> worker.run({ watcher.start() }) }
        steps?.stop()
        steps = StepWatcher(applicationContext).also { it.start() }
        places?.stop()
        places = PlaceWatcher(applicationContext).also { it.start() }
        battery?.stop()
        battery = BatteryWatcher(applicationContext).also { it.start() }
    }

    private fun stopWifi() {
        wifi?.let { watcher -> worker.run({ watcher.stop() }) }
        wifi = null
    }

    override fun onListenerDisconnected() {
        running = null
        NotificationCounts.source = null
        Tracking.listenerDisconnected(applicationContext)
        music?.stop()
        music = null
        stopWifi()
        steps?.stop()
        steps = null
        places?.stop()
        places = null
        battery?.stop()
        battery = null
    }

    override fun onDestroy() {
        NotificationCounts.source = null
        battery?.stop()
        battery = null
        places?.stop()
        places = null
        steps?.stop()
        steps = null
        music?.stop()
        music = null
        stopWifi()
        super.onDestroy()
    }
}
