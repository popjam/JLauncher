package app.olauncher.ui

internal object LiveList {

    const val SLOW_MS = 60_000L

    fun waitMs(seconds: Int, saving: Boolean, failing: Boolean): Long? = when {
        seconds <= 0 -> null
        saving || failing -> maxOf(seconds * 1_000L, SLOW_MS)
        else -> seconds * 1_000L
    }

    fun merge(shown: List<DataRow>, read: List<DataRow>, blanks: Boolean = false): List<DataRow>? {
        if (shown.size != read.size) return null
        val byKey = read.associateBy { it.key }
        return shown.map { old -> byKey[old.key]?.takeIf { sameLook(old, it, blanks) } ?: return null }
    }

    private fun sameLook(a: DataRow, b: DataRow, blanks: Boolean) = a.section == b.section && a.icon == b.icon && a.color == b.color && (blanks || (a.value == null) == (b.value == null)) && a.locked == b.locked &&
        a.dim == b.dim && a.valueColor == b.valueColor && (!a.section || a.name == b.name)
}
