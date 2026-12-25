package app.olauncher.assistant

import android.content.Context
import app.olauncher.assistant.AssistantRules.Guard
import app.olauncher.data.MoodStore
import app.olauncher.helper.Lists
import app.olauncher.helper.Arrangement
import app.olauncher.helper.PeopleList
import app.olauncher.helper.Places
import app.olauncher.helper.Spending
import app.olauncher.helper.allStats
import app.olauncher.ui.Folder
import app.olauncher.ui.ListPages
import app.olauncher.ui.ListSources
import app.olauncher.ui.ProjectFolders
import app.olauncher.ui.ProjectRegistry
import app.olauncher.ui.RowLooks
import app.olauncher.ui.RowTitles
import app.olauncher.ui.StatFragment
import org.json.JSONArray
import org.json.JSONObject

internal object AssistantCards {

    private const val FILE = "assistant_cards"

    fun seen(context: Context, page: String, keys: List<String>) {
        if (app.olauncher.tama.TamaCore.current.arrangementFile != Arrangement.PREFS) return
        val text = keys.joinToString("\n")
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (p.getString(page, null) != text) p.edit().putString(page, text).apply()
    }

    fun all(context: Context): Map<String, List<String>> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it.split('\n').filter { s -> s.isNotEmpty() } } }
            .toMap().toSortedMap()

    fun shown(context: Context, key: String): String = if (Lists.pages(context)) RowTitles.ofKey(context, key) else key.substringBefore('#')

    fun title(context: Context, page: String): String {
        if (page == Arrangement.STATS_HOME) return "Stats"
        if (page.startsWith("statPage.")) {
            val id = page.removePrefix("statPage.")
            return MoodStore(context).load().stat(id)?.name?.let { "$it page" } ?: "Stat page ${id.lowercase()}"
        }
        return CardNames.title(page)
    }
}

internal object CardNames {
    fun title(page: String): String {
        val words = page.removePrefix("page.").split('.', '_').filter { it.isNotEmpty() }.joinToString(" ")
        return words.replaceFirstChar { it.uppercase() } + " page"
    }

    fun find(pages: Map<String, String>, words: String): String? {
        val w = words.trim().lowercase()
        return pages.keys.firstOrNull { it.lowercase() == w }
            ?: pages.entries.firstOrNull { it.value.lowercase() == w || it.value.lowercase().removeSuffix(" page") == w }?.key
    }

    fun card(keys: List<String>, words: String, shown: (String) -> String = { it }): String? {
        val w = words.trim().lowercase()
        return keys.firstOrNull { it.lowercase() == w } ?: keys.firstOrNull { it.substringBefore('#').lowercase() == w }
            ?: keys.firstOrNull { shown(it).lowercase() == w }
    }
}

internal object ListOps : OpArea {

    const val STATS = Arrangement.STATS_LIST
    val PLACES = ListSources.arrangeName(ListPages.PLACES)
    val PEOPLE = ListSources.arrangeName(ListPages.PEOPLE)
    val PROJECTS = ListSources.arrangeName(ListPages.PROJECTS)
    val SHOPS = ListSources.arrangeName(ListPages.SHOPS)
    val CATEGORIES = ListSources.arrangeName(ListPages.CATEGORIES)

    class ListDef(val id: String, val name: String, val rows: () -> List<Pair<String, String>>)

    private fun folders(context: Context): List<ListDef> {
        val out = mutableListOf<ListDef>()
        fun walk(folder: Folder, trail: String) {
            if (folder.kind !is Folder.Kind.Children && folder.kind !is Folder.Kind.Custom) return
            if (folder.kind is Folder.Kind.Children) out += ListDef(ProjectFolders.arrangeName(folder.path), trail) {
                folder.children.map { it.name to runCatching { it.title(context) }.getOrDefault(it.name) }
            }
            folder.children.forEach { child -> walk(child, trail + " › " + runCatching { child.title(context) }.getOrDefault(child.name)) }
        }
        ProjectRegistry.upgraded.forEach { p -> ProjectFolders.find(p.id)?.let { walk(it, p.name) } }
        return out
    }

