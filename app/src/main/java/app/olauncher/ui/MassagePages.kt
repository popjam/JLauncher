package app.olauncher.ui

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.Lists
import app.olauncher.helper.MassageData
import app.olauncher.helper.MassageData.Appointment
import app.olauncher.helper.MassageSync
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.VibeProjects
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

// James Massage: a page per appointment, client and voucher, Takings, and the lists Massage's folders show ([MassageFolders])

/** Routes to the Massage pages */
internal object MassageRoutes {
    fun appointment(id: String) = NavRoute(R.id.massageAppointmentFragment, MassageAppointmentPageFragment.args(id), "appointment")
    fun client(id: String) = NavRoute(R.id.massageClientFragment, MassageClientPageFragment.args(id), "client")
    fun project(from: Fragment) = ProjectFolders.route(from.requireContext(), ProjectRegistry.MASSAGE)
    fun voucher(code: String) = NavRoute(R.id.massageVoucherFragment, MassageVoucherPageFragment.args(code), "voucher")
    /** The voucher form, empty */
    fun newVoucher() = NavRoute(R.id.massageNewVoucherFragment, MassageVoucherPageFragment.args("", editing = true), "voucher")
    fun takings() = NavRoute(R.id.massageTakingsFragment, Bundle(), "takings")

    /** The folder an appointment's list is: `massage/appointments/upcoming`, `…/past` or `…/cancelled` */
    fun folderOf(a: Appointment) = "massage/appointments/" + MassageData.bucket(a, Instant.now()).key

    fun shortWhen(context: Context, at: Instant): String {
        val local = at.atZone(MassageData.ZONE)
        val today = LocalDate.now(MassageData.ZONE)
        val day = when {
            local.toLocalDate() == today -> context.getString(R.string.massage_today)
            local.toLocalDate() < today.plusDays(7) -> local.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))
            else -> local.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
        }
        return day + " " + app.olauncher.helper.Formats.time(context, local.toLocalTime())
    }

    /** "Tue 9 Dec" (with the year when it's not this one) */
    fun day(date: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern(if (date.year == LocalDate.now().year) "EEE d MMM" else "EEE d MMM yyyy", Locale.getDefault()))

    fun time(context: Context, at: Instant): String = app.olauncher.helper.Formats.time(context, at.atZone(MassageData.ZONE).toLocalTime())

    /** "Remedial · $120" */
    fun what(a: Appointment) = MassageData.treatmentName(a.treatment) + " · " + MassageData.money(a.price)
}

/** Opens [uri] (a site, a number to call, an email) in the app for it */
internal fun Fragment.openUri(uri: String, action: String = Intent.ACTION_VIEW) {
    runCatching { startActivity(Intent(action, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The owner's sign-in: email and password, sent to the site's database; [done] runs on the main thread once signed in */
internal fun Fragment.massageSignIn(done: () -> Unit) {
    val context = requireContext()
    val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val email = EditText(context).apply {
        hint = getString(R.string.massage_email)
        setText(MassageSync.email(context).orEmpty())
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
    }
    val password = EditText(context).apply {
        hint = getString(R.string.massage_password)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    column.addView(email)
    column.addView(password, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8.dpToPx() })
    Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.massage_sign_in).setView(column).showKeyboard()
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.massage_sign_in) { _, _ ->
            val app = context.applicationContext
            val address = email.text.toString().trim()
            val secret = password.text.toString()
            if (address.isEmpty() || secret.isEmpty()) return@setPositiveButton
            thread(name = "massage-sign-in") {
                val result = MassageSync.signIn(app, address, secret)
                if (result == MassageSync.SignIn.OK) MassageSync.fetch(app, force = true)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    when (result) {
                        MassageSync.SignIn.OK -> done()
                        MassageSync.SignIn.WRONG -> app.showToast(app.getString(R.string.massage_wrong))
                        MassageSync.SignIn.OFFLINE -> app.showToast(app.getString(R.string.massage_offline))
                    }
                }
            }
        }
        .show()
    // The email's known from last time: straight to the password
    if (email.text.isNotEmpty()) password.post { password.requestFocus() }
}

/** Runs an owner [action] on the site off the main thread; says if it failed, then runs [after] (on the main thread) */
internal fun Fragment.massageAction(action: (Context) -> MassageSync.Done, after: () -> Unit) =
    massageOutcome({ MassageSync.Outcome(action(it)) }, after)

/** Runs an owner action off the main thread; toasts a failure, or a calendar event that couldn't be removed */
internal fun Fragment.massageOutcome(action: (Context) -> MassageSync.Outcome, after: () -> Unit) {
    val app = requireContext().applicationContext
    val main = android.os.Handler(android.os.Looper.getMainLooper())
    thread(name = "massage-action") {
        val outcome = action(app)
        main.post {
            when (outcome.done) {
                MassageSync.Done.OK -> if (!outcome.calendarCleaned) app.showToast(app.getString(R.string.massage_calendar_left))
                MassageSync.Done.OVERLAP -> app.showToast(app.getString(R.string.massage_overlap))
                MassageSync.Done.FAILED -> app.showToast(app.getString(R.string.massage_failed))
            }
            if (isAdded && view != null) after()
        }
    }
}

/** "None", "1 day", … "14 days": the minimum notice a time can ask for, by index */
private fun Context.noticeChoices(): Array<String> = (0..MassageData.MAX_NOTICE_DAYS).map {
    if (it == 0) getString(R.string.none) else resources.getQuantityString(R.plurals.massage_notice_option, it, it)
}.toTypedArray()

/** Picks a minimum notice (0 to 14 days), [current] ticked */
private fun Fragment.pickNotice(current: Int, done: (Int) -> Unit) {
    val context = requireContext()
    Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.massage_notice)
        .setItems(context.noticeChoices().mapIndexed { i, label -> if (i == current) "$label ✓" else label }.toTypedArray()) { _, i -> done(i) }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** Changes a free time's minimum notice, or ([series]) its and the later weeks' of its run */
private fun Fragment.massageEditNotice(slot: MassageData.Slot, series: Boolean, after: () -> Unit) =
    pickNotice(slot.noticeDays) { days -> massageAction({ MassageSync.setNotice(it, slot.id, days, series) }, after) }

/**
 * Opens an hour of free time: a date, a start time, its minimum notice, then once or weekly for up to
 * two years (as on the site), the folder's Default repeat picked to start with
 */
internal fun Fragment.massageAddSlots(after: () -> Unit) {
    val context = requireContext()
    val today = LocalDate.now(MassageData.ZONE)
    Sheet.pickDate(context, getString(R.string.massage_slot_date), today, min = today, max = today.plusYears(1)) { date ->
        Sheet.pickTime(context, getString(R.string.massage_slot_time), 9 * 60) { minutes -> pickNotice(-1) { notice ->
            val weeks = MassagePrefs.REPEATS
            val labels = weeks.map { if (it == 1) getString(R.string.massage_repeat_once) else resources.getQuantityString(R.plurals.massage_repeat_weeks, it, it) }
            var picked = weeks.indexOf(MassagePrefs.repeatWeeks(context)).coerceAtLeast(0)
            Sheet(context).setMascot(Mascot.SETTINGS)
                .setTitle(MassageRoutes.day(date) + ", " + app.olauncher.helper.Formats.time(context, LocalTime.of(minutes / 60, minutes % 60)) +
                    (if (notice > 0) " · " + resources.getQuantityString(R.plurals.massage_notice_days, notice, notice) else ""))
                .setSingleChoiceItems(labels.toTypedArray(), picked) { _, i -> picked = i }
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.massage_add) { _, _ ->
                    massageAction({ MassageSync.addSlots(it, date, LocalTime.of(minutes / 60, minutes % 60), weeks[picked], notice) }, after)
                }
                .show()
        } }
    }
}

