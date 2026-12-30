package app.olauncher.helper

import java.time.LocalDateTime

object UpdateLater {

    enum class Choice { SOON, TONIGHT, TOMORROW }

    fun choices(now: LocalDateTime, controls: GoosepipeUpdates.Controls): List<Pair<Choice, LocalDateTime>> = listOfNotNull(
        Choice.SOON to now.plusMinutes(controls.laterMinutes.toLong()),
        (Choice.TONIGHT to now.toLocalDate().atTime(controls.tonight)).takeIf { it.second > now },
        Choice.TOMORROW to now.toLocalDate().plusDays(1).atTime(controls.tomorrow),
    )
}