    fun defs(context: Context, withPeople: Boolean): List<ListDef> {
        val purchases by lazy { Spending.purchases(context) }
        return listOfNotNull(
            ListDef(STATS, "Stats") {
                val names = context.allStats(MoodStore(context).load()).associate { it.id to it.name }
                StatFragment.pageIds(context).map { it to (names[it] ?: if (it == MoodStore.SUPPLEMENTS) "Supplements" else it) }
            },
            ListDef(PLACES, "Places") { Places.all(context).map { it.id.toString() to it.name } },
            if (withPeople) ListDef(PEOPLE, "People") { PeopleList.names(ListSources.peopleDays(context)).entries.sortedBy { it.value.lowercase() }.map { it.key to it.value } } else null,
            ListDef(PROJECTS, "Projects") { ProjectRegistry.upgraded.map { it.id to it.name } },
            ListDef(SHOPS, "Shops") { ListSources.shopKeys(purchases).map { it to it } },
            ListDef(CATEGORIES, "Categories") { ListSources.categoryKeys(context, purchases).map { it to it } },
        ) + folders(context)
    }

    fun rowObj(context: Context, list: String, key: String, name: String) = JSONObject()
        .put("key", key).put("name", shown(context, list, key, name)).put("hidden", key in Arrangement.hidden(context, list)).apply {
            if (optString("name") != name) put("was", name)
        }

    private fun shown(context: Context, list: String, key: String, name: String) = RowLooks.name(context, RowLooks.inList(context, list, key), name)

    fun rows(context: Context, def: ListDef): JSONArray = JSONArray(Arrangement.order(context, def.id, def.rows().map { it.first }).let { order ->
        val names = def.rows().toMap()
        order.map { hashed(rowObj(context, def.id, it, names[it] ?: it)) }
    })

    fun state(context: Context): JSONObject {
        val lists = JSONArray()
        defs(context, false).forEach { d ->
            runCatching { lists.put(JSONObject().put("id", d.id).put("name", d.name).put("rows", rows(context, d))) }
        }
        val cards = JSONArray()
        AssistantCards.all(context).forEach { (page, keys) ->
            val hidden = Arrangement.hidden(context, page)
            cards.put(JSONObject().put("id", page).put("name", AssistantCards.title(context, page))
                .put("cards", JSONArray(keys.map { JSONObject().put("key", it).put("name", AssistantCards.shown(context, it)).put("hidden", it in hidden) })))
        }
        return JSONObject().put("lists", lists).put("cards", cards).put("locks", RowLockOps.state(context))
    }

    fun people(context: Context): JSONObject {
        val d = ListDef(PEOPLE, "People") { PeopleList.names(ListSources.peopleDays(context)).entries.sortedBy { it.value.lowercase() }.map { it.key to it.value } }
        return JSONObject().put("list", PEOPLE).put("people", rows(context, d))
    }

    fun projects(context: Context): JSONObject {
        val d = ListDef(PROJECTS, "Projects") { ProjectRegistry.upgraded.map { it.id to it.name } }
        val rows = rows(context, d)
        for (i in 0 until rows.length()) rows.getJSONObject(i).let { r -> r.put("id", r.getString("key")) }
        return JSONObject().put("list", PROJECTS).put("projects", rows)
    }

    private fun listDef(c: Ctx): ListDef {
        val id = c.str("list")
        val all = defs(c.context, true)
        return all.firstOrNull { it.id == id } ?: all.firstOrNull { it.name.equals(id, true) || it.id.removePrefix("list.").equals(id, true) }
            ?: AssistantRules.missing("There's no list called $id on the phone.")
    }

    private fun row(c: Ctx, def: ListDef, key: String): Pair<String, String> =
        def.rows().let { rows ->
            rows.firstOrNull { it.first == key } ?: rows.firstOrNull { (k, name) -> shown(c.context, def.id, k, name).equals(key, true) } ?: rows.firstOrNull { it.second.equals(key, true) }
        }
            ?: AssistantRules.missing("That row isn't in ${def.name}.")

    fun found(c: Ctx): Triple<String, String, String> = listDef(c).let { d -> row(c, d, c.str("key")).let { (key, name) -> Triple(d.id, key, name) } }

    fun row(c: Ctx): List<RowRef> = found(c).let { (list, key, name) -> listOf(RowRef(list, key, name)) }

