package app.olauncher.t3

import app.olauncher.t3.T3Hold.Route
import app.olauncher.t3.T3Lock.KindRule
import app.olauncher.t3.T3Lock.Notify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3HoldTest {

    private fun locked(settings: T3Lock.Settings = T3Lock.Settings(), until: Long? = 1_000L) =
        T3Lock.State(until, byLockdown = until == null, settings = settings, startedAt = 0L)

    private val kinds = listOf(T3Kind.QUIZ, T3Kind.APPROVAL, T3Kind.STOPPED, T3Kind.DONE, null)

    @Test fun notLockedIsAlwaysNormal() {
        kinds.forEach { k -> listOf(true, false).forEach { pa -> assertEquals(Route.NORMAL, T3Hold.route(null, k, pa)) } }
    }

    @Test fun urgentOnlyIsTheDefaultAndLetsApprovalsThrough() {
        val s = locked()
        assertEquals(Notify.URGENT, s.settings.notifications)
        assertEquals(Route.NORMAL, T3Hold.route(s, T3Kind.APPROVAL, false))
        assertEquals(Route.HOLD, T3Hold.route(s, T3Kind.QUIZ, false))
        assertEquals(Route.HOLD, T3Hold.route(s, T3Kind.DONE, false))
        assertEquals(Route.HOLD, T3Hold.route(s, T3Kind.STOPPED, false))
        assertEquals(Route.HOLD, T3Hold.route(s, null, false))
    }

    @Test fun normalSilentAndHoldApplyToEveryKind() {
        mapOf(Notify.NORMAL to Route.NORMAL, Notify.SILENT to Route.SILENT, Notify.HOLD to Route.HOLD).forEach { (n, r) ->
            val s = locked(T3Lock.Settings(notifications = n))
            kinds.forEach { k -> assertEquals("$n $k", r, T3Hold.route(s, k, false)) }
        }
    }

    @Test fun byTypeUsesEachKindsRule() {
        val s = locked(T3Lock.Settings(notifications = Notify.BY_TYPE, finished = KindRule.SILENT, questions = KindRule.HOLD, approvals = KindRule.NORMAL))
        assertEquals(Route.SILENT, T3Hold.route(s, T3Kind.DONE, false))
        assertEquals(Route.SILENT, T3Hold.route(s, T3Kind.STOPPED, false))
        assertEquals(Route.SILENT, T3Hold.route(s, null, false))
        assertEquals(Route.HOLD, T3Hold.route(s, T3Kind.QUIZ, false))
        assertEquals(Route.NORMAL, T3Hold.route(s, T3Kind.APPROVAL, false))
        val held = locked(T3Lock.Settings(notifications = Notify.BY_TYPE, approvals = KindRule.HOLD))
        assertEquals(Route.HOLD, T3Hold.route(held, T3Kind.APPROVAL, false))
    }

    @Test fun personalAssistantFollowsItsSwitch() {
        Notify.entries.forEach { n ->
            val off = locked(T3Lock.Settings(paReplies = false, notifications = n))
            val on = locked(T3Lock.Settings(paReplies = true, notifications = n))
            kinds.forEach { k ->
                assertEquals(Route.NORMAL, T3Hold.route(off, k, true))
                assertEquals(T3Hold.route(on, k, false), T3Hold.route(on, k, true))
            }
        }
    }

    @Test fun inlineReplyGoesOnlyWhilePaRepliesAreLocked() {
        assertTrue(T3Hold.paRepliesLocked(locked(), true))
        assertFalse(T3Hold.paRepliesLocked(locked(), false))
        assertFalse(T3Hold.paRepliesLocked(locked(T3Lock.Settings(paReplies = false)), true))
        assertFalse(T3Hold.paRepliesLocked(null, true))
    }

    private fun held(id: Int, at: Long, vararg data: Pair<String, String>) = T3Hold.Held(id, at, mapOf(*data))

    @Test fun addDedupesByIdKeepingItsPlace() {
        var q = T3Hold.add(emptyList(), held(1, 10, "title" to "a"))
        q = T3Hold.add(q, held(2, 20, "title" to "b"))
        q = T3Hold.add(q, held(1, 30, "title" to "a2"))
        assertEquals(listOf(1, 2), q.map { it.id })
        assertEquals("a2", q[0].data["title"])
        assertEquals(10L, q[0].at)
    }

    @Test fun updateOnlyTouchesHeldItems() {
        val q = listOf(held(1, 10, "body" to "x"))
        assertEquals("y", T3Hold.update(q, 1, mapOf("body" to "y"))!![0].data["body"])
        assertNull(T3Hold.update(q, 2, mapOf("body" to "y")))
    }

    @Test fun resolvedDropsByIdOrByThreadAndRequest() {
        val q = listOf(
            held(1, 10, "threadId" to "t1", "requestId" to "r1"),
            held(2, 20, "threadId" to "t2", "requestId" to "r2"),
            held(3, 30, "threadId" to "t2"),
        )
        assertEquals(listOf(2, 3), T3Hold.drop(q, setOf(1), null, null).map { it.id })
        assertEquals(listOf(1, 3), T3Hold.drop(q, emptySet(), "t2", "r2").map { it.id })
        assertEquals(listOf(1, 2, 3), T3Hold.drop(q, emptySet(), "t2", null).map { it.id })
    }

    @Test fun releaseIsInArrivalOrder() {
        val q = listOf(held(3, 30), held(1, 10), held(2, 20))
        assertEquals(listOf(1, 2, 3), T3Hold.releaseOrder(q).map { it.id })
    }

    @Test fun alarmIsAtTheLocksEndOrNoneUntilLockdownEnds() {
        assertEquals(1_000L, T3Hold.alarmAt(locked(until = 1_000L)))
        assertNull(T3Hold.alarmAt(locked(until = null)))
        assertNull(T3Hold.alarmAt(null))
    }

    @Test fun encodeDecodeRoundTrips() {
        val q = listOf(held(-5, 10, "kind" to "done", "title" to "Massage · \"x\""), held(7, 20))
        assertEquals(q, T3Hold.decode(T3Hold.encode(q)))
        assertEquals(emptyList<T3Hold.Held>(), T3Hold.decode(null))
        assertEquals(emptyList<T3Hold.Held>(), T3Hold.decode("not json"))
        assertEquals(emptyList<T3Hold.Held>(), T3Hold.decode(T3Hold.encode(emptyList())))
    }

    @Test fun urgentOnlyLetsPasswordsAndYesNoThrough() {
        val s = locked()
        assertEquals(Route.NORMAL, T3Hold.route(s, T3Kind.SECRET, false))
        assertEquals(Route.NORMAL, T3Hold.route(s, T3Kind.YESNO, false))
        val byType = locked(T3Lock.Settings(notifications = Notify.BY_TYPE, approvals = KindRule.SILENT, questions = KindRule.HOLD))
        assertEquals(Route.SILENT, T3Hold.route(byType, T3Kind.SECRET, false))
        assertEquals(Route.SILENT, T3Hold.route(byType, T3Kind.YESNO, false))
        assertEquals(Route.HOLD, T3Hold.route(byType, T3Kind.QUIZ, false))
    }
}
