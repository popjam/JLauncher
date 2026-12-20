package app.olauncher.helper

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The pure parts of the project pages: aliases, the web files they read, the change log and your own use */
class ProjectPagesDataTest {

    // --- Aliases ---

    @Test
    fun oldNamesAndSubFoldersMeanTheirProject() {
        assertEquals("JLauncher", ProjectNames.canonical("olauncher"))
        assertEquals("JLauncher", ProjectNames.canonical("values"))
        assertEquals("JLauncher", ProjectNames.canonical(" jlauncher "))
        assertEquals("Meowfia", ProjectNames.canonical("Mafia"))
        assertEquals("Meowfia", ProjectNames.canonical("meowfia"))
        assertEquals("Meowfia", ProjectNames.canonical("sessions"))
        assertEquals("Newsletter", ProjectNames.canonical("Reddit-Newsletter"))
        assertEquals("Goosepipe", ProjectNames.canonical("goosepipe"))
        // Anything else stays as it is
        assertEquals("Tama", ProjectNames.canonical("tama"))
        assertEquals("scratch-pad", ProjectNames.canonical("scratch-pad"))
        assertEquals("Scratch", ProjectNames.canonical("Scratch"))
    }

    private fun project(minutes: Int, commits: Map<String, Pair<Int, Int>>? = null) = Vibecoding.Project(
        minutes, minutes / 5, hours = IntArray(24).also { it[20] = minutes }, commits = commits?.size ?: 0,
        added = commits?.values?.sumOf { it.first } ?: 0, removed = commits?.values?.sumOf { it.second } ?: 0, commitList = commits,
    )

    @Test
    fun aliasesOfADayArePutTogether() {
        val merged = Vibecoding.canonical(mapOf(
            "Mafia" to project(60),
            "meowfia" to project(30, mapOf("aaa" to (10 to 2))),
            "sessions" to project(10, mapOf("aaa" to (10 to 2), "bbb" to (5 to 0))),
            "scratch-pad" to project(20),
        ))
        assertEquals(setOf("Meowfia", "scratch-pad"), merged.keys)
        val m = merged.getValue("Meowfia")
        assertEquals(100, m.minutes)
        assertEquals(100, m.hours[20])
        // A commit both folders list counts once; a folder with no commits keeps the others' list
        assertEquals(2, m.commits)
        assertEquals(15, m.added)
        assertEquals(setOf("aaa", "bbb"), m.commitList?.keys)
    }

    @Test
    fun aliasesWithoutCommitListsAddUp() {
        val a = Vibecoding.Project(10, 1, commits = 2, added = 5)
        val b = Vibecoding.Project(10, 1, commits = 3, added = 7)
        val m = Vibecoding.merge(a, b)
        assertEquals(5, m.commits)
        assertEquals(12, m.added)
    }

    @Test
    fun filesAreReadUnderTheNamesNow() {
        val json = JSONObject("""{"2026-12-01":{"minutes":90,"prompts":9,"projects":{
            "olauncher":{"minutes":30,"prompts":3},"JLauncher":{"minutes":60,"prompts":6}}}}""")
        val day = Vibecoding.parse(json).getValue(LocalDate.of(2026, 12, 1))
        assertEquals(setOf("JLauncher"), day.projects.keys)
        assertEquals(90, day.projects.getValue("JLauncher").minutes)
    }

    // --- Goosepipe ---

    private val updates = """{"updates":[
        {"name":"JLauncher · Pages","done":1,"total":27,"percent":7,"phase":"build","step":"Building the foundation","updated":"2026-12-04T23:49:22Z"},
        {"name":"Old one","done":3,"total":4},
        {"name":"Finished","done":4,"total":4,"percent":100,"phase":null,"step":null},
        {"done":1,"total":2}
    ]}"""

