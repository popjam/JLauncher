package app.olauncher.ui

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.helper.Formats
import app.olauncher.helper.Weather
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

internal object WeatherRows {

    const val SOURCE = "forecast"

    fun source() = DataLists.Source(
        title = { context, _ -> Weather.cached(context)?.place?.ifBlank { null } ?: context.getString(R.string.lists_stats_weather) },
        icon = { _, _ -> StatIcons.SUN },
        parent = { _, _ -> Routes.home() },
        searchable = { false },
        host = { context, _ -> NavRoute(R.id.weatherFragment, android.os.Bundle(), context.getString(R.string.lists_stats_weather)) },
        shown = { page, _ ->
            (page as? DataListPageFragment)?.let { list ->
                val model = ViewModelProvider(list.requireActivity())[MainViewModel::class.java]
                var fetched = Weather.cached(list.requireContext())?.fetchedAt
                model.weather.removeObservers(list.viewLifecycleOwner)
                model.weather.observe(list.viewLifecycleOwner) { forecast ->
                    if (forecast != null && forecast.fetchedAt != fetched) {
                        fetched = forecast.fetchedAt
                        list.reload()
                    }
                }
                model.getWeather()
            }
        },
        load = { context, _ -> load(context) },
    )

    private fun load(context: Context): List<DataRow> {
        val forecast = Weather.cached(context)
        val again: (androidx.fragment.app.Fragment) -> Unit = { page ->
            page.activity?.let { ViewModelProvider(it)[MainViewModel::class.java].getWeather(force = true) }
        }
        if (forecast == null) {
            val words = context.getString(if (Weather.hasLocationPermission(context)) R.string.weather_failed else R.string.weather_location_denied)
            return listOf(ListRows.status(words, StatIcons.WARNING, null, again))
        }
        val today = LocalDate.now()
        fun line(key: String, name: String, value: String, icon: String = StatIcons.SUN) = DataRow(key, name, icon, value = value)
        val now = forecast.upcomingHours(1).firstOrNull()
        val days = forecast.upcomingDays().map { day ->
            val name = if (day.date == today) context.getString(R.string.today) else day.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            val icon = if (day.rainChance >= 50) StatIcons.RAIN else StatIcons.SUN
            val value = (if (day.date == today && now != null) "${now.temp}° · " else "") + "${day.max}° / ${day.min}°"
            DataRow(day.date.toString(), name, icon, value = value, page = RowPage {
                val sun = listOfNotNull(day.sunrise, day.sunset).joinToString(" · ") { Formats.time(context, it) }
                val rows = listOfNotNull(
                    line("condition", Weather.conditionName(context, day.code), "${day.max}° / ${day.min}°", icon),
                    now?.takeIf { day.date == today }?.let { line("feels", context.getString(R.string.weather_now), "${it.temp}° · " + context.getString(R.string.weather_feels_like, it.feelsLike)) },
                    line("uv", context.getString(R.string.weather_uv), "${day.uv} · ${Weather.uvLevel(context, day.uv)}"),
                    line("rain", context.getString(R.string.weather_rain_label), "${day.rainChance}% · ${forecast.rainText(day.rain)}", StatIcons.RAIN),
                    line("wind", context.getString(R.string.weather_wind), "${day.windMax} ${forecast.windUnit}", StatIcons.BOLT),
                    line("sun", context.getString(R.string.weather_sun), sun.ifEmpty { "–" }, StatIcons.SUNRISE),
                )
                RowContent(listOf(RowPart.Rows(rows)), rows.map { it.value })
            })
        }
        val hoursName = context.getString(R.string.weather_next_hours)
        val hours = DataRow("hours", hoursName, FolderIcons.CLOCK, value = now?.let { "${it.temp}°" }, page = RowPage {
            val rows = forecast.upcomingHours().map { hour ->
                DataRow(hour.time.toString(), Formats.time(context, hour.time.toLocalTime()), if (hour.rainChance >= 50) StatIcons.RAIN else StatIcons.SUN,
                    value = listOfNotNull("${hour.temp}°", context.getString(R.string.uv_index, hour.uv), "${hour.rainChance}%".takeIf { hour.rainChance >= 10 }).joinToString(" · "))
            }
            RowContent(listOf(RowPart.Rows(rows)), rows.map { it.value })
        })
        val updated = ListRows.status(context.getString(R.string.weather_updated, Formats.time(context, forecast.fetchedAt)), FolderIcons.CLOCK, null, again)
        return listOf(hours) + days + updated
    }
}
