package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.helper.Lists
import app.olauncher.t3.T3PhoneKey
import app.olauncher.t3.T3PhoneSettings

internal object T3PhoneSettingRows {

    class Def(val key: T3PhoneKey, val label: Int, val info: Int, val unit: Int)

    val DEFS = listOf(
        Def(T3PhoneKey.SCREENSHOT_MINUTES, R.string.t3p_screenshot_minutes, R.string.info_t3p_screenshot_minutes, R.string.t3p_unit_minutes),
        Def(T3PhoneKey.BURST_SECONDS, R.string.t3p_burst_seconds, R.string.info_t3p_burst_seconds, R.string.t3p_unit_seconds),
        Def(T3PhoneKey.MEDIA_DAYS, R.string.t3p_media_days, R.string.info_t3p_media_days, R.string.t3p_unit_days),
        Def(T3PhoneKey.MEDIA_MEGABYTES, R.string.t3p_media_megabytes, R.string.info_t3p_media_megabytes, R.string.t3p_unit_megabytes),
        Def(T3PhoneKey.IMAGE_PX, R.string.t3p_image_px, R.string.info_t3p_image_px, R.string.t3p_unit_px),
        Def(T3PhoneKey.DISCARD_SECONDS, R.string.t3p_discard_seconds, R.string.info_t3p_discard_seconds, R.string.t3p_unit_seconds),
        Def(T3PhoneKey.SECRET_MINUTES, R.string.t3p_secret_minutes, R.string.info_t3p_secret_minutes, R.string.t3p_unit_minutes),
        Def(T3PhoneKey.JOURNAL_WORDS, R.string.t3p_journal_words, R.string.info_t3p_journal_words, R.string.t3p_unit_words),
        Def(T3PhoneKey.STATS_SECONDS, R.string.t3p_stats_seconds, R.string.info_t3p_stats_seconds, R.string.t3p_unit_seconds),
        Def(T3PhoneKey.ROW_MINUTES, R.string.t3p_row_minutes, R.string.info_t3p_row_minutes, R.string.t3p_unit_minutes),
        Def(T3PhoneKey.PICTURE_HEIGHT, R.string.t3p_picture_height, R.string.info_t3p_picture_height, R.string.t3p_unit_percent),
    )

    fun def(key: T3PhoneKey) = DEFS.first { it.key == key }

    fun label(context: Context, key: T3PhoneKey): Int = when {
        !Lists.on(context) -> def(key).label
        key == T3PhoneKey.STATS_SECONDS -> R.string.ahead_computers
        key == T3PhoneKey.ROW_MINUTES -> R.string.ahead_t3_pages
        else -> def(key).label
    }

    private fun info(context: Context, key: T3PhoneKey): Int = when {
        !Lists.on(context) -> def(key).info
        key == T3PhoneKey.STATS_SECONDS -> R.string.ahead_info_computers
        key == T3PhoneKey.ROW_MINUTES -> R.string.ahead_info_t3_pages
        else -> def(key).info
    }

    fun text(context: Context, key: T3PhoneKey, value: Int) =
        if (value == 0 && (key == T3PhoneKey.STATS_SECONDS || key == T3PhoneKey.ROW_MINUTES || key == T3PhoneKey.PICTURE_HEIGHT)) context.getString(R.string.off) else context.getString(def(key).unit, value)

    fun rows(page: SettingsFragment, keys: List<T3PhoneKey>, level: Int = 0): List<SettingRow> = keys.map { row(page, it, level) }

    fun row(page: SettingsFragment, key: T3PhoneKey, level: Int = 0): SettingRow {
        val context = page.requireContext()
        val label = label(context, key)
        val now = T3PhoneSettings.get(context, key)
        return page.numbered(page.row("t3p.${key.id}", context.getString(label), info(context, key), value = text(context, key, now), level = level) {
            val values = (key.choices + now).distinct().sorted()
            Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label)
                .setSingleChoiceItems(values.map { text(context, key, it) }.toTypedArray(), values.indexOf(now)) { dialog, i ->
                    T3PhoneSettings.set(context, key, values[i])
                    dialog.dismiss()
                    page.render()
                }
                .setNegativeButton(R.string.cancel, null).show()
        }, now, key.min, key.max) {
            T3PhoneSettings.set(context, key, it)
            page.render()
        }
    }
}
