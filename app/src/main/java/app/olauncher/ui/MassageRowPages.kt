package app.olauncher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Lists
import app.olauncher.helper.MassageData
import app.olauncher.helper.MassageData.Appointment
import app.olauncher.helper.MassageSync
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlin.concurrent.thread

private const val APPOINTMENT_ARRANGE = "page.massage.appointment"
private const val CLIENT_ARRANGE = "page.massage.client"
private const val VOUCHER_ARRANGE = "page.massage.voucher"

private val BLUE get() = ProjectArt.MASSAGE_BLUE

internal fun Fragment.copyText(text: String) {
    requireContext().getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(text, text))
}

private fun reload(f: Fragment) {
    (f as? DataListPageFragment)?.reload()
}

private fun preview(context: Context, text: String): String {
    if (text.isBlank()) return context.getString(R.string.none)
    val line = text.replace(Regex("\\s+"), " ").trim()
    return if (line.length <= 14) line else line.take(13).trimEnd() + "…"
}

private fun fact(key: String, context: Context, name: Int, icon: String, value: String, onTap: ((Fragment) -> Unit)? = null) =
    DataRow(key, context.getString(name), icon, BLUE, value, onTap = onTap)

private fun action(context: Context, key: String, name: Int, icon: String, color: Int = BLUE, onTap: (Fragment) -> Unit) =
    DataRow(key, context.getString(name), icon, color, onTap = onTap, nameColor = color.takeIf { it == Style.Palette.RED })

private fun shownCards(context: Context, arrangeName: String, cards: List<Pair<String, List<DataRow>>>): List<DataRow> {
    val present = cards.filter { it.second.isNotEmpty() }
    AssistantCards.seen(context, arrangeName, present.map { it.first })
    val hidden = Arrangement.hidden(context, arrangeName)
    return present.filter { it.first !in hidden }.flatMap { it.second }
}

private fun loadingOr(context: Context, data: MassageSync.Snapshot, what: Int): List<DataRow> = listOf(
    ListRows.status(context.getString(if (data.fetchedAt == 0L) R.string.project_loading else what), ProjectArt.STONES, null))

private fun Fragment.readNotes(title: String, text: String) {
    if (text.isBlank()) return
    Sheet(requireContext()).setMascot(Mascot.QUESTION).setTitle(title).setMessage(text).setPositiveButton(R.string.close, null).show()
}

private fun Fragment.writeNotes(id: String, title: Int, text: String, client: Boolean) {
    if (!MassageSync.signedIn(requireContext())) return readNotes(getString(title), text)
    Nav.open(this, MassageNotesFragment.route(id, getString(title), client))
}

