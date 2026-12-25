package app.olauncher.helper

import java.util.concurrent.Executor

internal class InOrder(private val worker: Executor) {

    fun run(vararg steps: () -> Unit) = worker.execute { steps.forEach { step -> runCatching(step) } }

    fun <T> each(things: List<T>, step: (T) -> Unit) = worker.execute { things.forEach { thing -> runCatching { step(thing) } } }
}
