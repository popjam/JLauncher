package app.olauncher.t3

import app.olauncher.helper.BehindRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassChatTest {

    private val white = T3AssistantStyles.WHITE
    private val black = T3AssistantStyles.BLACK

    @Test fun fillsStayReadableOverWhiteAndBlack() {
        val pages = listOf(black, 0xFF101418.toInt(), white, 0xFFF2E8D0.toInt())
        val fills = listOf(null, 0xFF4F3710.toInt(), 0xFF1E1E1E.toInt(), 0xFFFFD54F.toInt(), 0xFF2E7D32.toInt(), 0xFF888888.toInt())
        val texts = listOf(null, white, black, 0xFF777777.toInt())
        GlassLook.entries.forEach { look ->
            pages.forEach { page ->
                fills.forEach { fill ->
                    texts.forEach { given ->
                        val base = fill ?: page
                        val text = T3AssistantStyles.textOn(given, base, page)
                        val a = GlassRules.needed(text, base, page, look.scrim, look.least)
                        assertTrue("$look $page $fill $given $a", GlassRules.worst(text, base, a, page, look.scrim) >= 4.5)
                        assertTrue(GlassRules.worst(text, base, a, page, look.bare) >= 4.5 || look.bare < look.scrim)
                    }
                }
            }
        }
    }

    @Test fun glassStaysSeeThroughWhereItCan() {
        val a = GlassRules.needed(white, 0xFF1E1E1E.toInt(), black, 0f, GlassLook.MESSAGES.least)
        assertTrue(a in 0.55f..0.75f)
    }

    @Test fun onlyWellClearOfEverythingIsEmpty() {
        val drawn = listOf(GlassRules.Box(100, 100, 200, 150))
        assertFalse(GlassRules.empty(150f, 120f, drawn, 10))
        assertFalse(GlassRules.empty(95f, 120f, drawn, 10))
        assertFalse(GlassRules.empty(150f, 159f, drawn, 10))
        assertTrue(GlassRules.empty(150f, 161f, drawn, 10))
        assertTrue(GlassRules.empty(50f, 120f, drawn, 10))
    }

    @Test fun blurSpreadsAndKeepsFlatColour() {
        val flat = IntArray(25) { 0xFF336699.toInt() }
        GlassRules.blur(flat, 5, 5, 2)
        assertTrue(flat.all { it == 0xFF336699.toInt() })
        val dot = IntArray(25) { black }.also { it[12] = white }
        GlassRules.blur(dot, 5, 5, 1)
        assertTrue(dot[12] != white && dot[11] != black)
    }

    @Test fun glassIsTheChatInEveryRule() {
        listOf(false, true).forEach { locked ->
            listOf(false, true).forEach { waits ->
                assertEquals(T3QuickRules.refuses(locked, T3SideButton.CHAT, waits), T3QuickRules.refuses(locked, T3SideButton.GLASS, waits))
            }
        }
        listOf(false, true).forEach { card ->
            listOf(false, true).forEach { usable ->
                listOf(false, true).forEach { hidden ->
                    val chat = T3QuickRules.opens(T3SideButton.CHAT, card, usable, hidden)
                    val glass = T3QuickRules.opens(T3SideButton.GLASS, card, usable, hidden)
                    assertEquals(if (chat == T3SideButton.CHAT) T3SideButton.GLASS else chat, glass)
                }
            }
        }
    }

    @Test fun onlyAChatOrNoChoiceTurnsIntoGlass() {
        assertTrue(T3QuickRules.turnsGlass(null))
        assertTrue(T3QuickRules.turnsGlass("chat"))
        listOf("overlay", "card", "voiceNote", "glass").forEach { assertFalse(T3QuickRules.turnsGlass(it)) }
        assertEquals(GlassLook.MESSAGES, GlassLook.of(null))
    }

    @Test fun timeBehindOurWindowCountsForTheApp() {
        val spans = listOf(BehindRules.Span("a", 100, 200), BehindRules.Span("b", 300, 400))
        assertEquals(listOf(BehindRules.Span("a", 150, 200), BehindRules.Span("b", 300, 350)), BehindRules.within(spans, 150, 350))
        assertEquals(spans, BehindRules.read(BehindRules.write(spans)))
        assertEquals(emptyList<BehindRules.Span>(), BehindRules.kept(spans, 20L * 24 * 60 * 60_000L))
        assertEquals("a", BehindRules.counts("a", "me"))
        assertNull(BehindRules.counts("me", "me"))
        assertNull(BehindRules.counts(null, "me"))
    }

    @Test
    fun theAppBehindIsReadFromAndroidOnlyWhenTheServiceDoesNotKnowIt() {
        assertEquals("a", BehindRules.front("a", false) { "b" })
        assertEquals("b", BehindRules.front(null, false) { "b" })
        assertEquals("b", BehindRules.front("a", true) { "b" })
        assertNull(BehindRules.front("a", true) { null })
        assertNull(BehindRules.front(null, false) { null })
        val shown = listOf("own" to "Main", "shop" to "Shop", "dialog" to "Ask", "own" to "Side")
        assertEquals("shop", BehindRules.lastResumed(shown, setOf("Side")) { it != "dialog" })
        assertNull(BehindRules.lastResumed(listOf("own" to "Side"), setOf("Side")) { true })
    }

    @Test
    fun aWarningSheetDoesNotHoldOffABlock() {
        assertTrue(BehindRules.checks(sheetUp = false, toHome = true, sticky = false))
        assertTrue(BehindRules.checks(sheetUp = true, toHome = false, sticky = false))
        assertFalse(BehindRules.checks(sheetUp = true, toHome = true, sticky = false))
        assertFalse(BehindRules.checks(sheetUp = true, toHome = false, sticky = true))
    }
}