private fun appointmentPageRows(context: Context, id: String): List<DataRow> {
    val data = MassageSync.cached(context)
    val a = data.appointment(id) ?: return loadingOr(context, data, R.string.no_data)
    val details = listOfNotNull(
        fact("date", context, R.string.massage_date, DayIcons.CALENDAR, MassageRoutes.day(a.day)),
        fact("time", context, R.string.massage_time, FolderIcons.CLOCK, MassageRoutes.time(context, a.start) + " – " + MassageRoutes.time(context, a.end)),
        fact("treatment", context, R.string.massage_treatment, StatIcons.LOTUS, MassageData.treatmentName(a.treatment)),
        fact("price", context, R.string.massage_price, StatIcons.MONEY, MassageData.money(a.price)),
        a.discountCode?.let { code ->
            val known = data.vouchers.any { it.code.equals(code, ignoreCase = true) }
            DataRow("voucher", context.getString(R.string.massage_voucher), FolderIcons.TICKET, BLUE,
                context.getString(R.string.massage_voucher_value, code, a.discountPercent),
                open = if (known) MassageRoutes.voucher(code.uppercase(Locale.ROOT)) else null)
        },
        if (a.cancelled) fact("status", context, R.string.massage_status, FolderIcons.CANCELLED, context.getString(R.string.massage_cancelled)) else null,
        fact("reference", context, R.string.massage_reference, ListIcons.TAG, a.reference) { f -> f.copyText(a.reference) },
        a.created?.let { fact("booked", context, R.string.massage_booked, FolderIcons.HISTORY, MassageRoutes.day(it.atZone(MassageData.ZONE).toLocalDate())) },
    )
    val client = data.client(a.clientId)
    val who = if (client == null) emptyList() else listOfNotNull(
        DataRow("client", context.getString(R.string.massage_client), ListIcons.PERSON, BLUE, client.name, open = MassageRoutes.client(client.id)),
        client.phone.takeIf { it.isNotBlank() }?.let { phone ->
            fact("phone", context, R.string.massage_phone, StatIcons.PHONE, phone) { f -> f.openUri("tel:" + MassageData.dialable(phone), Intent.ACTION_DIAL) }
        },
    )
    val focus = if (a.focus.isBlank()) emptyList() else listOf(fact("focus", context, R.string.massage_focus, StatIcons.DIAMOND, preview(context, a.focus)) { f ->
        f.readNotes(f.getString(R.string.massage_focus), a.focus)
    })
    val intake = listOf(fact("intake", context, R.string.massage_intake, FolderIcons.LIST, preview(context, a.intake)) { f ->
        f.readNotes(f.getString(R.string.massage_intake), a.intake)
    })
    val notes = listOf(fact("notes", context, R.string.massage_session_notes, StatIcons.BOOK, preview(context, a.sessionNotes)) { f ->
        f.writeNotes(a.id, R.string.massage_session_notes, a.sessionNotes, client = false)
    })
    val actions = listOfNotNull(
        if (a.cancelled) null else action(context, "calendar", R.string.massage_add_calendar, FolderIcons.CALENDAR) { f -> f.openUri(MassageData.calendarUrl(a)) },
        if (cancellable(context, a)) action(context, "cancel", R.string.massage_cancel, StatIcons.CROSS, Style.Palette.RED) { f ->
            f.massageCancel(a) { reload(f) }
        } else null,
    )
    return shownCards(context, APPOINTMENT_ARRANGE, listOf(
        context.getString(R.string.massage_details) to details,
        context.getString(R.string.massage_client) to who,
        context.getString(R.string.massage_focus) to focus,
        context.getString(R.string.massage_intake) to intake,
        context.getString(R.string.massage_session_notes) to notes,
    )) + actions
}

private fun cancellable(context: Context, a: Appointment) = !a.cancelled && a.end > Instant.now() && MassageSync.signedIn(context)

internal fun Fragment.deleteVouchers(codes: Set<String>) {
    Sheet.confirmDelete(requireContext(), resources.getQuantityString(R.plurals.ahead_delete_vouchers, codes.size, codes.size),
        getString(R.string.massage_delete_voucher_detail)) {
        massageAction({ c -> eachDone(codes) { MassageSync.deleteVoucher(c, it) } }) { reload(this) }
    }
}

internal fun Fragment.removeTimes(ids: Set<String>) {
    Sheet(requireContext()).setMascot(Mascot.WARNING)
        .setTitle(resources.getQuantityString(R.plurals.ahead_remove_times, ids.size, ids.size))
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.massage_remove) { _, _ ->
            massageAction({ c -> eachDone(ids) { MassageSync.removeSlots(c, it, series = false) } }) { reload(this) }
        }
        .setDestructive()
        .show()
}

private fun eachDone(keys: Set<String>, act: (String) -> MassageSync.Done): MassageSync.Done =
    keys.map(act).firstOrNull { it != MassageSync.Done.OK } ?: MassageSync.Done.OK

internal fun appointmentActions(context: Context, a: Appointment): List<DataAction> {
    if (!Lists.on(context)) return emptyList()
    val data = MassageSync.cached(context)
    val line = listOf(a.clientName, MassageRoutes.day(a.day), MassageRoutes.time(context, a.start), MassageData.treatmentName(a.treatment))
        .filter { it.isNotBlank() }.joinToString(" · ")
    return listOfNotNull(
        data.client(a.clientId)?.let { client ->
            DataAction(context.getString(R.string.massage_client)) { f -> Nav.open(f, MassageRoutes.client(client.id)); false }
        },
        if (a.cancelled) null else DataAction(context.getString(R.string.massage_add_calendar)) { f -> f.openUri(MassageData.calendarUrl(a)); false },
        DataAction(context.getString(R.string.t3_old_copy)) { f -> f.copyText(line); false },
        if (cancellable(context, a)) DataAction(context.getString(R.string.massage_cancel)) { f -> f.massageCancel(a) { reload(f) }; false } else null,
    )
}

