package app.olauncher.helper

enum class RowTap {
    SELECT, RUN, MENU, NOTHING;

    companion object {
        fun of(selecting: Boolean, selectable: Boolean, locked: Boolean, does: Boolean, opensMenu: Boolean, refuses: () -> Boolean): RowTap = when {
            selecting -> if (selectable && !locked) SELECT else NOTHING
            locked && refuses() -> NOTHING
            does -> RUN
            opensMenu -> MENU
            else -> NOTHING
        }
    }
}
