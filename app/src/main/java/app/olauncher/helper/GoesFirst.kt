package app.olauncher.helper

internal class GoesFirst {

    private val lock = Object()
    private var busy = 0

    fun ahead(read: Runnable): Runnable {
        synchronized(lock) { busy++ }
        return Runnable {
            try {
                read.run()
            } finally {
                synchronized(lock) {
                    busy--
                    lock.notifyAll()
                }
            }
        }
    }

    fun giveWay(mostMs: Long) {
        val until = System.nanoTime() + mostMs * 1_000_000
        synchronized(lock) {
            while (busy > 0) {
                val left = (until - System.nanoTime()) / 1_000_000
                if (left <= 0) return
                lock.wait(left)
            }
        }
    }
}
