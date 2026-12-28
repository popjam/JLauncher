package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3BackupTest {

    private var now = 1_000L
    private val failover = T3Failover { now }
    private val asked = mutableListOf<String>()

    private fun machine(name: String, fail: Int? = null): () -> String = {
        asked += name
        if (fail != null) throw T3Failure(fail, "$name $fail") else name
    }

    private fun failed(block: () -> Unit): T3Failure = try {
        block()
        throw AssertionError("did not fail")
    } catch (e: T3Failure) {
        e
    }

    @Test
    fun pcFirstThenBackupWhenUnreachable() {
        assertEquals("pc", failover.run(machine("pc"), machine("mac")))
        for (status in listOf(0, 502, 503, 504)) {
            asked.clear()
            failover.primaryAnswered()
            assertEquals("mac", failover.run(machine("pc", status), machine("mac")))
            assertEquals(listOf("pc", "mac"), asked)
        }
    }

    @Test
    fun aRefusalFromThePcIsAnAnswer() {
        for (status in listOf(400, 401, 404, 409, 500)) {
            asked.clear()
            assertEquals(status, failed { failover.run(machine("pc", status), machine("mac")) }.status)
            assertEquals(listOf("pc"), asked)
        }
    }

    @Test
    fun backupIsAskedFirstUntilThePcIsDueAgain() {
        failover.run(machine("pc", 0), machine("mac"))
        asked.clear()
        now += 5_000
        assertEquals("mac", failover.run(machine("pc"), machine("mac")))
        assertEquals(listOf("mac"), asked)
        asked.clear()
        now += T3Failover.RETRY_PRIMARY_MS
        assertEquals("pc", failover.run(machine("pc"), machine("mac")))
        assertEquals(listOf("pc"), asked)
        asked.clear()
        assertEquals("pc", failover.run(machine("pc"), machine("mac")))
        assertEquals(listOf("pc"), asked)
    }

    @Test
    fun aBackupThatIsNotReadyGivesThePcsFailure() {
        for (status in listOf(401, 404, 409, 503)) {
            failover.primaryAnswered()
            asked.clear()
            assertEquals("pc 0", failed { failover.run(machine("pc", 0), machine("mac", status)) }.message)
            asked.clear()
            assertEquals("pc 0", failed { failover.run(machine("pc", 0), machine("mac", status)) }.message)
            assertEquals(listOf("mac", "pc"), asked)
        }
    }

    @Test
    fun withoutABackupOnlyThePcIsAsked() {
        assertEquals(0, failed { failover.run(machine("pc", 0), null) }.status)
        assertEquals(listOf("pc"), asked)
    }

    @Test
    fun theSameIdGoesToTheOtherMachineWithItsOwnUploads() {
        val sent = mutableListOf<String>()
        fun attempt(name: String, fail: Int?): () -> Unit = {
            T3Failover.uploadThenSend({ listOf("$name-file") }) { ids ->
                sent += "$name id-1 ${ids.joinToString()}"
                if (fail != null) throw T3Failure(fail, "no")
            }
        }
        failover.run(attempt("pc", 0), attempt("mac", null))
        assertEquals(listOf("pc id-1 pc-file", "mac id-1 mac-file"), sent)
    }

    @Test
    fun aGoneUploadIsUploadedAgainOnce() {
        var uploads = 0
        val sent = mutableListOf<List<String>>()
        T3Failover.uploadThenSend({ listOf("u${++uploads}") }) { ids ->
            sent += ids
            if (sent.size == 1) throw T3Failure(400, "An attached file is gone. Add it again.")
        }
        assertEquals(listOf(listOf("u1"), listOf("u2")), sent)
        uploads = 0
        failed { T3Failover.uploadThenSend<Unit>({ listOf("u${++uploads}") }) { throw T3Failure(400, "Too long") } }
        assertEquals(1, uploads)
    }

    @Test
    fun aServerErrorKeepsAnAssistantMessageForTheSameId() {
        for (status in listOf(0, 500, 502, 503, 504)) {
            assertEquals(T3SendOutcome.WAIT, T3Queue.outcome(status, queued = false, unreachableWaits = true, assistant = true))
        }
        assertEquals(T3SendOutcome.REFUSED, T3Queue.outcome(400, queued = false, unreachableWaits = true, assistant = true))
        assertEquals(T3SendOutcome.REFUSED, T3Queue.outcome(500, queued = false, unreachableWaits = true))
    }

    @Test
    fun readsTheBackupFromAReply() {
        assertEquals(T3BackupRef("http://mac:3773", "Mac"), T3BackupRef.parse("""{"backup":{"url":"http://mac:3773","machine":"Mac"}}"""))
        assertNull(T3BackupRef.parse("""{"items":[]}"""))
        assertNull(T3BackupRef.parse("""{"backup":{"url":"file:///x","machine":"Mac"}}"""))
        assertNull(T3BackupRef.parse("nonsense"))
    }

    @Test
    fun theChatKeepsWhoItStandsInFor() {
        val chat = T3Assistant.parse("""{"enabled":true,"backupFor":"Jomes","machine":"Mac","chat":[]}""")!!
        assertEquals("Jomes", chat.backupFor)
        assertEquals("Jomes", T3Assistant.parse(T3Assistant.json(chat))!!.backupFor)
    }

    private fun message(id: String, fromUser: Boolean, answer: String = "answered", read: Boolean = false, request: String? = null) =
        AssistantMessage(id, 0, fromUser, id, read = read, answer = answer, clientRequestId = request)

    @Test
    fun theAnswerIsWhatFollowsTheSentMessage() {
        val waiting = message("u", true, answer = "waiting", request = "r")
        val sent = message("u", true, request = "r")
        val old = message("old", false)
        assertEquals(T3BackupAnswer.Waiting, T3BackupAnswer.of(listOf(old), "r"))
        assertEquals(T3BackupAnswer.Waiting, T3BackupAnswer.of(listOf(old, waiting), "r"))
        assertEquals(T3BackupAnswer.Waiting, T3BackupAnswer.of(listOf(old, sent), "r"))
        assertTrue(T3BackupAnswer.of(listOf(old, sent, message("a", false)), "r").let { it is T3BackupAnswer.Arrived && it.message.id == "a" })
        assertEquals(T3BackupAnswer.Nothing, T3BackupAnswer.of(listOf(sent, message("a", false, read = true)), "r"))
        val quick = message("b:first", false, read = true)
        assertTrue(T3BackupAnswer.of(listOf(sent, message("a", false), quick), "r").let { it is T3BackupAnswer.Arrived && it.message.id == "a" })
        assertEquals(T3BackupAnswer.Waiting, T3BackupAnswer.of(listOf(sent, quick), "r"))
        assertEquals(T3BackupAnswer.Nothing, T3BackupAnswer.of(listOf(message("u", true, answer = "failed", request = "r")), "r"))
    }
}
