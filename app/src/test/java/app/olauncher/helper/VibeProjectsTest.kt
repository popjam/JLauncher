package app.olauncher.helper

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class VibeProjectsTest {

    private fun d(day: Int, month: Int = 12) = LocalDate.of(2026, month, day)

    @Test
    fun readsNewAndOldProjectFields() {
        val json = JSONObject("""{
          "2026-12-01": {"minutes": 60, "prompts": 5, "hours": [], "projects": {
            "a": {"minutes": 40, "prompts": 3, "tokens": 1000, "cost": 0.5, "hours": [0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,30,10,0,0],
                  "commits": 2, "added": 30, "removed": 4},
            "b": {"minutes": 20, "prompts": 2}}}}""")
        val day = Vibecoding.parse(json).getValue(d(1))
        val a = day.projects.getValue("a")
        assertEquals(1000L, a.tokens)
        assertEquals(0.5, a.cost, 1e-9)
        assertEquals(30, a.hours[20])
        assertEquals(Triple(2, 30, 4), Triple(a.commits, a.added, a.removed))
        val b = day.projects.getValue("b")
        assertEquals(0, b.commits)
        assertEquals(0, b.hours.sum())
    }

    @Test
    fun machinesAddUp() {
        val pc = Vibecoding.parse(JSONObject("""{"2026-12-01": {"minutes": 10, "prompts": 1, "projects": {"a": {"minutes": 10, "prompts": 1, "commits": 1, "added": 5}}}}"""))
        val mac = Vibecoding.parse(JSONObject("""{"2026-12-01": {"minutes": 5, "prompts": 2, "projects": {"a": {"minutes": 5, "prompts": 2, "tokens": 7}, "b": {"minutes": 1}}}}"""))
        val day = Vibecoding.add(pc.getValue(d(1)), mac.getValue(d(1)))
        val a = day.projects.getValue("a")
        assertEquals(15, a.minutes)
        assertEquals(3, a.prompts)
        assertEquals(7L, a.tokens)
        assertEquals(1, a.commits)
        assertEquals(5, a.added)
        assertEquals(setOf("a", "b"), day.projects.keys)
    }

    @Test
    fun aCommitBothMachinesSawCountsOnce() {
        val pc = Vibecoding.parse(JSONObject("""{"2026-12-01": {"minutes": 10, "prompts": 1, "projects": {"a": {"minutes": 10, "commits": 2, "added": 15, "removed": 1,
            "commitList": [["aaa", 5, 0], ["bbb", 10, 1]]}}}}"""))
        val mac = Vibecoding.parse(JSONObject("""{"2026-12-01": {"minutes": 5, "prompts": 2, "projects": {"a": {"minutes": 5, "commits": 2, "added": 13, "removed": 3,
            "commitList": [["bbb", 10, 1], ["ccc", 3, 2]]}}}}"""))
        val a = Vibecoding.add(pc.getValue(d(1)), mac.getValue(d(1))).projects.getValue("a")
        assertEquals(15, a.minutes)
        assertEquals(3, a.commits)
        assertEquals(18, a.added)
        assertEquals(3, a.removed)
        // Older files without hashes: the larger count, not both
        val old = Vibecoding.parse(JSONObject("""{"2026-12-01": {"minutes": 5, "prompts": 1, "projects": {"a": {"minutes": 5, "commits": 2, "added": 13}}}}"""))
        assertEquals(2, Vibecoding.add(pc.getValue(d(1)), old.getValue(d(1))).projects.getValue("a").commits)
    }

    @Test
    fun aDayWithOnlyCommitsHasNoTime() {
        val day = Vibecoding.parse(JSONObject("""{"2026-12-01": {"minutes": 0, "prompts": 0, "projects": {"a": {"commits": 1, "commitList": [["aaa", 5, 0]]}}}}"""))
            .getValue(d(1))
        assertEquals(false, day.hasTime)
        assertEquals(1, day.projects.getValue("a").commits)
    }

    @Test
    fun projectDaysAndTotal() {
        val all = Vibecoding.parse(JSONObject("""{
          "2026-12-01": {"projects": {"a": {"minutes": 10, "prompts": 1}, "b": {"minutes": 5}}},
          "2026-12-02": {"projects": {"b": {"minutes": 5}}},
          "2026-12-03": {"projects": {"a": {"minutes": 0, "prompts": 0, "tokens": 50}}}}"""))
        val a = VibeProjects.days(all, "a")
        // Spend alone isn't a day worked on
        assertEquals(setOf(d(1)), a.keys)
        assertEquals(10, VibeProjects.total(VibeProjects.days(all, "b").values).minutes)
    }

    @Test
    fun streaks() {
        val today = d(10)
        assertEquals(3 to 3, VibeProjects.streaks(setOf(d(8), d(9), d(10), d(1)), today))
        // Today not yet worked on: the run up to yesterday still counts
        assertEquals(2 to 4, VibeProjects.streaks(setOf(d(8), d(9), d(1), d(2), d(3), d(4)), today))
        assertEquals(0 to 1, VibeProjects.streaks(setOf(d(5)), today))
        assertEquals(0 to 0, VibeProjects.streaks(emptySet(), today))
        // Across a month's end
        assertEquals(3 to 3, VibeProjects.streaks(setOf(d(30, 11), d(1), d(2)), d(2)))
    }

    @Test
    fun bucketsByDayOrMonth() {
        val week = VibeProjects.buckets(d(7), d(14))
        assertEquals(7, week.size)
        assertEquals(d(7) to d(8), week.first())
        val year = VibeProjects.buckets(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1))
        assertEquals(12, year.size)
        assertEquals(LocalDate.of(2026, 2, 1) to LocalDate.of(2026, 3, 1), year[1])
        // A part month at either end
        val all = VibeProjects.buckets(LocalDate.of(2026, 9, 20), d(4))
        assertEquals(4, all.size)
        assertEquals(LocalDate.of(2026, 9, 20) to LocalDate.of(2026, 10, 1), all.first())
        assertEquals(d(1) to d(4), all.last())
        assertEquals(emptyList<Pair<LocalDate, LocalDate>>(), VibeProjects.buckets(d(4), d(4)))
    }

    @Test
    fun sumsPerBucket() {
        val days = mapOf(d(1) to Vibecoding.Project(10, 1, commits = 2), d(3) to Vibecoding.Project(5, 1), d(20) to Vibecoding.Project(1, 1))
        val sums = VibeProjects.sums(days, listOf(d(1) to d(3), d(3) to d(4), d(4) to d(20)))
        assertEquals(listOf(10, 5, 0), sums.map { it.minutes })
        assertEquals(2, sums[0].commits)
    }
}
