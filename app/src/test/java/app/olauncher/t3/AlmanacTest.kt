package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AlmanacTest {

    private fun drawing() = JSONObject().put("colors", JSONArray(listOf("#112233"))).put("rows", JSONArray(List(24) { "a".repeat(24) }))

    private fun entry(n: Int, at: String = "2026-12-0$n") = JSONObject().put("number", n).put("name", "Name $n").put("what", "Thing").put("date", at)
        .put("avatar", "Avatar $n").put("changedAt", at).put("look", drawing()).put("moods", 2).put("sounds", 0)

    private fun list(vararg entries: JSONObject) = AlmanacList.parse(JSONObject().put("characters", JSONArray(entries.toList()))
        .put("moods", JSONArray(listOf(JSONObject().put("name", "normal").put("label", "Normal"), JSONObject().put("name", "level-5").put("label", "Very happy")))).toString())!!

    private fun character(sounds: JSONObject? = null) = JSONObject().put("number", 1).put("name", "Name 1").put("changedAt", "x")
        .put("moods", JSONObject().put("new-one", drawing()).put("level-5", drawing()).put("normal", drawing())).put("sounds", sounds).toString()

    @Test
    fun aBrokenEntryIsLeftOut() {
        val broken = entry(2).apply { remove("look") }
        assertEquals(listOf(1), list(entry(1), broken).characters.map { it.number })
        assertNull(AlmanacList.parse("{}"))
        assertNull(AlmanacList.parse("nonsense"))
    }

    @Test
    fun aCharacterIsBackUntilMidnight() {
        val back = AlmanacBack.parse("""{"back": {"number": 3, "name": "Name 3", "until": "2026-12-28T13:00:00.000Z"}}""")!!
        assertEquals(3, back.number)
        assertTrue(back.holds(back.until - 1))
        assertFalse(back.holds(back.until))
        assertNull(AlmanacBack.parse("""{"back": null}"""))
        assertNull(AlmanacBack.parse("""{"characters": []}"""))
        assertNull(AlmanacBack.parse("""{"back": {"number": 3, "until": "soon"}}"""))
    }

    @Test
    fun theOneShowingNeverVisitsItself() {
        val all = list(entry(1), entry(2)).characters
        assertEquals(listOf(2), AlmanacRules.past(all, "Avatar 1").map { it.number })
        assertEquals(listOf(1, 2), AlmanacRules.past(all, null).map { it.number })
    }

    @Test
    fun theIndexSurvivesBeingKept() {
        val index = AlmanacIndex().merged(list(entry(1), entry(2)), whole = true).copy(drawn = mapOf(1 to "2026-12-01"), done = mapOf(1 to "2026-12-01"))
        assertEquals(index, AlmanacIndex.parse(index.json().toString()))
        assertEquals("2026-12-02", index.stamp)
    }

    @Test
    fun aChangeKeepsTheRestAndIsFetchedAgain() {
        val first = AlmanacIndex().merged(list(entry(1), entry(2)), whole = true)
        val had = first.copy(drawn = mapOf(1 to "2026-12-01", 2 to "2026-12-02"), done = mapOf(1 to "2026-12-01", 2 to "2026-12-02"))
        assertTrue(had.toDraw().isEmpty() && had.toHear().isEmpty())
        val next = had.merged(list(entry(1, "2026-12-09"), entry(3)), whole = false)
        assertEquals(listOf(1, 2, 3), next.characters.map { it.number })
        assertEquals(listOf(3, 1), next.toDraw().map { it.number })
        assertTrue(next.toHear().isEmpty())
        assertEquals(2, next.newestDrawn)
        assertEquals("2026-12-09", next.stamp)
    }

    @Test
    fun soundsComeAfterDrawingsNewestFirst() {
        val index = AlmanacIndex().merged(list(entry(1), entry(2)), whole = true).copy(drawn = mapOf(1 to "2026-12-01", 2 to "2026-12-02"))
        assertEquals(listOf(2, 1), index.toHear().map { it.number })
    }

    @Test
    fun emptySlotsFillTheRowAndOneMore() {
        val eight = list(*(1..8).map { entry(it) }.toTypedArray()).characters
        assertEquals(listOf(9, 10, 11, 12), AlmanacRules.empty(eight, 3, newestFirst = false))
        assertEquals(listOf(9, 10, 11, 12), AlmanacRules.empty(eight, 4, newestFirst = false))
        assertEquals(emptyList<Int>(), AlmanacRules.empty(eight, 3, newestFirst = true))
        assertEquals(emptyList<Int>(), AlmanacRules.empty(emptyList(), 3, newestFirst = false))
        assertEquals(8, AlmanacRules.order(eight, newestFirst = true).first().number)
    }

    @Test
    fun moodsGoInTheServersOrderThenTheRest() {
        val character = AlmanacCharacter.parse(character())!!
        assertEquals(listOf("Normal", "Very happy", "New one"), AlmanacRules.moods(character, list(entry(1)).moods).map { it.label })
        assertNull(character.mainSound)
        assertNull(character.bubble)
    }

    @Test
    fun theMainSoundIsNormalsElseTheFirst() {
        val id = "a".repeat(64)
        val other = "b".repeat(64)
        fun sounds(vararg of: Pair<String, String>) = JSONObject().apply { of.forEach { (mood, i) -> put(mood, JSONObject().put("id", i).put("ms", 500)) } }
        assertEquals("normal", AlmanacCharacter.parse(character(sounds("level-5" to other, "normal" to id)))!!.mainSound!!.first)
        assertEquals(other, AlmanacCharacter.parse(character(sounds("level-5" to other)))!!.mainSound!!.second.id)
        assertNull(AlmanacCharacter.parse(character(sounds("normal" to "../../secret")))!!.mainSound)
    }

    @Test
    fun askedOnlyWhenSomethingIsNew() {
        val news = AlmanacNews.parse(JSONObject().put("count", 8).put("changedAt", "t1"))!!
        assertTrue(AlmanacRules.asks(news, null, unfinished = false))
        assertFalse(AlmanacRules.asks(news, news.mark, unfinished = false))
        assertTrue(AlmanacRules.asks(news, news.mark, unfinished = true))
        assertNull(AlmanacNews.parse(null))
        assertNull(AlmanacNews.parse(JSONObject().put("count", 0).put("changedAt", "t1")))
    }

    @Test
    fun theFirstDownloadAnnouncesNobody() {
        assertFalse(AlmanacRules.announces(8, null))
        assertFalse(AlmanacRules.announces(8, 8))
        assertTrue(AlmanacRules.announces(9, 8))
    }

    @Test
    fun aWavIsReadPastOtherChunks() {
        fun wav(bits: Int = 16): ByteArray = ByteBuffer.allocate(12 + 24 + 12 + 8 + 9).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(57); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(44100); putInt(88200); putShort(2); putShort(bits.toShort())
            put("LIST".toByteArray()); putInt(4); putInt(0)
            put("data".toByteArray()); putInt(9)
        }.array()
        val read = Wav.read(wav())!!
        assertEquals(listOf(44100, 1, 56, 8), listOf(read.rate, read.channels, read.from, read.length))
        assertNull(Wav.read(wav(bits = 24)))
        assertNull(Wav.read(ByteArray(10)))
    }
}