    @Test
    fun updatesAsTheSiteShowsThem() {
        val list = GoosepipeUpdates.parse(updates)
        assertEquals(listOf("JLauncher · Pages", "Old one", "Finished"), list.map { it.name })
        assertEquals(7, list[0].percent)
        assertEquals("Building the foundation", list[0].step)
        assertEquals("build", list[0].phase)
        // Without a percent: the tasks
        assertEquals(75, list[1].percent)
        assertNull(list[1].step)
        assertFalse(list[1].finished)
        assertTrue(list[2].finished)
        assertNull(list[2].phase)
    }

    @Test
    fun updatesFromT3Mod() {
        val text = """{"updates":[
            {"id":"env-pc/t-1","environmentId":"env-pc","threadId":"t-1","name":"T3 Mod · Updates","done":2,"total":5,"percent":40,"waiting":"Approve the push","finished":false},
            {"id":"env-mac/t-2","environmentId":"env-mac","threadId":"t-2","name":"JLauncher · Fix","done":1,"total":1,"percent":100,"finished":true},
            {"name":"Settled small job","done":0,"total":1,"percent":0,"finished":true}
        ]}"""
        val list = GoosepipeUpdates.parse(GoosepipeUpdates.fromRaw(text))
        assertEquals(listOf("env-pc", "env-mac", null), list.map { it.environmentId })
        assertEquals(listOf("t-1", "t-2", null), list.map { it.threadId })
        assertEquals(listOf(false, true, true), list.map { it.finished })
        assertEquals("Approve the push", list[0].waiting)
        assertNull(GoosepipeUpdates.fromRaw("<html>"))
        assertNull(GoosepipeUpdates.fromRaw("""{"error":"nope"}"""))
        assertEquals(emptyList<Any>(), GoosepipeUpdates.parse(null))
        assertEquals(emptyList<Any>(), GoosepipeUpdates.parse("nonsense"))
        assertEquals(0, GoosepipeUpdates.percent(0, 0))
    }

    // --- Meowfia ---

    @Test
    fun rolesThenFlowers() {
        val cards = MeowfiaData.cards("""{"roles":[
            {"name":"Pigeon","type":"farm","team":"Farm","text":"Lay an egg."},
            {"name":"House Cat","type":"meowfia","team":"Meowfia","text":"Purr."},
            {"type":"farm"}],
            "flowers":[{"name":"Sunflower","type":"flower","text":"Learn.","group":"Information"}]}""")
        assertEquals(listOf("Pigeon", "House Cat", "Sunflower"), cards.map { it.name })
        assertFalse(cards[0].meowfia)
        assertTrue(cards[1].meowfia)
        assertTrue(cards[2].flower)
        assertEquals("Information", cards[2].group)
        assertNull(cards[2].team)
        assertTrue(MeowfiaData.cards("{}").isEmpty())
    }

    @Test
    fun cardPageParts() {
        val cards = MeowfiaData.cards("""{"roles":[
            {"name":"Kookaburra","team":"Farm","text":"Visit.","reading":"Confused: a wrong animal.",
             "tiers":[{"tier":10,"name":"Hugs and confusion"},{"tier":50,"name":"Investigation"}]},
            {"name":"Sheep","team":"Farm","text":"Baa.","reading":"","tiers":[]}],
            "flowers":[{"name":"Angel's Trumpet","text":"Toot.","note":"Say it aloud."}]}""")
        assertEquals("Confused: a wrong animal.", cards[0].reading)
        assertEquals(listOf("Hugs and confusion", "Investigation"), cards[0].tiers)
        assertNull(cards[1].reading)
        assertTrue(cards[1].tiers.isEmpty())
        assertEquals("Say it aloud.", cards[2].note)
        assertEquals("meowfia/angel_s_trumpet.webp", cards[2].portrait)
        assertEquals("cat_burgler", MeowfiaData.portraitSlug("Cat Burgler"))
    }