private fun clientPageRows(context: Context, id: String): List<DataRow> {
    val data = MassageSync.cached(context)
    val c = data.client(id) ?: return loadingOr(context, data, R.string.no_data)
    val history = MassageData.ofClient(data.appointments, c.id)
    val seen = MassageData.visits(data.appointments, c.id, Instant.now())
    val dial = MassageData.dialable(c.phone)
    val profile = listOfNotNull(
        c.phone.takeIf { it.isNotBlank() }?.let { fact("phone", context, R.string.massage_phone, StatIcons.PHONE, it) { f -> f.openUri("tel:$dial", Intent.ACTION_DIAL) } },
        c.email.takeIf { it.isNotBlank() }?.let { email -> fact("email", context, R.string.massage_email, StatIcons.CHAT, email) { f -> f.openUri("mailto:$email", Intent.ACTION_SENDTO) } },
        c.created?.let { fact("since", context, R.string.massage_client_since, FolderIcons.HISTORY, MassageRoutes.day(it.atZone(MassageData.ZONE).toLocalDate())) },
        fact("visits", context, R.string.massage_tile_visits, DayIcons.CALENDAR, seen.size.toString()),
        fact("spent", context, R.string.massage_spent, StatIcons.MONEY, MassageData.money(seen.sumOf { it.price })),
        history.count { it.cancelled }.takeIf { it > 0 }?.let { fact("cancelled", context, R.string.massage_cancelled, FolderIcons.CANCELLED, it.toString()) },
    )
    val notes = listOf(fact("clientNotes", context, R.string.massage_client_notes, StatIcons.BOOK, preview(context, c.notes)) { f ->
        f.writeNotes(c.id, R.string.massage_client_notes, c.notes, client = true)
    })
    val visits = listOf(DataRow("appointments", context.getString(R.string.massage_appointments), ProjectArt.STONES, BLUE,
        history.size.toString(), open = if (history.isEmpty()) null else DataLists.route(context, MassageLists.CLIENT, c.id)))
    val sessions = history.filter { it.sessionNotes.isNotBlank() }.take(3).map { a ->
        DataRow("session:${a.id}", MassageRoutes.day(a.day), FolderIcons.LIST, BLUE, preview(context, a.sessionNotes), open = MassageRoutes.appointment(a.id))
    }
    val actions = listOfNotNull(
        if (c.phone.isBlank()) null else action(context, "call", R.string.massage_call, StatIcons.PHONE_SMALL) { f -> f.openUri("tel:$dial", Intent.ACTION_DIAL) },
        if (c.phone.isBlank()) null else action(context, "text", R.string.massage_text, StatIcons.CHAT) { f -> f.openUri("smsto:$dial", Intent.ACTION_SENDTO) },
        if (c.email.isBlank()) null else action(context, "mail", R.string.massage_email, StatIcons.CHAT) { f -> f.openUri("mailto:${c.email}", Intent.ACTION_SENDTO) },
    )
    val delete = if (!MassageSync.signedIn(context)) emptyList() else listOf(action(context, "delete", R.string.massage_delete_client, StatIcons.CROSS, Style.Palette.RED) { f ->
        f.massageDeleteClient(c) { Nav.open(f, ProjectFolders.route(f.requireContext(), "massage/clients")) }
    })
    val (last, first) = shownCards(context, CLIENT_ARRANGE, listOf(
        context.getString(R.string.massage_profile) to profile,
        context.getString(R.string.massage_client_notes) to notes,
        context.getString(R.string.massage_appointments) to visits,
        context.getString(R.string.massage_session_notes) to sessions,
        context.getString(R.string.massage_delete_client) to delete,
    )).partition { it in delete }
    return first + actions + last
}

internal fun clientActions(context: Context, client: MassageData.Client): List<DataAction> {
    if (!Lists.on(context) || client.phone.isBlank()) return emptyList()
    return listOf(
        DataAction(context.getString(R.string.massage_call)) { f -> f.openUri("tel:" + MassageData.dialable(client.phone), Intent.ACTION_DIAL); false },
        DataAction(context.getString(R.string.t3_old_copy)) { f -> f.copyText(client.phone); false },
    )
}

private fun Fragment.massageDeleteVoucher(code: String, after: () -> Unit) {
    Sheet.confirmDelete(requireContext(), getString(R.string.massage_delete_title, code), getString(R.string.massage_delete_voucher_detail)) {
        massageAction({ MassageSync.deleteVoucher(it, code) }, after)
    }
}

