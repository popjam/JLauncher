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
import app.olauncher.R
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

// James Massage: the project page ([MassagePageFragment]), a page per appointment and per client, and their lists

/** Routes to the Massage pages */
internal object MassageRoutes {
    fun appointment(id: String) = NavRoute(R.id.massageAppointmentFragment, MassageAppointmentPageFragment.args(id), "appointment")
    fun client(id: String) = NavRoute(R.id.massageClientFragment, MassageClientPageFragment.args(id), "client")
    fun project(from: Fragment) = ProjectFolders.route(from.requireContext(), ProjectRegistry.MASSAGE)

    /** "Tue 9 Dec" (with the year when it's not this one) */
    fun day(date: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern(if (date.year == LocalDate.now().year) "EEE d MMM" else "EEE d MMM yyyy", Locale.getDefault()))

    fun time(context: Context, at: Instant): String = app.olauncher.helper.Formats.time(context, at.atZone(MassageData.ZONE).toLocalTime())

    /** "Remedial · $120" */
    fun what(a: Appointment) = MassageData.treatmentName(a.treatment) + " · " + MassageData.money(a.price)
}

/** Opens [uri] (a site, a number to call, an email) in the app for it */
private fun Fragment.openUri(uri: String, action: String = Intent.ACTION_VIEW) {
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
private fun Fragment.massageAction(action: (Context) -> MassageSync.Done, after: () -> Unit) =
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

/** Opens an hour of free time: a date, a start time, then once or weekly for a few weeks */
private fun Fragment.massageAddSlots(after: () -> Unit) {
    val context = requireContext()
    val today = LocalDate.now(MassageData.ZONE)
    Sheet.pickDate(context, getString(R.string.massage_slot_date), today, min = today, max = today.plusYears(1)) { date ->
        Sheet.pickTime(context, getString(R.string.massage_slot_time), 9 * 60) { minutes ->
            val weeks = listOf(1, 4, 8, 12)
            val labels = weeks.map { if (it == 1) getString(R.string.massage_repeat_once) else resources.getQuantityString(R.plurals.massage_repeat_weeks, it, it) }
            Sheet(context).setMascot(Mascot.SETTINGS)
                .setTitle(MassageRoutes.day(date) + ", " + app.olauncher.helper.Formats.time(context, LocalTime.of(minutes / 60, minutes % 60)))
                .setItems(labels.toTypedArray()) { _, i ->
                    massageAction({ MassageSync.addSlots(it, date, LocalTime.of(minutes / 60, minutes % 60), weeks[i]) }, after)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }
}

/** A free time's options: book it on the site, or (signed in) remove it, or it and the later weeks of its run */
private fun Fragment.massageSlotOptions(slot: MassageData.Slot, after: () -> Unit) {
    val context = requireContext()
    if (!MassageSync.signedIn(context)) return openUri(MassageSync.SITE)
    val options = listOfNotNull(
        getString(R.string.massage_new_booking) to { openUri(MassageSync.SITE) },
        getString(R.string.massage_remove) to { massageAction({ MassageSync.removeSlots(it, slot.id, false) }, after) },
        slot.seriesId?.let { getString(R.string.massage_remove_series) to { massageAction({ MassageSync.removeSlots(it, slot.id, true) }, after) } },
    )
    Sheet(context).setMascot(Mascot.QUESTION)
        .setTitle(MassageRoutes.day(slot.day) + ", " + MassageRoutes.time(context, slot.start))
        .setItems(options.map { it.first }.toTypedArray()) { _, i -> options[i].second() }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** A voucher: what it takes off, its limits, how often it's been used, and Turn on / Turn off */
private fun Fragment.massageVoucher(v: MassageData.Voucher, after: () -> Unit) {
    val context = requireContext()
    val data = MassageSync.cached(context)
    val use = MassageData.voucherUse(data.appointments, v.code)
    val lines = listOfNotNull(
        getString(R.string.massage_percent_off, v.percentOff),
        v.treatment?.let { getString(R.string.massage_only) + ": " + MassageData.treatmentName(it) },
        getString(R.string.massage_uses) + ": " + use.uses + (v.maxUses?.let { " / $it" } ?: ""),
        v.maxUsesPerClient?.let { getString(R.string.massage_limit_per_person) + ": " + it },
        getString(R.string.massage_saved) + ": " + MassageData.money(use.saved),
        v.expires?.let { getString(if (v.expired(Instant.now())) R.string.massage_voucher_expired else R.string.massage_expires) + ": " +
            MassageRoutes.day(it.atZone(MassageData.ZONE).toLocalDate()) },
        v.note.takeIf { it.isNotBlank() }?.let { getString(R.string.massage_note) + ": " + it },
    )
    Sheet(context).setMascot(Mascot.QUESTION).setTitle(v.code + if (v.active) "" else " · " + getString(R.string.massage_voucher_off))
        .setMessage(lines.joinToString("\n"))
        .setNegativeButton(R.string.massage_close, null)
        .setPositiveButton(if (v.active) R.string.massage_turn_off else R.string.massage_turn_on) { _, _ ->
            massageAction({ MassageSync.setVoucherActive(it, v, !v.active) }, after)
        }
        .show()
}

/** "10% · used 3 times", or Off / Expired */
private fun Context.voucherValue(v: MassageData.Voucher, uses: Int): String = when {
    !v.active -> getString(R.string.massage_voucher_off)
    v.expired(Instant.now()) -> getString(R.string.massage_voucher_expired)
    else -> "${v.percentOff}% · " + resources.getQuantityString(R.plurals.massage_times_used, uses, uses)
}

/** Finds a client as you type (name, phone or email); a match opens their page */
private fun Fragment.massageSearch() {
    val context = requireContext()
    val clients = MassageSync.cached(context).clients
    val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val input = EditText(context).apply {
        hint = getString(R.string.massage_search_hint)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME
    }
    val results = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    column.addView(input)
    column.addView(results, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8.dpToPx() })
    val sheet = Sheet(context).setMascot(Mascot.QUESTION).setTitle(R.string.massage_search).setView(column).showKeyboard()
        .setNegativeButton(R.string.cancel, null)
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    fun show(query: String) {
        results.removeAllViews()
        if (query.isBlank()) return
        val found = MassageData.search(clients, query)
        if (found.isEmpty()) {
            results.addView(android.widget.TextView(context).apply {
                text = getString(R.string.massage_no_match)
                textSize = Style.TEXT_SMALL
                setTextColor(ink)
                alpha = 0.6f
                updatePadding(top = 8.dpToPx(), bottom = 8.dpToPx())
            })
            return
        }
        found.take(6).forEach { c ->
            results.addView(android.widget.TextView(context).apply {
                text = c.name
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                updatePadding(top = 7.dpToPx(), bottom = 7.dpToPx())
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener {
                    sheet.dismiss()
                    Nav.open(this@massageSearch, MassageRoutes.client(c.id))
                }
            })
        }
    }
    input.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: android.text.Editable?) = show(s?.toString().orEmpty())
    })
    sheet.show()
}