/** A free time's options: book it on the site, or (signed in) remove it, or it and the later weeks of its run */
private fun Fragment.massageSlotOptions(slot: MassageData.Slot, after: () -> Unit) {
    val context = requireContext()
    if (!MassageSync.signedIn(context)) return openUri(MassageSync.SITE)
    val options = slotOptions(slot, after)
    Sheet(context).setMascot(Mascot.QUESTION)
        .setTitle(MassageRoutes.day(slot.day) + ", " + MassageRoutes.time(context, slot.start))
        .setItems(options.map { it.first }.toTypedArray()) { _, i -> options[i].second() }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** A free time's owner options, for its tap sheet and its hold menu */
private fun Fragment.slotOptions(slot: MassageData.Slot, after: () -> Unit): List<Pair<String, () -> Unit>> = listOfNotNull(
    getString(R.string.massage_new_booking) to { openUri(MassageSync.SITE) },
    getString(R.string.massage_edit_notice) to { massageEditNotice(slot, false, after) },
    slot.seriesId?.let { getString(R.string.massage_edit_notice_series) to { massageEditNotice(slot, true, after) } },
    getString(R.string.massage_remove) to { massageRemoveSlot(slot, false, after) },
    slot.seriesId?.let { getString(R.string.massage_remove_series) to { massageRemoveSlot(slot, true, after) } },
)

private fun Fragment.massageRemoveSlot(slot: MassageData.Slot, series: Boolean, after: () -> Unit) {
    val remove = { massageAction({ MassageSync.removeSlots(it, slot.id, series) }, after) }
    val context = requireContext()
    if (!Lists.on(context)) return remove()
    Sheet(context).setMascot(Mascot.WARNING)
        .setTitle(if (series) R.string.lists_massage_remove_times else R.string.lists_massage_remove_time)
        .setMessage(MassageRoutes.day(slot.day) + ", " + MassageRoutes.time(context, slot.start))
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.massage_remove) { _, _ -> remove() }
        .setDestructive()
        .show()
}

/** A free time's right-hand value: "Closed" once its notice has passed, else its notice ("7 days’ notice"), else nothing */
internal fun Context.slotValue(slot: MassageData.Slot, now: Instant): String? = when {
    slot.pastNotice(now) -> getString(R.string.massage_closed)
    slot.noticeDays > 0 -> resources.getQuantityString(R.plurals.massage_notice_days, slot.noticeDays, slot.noticeDays)
    else -> null
}

/** "10% · used 3 times", or Off / Expired */
private fun Context.voucherValue(v: MassageData.Voucher, uses: Int): String = when {
    !v.active -> getString(R.string.massage_voucher_off)
    v.expired(Instant.now()) -> getString(R.string.massage_voucher_expired)
    else -> "${v.percentOff}% · " + resources.getQuantityString(R.plurals.massage_times_used, uses, uses)
}

/** Edits notes ([client]'s private notes, or an appointment's session notes) and saves them to the site; [saved] redraws */
internal fun Fragment.editNotes(id: String, title: String, text: String, client: Boolean, saved: () -> Unit) {
    val context = requireContext()
    val input = EditText(context).apply {
        setText(text)
        setSelection(text.length)
        minLines = 4
        maxLines = 10
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
    Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title).setView(input).showKeyboard()
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save) { _, _ ->
            val app = context.applicationContext
            val value = input.text.toString().trim()
            if (value == text) return@setPositiveButton
            thread(name = "massage-notes") {
                val ok = MassageSync.saveNotes(app, id, value, client)
                view?.post {
                    if (!ok) app.showToast(app.getString(R.string.massage_not_saved))
                    if (isAdded && view != null) saved()
                }
            }
        }
        .show()
}

/** Pieces the Massage pages share */
private object MassageViews {

