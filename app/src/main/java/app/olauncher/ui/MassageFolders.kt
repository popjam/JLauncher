package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.helper.MassageData
import app.olauncher.helper.MassageSync
import java.time.Instant
import java.time.LocalDate

// Massage's folder tree ([ProjectFolders]): hints, pinned actions and the folders' own settings.
// The lists themselves are [MassageLists]; the card pages are in MassagePages.kt.

/** The "Sign in" row pinned at the top of Massage and each of its folders while signed out */
internal fun massageSignInAction(context: Context): List<ListAction> =
    if (MassageSync.signedIn(context)) emptyList()
    else listOf(ListAction(context.getString(R.string.massage_sign_in), FolderIcons.KEY) { f ->
        f.massageSignIn { (f as? DataListPageFragment)?.reload() }
    })

/** The folders' own settings (Settings › Projects › Massage › Clients etc.), kept apart from the session's prefs */
internal object MassagePrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("massage_folders", Context.MODE_PRIVATE)

    /** Add times' repeat choices, in weeks (1: just that day); up to two years, as on the site */
    val REPEATS = listOf(1, 2, 4, 8, 12, 26, 52, 104)
    /** Default discount choices for a new voucher, in percent */
    val DISCOUNTS = listOf(5, 10, 15, 20, 25, 30, 40, 50)

    fun clientsByLastVisit(context: Context) = prefs(context).getBoolean("clients_last_visit", false)
    fun setClientsByLastVisit(context: Context, on: Boolean) = prefs(context).edit().putBoolean("clients_last_visit", on).apply()

    fun repeatWeeks(context: Context) = prefs(context).getInt("repeat_weeks", 1).takeIf { it in REPEATS } ?: 1
    fun setRepeatWeeks(context: Context, weeks: Int) = prefs(context).edit().putInt("repeat_weeks", weeks).apply()

    /** The site's form starts at 20% */
    fun discount(context: Context) = prefs(context).getInt("discount", 20).takeIf { it in DISCOUNTS } ?: 20
    fun setDiscount(context: Context, percent: Int) = prefs(context).edit().putInt("discount", percent).apply()
}

/** Hints: short, read from what's kept (they run off the main thread) */
private object MassageHints {
    private fun data(context: Context) = MassageSync.cached(context)

    /** The next appointment ("Thu 2pm"); "—" signed out, nothing when none is booked */
    fun next(context: Context): String? {
        if (!MassageSync.signedIn(context)) return "—"
        val next = MassageData.upcoming(data(context).appointments, Instant.now()).firstOrNull() ?: return null
        return MassageRoutes.shortWhen(context, next.start)
    }

    /** Where the next appointment's hint leads: its card, from Appointments › Upcoming */
    fun nextTarget(context: Context): HintTarget? {
        if (!MassageSync.signedIn(context)) return null
        val next = MassageData.upcoming(data(context).appointments, Instant.now()).firstOrNull() ?: return null
        return HintTarget("massage/appointments/upcoming", MassageRoutes.appointment(next.id))
    }

    fun count(context: Context, bucket: MassageData.Bucket): String? =
        if (!MassageSync.signedIn(context) && data(context).fetchedAt == 0L) null
        else MassageData.inBucket(data(context).appointments, bucket, Instant.now()).size.let { app.olauncher.helper.Formats.folderCount(it) }

    /** Times clients can book: closed ones (past their notice) aren't counted, as on the site */
    fun free(context: Context): String? {
        val now = Instant.now()
        return MassageData.freeDays(data(context).slots, now).sumOf { (_, slots) -> slots.count { !it.pastNotice(now) } }.let { app.olauncher.helper.Formats.folderCount(it) }
    }

    fun clients(context: Context) = app.olauncher.helper.Formats.folderCount(data(context).clients.size)

    /** Vouchers clients can use now */
    fun vouchers(context: Context): String? {
        val d = data(context)
        if (d.vouchers.isEmpty() && !MassageSync.signedIn(context)) return null
        val now = Instant.now()
        return d.vouchers.count { MassageData.usable(it, d.appointments, now) }.let { app.olauncher.helper.Formats.folderCount(it) }
    }