/** Edits notes ([client]'s private notes, or an appointment's session notes) and saves them to the site; [saved] redraws */
private fun CardPageFragment.editNotes(id: String, title: String, text: String, client: Boolean, saved: () -> Unit) {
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

/**
 * Massage: the site, the appointments coming up (each opening its page), the free times with New
 * booking, the clients and the takings, from the site's database ([MassageSync]); signed out, a Sign in
 * card instead of the private ones. Then the project's vibecoding.
 */
class MassagePageFragment : ProjectCardPageFragment() { override val projectId = ProjectRegistry.MASSAGE

    override val arrangeName = "page.project.massage"

    override fun ownCards() {
        val context = requireContext()
        linkCard(getString(R.string.massage_site), external = true) { openUri(MassageSync.SITE) }
        val data = MassageSync.cached(context)
        if (MassageSync.signedIn(context)) {
            upcomingCard(data)
        } else {
            val card = Card(getString(R.string.massage_appointments))
            if (MassageSync.expired(context)) card.showNote(getString(R.string.massage_expired))
            else card.scene.visibility = View.GONE
            card.buttons(card.button(getString(R.string.massage_sign_in)) { massageSignIn { rebuild() } })
        }
        freeCard(data)
        if (MassageSync.signedIn(context)) {
            clientsCard(data)
            vouchersCard(data)
            takingsCard(data)
        }
    }

    private fun upcomingCard(data: MassageSync.Snapshot) {
        val card = Card(getString(R.string.massage_upcoming))
        val upcoming = MassageData.upcoming(data.appointments, Instant.now())
        if (upcoming.isEmpty()) {
            card.showNote(getString(if (data.fetchedAt == 0L) R.string.project_loading else R.string.massage_no_appointments))
        } else {
            val list = MassageViews.list(card)
            card.topList(upcoming.size, batch = 5, more = { DataLists.route(requireContext(), MassageLists.UPCOMING) }) { n ->
                list.removeAllViews()
                upcoming.take(n).forEachIndexed { i, a -> with(MassageViews) { card.appointmentRow(list, a, a.clientName, i == 0) } }
            }
        }
        card.buttons(card.secondaryButton(getString(R.string.project_refresh)) { refresh(true) })
    }

    /** The next days with free times, a row a day */
    private fun freeCard(data: MassageSync.Snapshot) {
        val card = Card(getString(R.string.massage_free))
        val days = MassageData.freeDays(data.slots, Instant.now())
        if (days.isEmpty()) card.showNote(getString(R.string.massage_no_free))
        else {
            val list = MassageViews.list(card)
            card.topList(days.size, batch = 4, more = { DataLists.route(requireContext(), MassageLists.FREE) }) { n ->
                list.removeAllViews()
                days.take(n).forEachIndexed { i, (day, slots) ->
                    with(MassageViews) {
                        card.fact(list, MassageRoutes.day(day), slots.joinToString(" · ") { MassageRoutes.time(requireContext(), it.start) }, named = true) {
                            Nav.open(this@MassagePageFragment, DataLists.route(requireContext(), MassageLists.FREE))
                        }
                    }
                    if (i == 0) (list.getChildAt(0) as? LinearLayout)?.updatePadding(top = 0)
                }
            }
        }
        card.buttons(
            card.button(getString(R.string.massage_new_booking)) { openUri(MassageSync.SITE) },
            card.secondaryButton(getString(R.string.massage_add_slots)) {
                if (MassageSync.signedIn(requireContext())) massageAddSlots { rebuild() }
                else massageSignIn { rebuild(); massageAddSlots { rebuild() } }
            },
        )
    }

    /** The clients seen most lately; Show more lists them all */
    private fun clientsCard(data: MassageSync.Snapshot) {
        val card = Card(getString(R.string.massage_clients))
        if (data.clients.isEmpty()) return card.showNote(getString(if (data.fetchedAt == 0L) R.string.project_loading else R.string.massage_no_clients))
        val last = data.appointments.filter { !it.cancelled }.groupBy { it.clientId }.mapValues { (_, l) -> l.maxOf { it.start } }
        val clients = data.clients.sortedByDescending { last[it.id] ?: it.created ?: Instant.EPOCH }
        val list = MassageViews.list(card)
        card.topList(clients.size, batch = 5, more = { DataLists.route(requireContext(), MassageLists.CLIENTS) }) { n ->
            list.removeAllViews()
            clients.take(n).forEach { c ->
                val visits = MassageData.visits(data.appointments, c.id, Instant.now()).size
                with(MassageViews) {
                    card.fact(list, c.name, resources.getQuantityString(R.plurals.massage_visits, visits, visits), named = true) {
                        Nav.open(this@MassagePageFragment, MassageRoutes.client(c.id))
                    }
                }
            }
        }
        card.buttons(card.secondaryButton(getString(R.string.massage_search)) { massageSearch() })
    }

    /** The vouchers in use first, then the ones turned off or run out; tapped, its details and Turn on / off */
    private fun vouchersCard(data: MassageSync.Snapshot) {
        if (data.vouchers.isEmpty()) return
        val card = Card(getString(R.string.massage_vouchers))
        val now = Instant.now()
        val vouchers = data.vouchers.sortedBy { !it.active || it.expired(now) }
        val list = MassageViews.list(card)
        card.topList(vouchers.size, batch = 4, more = { DataLists.route(requireContext(), MassageLists.VOUCHERS) }) { n ->
            list.removeAllViews()
            vouchers.take(n).forEach { v ->
                with(MassageViews) {
                    card.fact(list, v.code, requireContext().voucherValue(v, MassageData.voucherUse(data.appointments, v.code).uses), named = true) {
                        massageVoucher(v) { rebuild() }
                    }
                }
            }
        }
    }

    /** What was booked a day over a week, month or year, with the bookings, new clients and the average */
    private fun takingsCard(data: MassageSync.Snapshot) {
        val booked = data.appointments.filter { !it.cancelled }
        if (booked.isEmpty()) return
        val all = data.appointments
        val byDay = MassageData.takingsByDay(booked)
        val card = Card(getString(R.string.massage_takings))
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

    /** Fetches again (only while on screen, not too often unless [force]d) and redraws if anything changed */
    private fun refresh(force: Boolean) {
        val view = view ?: return
        val app = requireContext().applicationContext
        if (!force && !MassageSync.due(app)) return
        val before = MassageSync.cached(app)
        thread(name = "massage") {
            val after = MassageSync.fetch(app, force)
            view.post { if (isAdded && this.view != null && (force || after !== before)) rebuild() }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh(false)
    }
}

/** The arguments and siblings shared by the appointment and client pages */
abstract class MassageItemPage : DetailPageFragment() {
    internal val key get() = requireArguments().getString(ITEM).orEmpty()
    internal val data get() = MassageSync.cached(requireContext())
    override val icon get() = ProjectArt.STONES
    override val headerColor: Int get() = ProjectArt.MASSAGE_BLUE
    override val headerBanner get() = ProjectArt.massage(ProjectArt.MASSAGE_BLUE)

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
    override val parentRoute get() = appointment?.clientId?.takeIf { data.client(it) != null }?.let { MassageRoutes.client(it) } ?: MassageRoutes.project(this)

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
            a.discountCode?.let { card.fact(list, getString(R.string.massage_voucher), getString(R.string.massage_voucher_value, it, a.discountPercent)) }
            if (a.cancelled) card.fact(list, getString(R.string.massage_status), getString(R.string.massage_cancelled))
            card.fact(list, getString(R.string.massage_reference), a.reference)
            a.created?.let { card.fact(list, getString(R.string.massage_booked), MassageRoutes.day(it.atZone(MassageData.ZONE).toLocalDate())) }
            if (!a.cancelled && a.end > Instant.now() && MassageSync.signedIn(context)) {
                card.buttons(card.secondaryButton(getString(R.string.massage_cancel)) {
                    Sheet(context).setMascot(Mascot.WARNING).setTitle(R.string.massage_cancel_title)
                        .setItems(arrayOf(getString(R.string.massage_cancel_reopen), getString(R.string.massage_cancel_close))) { _, i ->
                            massageOutcome({ MassageSync.cancel(it, a.id, reopen = i == 0) }) { rebuild() }
                        }
                        .setNegativeButton(R.string.massage_back, null)
                        .show()
                })
            }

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

/** One client: their details, private notes, appointments and what they've spent */
class MassageClientPageFragment : MassageItemPage() {

    companion object {
        const val CLIENT = "massageClient"
        fun args(id: String) = bundleOf(CLIENT to id, ITEM to id)
    }

    private val client get() = data.client(key)
    override val title get() = client?.name ?: getString(R.string.massage_client)
    override val arrangeName = "page.massage.client"
    override val parentRoute get() = DataLists.route(requireContext(), MassageLists.CLIENTS)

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
        }
    }
}

/** The appointments side by side in time order, swiped through */
class MassageAppointmentPagerFragment : DetailPagerFragment() {
    override val listId = "massage.appointments"
    override fun newPage() = MassageAppointmentPageFragment()
    override fun args(key: String) = MassageAppointmentPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(MassageAppointmentPageFragment.APPOINTMENT).orEmpty()
    override fun listKeys(context: Context) = MassageSync.cached(context).appointments.map { it.id }
}

/** The clients side by side in the Clients list's order (by name), swiped through */
class MassageClientPagerFragment : DetailPagerFragment() {
    override val listId = "massage.clients"
    override fun newPage() = MassageClientPageFragment()
    override fun args(key: String) = MassageClientPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(MassageClientPageFragment.CLIENT).orEmpty()
    override fun listKeys(context: Context) = MassageSync.cached(context).clients.map { it.id }
}

/** The Massage cards' Show more lists */
internal object MassageLists {
    const val UPCOMING = "massage.upcoming"
    const val FREE = "massage.free"
    const val CLIENTS = "massage.clients"
    const val VOUCHERS = "massage.vouchers"
    /** One client's appointments; the key is the client's id */
    const val CLIENT = "massage.client"

    private fun parent(): (Fragment, String) -> NavRoute? = { f, _ -> MassageRoutes.project(f) }

    /** A heading per day, then each appointment that day */
    private fun appointmentRows(context: Context, list: List<Appointment>, name: (Appointment) -> String): List<DataRow> =
        list.groupBy { it.day }.flatMap { (day, items) ->
            listOf(DataRow("day:$day", MassageRoutes.day(day), section = true)) + items.map { a ->
                DataRow(a.id, MassageRoutes.time(context, a.start) + "  " + name(a), ProjectArt.STONES,
                    if (a.cancelled) Style.Palette.GREY else ProjectArt.MASSAGE_BLUE,
                    value = if (a.cancelled) context.getString(R.string.massage_cancelled) else MassageRoutes.what(a),
                    open = MassageRoutes.appointment(a.id))
            }
        }

    fun sources(): Map<String, DataLists.Source> = mapOf(
        UPCOMING to DataLists.Source(
            title = { c, _ -> c.getString(R.string.massage_upcoming) },
            icon = { _, _ -> ProjectArt.STONES },
            iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
            parent = parent(),
            load = { c, _ -> appointmentRows(c, MassageData.upcoming(MassageSync.cached(c).appointments, Instant.now())) { it.clientName } },
        ),
        FREE to DataLists.Source(
            title = { c, _ -> c.getString(R.string.massage_free) },
            icon = { _, _ -> ProjectArt.STONES },
            iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
            parent = parent(),
            load = { c, _ ->
                MassageData.freeDays(MassageSync.cached(c).slots, Instant.now()).flatMap { (day, slots) ->
                    listOf(DataRow("day:$day", MassageRoutes.day(day), section = true)) + slots.map { s ->
                        DataRow(s.id, MassageRoutes.time(c, s.start) + " – " + MassageRoutes.time(c, s.end), StatIcons.SUN, ProjectArt.MASSAGE_BLUE,
                            onTap = { f -> f.massageSlotOptions(s) { (f as? DataListPageFragment)?.reload() } })
                    }
                }
            },
        ),
        CLIENTS to DataLists.Source(
            title = { c, _ -> c.getString(R.string.massage_clients) },
            icon = { _, _ -> ProjectArt.STONES },
            iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
            parent = parent(),
            load = { c, _ ->
                val data = MassageSync.cached(c)
                data.clients.map { client ->
                    val visits = MassageData.visits(data.appointments, client.id, Instant.now()).size
                    DataRow(client.id, client.name, StatIcons.SOCIAL, ProjectArt.MASSAGE_BLUE,
                        value = c.resources.getQuantityString(R.plurals.massage_visits, visits, visits), open = MassageRoutes.client(client.id))
                }
            },
        ),
        VOUCHERS to DataLists.Source(
            title = { c, _ -> c.getString(R.string.massage_vouchers) },
            icon = { _, _ -> ProjectArt.STONES },
            iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
            parent = parent(),
            load = { c, _ ->
                val data = MassageSync.cached(c)
                val now = Instant.now()
                data.vouchers.sortedBy { !it.active || it.expired(now) }.map { v ->
                    DataRow(v.code, v.code, StatIcons.DIAMOND, if (v.active && !v.expired(now)) ProjectArt.MASSAGE_BLUE else Style.Palette.GREY,
                        value = c.voucherValue(v, MassageData.voucherUse(data.appointments, v.code).uses),
                        onTap = { f -> f.massageVoucher(v) { (f as? DataListPageFragment)?.reload() } })
                }
            },
        ),
        CLIENT to DataLists.Source(
            title = { c, key -> MassageSync.cached(c).client(key)?.name ?: c.getString(R.string.massage_appointments) },
            icon = { _, _ -> ProjectArt.STONES },
            iconColor = { _, _ -> ProjectArt.MASSAGE_BLUE },
            parent = { _, key -> MassageRoutes.client(key) },
            load = { c, key -> appointmentRows(c, MassageData.ofClient(MassageSync.cached(c).appointments, key)) { MassageData.treatmentName(it.treatment) } },
        ),
    )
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