    /** A label on the left, its value on the right (wrapping), tapped to [onTap]; a [named] row (a client) leads with the name */
    fun CardPageFragment.Card.fact(list: LinearLayout, label: String, value: String, named: Boolean = false, onTap: (() -> Unit)? = null) {
        list.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            updatePadding(top = 7.dpToPx(), bottom = 7.dpToPx())
            addView(textView(if (named) Style.TEXT_BODY else Style.TEXT_SMALL, if (named) 255 else 150).apply { text = label },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
            addView(textView(Style.TEXT_SMALL, if (named) 150 else 255).apply {
                text = value
                gravity = Gravity.END
                // A number to call
                if (onTap != null && !named) paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3f))
            if (onTap != null) {
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener { onTap() }
            }
        })
    }

    /** An appointment's row: its day and time on the left, who and what on the right; tapped or held, its page */
    fun CardPageFragment.Card.appointmentRow(list: LinearLayout, a: Appointment, title: String, first: Boolean, subtitle: String = MassageRoutes.what(a)) {
        val owner = this.page
        list.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            updatePadding(top = if (first) 2.dpToPx() else 9.dpToPx(), bottom = 9.dpToPx())
            setBackgroundResource(android.R.drawable.list_selector_background)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(textView(Style.TEXT_SMALL, 255).apply {
                    text = MassageRoutes.day(a.day)
                    setTypeface(typeface, Typeface.BOLD)
                    isSingleLine = true
                })
                addView(textView(Style.TEXT_SMALL, 170).apply {
                    text = MassageRoutes.time(context, a.start)
                    isSingleLine = true
                })
            }, LinearLayout.LayoutParams(96.dpToPx(), ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(textView(Style.TEXT_BODY, if (a.cancelled) 120 else 255).apply {
                    text = title
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    if (a.cancelled) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                })
                addView(textView(Style.TEXT_SMALL, 150).apply {
                    text = if (a.cancelled) context.getString(R.string.massage_cancelled) else subtitle
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            setOnClickListener { Nav.open(owner, MassageRoutes.appointment(a.id)) }
            setOnLongClickListener { Nav.open(owner, MassageRoutes.appointment(a.id)); true }
        })
    }

    /** Notes in a card ("No notes." when empty), with Edit when signed in */
    fun CardPageFragment.Card.notes(text: String, edit: (() -> Unit)?) {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addBody(body)
        body.addView(textView(Style.TEXT_SMALL, if (text.isBlank()) 130 else 230).apply {
            this.text = text.ifBlank { context.getString(R.string.massage_no_notes) }
            setTextIsSelectable(text.isNotBlank())
        })
        if (edit != null) buttons(secondaryButton(context.getString(R.string.massage_edit)) { edit() })
    }

    fun list(card: CardPageFragment.Card) = LinearLayout(card.context).apply { orientation = LinearLayout.VERTICAL }.also { card.addBody(it) }
}

/** The shared look of Massage's card pages: the project's header; pulling up goes to [folderPath] */
abstract class MassageItemPage : ProjectCardPageFragment() {
    internal val key get() = requireArguments().getString(ITEM).orEmpty()
    internal val data get() = MassageSync.cached(requireContext())
    override val projectId get() = ProjectRegistry.MASSAGE

    companion object {
        const val ITEM = "massageItem"
    }
}

/** One appointment: when, what, the client, the intake and focus areas, and the session notes */
class MassageAppointmentPageFragment : MassageItemPage() {

    companion object {
        const val APPOINTMENT = "massageAppointment"
        fun args(id: String) = bundleOf(APPOINTMENT to id, ITEM to id)
    }

    private val appointment get() = data.appointment(key)
    override val title get() = appointment?.clientName?.takeIf { it.isNotBlank() } ?: getString(R.string.massage_appointment)
    override val arrangeName = "page.massage.appointment"
    /** Its list: Upcoming, Past or Cancelled */
    override val folderPath get() = appointment?.let { MassageRoutes.folderOf(it) } ?: "massage/appointments"

    override fun render() {
        val a = appointment ?: return run { Card(getString(R.string.massage_appointment)).showNote(getString(R.string.no_data)) }
        val context = requireContext()
        with(MassageViews) {
            val card = Card(getString(R.string.massage_details))
            val list = MassageViews.list(card)
            card.fact(list, getString(R.string.massage_date), MassageRoutes.day(a.day))
            card.fact(list, getString(R.string.massage_time), MassageRoutes.time(context, a.start) + " – " + MassageRoutes.time(context, a.end))
            card.fact(list, getString(R.string.massage_treatment), MassageData.treatmentName(a.treatment))
            card.fact(list, getString(R.string.massage_price), MassageData.money(a.price))
            a.discountCode?.let { code ->
                card.fact(list, getString(R.string.massage_voucher), getString(R.string.massage_voucher_value, code, a.discountPercent)) {
                    if (data.vouchers.any { it.code.equals(code, ignoreCase = true) }) Nav.open(this@MassageAppointmentPageFragment, MassageRoutes.voucher(code.uppercase(Locale.ROOT)))
                }
            }
            if (a.cancelled) card.fact(list, getString(R.string.massage_status), getString(R.string.massage_cancelled))
            card.fact(list, getString(R.string.massage_reference), a.reference)
            a.created?.let { card.fact(list, getString(R.string.massage_booked), MassageRoutes.day(it.atZone(MassageData.ZONE).toLocalDate())) }
            val buttons = listOfNotNull(
                // The same link the site's admin makes; Google Calendar (app or site) asks which calendar
                card.button(getString(R.string.massage_add_calendar)) { openUri(MassageData.calendarUrl(a)) }.takeIf { !a.cancelled },
                card.secondaryButton(getString(R.string.massage_cancel)) {
                    massageCancel(a) { rebuild() }
                }.takeIf { !a.cancelled && a.end > Instant.now() && MassageSync.signedIn(context) },
            )
            if (buttons.isNotEmpty()) card.buttons(*buttons.toTypedArray())

            val client = data.client(a.clientId)
            if (client != null) {
                val who = Card(getString(R.string.massage_client))
                val rows = MassageViews.list(who)
                who.fact(rows, getString(R.string.massage_name), client.name)
                if (client.phone.isNotBlank()) who.fact(rows, getString(R.string.massage_phone), client.phone) { openUri("tel:" + MassageData.dialable(client.phone), Intent.ACTION_DIAL) }
                who.buttons(who.button(getString(R.string.massage_client_page)) { Nav.open(this@MassageAppointmentPageFragment, MassageRoutes.client(client.id)) })
            }
            if (a.focus.isNotBlank()) Card(getString(R.string.massage_focus)).notes(a.focus, null)
            Card(getString(R.string.massage_intake)).notes(a.intake, null)
            Card(getString(R.string.massage_session_notes)).notes(a.sessionNotes) {
                editNotes(a.id, getString(R.string.massage_session_notes), a.sessionNotes, client = false) { rebuild() }
            }
        }
    }
}

internal fun Fragment.massageCancel(a: Appointment, after: () -> Unit) {
    val context = requireContext()
    val choices = listOfNotNull(
        getString(R.string.massage_cancel_reopen) to { c: Context -> MassageSync.cancel(c, a.id, reopen = true) },
        if (!a.pastNotice(Instant.now())) null else getString(R.string.massage_cancel_reopen_ignore, a.noticeDays) to
            { c: Context -> MassageSync.cancel(c, a.id, reopen = true, ignoreNotice = true) },
        getString(R.string.massage_cancel_close) to { c: Context -> MassageSync.cancel(c, a.id, reopen = false) },
    )
    Sheet(context).setMascot(Mascot.WARNING).setTitle(R.string.massage_cancel_title)
        .setItems(choices.map { it.first }.toTypedArray()) { _, i -> massageOutcome(choices[i].second, after) }
        .setNegativeButton(R.string.massage_back, null)
        .show()
}

