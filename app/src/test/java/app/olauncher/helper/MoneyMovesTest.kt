package app.olauncher.helper

import app.olauncher.helper.MoneyAlerts.Direction
import app.olauncher.helper.MoneyMoves.Move
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyMovesTest {

    private val minute = 60_000L
    private val day = 24 * 60 * minute
    private val now = 1000 * day

    private fun move(cents: Long, key: String, direction: Direction = Direction.SENT, at: Long = now, who: String? = null, text: String = key, kind: String? = "payment") =
        Move(at, cents, direction, key, kind, who, text)

    @Test
    fun theSameAlertCountsOnce() {
        val all = listOf(move(5000, "a", who = "Alex"))
        assertTrue(MoneyMoves.isRepeat(all, move(5000, "a", at = now + 20 * day)))
        assertTrue(MoneyMoves.isRepeat(all, move(5000, "b", at = now + minute)))
        assertFalse(MoneyMoves.isRepeat(all, move(5000, "b", at = now + minute, who = "Sam")))
        assertFalse(MoneyMoves.isRepeat(all, move(5000, "b", at = now + minute, who = "Alex", text = "a")))
        assertFalse(MoneyMoves.isRepeat(all, move(5000, "b", at = now + 14 * day)))
        assertFalse(MoneyMoves.isRepeat(all, move(5000, "b", direction = Direction.IN, at = now + minute)))
    }

    @Test
    fun correctedAndDeletedOnesStayThatWay() {
        val corrected = move(5000, "a", Direction.UNKNOWN).copy(direction = Direction.IN, cents = 6000, edited = true)
        assertTrue(MoneyMoves.isRepeat(listOf(corrected), move(5000, "a", Direction.UNKNOWN)))
        assertTrue(MoneyMoves.isRepeat(listOf(move(5000, "a").copy(deleted = true)), move(5000, "a")))
    }

    @Test
    fun aCardPaymentWalletAlsoReportsIsNotSentToo() {
        val sent = move(1500, "a")
        assertTrue(MoneyMoves.isPaidByCard(sent, 1500, now + 10 * minute))
        assertFalse(MoneyMoves.isPaidByCard(sent, 1500, now + 16 * minute))
        assertFalse(MoneyMoves.isPaidByCard(sent, 1600, now))
        assertFalse(MoneyMoves.isPaidByCard(move(1500, "a", kind = "transfer"), 1500, now))
        assertFalse(MoneyMoves.isPaidByCard(sent.copy(edited = true), 1500, now))
    }

    @Test
    fun oldOnesAndTheOldestUnrecognisedGo() {
        val unknown = (1..70).map { move(100, "u$it", Direction.UNKNOWN, now - it * minute) }
        val kept = MoneyMoves.trimmed(unknown + move(100, "old", at = now - 401 * day) + move(100, "in", Direction.IN, now - 300 * day), now)
        assertEquals(60, kept.count { it.direction == Direction.UNKNOWN })
        assertTrue(kept.any { it.key == "u1" } && kept.none { it.key == "u70" })
        assertEquals(listOf("in"), kept.filter { it.direction != Direction.UNKNOWN }.map { it.key })
    }

    @Test
    fun savedAndReadBackTheSame() {
        val all = listOf(move(5000, "a", who = "Alex"), move(1, "b", Direction.UNKNOWN, kind = null).copy(direction = Direction.OWN, cents = 2, edited = true, deleted = true),
            move(3, "manual:1", Direction.IN).copy(manual = true))
        assertEquals(all, MoneyMoves.parse(JSONArray(all.map { it.json() }).toString()))
        assertEquals(all[1], MoneyMoves.fromJson(JSONObject(all[1].json().toString())))
        assertTrue(MoneyMoves.parse("nonsense").isEmpty())
    }
}
