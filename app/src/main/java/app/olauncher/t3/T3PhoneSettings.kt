package app.olauncher.t3

import android.content.Context

enum class T3PhoneKey(val id: String, val default: Int, val min: Int, val max: Int, val choices: List<Int>) {
    SCREENSHOT_MINUTES("screenshotMinutes", 5, 1, 120, listOf(1, 2, 5, 10, 15, 30)),
    BURST_SECONDS("burstSeconds", 60, 5, 600, listOf(15, 30, 60, 120, 300)),
    MEDIA_DAYS("mediaDays", 30, 1, 365, listOf(7, 14, 30, 60, 90)),
    MEDIA_MEGABYTES("mediaMegabytes", 250, 10, 4000, listOf(50, 100, 250, 500, 1000)),
    IMAGE_PX("imagePx", 2000, 500, 6000, listOf(1000, 1500, 2000, 3000, 4000)),
    DISCARD_SECONDS("discardSeconds", 10, 0, 120, listOf(0, 5, 10, 20, 30)),
    SECRET_MINUTES("secretMinutes", 5, 1, 60, listOf(1, 2, 5, 10, 15, 30)),
    JOURNAL_WORDS("journalWords", 150, 10, 2000, listOf(50, 100, 150, 250, 400)),
    STATS_SECONDS("statsSeconds", 10, 0, 3600, listOf(0, 5, 10, 30, 60)),
    ROW_MINUTES("rowMinutes", 5, 0, 1440, listOf(0, 1, 2, 5, 10, 15, 30, 60)),
    PICTURE_HEIGHT("pictureHeight", 30, 0, 60, listOf(0, 20, 25, 30, 35, 40, 50));

    fun clamp(value: Int) = if (this == STATS_SECONDS && value in 1..4) 5 else value.coerceIn(min, max)
}

object T3PhoneSettings {

    private const val PREFS = "t3phone"
    const val DEFAULT_JOURNAL_MODEL = "claude-opus-5-6"
    const val DEFAULT_GRACE_SECONDS = 60

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context, key: T3PhoneKey): Int = key.clamp(prefs(context).getInt(key.id, key.default))

    fun set(context: Context, key: T3PhoneKey, value: Int) = prefs(context).edit().putInt(key.id, key.clamp(value)).apply()

    fun screenshotFreshMs(context: Context) = get(context, T3PhoneKey.SCREENSHOT_MINUTES) * 60_000L

    fun burstMs(context: Context) = get(context, T3PhoneKey.BURST_SECONDS) * 1_000L

    fun mediaMaxAgeMs(context: Context) = get(context, T3PhoneKey.MEDIA_DAYS) * 24L * 60 * 60 * 1000

    fun mediaMaxBytes(context: Context) = get(context, T3PhoneKey.MEDIA_MEGABYTES) * 1024L * 1024

    fun imagePx(context: Context) = get(context, T3PhoneKey.IMAGE_PX)

    fun discardAskMs(context: Context) = get(context, T3PhoneKey.DISCARD_SECONDS) * 1_000L

    fun secretMs(context: Context) = get(context, T3PhoneKey.SECRET_MINUTES) * 60_000L

    fun journalWords(context: Context) = get(context, T3PhoneKey.JOURNAL_WORDS)

    fun statsSeconds(context: Context) = get(context, T3PhoneKey.STATS_SECONDS)

    fun rowMinutes(context: Context) = get(context, T3PhoneKey.ROW_MINUTES)

    fun pictureHeightPx(context: Context) = context.resources.displayMetrics.heightPixels * get(context, T3PhoneKey.PICTURE_HEIGHT) / 100

    fun graceSeconds(settings: T3ServerSettings?): Int =
        T3ServerSettingsRules.intValue(settings, "t3Lock.graceSeconds", DEFAULT_GRACE_SECONDS).coerceIn(0, 3600)

    fun graceMs(context: Context): Long = graceSeconds(T3Settings.kept(context)) * 1_000L

    fun journalModel(value: Any?): String {
        val text = (value as? String)?.trim().orEmpty()
        if (text.isEmpty()) return DEFAULT_JOURNAL_MODEL
        if (text.startsWith("newest:")) {
            return when (text.removePrefix("newest:")) {
                "opus" -> "claude-opus-5-6"
                "sonnet" -> "claude-sonnet-5-5"
                "haiku" -> "claude-haiku-5-5"
                else -> DEFAULT_JOURNAL_MODEL
            }
        }
        val model = text.substringAfter('/', text)
        return if (model.startsWith("claude-")) model else DEFAULT_JOURNAL_MODEL
    }

    fun journalModel(context: Context): String =
        journalModel(T3ServerSettingsRules.valueOf(T3Settings.kept(context), T3ServerSettingsRules.JOURNAL))
}