/**
 * Asks before deleting [client] (Delete <name>?, with Reopen booked times on when they have appointments
 * to come), then removes their calendar events and deletes them on the site; [after] runs once deleted
 */
internal fun Fragment.massageDeleteClient(client: MassageData.Client, after: () -> Unit) {
    val context = requireContext()
    val data = MassageSync.cached(context)
    val history = MassageData.ofClient(data.appointments, client.id)
    val toCome = history.count { !it.cancelled && it.start > Instant.now() }
    val reopen = booleanArrayOf(true)
    val sheet = Sheet(context).setMascot(Mascot.WARNING)
        .setTitle(getString(R.string.massage_delete_title, client.name))
        .setMessage(if (history.isEmpty()) getString(R.string.massage_delete_client_profile)
            else resources.getQuantityString(R.plurals.massage_delete_client_detail, history.size, history.size))
    if (toCome > 0) sheet.setMultiChoiceItems(arrayOf(getString(R.string.massage_reopen_booked)), reopen) { _, _, on -> reopen[0] = on }
    sheet.setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.massage_delete_client) { _, _ ->
            massageOutcome({ MassageSync.deleteClient(it, client.id, reopen = reopen[0]) }) {
                if (MassageSync.cached(context).client(client.id) == null) after()
            }
        }
        .setDestructive()
        .show()
}

/** One client: their details, private notes, appointments and what they've spent */
class MassageClientPageFragment : MassageItemPage() {

    companion object {
        const val CLIENT = "massageClient"
        fun args(id: String) = bundleOf(CLIENT to id, ITEM to id)
    }

    private val client get() = data.client(key)
    override val title get() = client?.name ?: getString(R.string.massage_client)
    override val arrangeName = "page.massage.client"
    override val folderPath get() = "massage/clients"

    override fun render() {
        val c = client ?: return run { Card(getString(R.string.massage_client)).showNote(getString(R.string.no_data)) }
        val history = MassageData.ofClient(data.appointments, c.id)
        with(MassageViews) {
            val card = Card(getString(R.string.massage_profile))
            val list = MassageViews.list(card)
            if (c.phone.isNotBlank()) card.fact(list, getString(R.string.massage_phone), c.phone)
            if (c.email.isNotBlank()) card.fact(list, getString(R.string.massage_email), c.email)
            c.created?.let { card.fact(list, getString(R.string.massage_client_since), MassageRoutes.day(it.atZone(MassageData.ZONE).toLocalDate())) }
            val seen = MassageData.visits(data.appointments, c.id, Instant.now())
            card.fact(list, getString(R.string.massage_tile_visits), seen.size.toString())
            card.fact(list, getString(R.string.massage_spent), MassageData.money(seen.sumOf { it.price }))
            history.count { it.cancelled }.takeIf { it > 0 }?.let { card.fact(list, getString(R.string.massage_cancelled), it.toString()) }
            val actions = listOfNotNull(
                c.phone.takeIf { it.isNotBlank() }?.let { card.button(getString(R.string.massage_call)) { openUri("tel:" + MassageData.dialable(it), Intent.ACTION_DIAL) } },
                c.phone.takeIf { it.isNotBlank() }?.let { card.secondaryButton(getString(R.string.massage_text)) { openUri("smsto:" + MassageData.dialable(it), Intent.ACTION_SENDTO) } },
                c.email.takeIf { it.isNotBlank() }?.let { card.secondaryButton(getString(R.string.massage_email)) { openUri("mailto:$it", Intent.ACTION_SENDTO) } },
            )
            if (actions.isNotEmpty()) card.buttons(*actions.toTypedArray())

            Card(getString(R.string.massage_client_notes)).notes(c.notes) {
                editNotes(c.id, getString(R.string.massage_client_notes), c.notes, client = true) { rebuild() }
            }

            val visits = Card(getString(R.string.massage_appointments))
            if (history.isEmpty()) visits.showNote(getString(R.string.massage_no_appointments))
            else {
                val rows = MassageViews.list(visits)
                visits.topList(history.size, batch = 5, more = { DataLists.route(requireContext(), MassageLists.CLIENT, c.id) }) { n ->
                    rows.removeAllViews()
                    history.take(n).forEachIndexed { i, a -> visits.appointmentRow(rows, a, MassageData.treatmentName(a.treatment), i == 0, MassageData.money(a.price)) }
                }
            }

            // The session notes written so far, latest first
            val sessions = history.filter { it.sessionNotes.isNotBlank() }
            if (sessions.isNotEmpty()) {
                val notes = Card(getString(R.string.massage_session_notes))
                val rows = MassageViews.list(notes)
                sessions.take(3).forEachIndexed { i, a ->
                    rows.addView(notes.textView(Style.TEXT_SMALL, 150).apply {
                        text = MassageRoutes.day(a.day)
                        setTypeface(typeface, Typeface.BOLD)
                        updatePadding(top = if (i == 0) 0 else 12.dpToPx(), bottom = 3.dpToPx())
                    })
                    rows.addView(notes.textView(Style.TEXT_SMALL, 230).apply {
                        text = a.sessionNotes
                        maxLines = 4
                        ellipsize = TextUtils.TruncateAt.END
                        setBackgroundResource(android.R.drawable.list_selector_background)
                        setOnClickListener { Nav.open(this@MassageClientPageFragment, MassageRoutes.appointment(a.id)) }
                    })
                }
            }

            if (MassageSync.signedIn(requireContext())) {
                val danger = Card(getString(R.string.massage_delete_client))
                danger.scene.visibility = View.GONE
                danger.buttons(danger.secondaryButton(getString(R.string.massage_delete)) {
                    massageDeleteClient(c) { Nav.open(this@MassageClientPageFragment, ProjectFolders.route(requireContext(), folderPath)) }
                })
            }
        }
    }
}

/**
 * One voucher. Shown: its status, discount, limits, uses and what it took off, with Pause/Activate,
 * Edit and Delete. Editing (and a new voucher, opened empty by "Add voucher"): the site's form —
 * code (Generate), discount, massage type, expiry, total uses, uses per person and note.
 */
class MassageVoucherPageFragment : MassageItemPage() {

    companion object {
        const val VOUCHER = "massageVoucher"
        const val EDITING = "massageVoucherEditing"
        fun args(code: String, editing: Boolean = false) = bundleOf(VOUCHER to code, ITEM to code, EDITING to editing)
    }