private fun openVoucherForm(f: Fragment, code: String) =
    Nav.open(f, NavRoute(R.id.massageNewVoucherFragment, MassageVoucherPageFragment.args(code, editing = true), "voucher"))

internal fun voucherActions(context: Context, v: MassageData.Voucher): List<DataAction> {
    if (!Lists.on(context)) return emptyList()
    val copy = DataAction(context.getString(R.string.t3_old_copy)) { f -> f.copyText(v.code); false }
    if (!MassageSync.signedIn(context)) return listOf(copy)
    return listOf(
        DataAction(context.getString(if (v.active) R.string.massage_pause else R.string.massage_activate)) { f ->
            f.massageAction({ MassageSync.setVoucherActive(it, v, !v.active) }) { reload(f) }
            false
        },
        DataAction(context.getString(R.string.massage_edit)) { f -> openVoucherForm(f, v.code); false },
        copy,
        DataAction(context.getString(R.string.action_delete)) { f -> f.massageDeleteVoucher(v.code) { reload(f) }; false },
    )
}

private fun voucherPageRows(context: Context, code: String): List<DataRow> {
    val data = MassageSync.cached(context)
    val v = data.vouchers.firstOrNull { it.code == code } ?: return loadingOr(context, data, R.string.no_data)
    val use = MassageData.voucherUse(data.appointments, v.code)
    val details = listOfNotNull(
        fact("status", context, R.string.massage_status, FolderIcons.PROGRESS, voucherStatus(context, v, data.appointments, Instant.now())),
        DataRow("discount", context.getString(R.string.massage_discount).substringBefore(" ("), StatIcons.MONEY, BLUE,
            context.getString(R.string.massage_percent_off, v.percentOff)),
        fact("treatment", context, R.string.massage_treatment, StatIcons.LOTUS, v.treatment?.let { MassageData.treatmentName(it) } ?: context.getString(R.string.massage_type_all)),
        fact("expires", context, R.string.massage_expires, DayIcons.CALENDAR, v.expires?.let { MassageRoutes.day(MassageData.expiryDay(it)!!) } ?: context.getString(R.string.massage_no_expiry)),
        fact("uses", context, R.string.massage_uses, FolderIcons.HISTORY, use.uses.toString() + (v.maxUses?.let { " / $it" } ?: "")),
        fact("perPerson", context, R.string.massage_uses_per_person, ListIcons.PERSON, v.maxUsesPerClient?.toString() ?: context.getString(R.string.massage_unlimited)),
        fact("saved", context, R.string.massage_saved, FolderIcons.COINS, MassageData.money(use.saved)),
        v.note.takeIf { it.isNotBlank() }?.let { note -> fact("note", context, R.string.massage_note, StatIcons.BOOK, preview(context, note)) { f -> f.readNotes(f.getString(R.string.massage_note), note) } },
    )
    val used = data.appointments.count { it.discountCode.equals(v.code, ignoreCase = true) }
    val bookings = if (used == 0) emptyList() else listOf(DataRow("appointments", context.getString(R.string.massage_appointments), ProjectArt.STONES, BLUE,
        used.toString(), open = DataLists.route(context, MassageLists.VOUCHER, v.code)))
    val actions = if (!MassageSync.signedIn(context)) emptyList() else listOf(
        action(context, "pause", if (v.active) R.string.massage_pause else R.string.massage_activate, if (v.active) StatIcons.PAUSE else FolderIcons.PLAY) { f ->
            f.massageAction({ MassageSync.setVoucherActive(it, v, !v.active) }) { reload(f) }
        },
        action(context, "edit", R.string.massage_edit, StatIcons.GEAR) { f -> openVoucherForm(f, v.code) },
        action(context, "delete", R.string.massage_delete, StatIcons.CROSS, Style.Palette.RED) { f ->
            f.massageDeleteVoucher(v.code) { Nav.open(f, ProjectFolders.route(f.requireContext(), "massage/vouchers")) }
        },
    )
    return shownCards(context, VOUCHER_ARRANGE, listOf(
        context.getString(R.string.massage_details) to details,
        context.getString(R.string.massage_appointments) to bookings,
    )) + actions
}

