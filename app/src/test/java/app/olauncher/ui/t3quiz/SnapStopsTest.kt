package app.olauncher.ui.t3quiz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapStopsTest {

    private val page = 500
    private val gap = 10

    private val cards = listOf(100..400, 410..1100, 1110..1400)
    private val max = 1500 - page
    private val stops = SnapStops.of(cards, gap, page, max)

    @Test
    fun shortCardsGetOneStopTallCardsTwo() {
        assertEquals(listOf(0, 90, 400, 610, 1000), stops.points)
        assertEquals(listOf(400..610), stops.free)
    }

    @Test
    fun flingAlwaysLandsOnTheNextStopOutsideTallCards() {
        assertEquals(90, stops.flingTarget(0, 0, down = true, page = page))
        assertEquals(400, stops.flingTarget(90, 90, down = true, page = page))
        assertEquals(90, stops.flingTarget(400, 400, down = false, page = page))
        assertEquals(1000, stops.flingTarget(610, 610, down = true, page = page))
        assertEquals(1000, stops.flingTarget(1000, 1000, down = true, page = page))
    }

    @Test
    fun flingCountsFromWhereTheTouchStarted() {
        assertEquals(90, stops.flingTarget(0, 80, down = true, page = page))
        assertEquals(400, stops.flingTarget(90, 200, down = true, page = page))
        assertEquals(90, stops.flingTarget(400, 300, down = false, page = page))
        assertEquals(610, stops.flingTarget(90, 600, down = true, page = page))
        assertEquals(1000, stops.flingTarget(400, 900, down = true, page = page))
    }

    @Test
    fun cardsOverflowingByAFewPixelsGetNoSecondStop() {
        val near = SnapStops.of(listOf(100..605), gap, page, 1000)
        assertEquals(listOf(0, 90, 1000), near.points)
    }

    @Test
    fun flingInsideATallCardMovesAtMostAPage() {
        assertEquals(610, stops.flingTarget(500, 500, down = true, page = page))
        assertEquals(400, stops.flingTarget(500, 500, down = false, page = page))
        val long = SnapStops.of(listOf(0..3000), gap, page, 3500)
        assertEquals(1425, long.flingTarget(1000, 1000, down = true, page = page))
    }

    @Test
    fun slowDragSettlesOnTheNearestStopExceptInsideATallCard() {
        assertEquals(90, stops.settleTarget(200))
        assertEquals(400, stops.settleTarget(300))
        assertEquals(500, stops.settleTarget(500))
        assertTrue(stops.inFree(500))
        assertFalse(stops.inFree(400))
        assertEquals(610, stops.settleTarget(700))
    }

    @Test
    fun mockupGrowsToItsPage() {
        assertNull(MockupRenderer.grownSize(360, 400, 360, 450))
        assertEquals(480 to 854, MockupRenderer.grownSize(480, 854, 360, 450))
        assertEquals(480 to 450, MockupRenderer.grownSize(480, 300, 360, 450))
        assertEquals(1600 to 1600, MockupRenderer.grownSize(5000, 5000, 360, 450))
    }

    @Test
    fun mockupLosesTheDefaultMargin() {
        val html = MockupRenderer.withoutMargin("<!DOCTYPE html><div>x</div>")
        assertTrue(html.startsWith("<!doctype html>"))
        assertTrue(html.contains("html,body{margin:0}"))
        assertEquals(1, Regex("doctype", RegexOption.IGNORE_CASE).findAll(html).count())
        assertTrue(MockupRenderer.withoutMargin("<div>y</div>").endsWith("<div>y</div>"))
    }
}
