package app.olauncher.assistant

import android.content.Context
import app.olauncher.helper.HomeLook
import app.olauncher.helper.Lists
import app.olauncher.helper.RowNames
import app.olauncher.ui.RowLooks
import app.olauncher.ui.RowOwner
import app.olauncher.ui.RowThing
import org.json.JSONObject

internal object RowNameOps : OpArea {

    private const val KEPT = "rowName"
    private const val OWN = "rowOwnName"

    private class Found(val list: String, val key: String, val name: String, val thing: RowThing)

    private fun found(c: Ctx): Found {
        if (!Lists.on(c.context)) AssistantRules.refuse(AssistantRules.Code.OLD_BUILD, AssistantRules.Messages.OLD_BUILD)
        val (list, key, name) = ListOps.found(c)
        val thing = RowLooks.inList(c.context, list, key) ?: AssistantRules.invalid("$name can't be changed from here.")
        return Found(list, key, name, thing)
    }

    private fun json(e: RowNames.Entry?): Any = if (e == null) JSONObject.NULL else JSONObject(RowNames.write(mapOf("e" to e))).getJSONObject("e")

    private fun entry(o: JSONObject, name: String): RowNames.Entry? =
        o.optJSONObject(name)?.let { RowNames.read(JSONObject().put("e", it).toString())["e"] }

    private fun kept(c: Ctx, f: Found, by: (Context) -> Unit): Pair<RowNames.Entry?, RowNames.Entry?> {
        val before = RowNames.of(c.context, f.thing.key)
        by(c.context)
        return before to RowNames.of(c.context, f.thing.key)
    }

    private fun tombstone(c: Ctx, f: Found, change: Pair<RowNames.Entry?, RowNames.Entry?>): String? =
        if (change.first == change.second) null
        else Tombstones.put(c.context, KEPT, JSONObject().put("key", f.thing.key).put("b", json(change.first)).put("a", json(change.second)))

    private fun rename(c: Ctx): Applied {
        val f = found(c)
        val typed = c.optStr("name").orEmpty()
        if (f.thing.owner is RowOwner.AppName) AssistantRules.invalid("${f.name} is an app: rename it with apps rename.")
        val original = f.thing.original ?: f.name
        if (f.thing.owner != RowOwner.Kept) {
            val before = RowLooks.ownName(c.context, f.thing.owner) ?: AssistantRules.invalid("${f.name} can't be renamed from here.")
            if (RowNames.clean(typed).isEmpty()) AssistantRules.invalid("${f.name} has no other name to go back to: give one.")
            if (!RowLooks.renameOwn(c.context, f.thing.owner, typed)) AssistantRules.missing("That row isn't there any more.")
            val after = RowLooks.ownName(c.context, f.thing.owner).orEmpty()
            return Applied(before, after, if (before == after) null else Tombstones.put(c.context, OWN,
                JSONObject().put("list", f.list).put("key", f.key).put("b", before).put("a", after)))
        }
        val change = kept(c, f) { RowNames.rename(it, f.thing.key, original, typed) }
        return Applied(change.first?.name ?: original, change.second?.name ?: original, tombstone(c, f, change))
    }

    private fun icon(c: Ctx): Applied {
        val f = found(c)
        if (f.thing.owner is RowOwner.AppName) AssistantRules.invalid("${f.name} is an app: change its icon with apps icon.")
        val grid = c.optStr("grid")?.let { HomeLook.cleanGrid(it) ?: AssistantRules.invalid("An icon is 11 lines of 11 characters, X or a dot.") }
        val change = kept(c, f) { RowNames.setGrid(it, f.thing.key, f.thing.original ?: f.name, grid) }
        return Applied(change.first?.grid, change.second?.grid, tombstone(c, f, change))
    }

    override val ops = listOf(
        Op("lists.row.rename", locks = Locks.both(ListOps::row), apply = ::rename),
        Op("lists.row.icon", locks = Locks.both(ListOps::row), apply = ::icon),
    )

    private fun conflict(): Nothing = AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)

    override val restorers = listOf(
        Restorer(KEPT) { c, data ->
            val key = data.getString("key")
            if (RowNames.of(c.context, key) != entry(data, "a")) conflict()
            RowNames.set(c.context, key, entry(data, "b"))
            entry(data, "b")?.name
        },
        Restorer(OWN) { c, data ->
            val owner = RowLooks.inList(c.context, data.getString("list"), data.getString("key"))?.owner ?: conflict()
            if (RowLooks.ownName(c.context, owner) != data.getString("a")) conflict()
            RowLooks.renameOwn(c.context, owner, data.getString("b"))
            data.getString("b")
        },
    )
}