    private val voucher get() = key.takeIf { it.isNotEmpty() }?.let { code -> data.vouchers.firstOrNull { it.code == code } }
    private val isNew get() = key.isEmpty()
    override val title get() = if (isNew) getString(R.string.massage_new_voucher) else key
    override val arrangeName = "page.massage.voucher"
    override val folderPath get() = "massage/vouchers"

    private var editing: Boolean? = null
    /** The form as typed, kept while the page is redrawn; null until editing starts */
    private var form: MassageData.VoucherForm? = null
    private var error: String? = null
    private var busy = false

    private fun editing() = editing ?: requireArguments().getBoolean(EDITING).also { editing = it }

    override fun render() {
        if (editing() && MassageSync.signedIn(requireContext())) renderForm() else renderVoucher()
    }

    private fun renderVoucher() {
        val v = voucher ?: return run { Card(getString(R.string.massage_vouchers)).showNote(getString(R.string.no_data)) }
        val context = requireContext()
        val now = Instant.now()
        val use = MassageData.voucherUse(data.appointments, v.code)
        with(MassageViews) {
            val card = Card(getString(R.string.massage_details))
            val list = MassageViews.list(card)
            card.fact(list, getString(R.string.massage_status), voucherStatus(context, v, data.appointments, now))
            card.fact(list, getString(R.string.massage_discount).substringBefore(" ("), getString(R.string.massage_percent_off, v.percentOff))
            card.fact(list, getString(R.string.massage_treatment), v.treatment?.let { MassageData.treatmentName(it) } ?: getString(R.string.massage_type_all))
            card.fact(list, getString(R.string.massage_expires), v.expires?.let { MassageRoutes.day(MassageData.expiryDay(it)!!) } ?: getString(R.string.massage_no_expiry))
            card.fact(list, getString(R.string.massage_uses), use.uses.toString() + (v.maxUses?.let { " / $it" } ?: ""))
            card.fact(list, getString(R.string.massage_uses_per_person), v.maxUsesPerClient?.toString() ?: getString(R.string.massage_unlimited))
            card.fact(list, getString(R.string.massage_saved), MassageData.money(use.saved))
            if (v.note.isNotBlank()) card.fact(list, getString(R.string.massage_note), v.note)
            if (MassageSync.signedIn(context)) {
                card.buttons(
                    card.button(getString(if (v.active) R.string.massage_pause else R.string.massage_activate)) {
                        massageAction({ MassageSync.setVoucherActive(it, v, !v.active) }) { rebuild() }
                    },
                    card.secondaryButton(getString(R.string.massage_edit)) {
                        editing = true
                        form = MassageData.voucherForm(v)
                        error = null
                        rebuild()
                    },
                    card.secondaryButton(getString(R.string.massage_delete)) {
                        Sheet.confirmDelete(context, getString(R.string.massage_delete_title, v.code), getString(R.string.massage_delete_voucher_detail)) {
                            massageAction({ MassageSync.deleteVoucher(it, v.code) }) {
                                Nav.open(this@MassageVoucherPageFragment, ProjectFolders.route(context, folderPath))
                            }
                        }
                    },
                )
            }

            // The bookings that used it, latest first
            val used = data.appointments.filter { it.discountCode.equals(v.code, ignoreCase = true) }.sortedByDescending { it.start }
            if (used.isNotEmpty()) {
                val bookings = Card(getString(R.string.massage_appointments))
                val rows = MassageViews.list(bookings)
                bookings.topList(used.size, batch = 5, more = { DataLists.route(requireContext(), MassageLists.VOUCHER, v.code) }) { n ->
                    rows.removeAllViews()
                    used.take(n).forEachIndexed { i, a -> bookings.appointmentRow(rows, a, a.clientName, i == 0) }
                }
            }
        }
    }

