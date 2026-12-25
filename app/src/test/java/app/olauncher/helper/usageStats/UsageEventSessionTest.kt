package app.olauncher.helper.usageStats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class UsageEventSessionTest {

    private val day = 24 * 60 * 60_000L
    private val midnight = 1_766_500_000_000L

    private class Log {
        val events = ArrayList<UsageLogEvent>()
        var asked = 0
        fun add(at: Long, type: Int, pkg: String, cls: String? = "$pkg.Main") {
            val i = events.indexOfLast { it.timeStamp <= at } + 1
            events.add(i, UsageLogEvent(at, type, pkg, cls))
        }
        fun query(from: Long, to: Long) = events.filter { it.timeStamp in from until to }.also { asked += it.size }
    }

    private fun full(log: Log, start: Long, to: Long, front: List<String>) =
        OldForegroundStats.read(start, to, to, front, "own", { a, b -> log.events.filter { it.timeStamp in a until b } }) { !it.contains(":") }

    private fun kept(session: UsageEventSession, log: Log, start: Long, to: Long, elapsed: Long, front: List<String>) =
        ForegroundStats.from(session.read(start, to, to, elapsed), start, to, front, "own", { pkg, at, from ->
            session.opened(pkg, at, from, to) { ForegroundStats.openAtEnd(log.query(from - day, from), pkg, at) }
        }, { !it.contains(":") }, { to })

    private fun totals(stats: List<ComponentForegroundStat>) = stats.groupBy { it.packageName }.mapValues { (_, list) ->
        var end = Long.MIN_VALUE
        list.sortedBy { it.beginTime }.sumOf { s ->
            val from = maxOf(s.beginTime, end)
            end = maxOf(end, s.endTime)
            maxOf(0L, s.endTime - from)
        }
    }

    private fun check(session: UsageEventSession, log: Log, start: Long, to: Long, elapsed: Long, front: List<String>, note: String) {
        val old = full(log, start, to, front)
        val new = kept(session, log, start, to, elapsed, front)
        assertEquals(note, old, new)
        assertEquals(note, totals(old), totals(new))
    }

    @Test
    fun randomDaysMatchAFullRead() {
        var reads = 0
        repeat(150) { seed ->
            val random = Random(seed)
            val log = Log()
            val session = UsageEventSession(log::query)
            val apps = listOf("a", "b", "b.lite", "c", "own", "android")
            val open = HashMap<String, String>()
            var now = midnight - 6 * 60 * 60_000L
            val boot = now - 5_000_000L
            var start = now - Math.floorMod(now - midnight, day)
            repeat(900) {
                now += random.nextLong(200, 90_000)
                if (random.nextInt(40) == 0) now += random.nextLong(3_600_000L)
                start = midnight + Math.floorDiv(now - midnight, day) * day
                when (random.nextInt(24)) {
                    0 -> { log.add(now, 26, "android", null); if (random.nextBoolean()) open.clear() }
                    1 -> { log.add(now, 27, "android", null); open.clear() }
                    2 -> open.keys.randomOrNull(random)?.let { log.add(now, 3, it, open[it]); log.add(now + 1, 4, it, open[it]); now += 2 }
                    3 -> open.keys.randomOrNull(random)?.let { open.remove(it) }
                    4 -> log.add(now, 2, apps.random(random), "x.Other")
                    in 5..14 -> {
                        val app = apps.random(random)
                        val cls = "$app." + listOf("Main", "Second").random(random)
                        log.add(now, 1, app, cls)
                        open[app] = cls
                    }
                    else -> open.keys.randomOrNull(random)?.let { app ->
                        val cls = open.remove(app)
                        log.add(now, if (random.nextInt(4) == 0) 23 else 2, app, cls)
                        if (random.nextInt(3) == 0) log.add(now + random.nextLong(40), 23, app, cls)
                    }
                }
                if (random.nextInt(3) == 0) {
                    log.events.lastOrNull()?.let { now = maxOf(now, it.timeStamp + 1) }
                    val front = open.keys.filter { random.nextInt(5) > 0 } + if (random.nextInt(6) == 0) listOf("c:remote") else emptyList()
                    check(session, log, start, now, now - boot, front, "seed $seed read $it")
                    reads++
                }
            }
        }
        assertTrue(reads > 10_000)
    }

    @Test
    fun appLeftOpenAcrossReadsAndMidnight() {
        val log = Log()
        val session = UsageEventSession(log::query)
        log.add(midnight - 600_000, 1, "a")
        var now = midnight - 300_000
        while (now < midnight + 30 * 60_000) {
            now += 30_000
            val start = if (now < midnight) midnight - day else midnight
            check(session, log, start, now, now - midnight + day, listOf("a"), "at ${now - midnight}")
        }
        log.add(now - 10, 2, "a")
        check(session, log, midnight, now, now - midnight + day, emptyList(), "closed")
        check(session, log, midnight, now + 200_000, now - midnight + day + 200_000, emptyList(), "later")
        assertEquals(mapOf("a" to now - 10 - midnight), totals(kept(session, log, midnight, now + 230_000, now - midnight + day + 230_000, emptyList())))
    }

    @Test
    fun aNewProcessReadsTheWholeDay() {
        val log = Log()
        log.add(midnight + 1_000, 1, "a")
        log.add(midnight + 500_000, 2, "a")
        val session = UsageEventSession(log::query)
        check(session, log, midnight, midnight + 9_000_000, 77, emptyList(), "first read")
    }

    @Test
    fun clockChangesReadTheDayAgain() {
        for (jump in listOf(-3_600_000L, -5_000L, 5_000L, 3_600_000L)) {
            val log = Log()
            val session = UsageEventSession(log::query)
            log.add(midnight + 7_200_000, 1, "a")
            log.add(midnight + 7_300_000, 2, "a")
            var now = midnight + 7_500_000
            var elapsed = 1_000_000L
            check(session, log, midnight, now, elapsed, emptyList(), "before $jump")
            val moved = log.events.map { it.copy(timeStamp = it.timeStamp + jump) }
            now += jump + 30_000
            elapsed += 30_000
            check(session, log, midnight, now, elapsed, emptyList(), "after $jump, log not moved yet")
            log.events.clear()
            log.events += moved
            repeat(20) {
                now += 30_000
                elapsed += 30_000
                check(session, log, midnight, now, elapsed, emptyList(), "after $jump, read $it")
            }
        }
    }

    @Test
    fun eventsUpToAMinuteLateAreCounted() {
        val log = Log()
        val session = UsageEventSession(log::query)
        val now = midnight + 1_000_000
        log.add(midnight + 100, 1, "a")
        check(session, log, midnight, now, 0, listOf("a"), "open")
        log.add(now - 55_000, 2, "a")
        log.add(now - 50_000, 1, "b")
        check(session, log, midnight, now + 30_000, 30_000, listOf("b"), "late")
    }

    @Test
    fun laterEventsAreCountedWithinFiveMinutes() {
        val log = Log()
        val session = UsageEventSession(log::query)
        val now = midnight + 5_000_000
        log.add(midnight + 100, 1, "a")
        check(session, log, midnight, now, 0, listOf("a"), "open")
        check(session, log, midnight, now + 30_000, 30_000, listOf("a"), "open")
        log.add(midnight + 2_000_000, 2, "a")
        val later = 30_000 + UsageEventSession.FULL_EVERY_MS
        check(session, log, midnight, now + later, later, emptyList(), "healed")
    }

    @Test
    fun anEmptyAnswerIsAskedAgain() {
        val log = Log()
        var allowed = false
        val session = UsageEventSession { a, b -> if (allowed) log.query(a, b) else emptyList() }
        log.add(midnight + 100, 1, "a")
        log.add(midnight + 90_100, 2, "a")
        assertTrue(session.read(midnight, midnight + 900_000, midnight + 900_000, 0).isEmpty())
        allowed = true
        assertEquals(2, session.read(midnight, midnight + 930_000, midnight + 930_000, 30_000).size)
    }

    @Test
    fun onlyNewEventsAreAskedFor() {
        val log = Log()
        val session = UsageEventSession(log::query)
        repeat(2_000) { log.add(midnight + it * 1_000L, if (it % 2 == 0) 1 else 2, "a") }
        val now = midnight + 3_000_000
        session.read(midnight, now, now, 0)
        log.asked = 0
        (4..9).forEach { session.read(midnight, now + 30_000L * it, now + 30_000L * it, 30_000L * it) }
        assertEquals(0, log.asked)
    }

    @Test
    fun aShortAnswerAfterAChangeOfZoneIsNotKept() {
        val log = Log()
        var missing = false
        val session = UsageEventSession { a, b -> log.query(a, b).let { if (missing) it.dropLast(2) else it } }
        repeat(20) { log.add(midnight + 8 * 3_600_000L + it * 60_000L, if (it % 2 == 0) 1 else 2, "a") }
        val now = midnight + 12 * 3_600_000L
        check(session, log, midnight, now, 0, emptyList(), "before")
        check(session, log, midnight, now + 130_000, 130_000, emptyList(), "settled")
        val moved = midnight + 2 * 3_600_000L
        missing = true
        session.read(moved, now + 140_000, now + 140_000, 140_000)
        missing = false
        check(session, log, moved, now + 150_000, 150_000, emptyList(), "after")
        check(session, log, moved, now + 400_000, 400_000, emptyList(), "later")
    }

    @Test
    fun finishedDaysAreReadOnce() {
        val days = FinishedDays<Int>()
        var reads = 0
        fun get(start: Long, wall: Long, elapsed: Long) = days.get(start, start + day - 1, wall, elapsed) { ++reads }
        assertEquals(1, get(midnight, midnight + day + 60_000, 0))
        assertEquals(2, get(midnight, midnight + 2 * day - 60_000, day - 120_000))
        assertEquals(3, get(midnight, midnight + 2 * day + 60_000, day))
        assertEquals(3, get(midnight, midnight + 2 * day + 3_660_000, day + 3_600_000))
        assertEquals(4, get(midnight + 3_600_000, midnight + 2 * day + 3_660_000, day + 3_600_000))
        assertEquals(5, get(midnight, midnight + 2 * day + 10_860_000, day + 3_600_000))
    }
}
