package app.olauncher.ui

import app.olauncher.R
import app.olauncher.alarm.AlarmStore
import app.olauncher.helper.showToast

internal class AlarmNumber(val id: String, val number: AlarmStore.Number, val title: Int, val about: Int)

internal val ALARM_NUMBERS = listOf(
    AlarmNumber("alarms.inHours", AlarmStore.IN_HOURS, R.string.alarm_set_in_hours, R.string.info_alarm_set_in_hours),
    AlarmNumber("alarms.louderSeconds", AlarmStore.LOUDER_SECONDS, R.string.alarm_set_louder, R.string.info_alarm_set_louder),
    AlarmNumber("alarms.ringMinutes", AlarmStore.RING_MINUTES, R.string.alarm_set_ring, R.string.info_alarm_set_ring),
    AlarmNumber("alarms.firstCheck", AlarmStore.FIRST_CHECK, R.string.alarm_set_first, R.string.info_alarm_set_first),
    AlarmNumber("alarms.secondCheck", AlarmStore.SECOND_CHECK, R.string.alarm_set_second, R.string.info_alarm_set_second),
    AlarmNumber("alarms.answerSeconds", AlarmStore.ANSWER_SECONDS, R.string.alarm_set_answer, R.string.info_alarm_set_answer),
    AlarmNumber("alarms.checkSteps", AlarmStore.CHECK_STEPS, R.string.alarm_set_steps, R.string.info_alarm_set_steps),
    AlarmNumber("alarms.stillMinutes", AlarmStore.STILL_MINUTES, R.string.alarm_set_still, R.string.info_alarm_set_still),
    AlarmNumber("alarms.checkMinutes", AlarmStore.CHECK_MINUTES, R.string.alarm_set_check, R.string.info_alarm_set_check),
)

internal val ALARM_CLOCKS = listOf(AlarmStore.OPENS_ALARMS to R.string.alarms, AlarmStore.OPENS_CLOCK to R.string.alarm_clock_app)

internal fun alarmSettingsRows(page: SettingsFragment): SettingsBaseFragment.Rows {
    val context = page.requireContext()
    val items = mutableListOf<SettingItem?>(
        page.switch("alarms.onHome", context.getString(R.string.alarm_set_home), R.string.info_alarm_set_home, AlarmStore.onHome(context)) { AlarmStore.setOnHome(context, it); page.render() },
        page.segment("alarms.clockOpens", context.getString(R.string.alarm_set_clock), R.string.info_alarm_set_clock, ALARM_CLOCKS.map { context.getString(it.second) },
            ALARM_CLOCKS.indexOfFirst { it.first == AlarmStore.clockOpens(context) }.coerceAtLeast(0)) { AlarmStore.setClockOpens(context, ALARM_CLOCKS[it].first); page.render() },
    )
    ALARM_NUMBERS.forEach { n ->
        val now = AlarmStore.number(context, n.number)
        items += page.numbered(page.row(n.id, context.getString(n.title), n.about, now.toString()), now, n.number.range.first, n.number.range.last) { v ->
            if (!AlarmStore.setNumber(context, n.number, v)) AlarmStore.held(context)?.let { context.showToast(it) }
            page.render()
        }
    }
    return SettingsBaseFragment.Rows(items)
}
