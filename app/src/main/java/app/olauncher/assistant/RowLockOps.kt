package app.olauncher.assistant

import android.content.Context
import androidx.core.os.bundleOf
import app.olauncher.R
import app.olauncher.helper.Lists
import app.olauncher.helper.RowLocks
import app.olauncher.ui.CategoryPageFragment
import app.olauncher.ui.Folder
import app.olauncher.ui.NavRoute
import app.olauncher.ui.PersonPageFragment
import app.olauncher.ui.PlacePageFragment
import app.olauncher.ui.ProjectFolders
import app.olauncher.ui.RowGate
import app.olauncher.ui.ShopPageFragment
import app.olauncher.ui.StatFragment
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal object RowLockOps : OpArea {

    private const val SHORTEST = 5
    private const val LONGEST = 24 * 60
    private const val FOLDER = "folder."
    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun route(context: Context, list: String, key: String): NavRoute? = when {
        list == ListOps.STATS -> NavRoute(R.id.statFragment, bundleOf(StatFragment.STAT_ID to key))
        list == ListOps.PLACES -> key.toIntOrNull()?.let { NavRoute(R.id.placePageFragment, PlacePageFragment.args(it)) }
        list == ListOps.PEOPLE -> NavRoute(R.id.personPageFragment, PersonPageFragment.args(key))
        list == ListOps.SHOPS -> NavRoute(R.id.shopPageFragment, ShopPageFragment.args(key))
        list == ListOps.CATEGORIES -> NavRoute(R.id.categoryPageFragment, CategoryPageFragment.args(key))
        list == ListOps.PROJECTS -> ProjectFolders.route(context, key)
        list.startsWith(FOLDER) -> ProjectFolders.find(list.removePrefix(FOLDER))?.children?.firstOrNull { it.name == key }
            ?.takeIf { it.kind !is Folder.Kind.Page }?.let { ProjectFolders.route(context, it.path) }
        else -> null
    }

    fun refuseLocked(context: Context, route: NavRoute?, name: String) {
        val until = RowGate.until(context, route) ?: return
        AssistantRules.refuse(AssistantRules.Code.LOCKDOWN, "$name is locked on the phone until ${at(until)}.")
    }

    private fun at(until: Long): String = TIME.format(Instant.ofEpochMilli(until).atZone(ZoneId.systemDefault()))

    fun state(context: Context): JSONArray = JSONArray(
        if (!Lists.on(context)) emptyList() else RowLocks.live(context).map { JSONObject().put("name", it.name).put("page", it.key).put("until", at(it.until)) })

    override val ops = listOf(
        Op("lists.row.lock") { c ->
            if (!Lists.on(c.context)) AssistantRules.refuse(AssistantRules.Code.OLD_BUILD, AssistantRules.Messages.OLD_BUILD)
            val (list, key, name) = ListOps.found(c)
            val minutes = c.optInt("minutes")
            if (minutes != null && minutes !in SHORTEST..LONGEST) AssistantRules.invalid("A lock is $SHORTEST minutes to 24 hours.")
            val thing = route(c.context, list, key)?.let { RowGate.thing(c.context, it) }
                ?: AssistantRules.invalid("$name can't be locked from here.")
            val before = RowGate.until(c.context, thing)
            val after = RowGate.lock(c.context, thing, name, minutes, buzz = false)
            Applied(before?.let(::at), after?.let(::at))
        },
    )
}
