package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.json.JSONObject
import java.io.File
import java.time.ZoneId

class AssistantListsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val rules = AssistantListsRules

    private fun body(stamp: String, memory: String = "Kite flying") = """
        {"stamp":"$stamp",
         "memories":[{"id":"m1","title":"$memory","heading":"Hobbies","words":"You fly kites.","note":"Long note","saved":"2030-01-01"},
                     {"id":"m2","title":"A fern","heading":"Plants","words":"You grow a fern.","saved":"2030-01-02"},
                     {"id":"m3","title":"Chess","heading":"Hobbies","words":"You play chess.","saved":"2030-01-02"}],
         "changes":[{"id":"c1","title":"Shorter news","before":"","now":"One item.","at":"2030-01-02T10:00:00.000Z","undo":true},
                    {"id":"c2","title":"Old one","before":"a","now":"b","at":"2030-01-01T10:00:00.000Z","undo":false,"undone":true}],
         "jobs":[{"id":"j1","title":"Water the fern","words":"I remind you.","section":"day","short":"7 am","when":"Every day, 7 am",
                  "last":"2030-01-01T07:00:00.000Z","failed":"No signal.","next":"2030-01-02T07:00:00.000Z","paused":false,
                  "canPause":true,"canRemove":false,"edit":{"times":["07:00"],"days":[]}}]}
    """.trimIndent()

    private fun data(stamp: String = "s1") = (rules.parse(body(stamp)) as AssistantListsAnswer.Full).data

    @Test
    fun timesAreWordedAsTheServerWordsThem() {
        assertEquals("12 am", rules.listTime("00:00"))
        assertEquals("3:30 am", rules.listTime("03:30"))
        assertEquals("12 pm", rules.listTime("12:00"))
        assertEquals("9:05 pm", rules.listTime("21:05"))
        assertEquals("12, 5 pm", rules.listTimes(listOf("17:00", "12:00")))
        assertEquals("8 am, 8 pm", rules.listTimes(listOf("08:00", "20:00")))
    }

    @Test
    fun nearDaysAreNamedAndTheRestDated() {
        assertEquals("Tomorrow", rules.listDayName("2030-01-01", "2029-12-31"))
        assertEquals("Yesterday", rules.listDayName("2029-12-30", "2029-12-31"))
        assertEquals("Sun 6 Jan, 6 pm", rules.listMoment(LocalMoment("2030-01-06", "18:00"), "2030-01-01"))
        assertEquals("Mon 31 Dec 2029, 11:13 am", rules.listChanged(LocalMoment("2029-12-31", "11:13"), "2030-01-01"))
        assertEquals("Today", rules.changeHeading("2030-01-01", "2030-01-01"))
        assertEquals("On set days", rules.SECTION_NAMES["dates"])
    }

    @Test
    fun isoTimesAreReadInTheZoneGiven() {
        assertEquals(LocalMoment("2030-01-02", "09:00"), rules.local("2030-01-01T22:00:00.000Z", ZoneId.of("Australia/Sydney")))
        assertNull(rules.local(null))
        assertNull(rules.local("soon"))
    }

    @Test
    fun listsAreReadAndGrouped() {
        val data = data()
        assertEquals(listOf("Hobbies", "Plants"), rules.memoryGroups(data.memories).map { it.heading })
        assertEquals(listOf("m1", "m3"), rules.memoryGroups(data.memories)[0].items.map { it.id })
        assertEquals("Long note", data.memories[0].note)
        assertNull(data.memories[1].note)
        assertEquals(listOf("Today", "Tue 1 Jan"), rules.changeGroups(data.changes, "2030-01-02", ZoneId.of("UTC")).map { it.heading })
        assertEquals("Every day", rules.jobGroups(data.jobs)[0].heading)
        val job = data.jobs[0]
        assertTrue(job.canPause)
        assertFalse(job.canRemove)
        assertEquals("No signal.", job.failed)
        assertNull(job.edit.date)
        assertEquals(emptyList<String>(), job.edit.days)
        assertEquals(AssistantListsAnswer.Unchanged, rules.parse("""{"stamp":"s1","unchanged":true}"""))
        assertNull(rules.parse("""{"error":"no"}"""))
    }

    @Test
    fun searchKeepsOnlyHeadingsWithAMatch() {
        val groups = rules.matching(rules.memoryGroups(data().memories), "kite hob") { "${it.title} ${it.heading}" }
        assertEquals(listOf("m1"), groups.flatMap { g -> g.items.map { it.id } })
    }

    @Test
    fun theStampIsReadFromTheChat() {
        assertEquals("abc", rules.stampOf(JSONObject("""{"lists":"abc"}""")))
        assertNull(rules.stampOf(JSONObject("{}")))
        assertEquals("abc", T3Live.listsStamp("""data: {"type":"live","live":null,"lists":"abc"}"""))
        assertNull(T3Live.listsStamp("""data: {"type":"changed"}"""))
    }

    @Test
    fun editsSendOnlyWhatChanged() {
        val data = data()
        assertNull(rules.memoryEdit(data.memories[0], "Kite flying", "You fly kites."))
        val memory = rules.memoryEdit(data.memories[0], "Kites", "You fly kites.")!!
        assertEquals("Kites", memory.getString("title"))
        assertFalse(memory.has("words"))
        val job = data.jobs[0]
        assertNull(rules.jobEdit(job, job.title, job.words, job.edit))
        val later = rules.jobEdit(job, job.title, job.words, JobTimes(listOf("08:00"), emptyList(), "2030-01-01"))!!
        assertEquals("08:00", later.getJSONArray("times").getString(0))
        assertFalse(later.has("days"))
        assertFalse(later.has("date"))
        assertEquals("Every day", rules.daysWords(emptyList()))
        assertEquals("Mon, Fri", rules.daysWords(listOf("fri", "mon")))
    }

    @Test
    fun theCopyOnThePhoneSurvivesAndGoesWithTheStamp() {
        val file = File(folder.root, "lists.json")
        val cache = AssistantListsCache(file)
        assertNull(cache.kept())
        assertNotNull(cache.keep(body("s1")))
        assertEquals("s1", AssistantListsCache(file).kept()?.stamp)
        assertNull(cache.keep("""{"stamp":"s2","unchanged":true}"""))
        assertFalse(cache.outdated("s1"))
        assertTrue(cache.outdated("s2"))
        assertFalse(file.exists())
        assertNull(AssistantListsCache(file).kept())
        assertEquals("s1", cache.kept()?.stamp)
        cache.drop()
        assertNull(cache.kept())
    }

    @Test
    fun theListsAreShutWheneverTheChatIs() {
        assertFalse(rules.closed(locked = false, blocked = false, lockdownShut = false, rowLocked = false))
        assertTrue(rules.closed(locked = true, blocked = false, lockdownShut = false, rowLocked = false))
        assertTrue(rules.closed(locked = false, blocked = true, lockdownShut = false, rowLocked = false))
        assertTrue(rules.closed(locked = false, blocked = false, lockdownShut = true, rowLocked = false))
        assertTrue(rules.closed(locked = false, blocked = false, lockdownShut = false, rowLocked = true))
    }

    @Test
    fun aMemoryCarriesItsSourceAndItsLimits() {
        val data = (rules.parse("""{"stamp":"s","changes":[],"jobs":[],"memories":[
            {"id":"page","title":"Always in mind","source":"Made up","can":{"forget":false},"most":7000},
            {"id":"m1","title":"Tea"}]}""") as AssistantListsAnswer.Full).data
        val (page, tea) = data.memories
        assertTrue(page.isPage)
        assertEquals("Made up", page.source)
        assertFalse(page.canForget)
        assertEquals(7000, page.most)
        assertFalse(tea.isPage)
        assertEquals(null, tea.source)
        assertTrue(tea.canForget)
        assertEquals(1000, tea.most)
    }

    @Test
    fun thePageIsReadInItsSections() {
        assertEquals(listOf(PageSection("Who you are", "One.\n\nTwo # not a heading."), PageSection("Right now", "")),
            rules.sections("# Who you are\nOne.\n\nTwo # not a heading.\n\n# Right now"))
    }

    @Test
    fun aValueNeverBreaksInsideATimeOrADate() {
        assertEquals("Sun\u00A027\u00A0Dec, 1:53\u00A0am", rules.unbroken("Sun 27 Dec, 1:53 am"))
        assertEquals("Every day at 7 and 9\u00A0pm from 3\u00A0Jan", rules.unbrokenTimes("Every day at 7 and 9 pm from 3 Jan"))
    }

    @Test
    fun anEndCountsToTheEndOfItsDayOrItsMoment() {
        val now = LocalMoment("2030-01-05", "08:00")
        assertFalse(rules.hasEnded("2030-01-05", now))
        assertTrue(rules.hasEnded("2030-01-04", now))
        assertTrue(rules.hasEnded("2030-01-05 08:00", now))
        assertFalse(rules.hasEnded("2030-01-05 08:01", now))
        assertTrue(rules.isRealEnd("2028-02-29"))
        assertFalse(rules.isRealEnd("2030-02-29"))
        assertFalse(rules.isRealEnd("2030-01-05 24:00"))
        assertEquals("Sat 5 Jan", rules.endsText("2030-01-05", "2030-01-01"))
        assertEquals("Sat 5 Jan, 7:59 am", rules.endsText("2030-01-05 07:59", "2030-01-01"))
    }

    @Test
    fun aLineOfThePageShowsItsEnd() {
        val now = LocalMoment("2030-01-01", "08:00")
        assertEquals("2030-01-05", rules.lineEnds("The pool is shut (until 2030-01-05)."))
        assertNull(rules.lineEnds("The pool is shut (until 2030-02-30)"))
        assertNull(rules.lineEnds("(until 2030-01-05) and on"))
        assertEquals("The pool is shut (until Sat 5 Jan)", rules.pageLineShown("The pool is shut (until 2030-01-05)", now))
        assertEquals("The pool is shut (ended Mon 31 Dec 2029)", rules.pageLineShown("The pool is shut (until 2029-12-31)", now))
        assertEquals("No end here.", rules.pageLineShown("No end here.", now))
    }

    @Test
    fun aMemoryCarriesItsEndAndItsRelatedOnes() {
        val (over, later, plain) = (rules.parse("""{"stamp":"s","changes":[],"jobs":[],"memories":[
            {"id":"m1","ends":"2029-12-31","ended":true,"related":[{"id":"m2","title":"Tea"}]},
            {"id":"m2","ends":"2030-01-05"},{"id":"m3"}]}""") as AssistantListsAnswer.Full).data.memories
        val now = LocalMoment("2030-01-01", "08:00")
        assertTrue(over.over(now))
        assertEquals(listOf(RelatedMemory("m2", "Tea")), over.related)
        assertFalse(later.over(now))
        assertTrue(later.over(LocalMoment("2030-01-06", "00:00")))
        assertFalse(plain.over(now))
        assertNull(plain.ends)
        assertEquals(emptyList<RelatedMemory>(), plain.related)
    }
}
