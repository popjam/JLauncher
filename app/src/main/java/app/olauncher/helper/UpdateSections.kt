package app.olauncher.helper

import app.olauncher.helper.GoosepipeUpdates.Section

object UpdateSections {

    enum class Part { FAILED, WORKING, TO_CHECK, NEXT, DONE }

    class Steps(val parts: List<Pair<Part, List<GoosepipeUpdates.Step>>>, val folded: Int)

    fun section(u: GoosepipeUpdates.Update): Section = u.section ?: when {
        u.finished -> Section.DONE
        u.waiting != null || u.wait != null || (u.build?.place ?: 0) >= 1 -> Section.WAITING
        u.paused -> Section.PAUSED
        else -> Section.WORKING
    }

    fun group(u: GoosepipeUpdates.Update): Section =
        section(u).let { if (u.planning && (it == Section.WORKING || it == Section.WAITING)) Section.PLANNING else it }

    fun grouped(updates: List<GoosepipeUpdates.Update>): List<Pair<Section, List<GoosepipeUpdates.Update>>> {
        val by = updates.groupBy(::group)
        return Section.entries.mapNotNull { s -> by[s]?.let { list -> s to if (list.any { it.rank != null }) list.sortedBy { it.rank ?: Int.MAX_VALUE } else list.sortedByDescending { it.yourTurn } } }
    }

    fun order(updates: List<GoosepipeUpdates.Update>): List<String> = updates.filter { it.rank != null }.sortedBy { it.rank }.mapNotNull { it.id }

    fun moved(order: List<String>, shown: List<String>, id: String): List<String> {
        val at = shown.indexOf(id)
        val rest = order - id
        if (at < 0 || rest.size == order.size) return order
        val above = shown.getOrNull(at - 1)
        val below = shown.getOrNull(at + 1)
        val up = below != null && order.indexOf(below) in 0 until order.indexOf(id)
        val to = when {
            up -> rest.indexOf(below)
            above != null && order.indexOf(above) > order.indexOf(id) -> rest.indexOf(above) + 1
            else -> return order
        }
        return rest.take(to) + id + rest.drop(to)
    }

    fun ordered(updates: List<GoosepipeUpdates.Update>): List<GoosepipeUpdates.Update> = grouped(updates).flatMap { it.second }

    fun steps(u: GoosepipeUpdates.Update, all: Boolean): Steps {
        val early = if (all) emptyList() else u.steps.take(u.earlier).filter { it.state == GoosepipeUpdates.StepState.DONE }
        val by = (u.steps - early.toSet()).groupBy { part(it.state).let { p -> if (u.paused && p == Part.WORKING) Part.NEXT else p } }
        val parts = Part.entries.mapNotNull { p ->
            val steps = by[p].orEmpty()
            when {
                p == Part.DONE && (steps.isNotEmpty() || early.isNotEmpty()) -> p to steps.reversed()
                steps.isEmpty() -> null
                else -> p to steps
            }
        }
        return Steps(parts, early.size)
    }

    private fun part(state: GoosepipeUpdates.StepState) = when (state) {
        GoosepipeUpdates.StepState.FAILED -> Part.FAILED
        GoosepipeUpdates.StepState.WORKING -> Part.WORKING
        GoosepipeUpdates.StepState.BUILT -> Part.TO_CHECK
        GoosepipeUpdates.StepState.OPEN -> Part.NEXT
        GoosepipeUpdates.StepState.DONE -> Part.DONE
    }

    fun underWaiting(hint: String, waiting: String): String? {
        val text = hint.trim()
        val rest = if (text.startsWith("$waiting ", ignoreCase = true)) text.substring(waiting.length + 1).trim() else text
        return rest.takeIf { it.isNotEmpty() && !it.equals(waiting, ignoreCase = true) }?.replaceFirstChar { it.uppercase() }
    }
}