    /** This month's takings so far */
    fun takings(context: Context): String? {
        val d = data(context)
        if (d.appointments.isEmpty()) return null
        val month = LocalDate.now(MassageData.ZONE).withDayOfMonth(1)
        return MassageData.money(MassageData.totals(d.appointments, month, month.plusMonths(1)).takings)
    }
}

/** "Add times" on Availability and "Add voucher" on Vouchers: owner actions, so only while signed in */
private fun ownerAction(context: Context, label: Int, onTap: (androidx.fragment.app.Fragment) -> Unit): List<ListAction> =
    massageSignInAction(context).ifEmpty { listOf(ListAction(context.getString(label), onTap = onTap)) }

internal fun massageFolders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.MASSAGE, hint = MassageHints::next, hintTarget = MassageHints::nextTarget, actions = ::massageSignInAction, children = listOf(
        folder("appointments", R.string.massage_appointments, FolderIcons.CALENDAR, hint = MassageHints::next, hintTarget = MassageHints::nextTarget,
            actions = ::massageSignInAction, children = listOf(
                data("upcoming", R.string.massage_upcoming, FolderIcons.CALENDAR, MassageLists.UPCOMING,
                    hint = { MassageHints.count(it, MassageData.Bucket.UPCOMING) }, actions = ::massageSignInAction),
                data("past", R.string.folder_past, FolderIcons.HISTORY, MassageLists.PAST,
                    hint = { MassageHints.count(it, MassageData.Bucket.PAST) }, actions = ::massageSignInAction),
                data("cancelled", R.string.folder_cancelled, FolderIcons.CANCELLED, MassageLists.CANCELLED,
                    hint = { MassageHints.count(it, MassageData.Bucket.CANCELLED) }, actions = ::massageSignInAction),
            )),
        data("availability", R.string.folder_availability, FolderIcons.CLOCK, MassageLists.FREE, hint = MassageHints::free,
            actions = { c -> ownerAction(c, R.string.massage_add_times) { f -> f.massageAddSlots { (f as? DataListPageFragment)?.reload() } } },
            settings = { page ->
                val c = page.requireContext()
                val labels = MassagePrefs.REPEATS.map { c.resources.getQuantityString(R.plurals.massage_weeks, it, it) }
                SettingsBaseFragment.Rows(
                    page.cycle("massage.repeat", c.getString(R.string.massage_default_repeat), R.string.info_massage_default_repeat,
                        labels, MassagePrefs.REPEATS.indexOf(MassagePrefs.repeatWeeks(c))) { i ->
                        MassagePrefs.setRepeatWeeks(c, MassagePrefs.REPEATS[i])
                        page.render()
                    },
                )
            }),
        data("clients", R.string.massage_clients, StatIcons.SOCIAL, MassageLists.CLIENTS, hint = MassageHints::clients,
            actions = ::massageSignInAction,
            settings = { page ->
                val c = page.requireContext()
                SettingsBaseFragment.Rows(
                    page.segment("massage.sort", c.getString(R.string.massage_sort), R.string.info_massage_sort,
                        listOf(c.getString(R.string.massage_sort_name), c.getString(R.string.massage_sort_last_visit)),
                        if (MassagePrefs.clientsByLastVisit(c)) 1 else 0) { i ->
                        MassagePrefs.setClientsByLastVisit(c, i == 1)
                        page.render()
                    },
                )
            }),
        data("vouchers", R.string.massage_vouchers, FolderIcons.TICKET, MassageLists.VOUCHERS, hint = MassageHints::vouchers,
            actions = { c -> ownerAction(c, R.string.massage_add_voucher) { f -> Nav.open(f, MassageRoutes.newVoucher()) } },
            settings = { page ->
                val c = page.requireContext()
                SettingsBaseFragment.Rows(
                    page.cycle("massage.discount", c.getString(R.string.massage_default_discount), R.string.info_massage_default_discount,
                        MassagePrefs.DISCOUNTS.map { c.getString(R.string.massage_percent, it) },
                        MassagePrefs.DISCOUNTS.indexOf(MassagePrefs.discount(c))) { i ->
                        MassagePrefs.setDiscount(c, MassagePrefs.DISCOUNTS[i])
                        page.render()
                    },
                )
            }),
        page("takings", R.string.massage_takings, FolderIcons.COINS, hint = MassageHints::takings) { MassageRoutes.takings() },
        website(MassageSync.SITE),
    ))
}
