package app.olauncher.helper

import app.olauncher.helper.HomeLook.Part
import app.olauncher.helper.HomeLook.Zone

object HomeLayout {

    const val ROW_MIN = 42f
    const val ROW_LEAST = 22f
    const val HEADER_SHARE = 0.45f
    const val SCALE_LEAST = 0.5f
    const val SCALE_SMALLEST = 0.1f
    const val TOP = 18.7f
    const val STACK_GAP = 4.5f
    const val NAME_OVERLAP = 16f
    const val WIDGET_ROW_GAP = 13f
    const val WIDGET_COLUMN_GAP = 5f
    const val WIDGET_CELL = 34f
    const val ZONE_GAP = 8f
    const val LINE_GAP = 15f
    const val LINE_ITEM_GAP = 8f
    const val END_GAP = 14f
    const val BELOW_GAP = 8f

    class Item(val part: Part, val zone: Zone, val width: Float, val height: Float)

    class Page(val width: Float, val height: Float, val top: Float, val bottom: Float, val margin: Float, val dp: Float, val unit: Float,
               val rows: Int, val rowMost: Float)

    class Box(val left: Float, val top: Float, val width: Float, val height: Float, val scale: Float) {
        val right get() = left + width
        val bottom get() = top + height
    }

    class Plan(val parts: Map<Part, Box>, val zones: Map<Zone, Box>, val rowsTop: Float, val rowsBottom: Float, val rowHeight: Float)

    private class Spot(val item: Item, val left: Float, val top: Float)

    private class Block(val width: Float, val height: Float, val spots: List<Spot>)

    private fun stack(items: List<Item>, zone: Zone, u: Float): Block {
        if (items.isEmpty()) return Block(0f, 0f, emptyList())
        val runs = ArrayList<List<Item>>()
        items.forEach { item ->
            val last = runs.lastOrNull()
            if (item.part.widget && last != null && last[0].part.widget) runs[runs.size - 1] = last + item else runs += listOf(item)
        }
        class Run(val width: Float, val height: Float, val gap: Float, val spots: List<Spot>)
        val face = items.firstOrNull { it.part == Part.FACE }
        val name = items.firstOrNull { it.part == Part.NAME }
        val paired = face != null && name != null && kotlin.math.abs(items.indexOf(face) - items.indexOf(name)) == 1
        val done = ArrayList<Run>()
        runs.forEach { run ->
            if (run[0].part.widget) {
                val cell = maxOf(WIDGET_CELL * u, run.maxOf { it.width })
                val rows = run.chunked(2)
                val spots = ArrayList<Spot>()
                var y = 0f
                rows.forEachIndexed { r, row ->
                    val high = row.maxOf { it.height }
                    row.forEachIndexed { c, item ->
                        spots += Spot(item, c * (cell + WIDGET_COLUMN_GAP * u) + (cell - item.width) / 2, y)
                    }
                    y += high + if (r < rows.size - 1) WIDGET_ROW_GAP * u else 0f
                }
                val columns = if (run.size > 1) 2 else 1
                done += Run(columns * cell + (columns - 1) * WIDGET_COLUMN_GAP * u, y, WIDGET_ROW_GAP * u, spots)
            } else if (paired && run[0] === name) {
                return@forEach
            } else if (paired && run[0] === face) {
                val f = face!!
                val n = name!!
                val wide = maxOf(f.width, n.width)
                done += Run(wide, f.height - NAME_OVERLAP * u + n.height, STACK_GAP * u,
                    listOf(Spot(f, (wide - f.width) / 2, 0f), Spot(n, (wide - n.width) / 2, f.height - NAME_OVERLAP * u)))
            } else done += Run(run[0].width, run[0].height, STACK_GAP * u, listOf(Spot(run[0], 0f, 0f)))
        }
        val width = done.maxOf { it.width }
        val spots = ArrayList<Spot>()
        var y = 0f
        done.forEachIndexed { i, run ->
            if (i > 0) y += maxOf(run.gap, done[i - 1].gap)
            val x = when (zone) {
                Zone.RIGHT -> width - run.width
                Zone.MIDDLE -> (width - run.width) / 2
                else -> 0f
            }
            run.spots.forEach { spots += Spot(it.item, x + it.left, y + it.top) }
            y += run.height
        }
        return Block(width, y, spots)
    }

