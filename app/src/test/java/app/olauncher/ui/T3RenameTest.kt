package app.olauncher.ui

import app.olauncher.t3.T3Failure
import org.junit.Assert.assertEquals
import org.junit.Test

class T3RenameTest {

    @Test
    fun anOlderServerIsToldApartFromAThreadThatIsGone() {
        assertEquals(T3Rename.Problem.OLD_SERVER, T3Rename.problem(T3Failure(404, "Not found.")))
        assertEquals(T3Rename.Problem.SERVER_WORDS, T3Rename.problem(T3Failure(404, "That thread is gone.")))
        assertEquals(T3Rename.Problem.SERVER_WORDS, T3Rename.problem(T3Failure(503, "Update T3 on the Mac first.")))
    }

    @Test
    fun anUnreachableMachineOrServer() {
        assertEquals(T3Rename.Problem.MACHINE, T3Rename.problem(T3Failure(503, "Restarting", "restarting")))
        assertEquals(T3Rename.Problem.MACHINE, T3Rename.problem(T3Failure(503, "Mac is offline")))
        assertEquals(T3Rename.Problem.UNREACHABLE, T3Rename.problem(T3Failure(0, "")))
        assertEquals(T3Rename.Problem.UNREACHABLE, T3Rename.problem(T3Failure(502, "")))
    }
}
