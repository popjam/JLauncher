package app.olauncher.ui.t3quiz

import app.olauncher.t3.T3Progress
import app.olauncher.t3.T3ProgressAnswer

object QuizPresence {

    enum class Verdict { OPEN, ASK_AGAIN, UNSURE, CLOSED }

    const val ASK_AGAIN_MS = 10_000L
    const val ASK_EVERY_MS = 8_000L
    const val RETRY_MS = 15_000L
    const val RELISTED_MS = 10_000L
    const val GIVE_UP_MS = 24 * 60 * 60_000L

    private val OVER = setOf(null, "already_answered", "answered", "not_found")

    fun mayAsk(askedAt: Long, now: Long): Boolean = askedAt == 0L || now - askedAt >= ASK_EVERY_MS

    fun verdict(status: Int?, reason: String?, ownersWord: Boolean, refusedAt: Long, since: Long, now: Long): Verdict = when {
        status == null -> Verdict.OPEN
        status == 409 && reason in OVER -> if (ownersWord || refusedAt != 0L && now - refusedAt >= ASK_AGAIN_MS) Verdict.CLOSED else Verdict.ASK_AGAIN
        now - since >= GIVE_UP_MS -> Verdict.CLOSED
        else -> Verdict.UNSURE
    }

    fun reopens(closedAt: Long, now: Long): Boolean = closedAt == 0L || now - closedAt >= RELISTED_MS

    fun answers(local: List<T3ProgressAnswer>, editedAt: Long, server: T3Progress?, serverAt: Long?): List<T3ProgressAnswer> = when {
        server == null -> local
        local.isEmpty() -> server.answers
        serverAt != null && serverAt > editedAt -> server.answers
        else -> local
    }
}