private fun takingsRows(context: Context): List<DataRow> {
    val data = MassageSync.cached(context)
    val all = data.appointments
    val booked = all.filter { !it.cancelled }
    if (booked.isEmpty()) return loadingOr(context, data, R.string.massage_no_appointments)
    val byDay = MassageData.takingsByDay(booked).mapValues { it.value.toFloat() }
    val money = { value: Float -> MassageData.money(Math.round(value * 100.0) / 100.0) }
    val part = RowPart.Bars(
        values = byDay,
        color = BLUE,
        name = context.getString(R.string.massage_takings),
        icon = FolderIcons.COINS,
        text = money,
        total = true,
        opensDay = false,
        dayRows = { day ->
            booked.filter { it.day == day }.sortedBy { it.start }.map { a ->
                DataRow(a.id, MassageRoutes.time(context, a.start) + "  " + a.clientName, ProjectArt.STONES, BLUE,
                    value = MassageData.money(a.price), open = MassageRoutes.appointment(a.id))
            }
        },
        rows = { days ->
            val from = days.minOrNull()
            val totals = from?.let { MassageData.totals(all, it, (days.maxOrNull() ?: it).plusDays(1)) }
            if (totals == null) emptyList() else listOfNotNull(
                DataRow("total", context.getString(R.string.massage_takings), FolderIcons.COINS, BLUE, MassageData.money(totals.takings)),
                fact("bookings", context, R.string.massage_tile_bookings, DayIcons.CALENDAR, totals.bookings.toString()),
                totals.cancelled.takeIf { it > 0 }?.let { fact("cancelled", context, R.string.massage_cancelled, FolderIcons.CANCELLED, it.toString()) },
                fact("new", context, R.string.massage_tile_new, ListIcons.PERSON, totals.newClients.toString()),
                fact("average", context, R.string.massage_tile_average, FolderIcons.CHART,
                    if (totals.bookings > 0) MassageData.money(Math.round(totals.takings / totals.bookings * 100) / 100.0) else "–"),
            )
        },
    )
    return listOf(DataRow("chart", context.getString(R.string.massage_takings), FolderIcons.COINS, BLUE, part = part))
}

internal object MassageRowPages {
    const val APPOINTMENT = "massage.page.appointment"
    const val CLIENT = "massage.page.client"
    const val VOUCHER = "massage.page.voucher"
    const val TAKINGS = "massage.page.takings"

    private fun settings(path: (Context, String) -> String): (Fragment, String) -> NavRoute? = { f, key ->
        f.context?.let { ProjectFolders.settingsRoute(f, path(it, key)) }
    }

    private fun source(title: (Context, String) -> String, path: (Context, String) -> String, load: (Context, String) -> List<DataRow>) =
        DataLists.Source(
            title = title,
            icon = { _, _ -> ProjectArt.STONES },
            iconColor = { _, _ -> BLUE },
            parent = { f, key -> f.context?.let { ProjectFolders.route(it, path(it, key)) } },
            settings = settings(path),
            searchable = { false },
            load = { c, key ->
                MassageLists.refresh(c)
                MassageLists.orOffline(c, load(c, key))
            },
        )

    fun sources(): Map<String, DataLists.Source> = mapOf(
        APPOINTMENT to source(
            { c, id -> MassageSync.cached(c).appointment(id)?.clientName?.takeIf { it.isNotBlank() } ?: c.getString(R.string.massage_appointment) },
            { c, id -> MassageSync.cached(c).appointment(id)?.let { MassageRoutes.folderOf(it) } ?: "massage/appointments" },
            ::appointmentPageRows,
        ),
        CLIENT to source(
            { c, id -> MassageSync.cached(c).client(id)?.name ?: c.getString(R.string.massage_client) },
            { _, _ -> "massage/clients" },
            ::clientPageRows,
        ),
        VOUCHER to source({ _, code -> code }, { _, _ -> "massage/vouchers" }, ::voucherPageRows),
        TAKINGS to source({ c, _ -> c.getString(R.string.massage_takings) }, { _, _ -> "massage" }) { c, _ -> takingsRows(c) },
    )

    fun args(source: String, key: String, extra: Bundle = Bundle()) = extra.apply {
        putString(DataLists.SOURCE, source)
        putString(DataLists.KEY, key)
    }
}