    fun plan(items: List<Item>, page: Page): Plan {
        val u = page.unit
        val room = (page.width - 2 * page.margin).coerceAtLeast(1f)
        val top = listOf(Zone.LEFT, Zone.MIDDLE, Zone.RIGHT).associateWith { z -> stack(items.filter { it.zone == z }, z, u) }
        val shownTop = top.filterValues { it.spots.isNotEmpty() }
        val line = items.filter { it.zone == Zone.LINE }
        val below = items.filter { it.zone == Zone.BELOW }
        val topHigh = shownTop.values.maxOfOrNull { it.height } ?: 0f
        val lineHigh = line.maxOfOrNull { it.height } ?: 0f
        val belowHigh = below.maxOfOrNull { it.height } ?: 0f
        val headerShown = shownTop.isNotEmpty() || line.isNotEmpty()

        fun fit(free: Float, wide: Float) = if (wide <= 0f) 1f else (free / wide).coerceIn(SCALE_SMALLEST, 1f)
        fun rowScale(row: List<Item>): Float {
            if (row.isEmpty()) return 1f
            val free = room - (row.size - 1) * LINE_ITEM_GAP * page.dp
            return fit(free, row.sumOf { it.width.toDouble() }.toFloat())
        }
        val gaps = (shownTop.size - 1).coerceAtLeast(0) * ZONE_GAP * page.dp
        val topWide = if (shownTop.isEmpty()) 1f else fit(room - gaps, shownTop.values.sumOf { it.width.toDouble() }.toFloat())
        val lineWide = rowScale(line)
        val belowWide = rowScale(below)

        val fixedTop = page.top + TOP * page.dp
        val header = topHigh * topWide + (if (line.isNotEmpty() && shownTop.isNotEmpty()) LINE_GAP * u else 0f) + lineHigh * lineWide +
            (if (headerShown) END_GAP * u else 0f)
        val underneath = belowHigh * belowWide
        val belowGap = if (below.isNotEmpty()) BELOW_GAP * page.dp else 0f
        fun scaleFor(rowHeight: Float): Float {
            val free = page.height - fixedTop - page.bottom - belowGap - page.rows * rowHeight * page.dp
            return if (header + underneath <= 0f) 1f else free / (header + underneath)
        }
        val share = if (header <= 0f) 1f else (page.height * HEADER_SHARE - fixedTop) / header
        val soft = minOf(share, scaleFor(ROW_MIN)).coerceAtLeast(SCALE_LEAST)
        val s = minOf(1f, soft, scaleFor(ROW_LEAST)).coerceAtLeast(SCALE_SMALLEST)

        val topScale = topWide * s
        val lineScale = lineWide * s
        val belowScale = belowWide * s
        val parts = LinkedHashMap<Part, Box>()
        val zones = LinkedHashMap<Zone, Box>()
        val high = topHigh * topScale
        fun place(zone: Zone, block: Block, left: Float) {
            val y = fixedTop + (high - block.height * topScale) / 2
            zones[zone] = Box(left, y, block.width * topScale, block.height * topScale, topScale)
            block.spots.forEach { parts[it.item.part] = Box(left + it.left * topScale, y + it.top * topScale, it.item.width * topScale, it.item.height * topScale, topScale) }
        }
        val leftEdge = page.margin + (shownTop[Zone.LEFT]?.let { it.width * topScale + ZONE_GAP * page.dp } ?: 0f)
        val rightEdge = page.width - page.margin - (shownTop[Zone.RIGHT]?.let { it.width * topScale + ZONE_GAP * page.dp } ?: 0f)
        shownTop[Zone.LEFT]?.let { place(Zone.LEFT, it, page.margin) }
        shownTop[Zone.MIDDLE]?.let {
            val wide = it.width * topScale
            place(Zone.MIDDLE, it, ((page.width - wide) / 2).coerceAtMost(rightEdge - wide).coerceAtLeast(leftEdge))
        }
        shownTop[Zone.RIGHT]?.let { place(Zone.RIGHT, it, page.width - page.margin - it.width * topScale) }

        fun spread(row: List<Item>, zone: Zone, y: Float, scale: Float, rowHigh: Float) {
            if (row.isEmpty()) return
            val wide = row.sumOf { it.width.toDouble() }.toFloat() * scale
            val gap = if (row.size > 1) (room - wide) / (row.size - 1) else 0f
            var x = if (row.size > 1) page.margin else (page.width - wide) / 2
            zones[zone] = Box(page.margin, y, room, rowHigh * scale, scale)
            row.forEach {
                parts[it.part] = Box(x, y + (rowHigh - it.height) * scale / 2, it.width * scale, it.height * scale, scale)
                x += it.width * scale + gap
            }
        }
        val lineTop = fixedTop + high + if (line.isNotEmpty() && shownTop.isNotEmpty()) LINE_GAP * u * s else 0f
        spread(line, Zone.LINE, lineTop, lineScale, lineHigh)
        val rowsTop = lineTop + lineHigh * lineScale + if (headerShown) END_GAP * u * s else 0f
        val belowTop = page.height - page.bottom - belowHigh * belowScale
        spread(below, Zone.BELOW, belowTop, belowScale, belowHigh)
        val rowsBottom = belowTop - belowGap
        val each = if (page.rows <= 0) 0f else ((rowsBottom - rowsTop) / page.rows).coerceIn(0f, page.rowMost)
        return Plan(parts, zones, rowsTop, rowsBottom, each)
    }
}
