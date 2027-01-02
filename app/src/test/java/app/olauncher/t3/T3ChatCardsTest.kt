package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

class T3ChatCardsTest {

    private val zone = ZoneId.of("Europe/London")
    private fun local(day: Int, hour: Int, minute: Int = 0) =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private val now = local(28, 15, 24)
    private val later = T3Assistant.iso(now + 3_600_000)
    private val evenLater = T3Assistant.iso(now + 7_200_000)
    private val earlier = T3Assistant.iso(now - 1_000)
    private val art = CardArt.parse(File("src/main/assets/t3/card_art.json").readText())

    @Test
    fun folds() {
        listOf(
            Triple(null, null, false),
            Triple(null, later, true),
            Triple(null, earlier, false),
            Triple(CardFold(true), null, true),
            Triple(CardFold(true, earlier), earlier, false),
            Triple(CardFold(true, later), null, false),
            Triple(CardFold(false, later), later, false),
            Triple(CardFold(false), later, true),
            Triple(CardFold(false, later), evenLater, true),
        ).forEachIndexed { index, (fold, until, folded) ->
            assertEquals("case $index", folded, T3ChatCards.isCardFolded(fold, until, now))
        }
    }

    @Test
    fun cardFoldedByHandOpensWhenItsReminderIsDue() {
        val kept = T3ChatCards.keptFold(CardFold(true), later, now)
        assertEquals(CardFold(true, later), kept)
        assertFalse(T3ChatCards.isCardFolded(kept, later, now + 3_600_001))
        assertEquals(CardFold(true), T3ChatCards.keptFold(CardFold(true), null, now))
    }

    @Test
    fun foldsOfRequestsThatAreGoneAreDropped() {
        val cards = listOf(WaitingCard("a", "1"), WaitingCard("b", "2", later))
        val kept = T3CardFolds.kept(mapOf("a" to CardFold(true), "gone" to CardFold(true)), cards, now)
        assertEquals(mapOf("a" to CardFold(true)), kept)
        assertEquals(mapOf("a" to CardFold(true), "b" to CardFold(true, later)), T3CardFolds.all(cards, now))
    }

    @Test
    fun waitingCardsTakeTurnsAndPostponedOnesAreHiddenUntilDue() {
        val waiting = listOf(
            WaitingCard("postponed", "2026-12-28T01:00:00Z", later),
            WaitingCard("new", "2026-12-28T03:00:00Z"),
            WaitingCard("old", "2026-12-28T02:00:00Z", earlier),
        )
        val cards = T3ChatCards.waitingOrder(waiting, now)
        assertEquals(listOf("old", "new"), cards.map { it.key })
        assertEquals(listOf("postponed", "old", "new"), T3ChatCards.waitingOrder(waiting, now + 3_600_001).map { it.key })
        assertEquals("old", T3ChatCards.nextCard(cards, null)?.key)
        assertEquals("new", T3ChatCards.nextCard(cards, "old")?.key)
        assertEquals("old", T3ChatCards.nextCard(cards, "new")?.key)
        assertNull(T3ChatCards.nextCard(emptyList(), "old"))
    }

    @Test
    fun tonightOnlyWhileAhead() {
        val remind = AssistantRemind(60, "19:00", "09:00")
        assertEquals(
            listOf(
                RemindTime(RemindChoice.SOON, now + 3_600_000),
                RemindTime(RemindChoice.TONIGHT, local(28, 19)),
                RemindTime(RemindChoice.TOMORROW, local(29, 9)),
            ),
            T3ChatCards.remindTimes(remind, now, zone),
        )
        assertEquals(listOf(RemindChoice.SOON, RemindChoice.TOMORROW), T3ChatCards.remindTimes(remind, local(28, 19, 30), zone).map { it.choice })
        assertEquals(2, T3ChatCards.snoozeMinutes(now + 90_000, now))
        assertEquals(1, T3ChatCards.snoozeMinutes(now - 90_000, now))
    }

    @Test
    fun objectsColourFromTheBottomUp() {
        assertEquals(art.thing("box"), art.thing("constructor"))
        val box = art.thing("box")
        val half = T3ChatCards.partlyDone(box, 50)
        assertEquals(box.rows.drop(6), half.rows.drop(6))
        assertNotEquals(box.rows[2], half.rows[2])
        assertSame(box, T3ChatCards.partlyDone(box, 100))
    }

    @Test
    fun jobsAndReminderTimesSurviveBeingKept() {
        val body = """{"enabled":true,"remind":{"minutes":30,"tonight":"20:00","tomorrow":"08:30"},"chat":[
            {"id":"m1","from":"assistant","text":"On it","at":"2026-12-28T10:00:00Z","jobs":[
                {"id":"j1","environmentId":"env","threadId":"t1","title":"Tidy the box","object":"box","at":"2026-12-28T10:00:00Z","state":"working","percent":40,"note":"Building"},
                {"id":"j2","title":"Old","state":"nonsense"}]},
            {"id":"m2","from":"assistant","text":"Hi","at":"2026-12-28T10:01:00Z"}]}"""
        val chat = T3Assistant.parse(body)!!
        assertEquals(AssistantRemind(30, "20:00", "08:30"), chat.remind)
        assertEquals(listOf("j1"), chat.chat[0].jobs.map { it.id })
        assertEquals(40, chat.chat[0].jobs[0].percent)
        assertEquals(AssistantJobState.WORKING, chat.chat[0].jobs[0].state)
        assertTrue(chat.chat[1].jobs.isEmpty())
        val again = T3Assistant.parse(T3Assistant.json(chat))!!
        assertEquals(chat.remind, again.remind)
        assertEquals(chat.chat.map { it.jobs }, again.chat.map { it.jobs })
        val older = T3Assistant.parse("""{"enabled":true,"chat":[]}""")!!
        assertNull(older.remind)
    }

    @Test
    fun itemsCarryWhenTheyCloseAndWhetherTheRunEnded() {
        val items = T3Models.inbox(
            """{"items":[{"key":"k","kind":"secret","threadId":"t","requestId":"r","closesAt":"2026-12-28T16:20:00Z","runEnded":true},
            {"key":"k2","kind":"secret","threadId":"t","requestId":"r2"}]}""",
        )
        assertEquals("2026-12-28T16:20:00Z", items.first { it.key == "k" }.closesAt)
        assertTrue(items.first { it.key == "k" }.runEnded)
        assertNull(items.firstOrNull { it.key == "k2" }?.closesAt)
    }
}
