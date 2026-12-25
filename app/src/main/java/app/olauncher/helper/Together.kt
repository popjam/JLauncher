package app.olauncher.helper

import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask

internal object Together {

    private val pool: Executor by lazy {
        Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors().coerceIn(2, 4)) { Thread(it, "together").apply { isDaemon = true } }
    }

    fun <T : Any> read(reads: List<() -> T>, on: Executor? = if (ReadInputs.noting || OnPhone.now) null else pool): List<T?> {
        val tasks = reads.map { FutureTask { runCatching(it).getOrNull() } }
        tasks.forEach { if (on == null) it.run() else on.execute(it) }
        return tasks.map { it.get() }
    }
}
