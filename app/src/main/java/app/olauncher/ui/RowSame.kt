package app.olauncher.ui

import android.os.Bundle

internal object RowSame {

    fun look(rows: List<DataRow>): List<Any?>? = rows.map { look(it) ?: return null }

    private fun look(r: DataRow): List<Any?>? {
        val taps = r.onTap != null || r.onHold != null || r.hintTap != null || r.iconTap != null || r.actions.isNotEmpty()
        if (r.iconDrawable != null || taps && r.stamp == null) return null
        val part = r.part?.let { look(it) ?: return null }
        return listOf(r.key, r.name, r.icon, r.color, r.value, r.placeIcon, look(r.open), r.section, r.wrap, r.searchText, r.fixed, r.locked, r.dim, r.dimHint,
            r.valueColor, r.bar, r.page != null, r.page?.title, r.lock != null, r.missing, r.status, part, look(r.thing), r.nameColor, look(r.valueThing), r.faint,
            r.onTap != null, r.onHold != null, r.hintTap != null, r.iconTap != null, r.actions.map { it.label }, r.stamp, r.filled, r.opens, r.under, r.underColor, r.rank)
    }

    private fun look(part: RowPart): List<Any?>? = when (part) {
        is RowPart.Timeline -> look(part.moments.map { it.row })?.let { listOf(it, part.moments.map { m -> m.time }, part.times, part.empty) }
        is RowPart.Rows -> look(part.rows)?.let { listOf(it, part.empty) }
        else -> null
    }

    private fun look(thing: RowThing?): List<Any?>? = thing?.let { listOf(it.key, it.owner, it.original, it.within) }

    private fun look(route: NavRoute?): List<Any?>? = route?.let { listOf(it.destination, it.label, values(it.args)) }

    @Suppress("DEPRECATION")
    private fun values(args: Bundle): Map<String, Any?> = args.keySet().orEmpty().associateWith { args.get(it) }
}