    /** A label over a boxed field */
    private fun field(card: Card, parent: LinearLayout, label: Int, input: View) {
        parent.addView(card.textView(Style.TEXT_SMALL, 150).apply {
            text = getString(label)
            updatePadding(top = 10.dpToPx(), bottom = 2.dpToPx())
        })
        parent.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun input(name: String, original: String, text: String, hint: Int?, type: Int, enabled: Boolean = true, onChange: (String) -> Unit) =
        EditText(requireContext()).apply {
            setText(text)
            hint?.let { this.hint = getString(it) }
            inputType = type
            isSingleLine = true
            isEnabled = enabled && !busy
            // A field that can't change (an existing voucher's code) looks it
            if (!enabled) alpha = 0.55f
            textSize = Style.TEXT_BODY
            Sheet.box(this)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) = onChange(s?.toString().orEmpty())
            })
            if (enabled) KeptText.bind(this, "voucher|$key|$name", original)
        }

    private fun renderForm() {
        val context = requireContext()
        val saved = voucher?.let { MassageData.voucherForm(it) } ?: MassageData.VoucherForm("", MassagePrefs.discount(context).toString())
        val f = form ?: saved.also { form = it }
        fun update(change: (MassageData.VoucherForm) -> MassageData.VoucherForm) { form = change(form ?: f) }
        fun copy(g: MassageData.VoucherForm, code: String = g.code, percent: String = g.percent, expires: LocalDate? = g.expires, maxUses: String = g.maxUses,
                 perPerson: String = g.perPerson, treatment: String? = g.treatment, note: String = g.note) =
            MassageData.VoucherForm(code, percent, g.active, expires, maxUses, perPerson, treatment, note)

        val card = Card(if (isNew) getString(R.string.massage_new_voucher) else getString(R.string.massage_edit) + " " + key)
        card.scene.visibility = View.GONE
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addBody(body)
        val number = InputType.TYPE_CLASS_NUMBER

        // Code: typed in capitals, or made up by Generate; an existing voucher's can't change
        val code = input("code", saved.code, f.code, null, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            enabled = isNew) { t -> update { copy(it, code = t) } }
        code.filters = arrayOf(android.text.InputFilter.AllCaps(), android.text.InputFilter.LengthFilter(40))
        if (isNew) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(code, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(card.secondaryButton(getString(R.string.massage_generate)) { code.setText(MassageData.generateCode()) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 8.dpToPx() })
            }
            field(card, body, R.string.massage_code, row)
        } else field(card, body, R.string.massage_code, code)

        field(card, body, R.string.massage_discount, input("percent", saved.percent, f.percent, null, number) { t -> update { copy(it, percent = t) } }.apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(3))
        })

        // Massage type: All / Relaxation / Remedial
        body.addView(card.textView(Style.TEXT_SMALL, 150).apply {
            text = getString(R.string.massage_treatment)
            updatePadding(top = 10.dpToPx(), bottom = 2.dpToPx())
        })
        // One button showing the choice (three side by side don't fit a small screen)
        val types = listOf(null, "relaxation", "remedial")
        val typeLabels = types.map { t -> t?.let { MassageData.treatmentName(it) } ?: getString(R.string.massage_type_all) }
        body.addView(card.secondaryButton(typeLabels[types.indexOf(f.treatment).coerceAtLeast(0)]) {
            var picked = types.indexOf(f.treatment).coerceAtLeast(0)
            Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.massage_treatment)
                .setSingleChoiceItems(typeLabels.toTypedArray(), picked) { _, i -> picked = i }
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.okay) { _, _ -> update { copy(it, treatment = types[picked]) }; rebuild() }
                .show()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Expires: the last day it can be used, or none
        body.addView(card.textView(Style.TEXT_SMALL, 150).apply {
            text = getString(R.string.massage_expires)
            updatePadding(top = 10.dpToPx(), bottom = 2.dpToPx())
        })
        val today = LocalDate.now(MassageData.ZONE)
        fun pickExpiry() = Sheet.pickDate(context, getString(R.string.massage_expires), f.expires ?: today.plusMonths(3), min = today, max = today.plusYears(5)) { d ->
            update { copy(it, expires = d) }
            rebuild()
        }
        body.addView(card.secondaryButton(f.expires?.let { MassageRoutes.day(it) } ?: getString(R.string.massage_no_expiry)) {
            if (f.expires == null) pickExpiry()
            else Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.massage_expires)
                .setItems(arrayOf(getString(R.string.massage_change_date), getString(R.string.massage_no_expiry))) { _, i ->
                    if (i == 0) pickExpiry() else { update { copy(it, expires = null) }; rebuild() }
                }
                .setNegativeButton(R.string.cancel, null).show()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Total uses and uses per person side by side
        val limits = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val total = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val per = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        field(card, total, R.string.massage_total_uses, input("maxUses", saved.maxUses, f.maxUses, R.string.massage_unlimited, number) { t -> update { copy(it, maxUses = t) } })
        field(card, per, R.string.massage_uses_per_person, input("perPerson", saved.perPerson, f.perPerson, R.string.massage_unlimited, number) { t -> update { copy(it, perPerson = t) } })
        limits.addView(total, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        limits.addView(per, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 8.dpToPx() })
        body.addView(limits)

        field(card, body, R.string.massage_note, input("note", saved.note, f.note, R.string.massage_optional, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { t ->
            update { copy(it, note = t) }
        }.apply { filters = arrayOf(android.text.InputFilter.LengthFilter(500)) })

        error?.let { message ->
            body.addView(card.textView(Style.TEXT_SMALL, 255).apply {
                text = message
                setTextColor(Style.Palette.RED)
                updatePadding(top = 10.dpToPx())
            })
        }

        card.buttons(
            card.button(getString(if (busy) R.string.massage_saving else if (isNew) R.string.massage_create_voucher else R.string.massage_save_voucher)) { save() },
            card.secondaryButton(getString(R.string.cancel)) {
                if (isNew) Nav.open(this, ProjectFolders.route(context, folderPath))
                else {
                    editing = false
                    form = null
                    error = null
                    rebuild()
                }
            },
        )
    }

    private fun save() {
        if (busy) return
        val typed = form ?: return
        // An existing voucher keeps its code and whether it's on
        val (v, problem) = MassageData.checkVoucher(if (isNew) typed else MassageData.VoucherForm(key, typed.percent, voucher?.active ?: true,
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
        thread(name = "massage-voucher") {
            val failed = MassageSync.saveVoucher(app, v, isNew)
            main.post {
                busy = false
                if (!isAdded || view == null) return@post
                if (failed != null) {
                    error = failed
                    return@post rebuild()
                }
                editing = false
                form = null
                if (isNew) {
                    // The new voucher's own page, in the list's pager, in place of the empty form
                    findNavController().popBackStack()
                    Nav.open(this, MassageRoutes.voucher(v.code))
                } else rebuild()
            }
        }
    }
}

/** "Active", "Paused", "Expired" or "Used up" */
internal fun voucherStatus(context: Context, v: MassageData.Voucher, all: List<Appointment>, now: Instant) = context.getString(
    when (MassageData.voucherStatus(v, all, now)) {
        "Paused" -> R.string.massage_voucher_paused
        "Expired" -> R.string.massage_voucher_expired
        "Used up" -> R.string.massage_voucher_used_up
        else -> R.string.massage_voucher_active
    },
)

/** Takings: what was booked a day over a week, month or year, with the bookings, new clients and the average */
class MassageTakingsPageFragment : ProjectCardPageFragment() {
    override val projectId get() = ProjectRegistry.MASSAGE
    override val title get() = getString(R.string.massage_takings)
    override val arrangeName = "page.massage.takings"

    override fun render() {
        val data = MassageSync.cached(requireContext())
        val booked = data.appointments.filter { !it.cancelled }
        val card = Card(getString(R.string.massage_takings))
        if (booked.isEmpty()) return card.showNote(getString(if (data.fetchedAt == 0L) R.string.project_loading else R.string.massage_no_appointments))
        val all = data.appointments
        val byDay = MassageData.takingsByDay(booked)
        val headline = HeadlineSlot(card)
        fun draw() {
            val shown = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), byDay.keys.min(),
                default = PeriodMode.MONTH, redraw = ::draw)
            val totals = MassageData.totals(all, shown.start, shown.end)
            headline.set(MassageData.money(totals.takings), listOfNotNull(
                resources.getQuantityString(R.plurals.massage_bookings, totals.bookings, totals.bookings),
                totals.cancelled.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.massage_cancelled_count, it, it) },
            ).joinToString(" · "))
            val buckets = VibeProjects.buckets(shown.start, shown.end)
            val sums = buckets.map { (from, to) -> byDay.filterKeys { it >= from && it < to }.values.sum() }
            val counts = buckets.map { (from, to) -> booked.count { it.day >= from && it.day < to } }
            bars(card, buckets, sums.map { it.toFloat() }, tiles = listOf(
                integers.format(totals.bookings) to getString(R.string.massage_tile_bookings),
                integers.format(totals.newClients) to getString(R.string.massage_tile_new),
                (if (totals.bookings > 0) MassageData.money(Math.round(totals.takings / totals.bookings * 100) / 100.0) else "–") to getString(R.string.massage_tile_average),
            )) { i -> listOf(bucketText(buckets[i]), MassageData.money(sums[i]),
                resources.getQuantityString(R.plurals.massage_bookings, counts[i], counts[i])).joinToString(" · ") }
        }
        draw()
    }
}