    @Test
    fun healthKeepsOnlyTheSummary() {
        val file = """{"measures":{"all":{"n":{"games":180,"rounds":525},"rows":[
            {"label":"Skill gradient","definition":"d","unit":"x","lo":1.5,"hi":null,"value":2.0,"met":true},
            {"label":"Card luck","unit":"%","lo":null,"hi":0.2,"value":0.5056,"met":false},
            {"label":"Neutrality","unit":"x","lo":0.85,"hi":1.15,"value":1.106,"met":true},
            {"label":"Talk","unit":"r","lo":0.15,"hi":null,"value":-0.116,"met":false}]},
            "control":{}}, "trend":[1,2,3]}"""
        val summary = MeowfiaData.healthSummary(file)!!
        assertFalse(summary.contains("trend"))
        val health = MeowfiaData.health(summary)!!
        assertEquals(180, health.games)
        assertEquals(525, health.rounds)
        assertEquals(4, health.measures.size)
        assertEquals(2, health.met)
        assertNull(health.measures[0].hi)
        assertEquals("2.0×", MeowfiaData.format(2.0, "x"))
        assertEquals("51%", MeowfiaData.format(0.5056, "%"))
        assertEquals("−0.12", MeowfiaData.format(-0.116, "r"))
        assertEquals("≥ 1.50×", MeowfiaData.target(health.measures[0]))
        assertEquals("≤ 20%", MeowfiaData.target(health.measures[1]))
        assertEquals("0.85×–1.15×", MeowfiaData.target(health.measures[2]))
        assertNull(MeowfiaData.health("""{"rows":[]}"""))
        assertNull(MeowfiaData.healthSummary("""{"measures":{}}"""))
    }

    // --- Change log ---

    @Test
    fun changesByDayNewestFirst() {
        val days = Changelog.parse("2026-12-05\tPages foundation\n2026-12-05\tJournal on the Mac\n2026-12-03\tMac pairing: paste works\n" +
            "garbage line\n2026-12-04\t\n2026-12-04\tFix: a tab\tin it\n")
        assertEquals(listOf(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 3)), days.map { it.first })
        assertEquals(listOf("Pages foundation", "Journal on the Mac"), days[0].second)
        assertEquals(listOf("Fix: a tab\tin it"), days[1].second)
        assertTrue(Changelog.parse("").isEmpty())
    }

    @Test
    fun sameSubjectTwiceOnADayShowsOnce() {
        val days = Changelog.parse("2026-12-05\tPages foundation\n2026-12-05\tJournal on the Mac\n2026-12-05\tPages foundation\n2026-12-04\tPages foundation\n")
        assertEquals(listOf("Pages foundation", "Journal on the Mac"), days[0].second)
        assertEquals(listOf("Pages foundation"), days[1].second)
    }

    // --- Your use ---

    @Test
    fun timeInTheForeground() {
        // Resumed 10-20 and 30-35, still on at the end from 50
        assertEquals(10L + 5 + 10, OwnUse.foregroundMs(listOf(10L to true, 20L to false, 30L to true, 35L to false, 50L to true), 0, 60))
        // The day opens in the app: counted from the start
        assertEquals(5L + 10, OwnUse.foregroundMs(listOf(5L to false, 20L to true, 30L to false), 0, 60))
        // A second resume (another activity) doesn't restart the count; out-of-range times are clipped
        assertEquals(20L, OwnUse.foregroundMs(listOf(-5L to true, 3L to true, 20L to false), 0, 60))
        assertEquals(0L, OwnUse.foregroundMs(emptyList(), 0, 60))
    }

    @Test
    fun fetchedAtMostEveryFewMinutes() {
        val min = WebCache.MIN_MS
        assertTrue(WebCache.due(0, 1_000))
        assertFalse(WebCache.due(1_000, 1_000 + min - 1))
        assertTrue(WebCache.due(1_000, 1_000 + min))
        // The clock went back
        assertTrue(WebCache.due(5_000, 1_000))
    }
}
