package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class GoesFirstTest {

    @Test fun theOthersWaitForTheOneShown() {
        val first = GoesFirst()
        val done = CopyOnWriteArrayList<String>()
        val shown = first.ahead { Thread.sleep(50); done += "shown" }
        val beside = thread { first.giveWay(5_000); done += "beside" }
        thread { shown.run() }.join()
        beside.join()
        assertEquals(listOf("shown", "beside"), done.toList())
    }

    @Test fun theyDoNotWaitForEver() {
        val first = GoesFirst()
        first.ahead {}
        first.giveWay(20)
    }

    @Test fun aFailedReadLetsTheOthersGo() {
        val first = GoesFirst()
        runCatching { first.ahead { error("no") }.run() }
        first.giveWay(60_000)
    }
}