/** The appointments of the list the opened one is in (Upcoming, Past or Cancelled), in its order, swiped through */
class MassageAppointmentPagerFragment : DetailPagerFragment() {
    override val listId = "massage.appointments"
    override fun newPage() = MassageAppointmentPageFragment()
    override fun newPage(key: String): Fragment =
        if (Lists.pages(requireContext())) DataListPageFragment.of(MassageRowPages.APPOINTMENT, key) else newPage()
    override fun args(key: String) = MassageRowPages.args(MassageRowPages.APPOINTMENT, key, MassageAppointmentPageFragment.args(key))
    override fun keyOf(args: Bundle) = args.getString(MassageAppointmentPageFragment.APPOINTMENT).orEmpty()
    override fun listKeys(context: Context): List<String> {
        val all = MassageSync.cached(context).appointments
        val now = Instant.now()
        val opened = all.firstOrNull { it.id == keyOf(requireArguments()) } ?: return all.map { it.id }
        return MassageData.inBucket(all, MassageData.bucket(opened, now), now).map { it.id }
    }
}

/** The clients side by side in the Clients list's order, swiped through */
class MassageClientPagerFragment : DetailPagerFragment() {
    override val listId = "massage.clients"
    override fun newPage() = MassageClientPageFragment()
    override fun newPage(key: String): Fragment =
        if (Lists.pages(requireContext())) DataListPageFragment.of(MassageRowPages.CLIENT, key) else newPage()
    override fun args(key: String) = MassageRowPages.args(MassageRowPages.CLIENT, key, MassageClientPageFragment.args(key))
    override fun keyOf(args: Bundle) = args.getString(MassageClientPageFragment.CLIENT).orEmpty()
    override fun listKeys(context: Context) = MassageLists.sortedClients(context).map { it.id }
}

/** The vouchers side by side in the Vouchers list's order, swiped through */
class MassageVoucherPagerFragment : DetailPagerFragment() {
    override val listId = "massage.vouchers"
    override fun newPage() = MassageVoucherPageFragment()
    override fun newPage(key: String): Fragment =
        if (Lists.pages(requireContext())) DataListPageFragment.of(MassageRowPages.VOUCHER, key) else newPage()
    override fun args(key: String) = MassageRowPages.args(MassageRowPages.VOUCHER, key, MassageVoucherPageFragment.args(key))
    override fun keyOf(args: Bundle) = args.getString(MassageVoucherPageFragment.VOUCHER).orEmpty()
    override fun listKeys(context: Context) = MassageLists.sortedVouchers(context).map { it.code }
}

/** Massage's lists: the folders' data (Upcoming, Past, Cancelled, Availability, Clients, Vouchers) and a client's appointments */
internal object MassageLists {
    const val UPCOMING = "massage.upcoming"
    const val PAST = "massage.past"
    const val CANCELLED = "massage.cancelled"
    const val FREE = "massage.free"
    const val CLIENTS = "massage.clients"
    const val VOUCHERS = "massage.vouchers"
    /** One client's appointments; the key is the client's id */
    const val CLIENT = "massage.client"
    /** The bookings that used a voucher; the key is its code */
    const val VOUCHER = "massage.voucher"

    /** Swiping up: the list's folder */
    private fun parent(path: String): (Fragment, String) -> NavRoute? = { f, _ -> f.context?.let { ProjectFolders.route(it, path) } }

    /** Fetches afresh in the background when it's been a while (the list shows what's kept meanwhile) */
    internal fun refresh(context: Context) {
        if (app.olauncher.helper.OnPhone.now || !MassageSync.due(context)) return
        thread(name = "massage-refresh") {
            val before = MassageSync.cached(context).fetchedAt
            val offline = MassageSync.offline(context)
            if (MassageSync.fetch(context).fetchedAt != before || MassageSync.offline(context) != offline) DataLists.changed()
        }
    }

    internal fun orOffline(context: Context, rows: List<DataRow>): List<DataRow> {
        if (!Lists.on(context) || !MassageSync.offline(context)) return rows
        val at = MassageSync.cached(context).fetchedAt.takeIf { it > 0 }
        return listOf(ListRows.offline(context, at) { page ->
            val app = page.requireContext().applicationContext
            thread(name = "massage-retry") {
                MassageSync.fetch(app, force = true)
                DataLists.changed()
            }
        }) + rows.filter { !it.status }
    }

    private fun data(context: Context) = MassageSync.cached(context).also { refresh(context) }

    fun sortedClients(context: Context): List<MassageData.Client> {
        val data = MassageSync.cached(context)
        return MassageData.sortClients(data.clients, data.appointments, MassagePrefs.clientsByLastVisit(context), Instant.now())
    }

    /** Vouchers clients can use first, then the paused, expired and used up; by code within each */
    fun sortedVouchers(context: Context): List<MassageData.Voucher> {
        val data = MassageSync.cached(context)
        val now = Instant.now()
        return data.vouchers.sortedWith(compareBy<MassageData.Voucher> { !MassageData.usable(it, data.appointments, now) }.thenBy { it.code })
    }

    /** A heading per day, then each appointment that day */
    private fun appointmentRows(context: Context, list: List<Appointment>, name: (Appointment) -> String): List<DataRow> =
        list.groupBy { it.day }.flatMap { (day, items) ->
            listOf(DataRow("day:$day", MassageRoutes.day(day), section = true)) + items.map { a ->
                DataRow(a.id, MassageRoutes.time(context, a.start) + "  " + name(a), ProjectArt.STONES,
                    if (a.cancelled) Style.Palette.GREY else ProjectArt.MASSAGE_BLUE,
                    value = if (a.cancelled) context.getString(R.string.massage_cancelled) else MassageRoutes.what(a),
                    open = MassageRoutes.appointment(a.id), actions = appointmentActions(context, a),
                    searchText = a.clientName + " " + MassageData.treatmentName(a.treatment))
            }
        }

    private fun appointments(id: String, title: Int, path: String, bucket: MassageData.Bucket) = id to DataLists.Source(
        title = { c, _ -> c.getString(title) },
        icon = { _, _ -> ProjectArt.STONES },
        iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
        parent = parent(path),
        load = { c, _ -> orOffline(c, appointmentRows(c, MassageData.inBucket(data(c).appointments, bucket, Instant.now())) { it.clientName }) },
    )

