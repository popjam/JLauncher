package app.olauncher.helper

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class OneAtATime(private val start: (String, () -> Unit) -> Unit = { name, work -> thread(name = name) { work() } }) {

    private val busy = AtomicBoolean(false)

    fun run(name: String, done: () -> Unit = {}, work: () -> Unit): Boolean {
        if (!busy.compareAndSet(false, true)) return false
        try {
            start(name) {
                try {
                    work()
                } finally {
                    busy.set(false)
                    done()
                }
            }
        } catch (e: Throwable) {
            busy.set(false)
            throw e
        }
        return true
    }
}