    private fun whenHiding(rows: (Ctx) -> List<RowRef>) = Locks.split(
        { c -> if (c.bool("hidden")) rows(c) else emptyList() },
        { c, _ -> if (c.bool("hidden")) emptyList() else rows(c) },
    )

    private fun foundCard(c: Ctx): Pair<String, String> {
        val (page, keys) = cardPage(c)
        return page to (CardNames.card(keys, c.str("card")) { AssistantCards.shown(c.context, it) }
            ?: AssistantRules.missing("That card isn't on ${AssistantCards.title(c.context, page)}."))
    }

    private const val ROW = "row"
    private const val ORDER = "order"

    private fun setHidden(c: Ctx, list: String, key: String, hidden: Boolean): Applied {
        val before = key in Arrangement.hidden(c.context, list)
        if (before == hidden) return Applied(before, hidden)
        Arrangement.setHidden(c.context, list, Arrangement.hidden(c.context, list).let { if (hidden) it + key else it - key })
        val t = Tombstones.put(c.context, ROW, JSONObject().put("list", list).put("key", key).put("b", before).put("a", hidden))
        return Applied(before, hidden, t)
    }

    private fun cardPage(c: Ctx): Pair<String, List<String>> {
        val pages = AssistantCards.all(c.context)
        val titles = pages.keys.associateWith { AssistantCards.title(c.context, it) }
        val page = CardNames.find(titles, c.str("page")) ?: AssistantRules.missing("The phone hasn't shown a page called ${c.str("page")} yet.")
        return page to pages.getValue(page)
    }

    private fun order(c: Ctx, list: String): List<String> =
        if (list == STATS) MoodStore(c.context).load().order.toList() else Arrangement.savedOrder(c.context, list)

    private fun setOrder(c: Ctx, list: String, order: List<String>) {
        if (list == STATS) MoodStore(c.context).setOrder(order)
        else Arrangement.save(c.context, list, order, Arrangement.hidden(c.context, list))
    }

    override val ops = listOf(
        Op("lists.row.hide", current = { c -> val d = listDef(c); val (k, n) = row(c, d, c.str("key")); rowObj(c.context, d.id, k, n) }, locks = whenHiding(::row)) { c ->
            val d = listDef(c)
            val key = row(c, d, c.str("key")).first
            setHidden(c, d.id, key, c.bool("hidden"))
        },
        Op("cards.hide", locks = whenHiding { c -> foundCard(c).let { (page, key) -> listOf(RowLockOps.card(page, key, AssistantCards.shown(c.context, key))) } }) { c ->
            val (page, key) = foundCard(c)
            setHidden(c, page, key, c.bool("hidden"))
        },
        Op("lists.order.set", locks = Locks.none("a locked row can still be moved")) { c ->
            val d = listDef(c)
            val keys = c.list("keys").map { row(c, d, it).first }.distinct()
            val full = Arrangement.order(c.context, d.id, d.rows().map { it.first })
            val wanted = keys + full.filter { it !in keys }
            val before = order(c, d.id)
            setOrder(c, d.id, if (d.id == STATS) Arrangement.merge(d.rows().map { it.first }, wanted) else wanted)
            val after = order(c, d.id)
            val t = if (before == after) null else Tombstones.put(c.context, ORDER, JSONObject().put("list", d.id).put("b", JSONArray(before)).put("a", JSONArray(after)))
            Applied(JSONArray(before), JSONArray(after), t)
        },
    )

    private fun strings(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }

    override val restorers = listOf(
        Restorer(ROW) { c, data ->
            val list = data.getString("list")
            val key = data.getString("key")
            if ((key in Arrangement.hidden(c.context, list)) != data.getBoolean("a")) AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)
            Arrangement.setHidden(c.context, list, Arrangement.hidden(c.context, list).let { if (data.getBoolean("b")) it + key else it - key })
            data.getBoolean("b")
        },
        Restorer(ORDER) { c, data ->
            val list = data.getString("list")
            if (order(c, list) != strings(data.optJSONArray("a"))) AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)
            setOrder(c, list, strings(data.optJSONArray("b")))
            data.optJSONArray("b")
        },
    )
}
