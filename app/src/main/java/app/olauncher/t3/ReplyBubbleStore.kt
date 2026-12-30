package app.olauncher.t3

import android.content.Context

object ReplyBubbleStore {

    private fun prefs(context: Context) = context.getSharedPreferences("t3replybubble", Context.MODE_PRIVATE)

    fun mode(context: Context) = ReplyBubbleRules.Mode.of(prefs(context).getString("mode", null))
    fun setMode(context: Context, wire: String) {
        prefs(context).edit().putString("mode", ReplyBubbleRules.Mode.of(wire).wire).apply()
        if (mode(context) == ReplyBubbleRules.Mode.OFF) setPinned(context, false)
    }

    fun home(context: Context) = prefs(context).getBoolean("home", true)
    fun setHome(context: Context, on: Boolean) = prefs(context).edit().putBoolean("home", on).apply()

    fun shrink(context: Context) = prefs(context).getInt("shrink", ReplyBubbleRules.SHRINK_DEFAULT)
    fun setShrink(context: Context, seconds: Int) = prefs(context).edit().putInt("shrink", seconds).apply()

    fun opens(context: Context) = ReplyBubbleRules.Opens.of(prefs(context).getString("opens", null))
    fun setOpens(context: Context, wire: String) = prefs(context).edit().putString("opens", ReplyBubbleRules.Opens.of(wire).wire).apply()

    fun pinned(context: Context) = prefs(context).getBoolean("pinned", false)
    fun setPinned(context: Context, on: Boolean) = prefs(context).edit().putBoolean("pinned", on).apply()

    fun spot(context: Context) = prefs(context).let {
        ReplyBubbleRules.Spot(it.getBoolean("right", ReplyBubbleRules.START.right), it.getFloat("share", ReplyBubbleRules.START.share))
    }

    fun setSpot(context: Context, spot: ReplyBubbleRules.Spot) = prefs(context).edit().putBoolean("right", spot.right).putFloat("share", spot.share).apply()

    fun told(context: Context) = prefs(context).getBoolean("told", false)
    fun setTold(context: Context, on: Boolean) = prefs(context).edit().putBoolean("told", on).apply()

    fun sent(context: Context): Set<String> = prefs(context).getString("sent", null)?.split('\n')?.toSet().orEmpty()

    @Synchronized
    fun sentFromSide(context: Context, id: String) {
        val kept = prefs(context).getString("sent", null)?.split('\n').orEmpty()
        prefs(context).edit().putString("sent", (kept - id + id).takeLast(ReplyBubbleRules.KEPT_SENT).joinToString("\n")).apply()
    }
}
