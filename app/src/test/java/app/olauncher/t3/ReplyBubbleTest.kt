package app.olauncher.t3

import app.olauncher.t3.ReplyBubbleRules.Arrival
import app.olauncher.t3.ReplyBubbleRules.Mode
import app.olauncher.t3.ReplyBubbleRules.Scene
import app.olauncher.t3.ReplyBubbleRules.Screen
import app.olauncher.t3.ReplyBubbleRules.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyBubbleTest {

    private val screen = Screen(480, 854, 36, 72)

    @Test fun whichRepliesCount() {
        val sent = setOf("a")
        assertFalse(ReplyBubbleRules.counts(Mode.OFF, "reply", listOf("a"), sent))
        assertTrue(ReplyBubbleRules.counts(Mode.SIDE_BUTTON, "reply", listOf("b", "a"), sent))
        assertFalse(ReplyBubbleRules.counts(Mode.SIDE_BUTTON, "reply", listOf("b"), sent))
        assertTrue(ReplyBubbleRules.counts(Mode.REPLIES, "reply", emptyList(), sent))
        assertTrue(ReplyBubbleRules.counts(Mode.REPLIES, "result", listOf("b"), sent))
        assertFalse(ReplyBubbleRules.counts(Mode.REPLIES, "morning", emptyList(), sent))
        assertTrue(ReplyBubbleRules.counts(Mode.ALL, null, emptyList(), emptySet()))
        assertEquals(Mode.ALL, Mode.of(null))
    }

    @Test fun nothingWhenGated() {
        val ok = Scene(on = true, counts = true)
        assertEquals(Arrival.BUBBLE, ReplyBubbleRules.arrival(ok))
        listOf(ok.copy(on = false), ok.copy(counts = false), ok.copy(appNews = true), ok.copy(locked = true), ok.copy(screen = false),
            ok.copy(service = false), ok.copy(chatShown = true), ok.copy(blockScreen = true), ok.copy(call = true), ok.copy(bedtime = true))
            .forEach { assertEquals("$it", Arrival.NONE, ReplyBubbleRules.arrival(it)) }
    }

    @Test fun faceOnly() {
        val ok = Scene(on = true, counts = true)
        listOf(ok.copy(quiet = true), ok.copy(fullscreen = true), ok.copy(sideways = true), ok.copy(keyboard = true))
            .forEach { assertEquals("$it", Arrival.FACE, ReplyBubbleRules.arrival(it)) }
    }

    @Test fun onHomeOnlyFromTheAvatar() {
        val home = Scene(on = true, counts = true, home = true, homeAvatar = true)
        assertEquals(Arrival.HOME, ReplyBubbleRules.arrival(home))
        assertEquals(Arrival.HOME, ReplyBubbleRules.arrival(home.copy(service = false)))
        assertEquals(Arrival.NONE, ReplyBubbleRules.arrival(home.copy(homeAvatar = false)))
        assertEquals(Arrival.NONE, ReplyBubbleRules.arrival(home.copy(homeOn = false)))
        assertEquals(Arrival.NONE, ReplyBubbleRules.arrival(home.copy(quiet = true)))
        assertEquals(Arrival.NONE, ReplyBubbleRules.arrival(home.copy(locked = true)))
    }

    @Test fun whenTheFaceShows() {
        val message = ReplyBubbleRules.Faces(pinned = false, message = true, locked = false, screen = true, chatShown = false, blockScreen = false, picture = false, homeAvatar = false)
        assertTrue(ReplyBubbleRules.faceShows(message))
        assertFalse(ReplyBubbleRules.faceShows(message.copy(message = false)))
        assertFalse(ReplyBubbleRules.faceShows(message.copy(locked = true)))
        val pinned = message.copy(pinned = true, message = false)
        assertTrue(ReplyBubbleRules.faceShows(pinned))
        assertTrue(ReplyBubbleRules.faceShows(pinned.copy(locked = true)))
        listOf(pinned.copy(screen = false), pinned.copy(chatShown = true), pinned.copy(blockScreen = true), pinned.copy(picture = true), pinned.copy(homeAvatar = true))
            .forEach { assertFalse("$it", ReplyBubbleRules.faceShows(it)) }
    }

    @Test fun swipeMarksReadOnlyWhenAllWasShown() {
        val first = AssistantMessage("1", 1, false, "one", read = false)
        val second = AssistantMessage("2", 2, false, "two", read = false)
        assertTrue(ReplyBubbleRules.marksRead(true, "1", listOf(first)))
        assertFalse(ReplyBubbleRules.marksRead(false, "1", listOf(first)))
        assertFalse(ReplyBubbleRules.marksRead(true, "2", listOf(first, second)))
        assertTrue(ReplyBubbleRules.marksRead(true, "2", listOf(first.copy(read = true), second)))
        assertFalse(ReplyBubbleRules.marksRead(true, "3", listOf(first)))
        assertFalse(ReplyBubbleRules.marksRead(true, "1", listOf(first.copy(files = emptyList(), threads = listOf(AssistantThreadLink("e", "t", "x"))))))
    }

    @Test fun resolved() {
        assertTrue(ReplyBubbleRules.goneFor("1", "1"))
        assertTrue(ReplyBubbleRules.goneFor("1", null))
        assertFalse(ReplyBubbleRules.goneFor("2", "1"))
        assertFalse(ReplyBubbleRules.goneFor(null, "1"))
    }

    @Test fun textForTheLetters() {
        assertEquals("It's \"done\" - both...", ReplyBubbleRules.clean("It’s “done” — both…"))
        assertEquals("Total \$4.50 £2 €3 @home #1 a_b [x]", ReplyBubbleRules.clean("Total \$4.50 £2 €3 @home #1 a_b [x]"))
        assertEquals("Shopping - milk - eggs", ReplyBubbleRules.clean("## Shopping\n\n• **milk**\n- eggs 🥚"))
        assertEquals("See the list here", ReplyBubbleRules.clean("See [the list](https://example.com) ![a](b.png) `here`"))
        assertEquals("Day, Time Mon, 9", ReplyBubbleRules.clean("| Day | Time |\n|---|---|\n| Mon | 9 |"))
        assertEquals("cafe ok?", ReplyBubbleRules.clean("café 👍 ok?"))
        assertFalse('?' in ReplyBubbleRules.clean("Привет 🎉 done"))
    }

    @Test fun everySignHasALetter() {
        "\$£€@#_[]{}<>^|\\°".forEach { assertNotNull("$it", BubbleFont.glyph(it)) }
    }

    @Test fun cutsAtASentenceThenAWord() {
        val text = "First one. Second one. Third one is rather long."
        assertEquals(text, ReplyBubbleRules.cut(text) { true })
        assertEquals("First one. Second one.", ReplyBubbleRules.cut(text) { it.length <= 30 })
        assertEquals("First...", ReplyBubbleRules.cut(text) { it.length <= 8 })
    }

    @Test fun shortVersionStandsIn() {
        assertEquals(ReplyBubbleRules.Words("Done.", true), ReplyBubbleRules.words("Done.", null) { true })
        assertEquals(ReplyBubbleRules.Words("Short.", false), ReplyBubbleRules.words("A much longer message.", "Short.") { true })
        assertEquals(false, ReplyBubbleRules.words("Cut off by the server…", null) { true }?.whole)
        assertNull(ReplyBubbleRules.words("🎉", null) { true })
    }

    @Test fun placing() {
        val size = 84
        val start = ReplyBubbleRules.faceY(screen, ReplyBubbleRules.START, size)
        assertTrue(start >= screen.top && start + size <= screen.height - screen.bottom)
        assertEquals(12, ReplyBubbleRules.faceX(screen, ReplyBubbleRules.START, size, 12))
        assertEquals(480 - 84 - 12, ReplyBubbleRules.faceX(screen, Spot(true, 0f), size, 12))
        assertEquals(screen.top, ReplyBubbleRules.faceY(screen, Spot(false, -1f), size))
        assertEquals(500 - size, ReplyBubbleRules.faceY(screen, ReplyBubbleRules.START, size, keyboardTop = 500))
        val dropped = ReplyBubbleRules.dropped(screen, size, 400, 300)
        assertTrue(dropped.right)
        assertEquals(300, ReplyBubbleRules.faceY(screen, dropped, size))
        assertTrue(ReplyBubbleRules.below(screen, 60, size))
        assertFalse(ReplyBubbleRules.below(screen, 600, size))
    }

    @Test fun dragZonesAndGestures() {
        val size = 84
        val (lx, ly) = ReplyBubbleRules.zoneCentre(screen, ReplyBubbleRules.Zone.LOCK, size)
        val (dx, dy) = ReplyBubbleRules.zoneCentre(screen, ReplyBubbleRules.Zone.DISMISS, size)
        assertEquals(ReplyBubbleRules.Zone.LOCK, ReplyBubbleRules.zone(screen, lx + 20, ly, size))
        assertEquals(ReplyBubbleRules.Zone.DISMISS, ReplyBubbleRules.zone(screen, dx, dy - 20, size))
        assertNull(ReplyBubbleRules.zone(screen, 240, 427, size))
        assertEquals(ReplyBubbleRules.Gesture.SWIPE, ReplyBubbleRules.gesture(40f, 5f, 100, 16, 500))
        assertEquals(ReplyBubbleRules.Gesture.DRAG, ReplyBubbleRules.gesture(0f, 0f, 600, 16, 500))
        assertEquals(ReplyBubbleRules.Gesture.NONE, ReplyBubbleRules.gesture(5f, 40f, 100, 16, 500))
        assertTrue(ReplyBubbleRules.swiped(-60f, size))
        assertFalse(ReplyBubbleRules.swiped(20f, size))
    }
}
