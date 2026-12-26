package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class T3ApiAnsweredTest {

    private fun answersTo(status: Int): Int {
        val socket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            runCatching {
                socket.accept().use { s ->
                    val lines = s.getInputStream().bufferedReader()
                    while (!lines.readLine().isNullOrEmpty()) Unit
                    s.getOutputStream().run {
                        write("HTTP/1.1 $status X\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray())
                        flush()
                    }
                }
            }
        }
        var answers = 0
        runCatching { T3Api("http://127.0.0.1:${socket.localPort}", "t", answered = { answers++ }).oldMailJson() }
        socket.close()
        return answers
    }

    @Test
    fun anyAnswerFromTheServerCounts() {
        assertEquals(1, answersTo(200))
        assertEquals(1, answersTo(409))
    }

    @Test
    fun aGatewayOrAnotherAppAnsweringDoesnt() {
        assertEquals(0, answersTo(502))
        assertEquals(0, answersTo(503))
        assertEquals(0, answersTo(404))
    }

    @Test
    fun noAnswerDoesnt() {
        val port = ServerSocket(0).use { it.localPort }
        var answers = 0
        runCatching { T3Api("http://127.0.0.1:$port", "t", answered = { answers++ }).oldMailJson() }
        assertEquals(0, answers)
    }
}
