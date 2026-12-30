package app.olauncher.helper

import java.time.LocalDateTime
import java.time.ZonedDateTime

object UpdateLater {

    enum class Choice { SOON, TONIGHT, TOMORROW }

    fun choices(now: ZonedDateTime, controls: GoosepipeUpdates.Controls): List<Pair<Choice, ZonedDateTime>> = listOfNotNull(
        Choice.SOON to now.plusMinutes(controls.laterMinutes.toLong()),
        (Choice.TONIGHT to at(now, now.toLocalDate().atTime(controls.tonight))).takeIf { it.second > now },
        Choice.TOMORROW to at(now, now.toLocalDate().plusDays(1).atTime(controls.tomorrow)),
    )

    fun at(now: ZonedDateTime, time: LocalDateTime): ZonedDateTime =
        time.atZone(now.zone).let { if (it > now) it else it.withLaterOffsetAtOverlap() }

    fun firstPick(now: ZonedDateTime): LocalDateTime = now.plusHours(1).toLocalDateTime().withMinute(0)
}
