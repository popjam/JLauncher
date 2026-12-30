package app.olauncher.assistant

import android.content.Context
import androidx.core.os.bundleOf
import app.olauncher.R
import app.olauncher.helper.AppLocks
import app.olauncher.helper.Lists
import app.olauncher.helper.NotificationHistory
import app.olauncher.helper.RowLocks
import app.olauncher.ui.AlarmPages
import app.olauncher.ui.CategoryPageFragment
import app.olauncher.ui.DataLists
import app.olauncher.ui.Folder
import app.olauncher.ui.JournalRows
import app.olauncher.ui.NavRoute
import app.olauncher.ui.PersonPageFragment
import app.olauncher.ui.PlacePageFragment
import app.olauncher.ui.ProjectFolders
import app.olauncher.ui.RowGate
import app.olauncher.ui.ShopPageFragment
import app.olauncher.ui.StatFragment
import app.olauncher.ui.SuggestedPlacePageFragment
import app.olauncher.ui.SupplementRows
import app.olauncher.ui.WorkoutPages
import app.olauncher.workout.WorkoutStore
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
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
        list == WorkoutPages.LIST -> DataLists.route(context, WorkoutPages.SOURCE, key.removePrefix("w"))
        list == WorkoutPages.EXERCISE -> WorkoutStore.book(context).let { book ->
            book.workouts.firstNotNullOfOrNull { w -> w.exercises.firstOrNull { it.key == key }?.let { WorkoutPages.exerciseRoute(book, w.id.toString(), it) } }
        }
        list.startsWith(FOLDER) -> folderChild(list, key)?.let { child ->
            child.lock ?: child.takeIf { it.kind !is Folder.Kind.Page }?.let { ProjectFolders.route(context, it.path) }
        }
        else -> null
    }

    fun folderChild(list: String, key: String): Folder? = ProjectFolders.find(list.removePrefix(FOLDER))?.children?.firstOrNull { it.name == key }

    const val APPS = "apps"
    const val ALARMS = "alarms"
    const val SUPPLEMENTS = "supplements"
    const val JOURNAL = "journal"
    const val SUGGESTED = "suggestedPlaces"
    private const val CARD = "card/"

    fun card(page: String, card: String, name: String) = RowRef(CARD + page, card, name)

    private fun until(context: Context, row: RowRef): Long? = when {
        !Lists.on(context) -> null
        row.list == APPS -> NotificationHistory.packageOf(context, row.key)?.let { AppLocks.until(context, it) }
        !RowLocks.any(context) -> null
        row.list.startsWith(CARD) -> DataLists.cardRoutes(context, row.list.removePrefix(CARD), row.key).mapNotNull { RowGate.until(context, it) }.maxOrNull()
        row.list == ALARMS -> RowGate.until(context, AlarmPages.route(row.key))
        row.list == SUPPLEMENTS -> RowGate.until(context, NavRoute(R.id.dataListFragment, bundleOf(DataLists.SOURCE to SupplementRows.ONE, DataLists.KEY to row.key)))
        row.list == JOURNAL -> RowGate.until(context, JournalRows.route(LocalDate.parse(row.key)))
        row.list == SUGGESTED -> RowGate.until(context, NavRoute(R.id.suggestedPlaceFragment, SuggestedPlacePageFragment.args(row.key)))
        else -> RowGate.until(context, route(context, row.list, row.key))
    }

    fun refuseLocked(context: Context, rows: List<RowRef>) {
        val (row, until) = rows.firstNotNullOfOrNull { r -> until(context, r)?.let { r to it } } ?: return
        AssistantRules.refuse(AssistantRules.Code.LOCKDOWN, "${row.name} is locked on the phone until ${at(until)}.")
    }

    fun guarded(c: Ctx, locks: Locks?, apply: (Ctx) -> Applied): Applied {
        if (locks == null || locks.free != null || !Lists.on(c.context)) return apply(c)
        val rows = locks.now(c)
        refuseLocked(c.context, rows)
        val done = apply(c)
        done.tombstone?.let { id -> locks.undo(c, done, rows).takeIf { it.isNotEmpty() }?.let { Tombstones.tag(c.context, id, it) } }
        return done
    }

    private fun at(until: Long): String = TIME.format(Instant.ofEpochMilli(until).atZone(ZoneId.systemDefault()))

    fun state(context: Context): JSONArray = JSONArray(
        if (!Lists.on(context)) emptyList() else RowLocks.live(context).map { JSONObject().put("name", it.name).put("page", it.key).put("until", at(it.until)) })

    override val ops = listOf(
        Op("lists.row.lock", locks = Locks.none("a locked row can be locked for longer")) { c ->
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