class MassageTakingsHostFragment : DetailPagerFragment() {
    override val listId = "massage.takings"
    override fun newPage() = MassageTakingsPageFragment()
    override fun newPage(key: String): Fragment =
        if (Lists.pages(requireContext())) DataListPageFragment.of(MassageRowPages.TAKINGS, key) else newPage()
    override fun args(key: String) = if (context?.let { Lists.pages(it) } == true) MassageRowPages.args(MassageRowPages.TAKINGS, key) else Bundle()
    override fun keyOf(args: Bundle) = ""
    override fun listKeys(context: Context) = listOf("")
}

class MassageVoucherFormHostFragment : DetailPagerFragment() {
    override val listId = "massage.voucher.form"
    override fun newPage() = MassageVoucherPageFragment()
    override fun newPage(key: String): Fragment = if (Lists.pages(requireContext())) MassageVoucherEditFragment() else newPage()
    override fun args(key: String) = MassageVoucherPageFragment.args(key, editing = true)
    override fun keyOf(args: Bundle) = args.getString(MassageVoucherPageFragment.VOUCHER).orEmpty()
    override fun listKeys(context: Context) = listOf(keyOf(requireArguments()))
}

class MassageVoucherEditFragment : ListPageFragment() {

    private val code get() = arguments?.getString(MassageVoucherPageFragment.VOUCHER).orEmpty()
    private val isNew get() = code.isEmpty()
    private val voucher get() = if (isNew) null else MassageSync.cached(requireContext()).vouchers.firstOrNull { it.code == code }

    private var form: MassageData.VoucherForm? = null
    private var error: String? = null
    private var busy = false

    override val title: String get() = if (isNew) getString(R.string.massage_new_voucher) else getString(R.string.massage_edit) + " " + code
    override val titleIcon = FolderIcons.TICKET
    override val titleIconColor: Int get() = BLUE
    override val scrollKey: String get() = "voucherForm|$code"
    override val parentRoute: NavRoute get() = ProjectFolders.route(requireContext(), "massage/vouchers")
    override val settingsRoute: NavRoute? get() = ProjectFolders.settingsRoute(this, "massage/vouchers")
    override val headerAction: ListAction?
        get() = if (!MassageSync.signedIn(requireContext())) null
            else ListAction(getString(if (busy) R.string.massage_saving else if (isNew) R.string.add else R.string.save), StatIcons.CHECK) { save() }

    private fun saved() = voucher?.let { MassageData.voucherForm(it) } ?: MassageData.VoucherForm("", MassagePrefs.discount(requireContext()).toString())

    private fun typed() = form ?: saved().also { form = it }

    private fun update(code: String? = null, percent: String? = null, expires: LocalDate? = typed().expires, maxUses: String? = null,
                       perPerson: String? = null, treatment: String? = typed().treatment, note: String? = null) {
        val f = typed()
        form = MassageData.VoucherForm(code ?: f.code, percent ?: f.percent, f.active, expires, maxUses ?: f.maxUses,
            perPerson ?: f.perPerson, treatment, note ?: f.note)
    }

    private fun line(name: Int, icon: String, value: String? = null, color: Int = BLUE, onTap: (() -> Unit)? = null): LinearLayout =
        (row(getString(name), icon, color, value) { onTap?.invoke() } as LinearLayout).also {
            if (onTap == null) it.isClickable = false
            rows.addView(it)
        }

