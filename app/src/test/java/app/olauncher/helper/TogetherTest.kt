package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.Executor

class TogetherTest {

    private fun orders(items: List<Int>): List<List<Int>> =
        if (items.isEmpty()) listOf(emptyList()) else items.flatMap { first -> orders(items - first).map { listOf(first) + it } }

    private fun inOrder(order: List<Int>) = object : Executor {
        val waiting = mutableListOf<Runnable>()
        override fun execute(task: Runnable) {
            waiting += task
            if (waiting.size == order.size) order.forEach { waiting[it].run() }
        }
    }

    @Test fun whicheverFinishesFirstTheAnswerIsInTheOrderAsked() = orders((0..5).toList()).forEach { order ->
        val finished = mutableListOf<Int>()
        val read = Together.read((0..5).map { n -> { finished += n; "read $n" } }, inOrder(order))
        assertEquals(order, finished)
        assertEquals((0..5).map { "read $it" }, read)
    }

    @Test fun oneThatFailsLeavesTheOthers() =
        assertEquals(listOf("a", null, "c"), Together.read(listOf({ "a" }, { error("no") }, { "c" }), null))
}
