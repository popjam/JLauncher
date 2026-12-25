package app.olauncher.helper

internal class RedrawGate {

    private var touching = false
    private var drawing = false
    private var waiting = false

    fun draws(): Boolean {
        if (!touching && !drawing) return true
        waiting = true
        return false
    }

    fun touched() {
        touching = true
    }

    fun letGo(): Boolean {
        touching = false
        return takes()
    }

    fun draw(block: () -> Unit): Boolean {
        drawing = true
        try {
            block()
        } finally {
            drawing = false
        }
        return !touching && takes()
    }

    fun forget() {
        touching = false
        waiting = false
    }

    private fun takes(): Boolean = waiting.also { waiting = false }
}