    fun sources(): Map<String, DataLists.Source> = mapOf(
        appointments(UPCOMING, R.string.massage_upcoming, "massage/appointments", MassageData.Bucket.UPCOMING),
        appointments(PAST, R.string.folder_past, "massage/appointments", MassageData.Bucket.PAST),
        appointments(CANCELLED, R.string.folder_cancelled, "massage/appointments", MassageData.Bucket.CANCELLED),
        FREE to DataLists.Source(
            deletes = { f, ids -> f.removeTimes(ids) },
            deleteLabel = R.string.massage_remove,
            title = { c, _ -> c.getString(R.string.folder_availability) },
            icon = { _, _ -> ProjectArt.STONES },
            iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
            parent = parent("massage"),
            load = { c, _ ->
                val signedIn = MassageSync.signedIn(c)
                val now = Instant.now()
                orOffline(c, MassageData.freeDays(data(c).slots, now).flatMap { (day, slots) ->
                    listOf(DataRow("day:$day", MassageRoutes.day(day), section = true)) + slots.map { s ->
                        val reload: (Fragment) -> Unit = { f -> (f as? DataListPageFragment)?.reload() }
                        // Start time only (every time is an hour), like the appointment rows, so the notice fits on a 3-inch screen
                        DataRow(s.id, MassageRoutes.time(c, s.start), StatIcons.SUN,
                            if (s.pastNotice(now)) Style.Palette.GREY else ProjectArt.MASSAGE_BLUE,
                            value = c.slotValue(s, now),
                            onTap = { f -> f.massageSlotOptions(s) { reload(f) } },
                            // Held: the same options (a slot has no page of its own)
                            actions = if (!signedIn) emptyList() else listOfNotNull(
                                DataAction(c.getString(R.string.massage_new_booking)) { f -> f.openUri(MassageSync.SITE); false },
                                DataAction(c.getString(R.string.massage_edit_notice)) { f -> f.massageEditNotice(s, false) { reload(f) }; false },
                                s.seriesId?.let { DataAction(c.getString(R.string.massage_edit_notice_series)) { f -> f.massageEditNotice(s, true) { reload(f) }; false } },
                                DataAction(c.getString(R.string.massage_remove)) { f -> f.massageRemoveSlot(s, false) { reload(f) }; false },
                                s.seriesId?.let { DataAction(c.getString(R.string.massage_remove_series)) { f -> f.massageRemoveSlot(s, true) { reload(f) }; false } },
                            ))
                    }
                })
            },
        ),
        CLIENTS to DataLists.Source(
            title = { c, _ -> c.getString(R.string.massage_clients) },
            icon = { _, _ -> ProjectArt.STONES },
            iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
            parent = parent("massage"),
            load = { c, _ ->
                val data = data(c)
                val signedIn = MassageSync.signedIn(c)
                orOffline(c, sortedClients(c).map { client ->
                    val visits = MassageData.visits(data.appointments, client.id, Instant.now()).size
                    DataRow(client.id, client.name, StatIcons.SOCIAL, ProjectArt.MASSAGE_BLUE,
                        value = c.resources.getQuantityString(R.plurals.massage_visits, visits, visits), open = MassageRoutes.client(client.id),
                        actions = clientActions(c, client) + if (!signedIn) emptyList() else listOf(DataAction(c.getString(R.string.massage_delete_client)) { f ->
                            f.massageDeleteClient(client) { (f as? DataListPageFragment)?.reload() }
                            false
                        }),
                        searchText = listOf(client.name, client.phone, MassageData.dialable(client.phone), client.email).joinToString(" "))
                })
            },
        ),
        VOUCHERS to DataLists.Source(
            deletes = { f, codes -> f.deleteVouchers(codes) },
            title = { c, _ -> c.getString(R.string.massage_vouchers) },
            icon = { _, _ -> ProjectArt.STONES },
            iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
            parent = parent("massage"),
            load = { c, _ ->
                val data = data(c)
                val now = Instant.now()
                orOffline(c, sortedVouchers(c).map { v ->
                    DataRow(v.code, v.code, FolderIcons.TICKET, if (MassageData.usable(v, data.appointments, now)) ProjectArt.MASSAGE_BLUE else Style.Palette.GREY,
                        value = c.voucherValue(v, MassageData.voucherUse(data.appointments, v.code).uses),
                        open = MassageRoutes.voucher(v.code), actions = voucherActions(c, v),
                        searchText = v.code + " " + v.note)
                })
            },
        ),
        CLIENT to DataLists.Source(
            title = { c, key -> MassageSync.cached(c).client(key)?.name ?: c.getString(R.string.massage_appointments) },
            icon = { _, _ -> ProjectArt.STONES },
            iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
            parent = { _, key -> MassageRoutes.client(key) },
            load = { c, key -> appointmentRows(c, MassageData.ofClient(MassageSync.cached(c).appointments, key)) { MassageData.treatmentName(it.treatment) } },
        ),
        VOUCHER to DataLists.Source(
            title = { _, key -> key },
            icon = { _, _ -> FolderIcons.TICKET },
            iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
            parent = { _, key -> MassageRoutes.voucher(key) },
            load = { c, key ->
                val used = MassageSync.cached(c).appointments.filter { it.discountCode.equals(key, ignoreCase = true) }.sortedByDescending { it.start }
                appointmentRows(c, used) { it.clientName }
            },
        ),
    ) + MassageRowPages.sources()
}

/** Settings › Projects › Massage: the account signed in with, Sign in / Sign out */
internal fun massageSettingsRows(page: SettingsFragment): SettingsBaseFragment.Rows {
    val context = page.requireContext()
    val signedIn = MassageSync.signedIn(context)
    return SettingsBaseFragment.Rows(
        SettingLabel(context.getString(R.string.massage_account)),
        if (signedIn) page.row("massage.account", MassageSync.email(context).orEmpty(), R.string.info_massage_account,
            value = context.getString(R.string.massage_sign_out), control = Control.Opens) {
            Sheet(context).setMascot(Mascot.WARNING).setTitle(R.string.massage_sign_out)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.massage_sign_out) { _, _ ->
                    val app = context.applicationContext
                    thread(name = "massage-sign-out") {
                        MassageSync.signOut(app)
                        page.view?.post { if (page.isAdded) page.render() }
                    }
                }.show()
        }
        else page.row("massage.account", context.getString(R.string.massage_sign_in), R.string.info_massage_account, control = Control.Opens) {
            page.massageSignIn { page.render() }
        },
    )
}
