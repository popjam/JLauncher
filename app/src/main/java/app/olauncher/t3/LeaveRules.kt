package app.olauncher.t3

enum class OnLeave { NOTHING, DISCARD, WRITE }

object LeaveRules {

    fun onLeave(discards: Boolean, away: Boolean, recording: Boolean, writingOut: Boolean): OnLeave = when {
        away || !recording -> OnLeave.NOTHING
        discards -> OnLeave.DISCARD
        writingOut -> OnLeave.NOTHING
        else -> OnLeave.WRITE
    }

    fun quiet(discards: Boolean, away: Boolean): Boolean = discards && !away

    fun leftOnPause(discards: Boolean, resumed: Boolean, opened: Boolean, away: Boolean, sideButton: Boolean): Boolean =
        discards && !resumed && !opened && !away && !sideButton
}
