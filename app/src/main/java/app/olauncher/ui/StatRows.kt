package app.olauncher.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Formats
import app.olauncher.helper.StatInfo
import app.olauncher.helper.StatRanks
import app.olauncher.helper.Vibecoding
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun StatFigures.text(id: Int, vararg args: Any): String = context.getString(id, *args)

internal fun StatFigures.shortDate(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))

internal fun StatFigures.statIcon() = StatIcons.forStat(stat)

internal fun StatFigures.pageRow(title: Int, icon: String, value: String?, same: Any?, parts: () -> List<RowPart>): DataRow {
    return DataRow(text(title), RowTitles.name(context, title), icon, stat.themeColor, value ?: "–", page = RowPage { RowContent(parts(), same) })
}

internal fun StatFigures.missingRow(title: Int, icon: String, what: String, onTap: ((Fragment) -> Unit)? = null): DataRow {
    return ListRows.missing(text(title), RowTitles.name(context, title), icon, stat.themeColor, what, onTap)
}

internal fun StatFigures.line(key: String, name: String, value: String?, icon: String = statIcon(), color: Int? = null, open: NavRoute? = null, onTap: ((Fragment) -> Unit)? = null) =
    DataRow(key, name, icon, color, value, open = open, onTap = onTap)

internal fun StatFigures.average(values: List<Float>, text: (Float) -> String): List<DataRow> =
    if (values.isEmpty()) emptyList() else listOf(line("average", text(R.string.lists_average), text(values.average().toFloat()), FolderIcons.CHART))

internal fun StatFigures.barsRow(
    title: Int,
    icon: String,
    value: String?,
    values: Map<LocalDate, Float>,
    text: (Float) -> String,
    total: Boolean = false,
    goal: Float? = null,
    top: Float? = null,
    barColor: ((Float) -> Int?)? = null,
    same: Any? = values,
    dayRows: (LocalDate) -> List<DataRow> = { emptyList() },
    rows: (List<LocalDate>) -> List<DataRow> = { days -> average(days.mapNotNull { values[it] }, text) },
): DataRow {
    val name = RowTitles.name(context, title)
    return pageRow(title, icon, value, same) {
        listOf(RowPart.Bars(values, stat.themeColor, name, icon, text, total = total, goal = goal, top = top, barColor = barColor, dayRows = dayRows, rows = rows))
    }
}

internal fun StatFigures.calendarRow(
    title: Int,
    icon: String,
    value: String?,
    days: Map<LocalDate, RowPart.Day>,
    dayText: (LocalDate) -> String? = { dayText(stat, it) },
    totals: (YearMonth) -> List<DataRow> = { emptyList() },
): DataRow {
    val name = RowTitles.name(context, title)
    return pageRow(title, icon, value, days.map { (date, day) -> Triple(date, day.color, day.hollow) }) {
        listOf(RowPart.Calendar(days, name, icon, dayText, totals))
    }
}

internal fun StatFigures.rankedRows(entries: List<Pair<String, Long>>, icon: (String) -> String, text: (Long) -> String, row: (String, String, String) -> DataRow =
    { name, value, image -> DataRow(name, name, image, stat.themeColor, value) }): List<DataRow> =
    ListRows.ranked(entries.map { (name, amount) -> row(name, text(amount), icon(name)) }, entries.map { it.second.toFloat() })

internal fun StatFigures.medicineRows(date: LocalDate): List<DataRow> = stats.filter { it.isMedicine && it.id != stat.id }.mapNotNull { med ->
    doseFor(med, date)?.takeIf { !med.isBlank(it) }?.let { face ->
        line(med.id, med.name, faceName(med, face), StatIcons.CAPSULE, med.faceColor(context, face), StatLists.route(med.id, med.name))
    }
}