    private fun field(name: Int, icon: String, key: String, original: String, text: String, type: Int, hint: Int? = null,
                      length: Int? = null, enabled: Boolean = true, unit: String? = null, onChange: (String) -> Unit): EditText {
        val context = requireContext()
        val input = EditText(context).apply {
            setText(text)
            hint?.let { setHint(it) }
            inputType = type
            isSingleLine = true
            gravity = Gravity.END
            background = null
            textSize = Style.TEXT_BODY
            setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            setHintTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryColor), 90))
            setPadding(8.dpToPx(), 0, 0, 0)
            isEnabled = enabled && !busy
            if (!enabled) alpha = 0.55f
            val filters = mutableListOf<android.text.InputFilter>()
            length?.let { filters.add(android.text.InputFilter.LengthFilter(it)) }
            if (type and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0) filters.add(android.text.InputFilter.AllCaps())
            this.filters = filters.toTypedArray()
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) = onChange(s?.toString().orEmpty())
            })
            if (enabled) KeptText.bind(this, "voucher|$code|$key", original)
        }
        val row = line(name, icon)
        (row.getChildAt(1).layoutParams as LinearLayout.LayoutParams).apply { width = ViewGroup.LayoutParams.WRAP_CONTENT; weight = 0f }
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        unit?.let { sign ->
            row.addView(android.widget.TextView(context).apply {
                setText(sign)
                textSize = Style.TEXT_BODY
                setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            })
        }
        row.isClickable = true
        row.setOnClickListener {
            input.requestFocus()
            context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(input, 0)
        }
        return input
    }

    override fun render() {
        val context = requireContext()
        if (!MassageSync.signedIn(context)) {
            line(R.string.massage_sign_in, FolderIcons.KEY) { massageSignIn { rebuild() } }
            return
        }
        val saved = saved()
        val f = typed()
        val number = InputType.TYPE_CLASS_NUMBER
        val input = field(R.string.massage_code, FolderIcons.TICKET, "code", saved.code, f.code,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            length = 40, enabled = isNew) { update(code = it) }
        if (isNew) line(R.string.massage_generate, StatIcons.LOOP) { input.setText(MassageData.generateCode()) }
        field(R.string.lists_massage_discount, StatIcons.MONEY, "percent", saved.percent, f.percent, number, length = 3, unit = "%") { update(percent = it) }
        val types = listOf(null, "relaxation", "remedial")
        val labels = types.map { t -> t?.let { MassageData.treatmentName(it) } ?: getString(R.string.massage_type_all) }
        line(R.string.massage_treatment, StatIcons.LOTUS, labels[types.indexOf(f.treatment).coerceAtLeast(0)]) {
            Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.massage_treatment)
                .setSingleChoiceItems(labels.toTypedArray(), types.indexOf(typed().treatment).coerceAtLeast(0)) { sheet, i ->
                    update(treatment = types[i])
                    sheet.dismiss()
                    rebuild()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        val today = LocalDate.now(MassageData.ZONE)
        fun pickExpiry() = Sheet.pickDate(context, getString(R.string.massage_expires), typed().expires ?: today.plusMonths(3), min = today, max = today.plusYears(5)) { d ->
            update(expires = d)
            rebuild()
        }
        line(R.string.massage_expires, DayIcons.CALENDAR, f.expires?.let { MassageRoutes.day(it) } ?: getString(R.string.massage_no_expiry)) {
            if (typed().expires == null) pickExpiry()
            else Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.massage_expires)
                .setItems(arrayOf(getString(R.string.massage_change_date), getString(R.string.massage_no_expiry))) { _, i ->
                    if (i == 0) pickExpiry() else { update(expires = null); rebuild() }
                }
                .setNegativeButton(R.string.cancel, null).show()
        }
        field(R.string.massage_total_uses, FolderIcons.HISTORY, "maxUses", saved.maxUses, f.maxUses, number, hint = R.string.massage_unlimited) { update(maxUses = it) }
        field(R.string.massage_uses_per_person, ListIcons.PERSON, "perPerson", saved.perPerson, f.perPerson, number, hint = R.string.massage_unlimited) { update(perPerson = it) }
        field(R.string.massage_note, StatIcons.BOOK, "note", saved.note, f.note, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            hint = R.string.massage_optional, length = 500) { update(note = it) }
        error?.let { message ->
            rows.addView(android.widget.TextView(context, null, 0, R.style.TextSmall).apply {
                text = message
                textSize = Style.TEXT_SMALL
                setTextColor(Style.Palette.RED)
                setPadding(24.dpToPx(), 12.dpToPx(), 24.dpToPx(), 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun save() {
        if (busy) return
        val typed = typed()
        val (v, problem) = MassageData.checkVoucher(if (isNew) typed else MassageData.VoucherForm(code, typed.percent, voucher?.active ?: true,
            typed.expires, typed.maxUses, typed.perPerson, typed.treatment, typed.note))
        if (v == null) {
            error = problem
            return rebuild()
        }
        busy = true
        error = null
        rebuild()
        val app = requireContext().applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val new = isNew
        thread(name = "massage-voucher") {
            val failed = MassageSync.saveVoucher(app, v, new)
            main.post {
                busy = false
                if (!isAdded || view == null) return@post
                if (failed != null) {
                    error = failed
                    return@post rebuild()
                }
                form = null
                findNavController().popBackStack()
                if (new) Nav.open(this, MassageRoutes.voucher(v.code))
            }
        }
    }
}
