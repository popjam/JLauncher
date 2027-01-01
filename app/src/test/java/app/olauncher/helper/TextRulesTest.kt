package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextRulesTest {

    private val names = mapOf(TextRules.numberKey("0400 000 001") to "Sam Example")
    private val threads = mapOf(1L to listOf("+61400000001"), 2L to listOf("+61400000001", "+61400000002"), 3L to listOf("ExampleBank"))

    @Test
    fun numbersMatchWhateverTheirPrefix() {
        assertEquals(TextRules.numberKey("+61 400 000 001"), TextRules.numberKey("0400-000-001"))
        assertEquals("examplebank", TextRules.numberKey("ExampleBank"))
    }

    @Test
    fun aNameOrNumberPicksTheOneToOneThreadOverAGroup() {
        assertEquals(listOf(1L), TextRules.pick("sam", threads, names))
        assertEquals(listOf(1L), TextRules.pick("0400 000 001", threads, names))
        assertEquals(listOf(2L), TextRules.pick("0400000002", threads, names))
        assertEquals(listOf(3L), TextRules.pick("examplebank", threads, names))
        assertTrue(TextRules.pick("zed", threads, names).isEmpty())
        assertTrue(TextRules.pick("  ", threads, names).isEmpty())
    }

    @Test
    fun asksAreBounded() {
        assertNull(TextRules.ask("a/b", 1, 0, "", 0))
        assertNull(TextRules.ask("A", 0, 0, "", 0))
        assertEquals(TextRules.LIST_LIMIT, TextRules.ask("A", 1, 0, "", 0)!!.limit)
        assertEquals(TextRules.THREAD_LIMIT, TextRules.ask("A", 1, 0, "sam", 0)!!.limit)
        assertEquals(TextRules.MAX_LIMIT, TextRules.ask("A", 1, 0, "sam", 100_000)!!.limit)
        val list = TextRules.ask("A", 1_000_000, 0, "", 0)!!
        val now = 100L * NotificationRules.DAY_MS
        assertEquals(now - TextRules.LIST_DAYS * NotificationRules.DAY_MS, TextRules.since(list, now))
        assertEquals(0L, TextRules.since(TextRules.ask("A", 1, 0, "sam", 0)!!, now))
        assertTrue(TextRules.expired(list, list.expiresAt + TextRules.ASK_LIFE_MS + 1))
    }

    @Test
    fun codesAreHiddenBothWaysAndNumbersMasked() {
        fun msg(at: Long, text: String, mine: Boolean = false, thread: Long = 1) = TextRules.Msg(thread, at, mine, "", text)
        val shown = TextRules.show(
            listOf(
                msg(1_000, "Your verification code is 123456"),
                msg(2_000, "the password is hunter2", mine = true),
                msg(3_000, "can you send me the door code"),
                msg(4_000, "4821", mine = true),
                msg(5_000, "it's 4821 again", mine = true),
                msg(6_000, "pay into account 123456789 thanks", mine = true, thread = 3),
                msg(100_000_000, "see you at 1830", thread = 2),
            ),
        )
        assertEquals(listOf(true, true, false, true, true, false, false), shown.map { it.hidden })
        assertTrue("••" in shown[5].text && "123456789" !in shown[5].text)
        assertEquals("see you at 1830", shown[6].text)
    }
}
