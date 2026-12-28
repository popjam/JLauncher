package app.olauncher.t3

object T3ReplySuggestions {

    fun shown(rows: List<T3Assistant.Row>, cardOpen: Boolean, closed: Boolean, writing: Boolean, editing: String?): AssistantMessage? =
        (rows.lastOrNull() as? T3Assistant.Row.Bubble)?.message
            ?.takeIf { !it.fromUser && it.suggestions.isNotEmpty() && !cardOpen && !closed && !writing && it.id != editing }

    fun fit(widths: List<Int>, available: Int, gap: Int): Int {
        var used = 0
        widths.forEachIndexed { i, wide ->
            used += wide + if (i == 0) 0 else gap
            if (used > available) return i
        }
        return widths.size
    }
}
