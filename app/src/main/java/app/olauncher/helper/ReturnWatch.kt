package app.olauncher.helper

class ReturnWatch {
    private var pkg: String? = null
    private var shown = false

    val armed get() = pkg != null

    fun arm(pkg: String?) {
        this.pkg = pkg
        shown = false
    }

    fun clear() = arm(null)

    fun onPage(home: Boolean, resumed: Boolean): String? {
        val p = pkg ?: return null
        if (!home) {
            shown = true
            return null
        }
        if (!shown) return null
        clear()
        return p.takeIf { resumed }
    }
}
