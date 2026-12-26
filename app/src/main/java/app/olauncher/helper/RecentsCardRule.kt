package app.olauncher.helper

object RecentsCardRule {

    const val CARD = "app.olauncher.RecentsCardActivity"

    const val QUIET_MS = 1500L

    fun quietIn(sinceOpened: Long, sinceTouched: Long): Long = (QUIET_MS - minOf(sinceOpened, sinceTouched)).coerceAtLeast(0L)

    enum class Step { NONE, MAKE, REMOVE }

    fun step(on: Boolean, inFront: Boolean, onPage: Boolean, cards: Int, behind: Boolean): Step = when {
        !on -> if (cards > 0) Step.REMOVE else Step.NONE
        inFront && onPage && (cards != 1 || behind) -> Step.MAKE
        else -> Step.NONE
    }

    fun leaving(on: Boolean, due: Boolean, screenOn: Boolean, cards: Int): Step =
        if (on && due && screenOn && cards == 0) Step.MAKE else Step.NONE

    enum class Open { STAY, RESTORE, HOME }

    fun open(onHome: Boolean, remembered: Boolean, locked: Boolean): Open = when {
        !onHome -> if (locked) Open.HOME else Open.STAY
        remembered -> Open.RESTORE
        else -> Open.HOME
    }

    fun isCard(className: String?): Boolean = className == CARD
}
