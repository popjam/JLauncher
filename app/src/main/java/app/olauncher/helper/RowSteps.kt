package app.olauncher.helper

internal class RowSteps(private val post: (() -> Unit) -> Unit, private val now: () -> Long = System::nanoTime) {

    private val waiting = ArrayDeque<() -> Unit>()
    private var inside: MutableList<() -> Unit>? = null
    private var posted = false
    private var round = 0
    private var done = 0

    val running: Boolean get() = inside != null

    val waits: Boolean get() = waiting.isNotEmpty()

    fun clear() {
        waiting.clear()
        posted = false
        round++
        done = 0
    }

    fun add(step: () -> Unit) {
        inside?.add(step) ?: waiting.addLast(step)
    }

    fun upTo(count: Int, withinMs: Long = Long.MAX_VALUE) {
        val from = now()
        while (waiting.isNotEmpty() && done < count && (now() - from) / 1_000_000 < withinMs) one()
        goOn()
    }

    fun finish() {
        while (waiting.isNotEmpty()) one()
    }

    private fun one() {
        val step = waiting.removeFirst()
        val mine = mutableListOf<() -> Unit>()
        val outer = inside
        val round = round
        inside = mine
        try {
            step()
        } finally {
            inside = outer
        }
        if (round != this.round) return
        done++
        waiting.addAll(0, mine)
    }

    private fun goOn() {
        if (waiting.isEmpty() || posted) return
        posted = true
        val round = round
        post {
            if (round == this.round) {
                posted = false
                val from = now()
                while (waiting.isNotEmpty()) {
                    one()
                    if (now() - from >= FRAME) break
                }
                goOn()
            }
        }
    }

    private companion object {
        const val FRAME = 6_000_000L
    }
}