internal fun StatFigures.dailyRow(): DataRow {
    val first = values.keys.minOrNull() ?: return missingRow(R.string.stat_daily, FolderIcons.DAILY, text(R.string.lists_stats_no_days))
    val today = dayText(stat, LocalDate.now())
    return barsRow(R.string.stat_daily, FolderIcons.DAILY, today, values, ::valueText, top = 5f.takeIf { unit == null },
        barColor = { colorFor(stat, it) }, same = first to values,
        dayRows = { medicineRows(it) },
        rows = { days ->
            val seven = days.lastOrNull()?.let { last -> (0L until 7).mapNotNull { values[last.minusDays(it)] } }.orEmpty()
            if (seven.isEmpty()) emptyList()
            else listOf(line("seven", text(R.string.seven_day_average), averageText(stat, seven.average().toFloat()), FolderIcons.CHART))
        })
}

internal fun StatFigures.moodByRow(
    title: Int,
    dates: Collection<LocalDate>,
    groupings: List<Pair<List<String>, (LocalDate) -> Int?>>,
    measured: List<StatInfo> = stats.filter { it.id == MoodStore.MOOD },
    groupMin: Int = 1,
    extra: List<DataRow> = emptyList(),
): DataRow? {
    val mood = stats.firstOrNull { it.id == MoodStore.MOOD } ?: return null
    val today = LocalDate.now()
    val past = dates.filter { it < today && valueOf(mood, it) != null }
    if (past.size < StatPageFragment.SLEEP_MIN_NIGHTS) return missingRow(title, StatIcons.MOOD, text(R.string.lists_after_days, StatPageFragment.SLEEP_MIN_NIGHTS))
    val tables = groupings.map { (names, groupOf) ->
        names to measured.map { s -> StatRanks.averages(names.size, past, { groupOf(it) }, { valueOf(s, it) }).map { found -> found?.takeIf { it.second >= groupMin } } }
    }.filter { (_, perStat) -> (perStat.firstOrNull()?.count { it != null } ?: 0) >= 2 }
    if (tables.isEmpty()) return missingRow(title, StatIcons.MOOD, text(R.string.lists_short_not_enough))
    val (firstNames, firstStats) = tables.first()
    val best = firstStats.first().indices.filter { firstStats.first()[it] != null }.maxByOrNull { firstStats.first()[it]!!.first }
    return pageRow(title, StatIcons.MOOD, best?.let { firstNames[it] }, tables.map { it.second } to extra.map { it.value }) {
        val shown: List<RowPart> = tables.map { (names, perStat) ->
            RowPart.Groups(
                names.mapIndexed { g, name ->
                    val average = perStat.first()[g]?.first
                    RowPart.Group(name, average, average?.let { Formats.decimal(it) }, average?.let { measured.first().faceColor(context, faceFor(measured.first(), it)) })
                },
                stat.themeColor, top = 5f,
                rows = measured.indices.flatMap { m ->
                    names.indices.mapNotNull { g ->
                        val (average, count) = perStat[m][g] ?: return@mapNotNull null
                        val s = measured[m]
                        line("${s.id}/$g/${names[g]}", names[g], Formats.decimal(average) + " · " + context.resources.getQuantityString(R.plurals.day_count, count, count),
                            StatIcons.forStat(s), s.faceColor(context, faceFor(s, average)))
                    }
                },
            )
        }
        if (extra.isEmpty()) shown else shown + RowPart.Rows(extra)
    }
}

internal fun usageAccess(page: Fragment) {
    runCatching { page.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
}

internal class FolderPick : Fragment() {

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        val context = requireContext().applicationContext
        val page = parentFragment as? DataListPageFragment
        parentFragmentManager.beginTransaction().remove(this).commitAllowingStateLoss()
        if (uri == null) return@registerForActivityResult
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        DeviceTime.setFolder(context, uri)
        Thread {
            DeviceTime.refresh(context, force = true)
            Vibecoding.refresh(context, force = true)
            page?.view?.post { if (page.view != null) page.reload() }
        }.start()
    }

    private var asked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asked = savedInstanceState?.getBoolean(ASKED) == true
    }

    override fun onStart() {
        super.onStart()
        if (asked) return
        asked = true
        ViewModelProvider(requireActivity())[MainViewModel::class.java].isPickingFile = true
        pick.launch(null)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(ASKED, asked)
    }

    companion object {
        private const val ASKED = "asked"

        fun open(page: Fragment) {
            page.childFragmentManager.beginTransaction().add(FolderPick(), null).commit()
        }
    }
}
