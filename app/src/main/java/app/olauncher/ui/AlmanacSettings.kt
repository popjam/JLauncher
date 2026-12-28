package app.olauncher.ui

import app.olauncher.R
import app.olauncher.t3.AlmanacRules
import app.olauncher.t3.AlmanacStore
import app.olauncher.t3.T3ReplyMedia

internal val ALMANAC_ORDERS = listOf("oldest" to R.string.almanac_oldest, "newest" to R.string.almanac_newest)

internal val ALMANAC_MOMENTS = listOf(AlmanacStore.HOME to R.string.almanac_on_home, AlmanacStore.IN_ALMANAC to R.string.almanac_in_almanac, AlmanacStore.OFF to R.string.off)

internal val ALMANAC_DOWNLOADS = listOf(AlmanacStore.WIFI to R.string.almanac_wifi, AlmanacStore.ANY to R.string.almanac_any_network)

internal fun almanacSettingsRows(page: SettingsFragment): SettingsBaseFragment.Rows {
    val context = page.requireContext()
    fun words(of: List<Pair<String, Int>>) = of.map { context.getString(it.second) }
    val columns = (AlmanacRules.COLUMNS_MIN..AlmanacRules.COLUMNS_MAX).toList()
    return SettingsBaseFragment.Rows(
        page.segment("almanac.columns", context.getString(R.string.almanac_columns), R.string.info_almanac_columns, columns.map { it.toString() },
            columns.indexOf(AlmanacStore.columns(context))) { AlmanacStore.setColumns(context, columns[it]); page.render() },
        page.segment("almanac.order", context.getString(R.string.almanac_order), R.string.info_almanac_order, words(ALMANAC_ORDERS),
            if (AlmanacStore.newestFirst(context)) 1 else 0) { AlmanacStore.setNewestFirst(context, it == 1); page.render() },
        page.segment("almanac.moment", context.getString(R.string.almanac_new), R.string.info_almanac_moment, words(ALMANAC_MOMENTS),
            ALMANAC_MOMENTS.indexOfFirst { it.first == AlmanacStore.moment(context) }.coerceAtLeast(0)) { AlmanacStore.setMoment(context, ALMANAC_MOMENTS[it].first); page.render() },
        page.segment("almanac.download", context.getString(R.string.almanac_download), R.string.info_almanac_download, words(ALMANAC_DOWNLOADS),
            ALMANAC_DOWNLOADS.indexOfFirst { it.first == AlmanacStore.download(context) }.coerceAtLeast(0)) { AlmanacStore.setDownload(context, ALMANAC_DOWNLOADS[it].first); page.render() },
        page.row("almanac.space", context.getString(R.string.almanac_space), R.string.info_almanac_space,
            value = if (indexingSettings) null else T3ReplyMedia.size(AlmanacStore.bytes(context))),
    )
}
