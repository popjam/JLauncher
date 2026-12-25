package app.olauncher.helper

import app.olauncher.BuildConfig

internal class Took(private val what: String, private val now: () -> Long = System::nanoTime) {

    private val began = now()
    private val steps = mutableListOf<Pair<String, Long>>()

    fun <T> step(name: String, block: () -> T): T {
        val from = now()
        try {
            return block()
        } finally {
            steps += name to now() - from
        }
    }

    val soFarMs: Long get() = ms(now() - began)

    fun words(): String = "$what ${ms(now() - began)} ms" + steps.filter { it.second >= MS }.joinToString("") { " · ${it.first} ${ms(it.second)}" }

    fun log() {
        if (BuildConfig.DEBUG) android.util.Log.d("Took", words())
    }

    private fun ms(nanos: Long) = nanos / MS

    companion object {
        private const val MS = 1_000_000L
    }
}
