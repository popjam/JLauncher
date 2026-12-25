package app.olauncher.helper

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * James Massage's bookings as the site's database keeps them (jamesmassage.com.au, a Supabase project):
 * appointments, clients and the open times, read from the JSON the REST API answers with, and the
 * figures the Massage project page shows. Pure: no Android, so it's unit tested. Fetched by [MassageSync].
 */
object MassageData {

    /** The business's time zone: every time is shown in it */
    val ZONE: ZoneId = ZoneId.of("Australia/Melbourne")

    class Client(
        val id: String,
        val name: String,
        val email: String,
        val phone: String,
        /** Private notes about the client */
        val notes: String,
        val created: Instant?,
    )

    class Appointment(
        val id: String,
        val reference: String,
        val clientId: String,
        val clientName: String,
        /** `relaxation` or `remedial` */
        val treatment: String,
        /** What the client pays (after any voucher) */
        val price: Double,
        /** The price before any voucher */
        val originalPrice: Double,
        val discountCode: String?,
        val discountPercent: Int,
        /** What the client wrote when booking */
        val intake: String,
        /** Remedial: the areas to work on */
        val focus: String,
        /** Private notes on this session */
        val sessionNotes: String,
        val cancelled: Boolean,
        val start: Instant,
        val end: Instant,
        val created: Instant?,
        /** The booked time's id */
        val slotId: String = "",
        /** The booked time's minimum notice in days (0: none) */
        val noticeDays: Int = 0,
    ) {
        val day: LocalDate get() = start.atZone(ZONE).toLocalDate()
        /** Whether its time, reopened, would stay closed to clients because of its notice */
        fun pastNotice(now: Instant) = start > now && MassageData.pastNotice(start, noticeDays, now)
        val minutes: Long get() = java.time.Duration.between(start, end).toMinutes()
    }

    /**
     * An open time; [seriesId] when it was added as one of a weekly run and [noticeDays] its minimum
     * notice (both known only signed in)
     */
    class Slot(val id: String, val start: Instant, val end: Instant, val seriesId: String? = null, val noticeDays: Int = 0) {
        val day: LocalDate get() = start.atZone(ZONE).toLocalDate()
        /** Booking closes [noticeDays] × 24 hours before the start, as on the site */
        val cutoff: Instant get() = start.minusSeconds(noticeDays * 86_400L)
        /** Closed to clients by its notice period (the site's "Closed") */
        fun pastNotice(now: Instant) = MassageData.pastNotice(start, noticeDays, now)
    }

    /** The most days of notice a time can ask for, as on the site */
    const val MAX_NOTICE_DAYS = 14

    fun pastNotice(start: Instant, noticeDays: Int, now: Instant) = noticeDays > 0 && now >= start.minusSeconds(noticeDays * 86_400L)

    private fun time(text: String?): Instant? =
        text?.takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { OffsetDateTime.parse(it.replace(' ', 'T')).toInstant() }.getOrNull() }

    private fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name).trim()

    private fun array(json: String?): JSONArray? = json?.let { runCatching { JSONArray(it) }.getOrNull() }

    /** The appointments in [json] (with their slot and client embedded), earliest first; ones without a time are left out */
    fun appointments(json: String?): List<Appointment> {
        val rows = array(json) ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val o = rows.optJSONObject(i) ?: return@mapNotNull null
            val slot = o.optJSONObject("slots")
            val start = time(slot?.text("starts_at")) ?: time(o.text("starts_at")) ?: return@mapNotNull null
            val end = time(slot?.text("ends_at")) ?: time(o.text("ends_at")) ?: start.plusSeconds(3600)
            Appointment(
                id = o.text("id"),
                reference = o.text("reference"),
                clientId = o.text("client_id"),
                clientName = o.optJSONObject("clients")?.text("name").orEmpty(),
                treatment = o.text("treatment"),
                price = o.optDouble("price", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                originalPrice = o.optDouble("original_price", Double.NaN).takeIf { !it.isNaN() } ?: o.optDouble("price", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                discountCode = o.text("discount_code").takeIf { it.isNotEmpty() },
                discountPercent = o.optInt("discount_percent", 0),
                intake = o.text("intake_notes"),
                focus = o.text("body_parts"),
                sessionNotes = o.text("session_notes"),
                cancelled = o.text("status") == "cancelled",
                start = start,
                end = end,
                created = time(o.text("created_at")),
                slotId = o.text("slot_id"),
                noticeDays = slot?.optInt("notice_days", 0) ?: 0,
            )
        }.sortedWith(compareBy<Appointment> { it.start }.thenBy { it.id })
    }

    /** The clients in [json], by name */
    fun clients(json: String?): List<Client> {
        val rows = array(json) ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val o = rows.optJSONObject(i) ?: return@mapNotNull null
            Client(o.text("id"), o.text("name"), o.text("email"), o.text("phone"), o.text("private_notes"), time(o.text("created_at")))
        }.sortedWith(compareBy<Client> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id })
    }

    /** The open times in [json], earliest first, with their weekly run from [series] (rows of id and series_id) */
    fun slots(json: String?, series: String? = null): List<Slot> {
        val runs = array(series)?.let { rows ->
            (0 until rows.length()).mapNotNull { i -> rows.optJSONObject(i)?.let { it.text("id") to it.text("series_id") } }
                .filter { it.second.isNotEmpty() }.toMap()
        }.orEmpty()
        val rows = array(json) ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val o = rows.optJSONObject(i) ?: return@mapNotNull null
            val start = time(o.text("starts_at")) ?: return@mapNotNull null
            val id = o.text("id")
            Slot(id, start, time(o.text("ends_at")) ?: start.plusSeconds(3600),
                o.text("series_id").takeIf { it.isNotEmpty() } ?: runs[id], o.optInt("notice_days", 0))
        }.sortedBy { it.start }
    }

    /**
     * The owner's open times: every active time to come from the slots table ([json], with series and
     * notice) that isn't booked, so times closed by their notice still show (the public list hides them)
     */
    fun ownerSlots(json: String?, appointments: List<Appointment>): List<Slot> {
        val booked = appointments.filter { !it.cancelled }.map { it.slotId }.toSet()
        return slots(json).filter { it.id !in booked }
    }

    /** A discount code clients can enter when booking */
    class Voucher(
        val code: String,
        val percentOff: Int,
        val active: Boolean,
        val expires: Instant?,
        /** Uses allowed in all (null: no limit) */
        val maxUses: Int?,
        /** Uses allowed per person (null: no limit) */
        val maxUsesPerClient: Int?,
        /** `relaxation` or `remedial` only (null: either) */
        val treatment: String?,
        val note: String,
    ) {
        fun expired(now: Instant) = expires != null && expires <= now
    }

    /** The vouchers in [json], by code */
    fun vouchers(json: String?): List<Voucher> {
        val rows = array(json) ?: return emptyList()
        fun JSONObject.count(name: String): Int? = if (isNull(name) || !has(name)) null else optInt(name)
        return (0 until rows.length()).mapNotNull { i ->
            val o = rows.optJSONObject(i) ?: return@mapNotNull null
            val code = o.text("code").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Voucher(code, o.optInt("percent_off"), o.optBoolean("active", true), time(o.text("expires_at")),
                o.count("max_uses"), o.count("max_uses_per_client"), o.text("treatment").takeIf { it.isNotEmpty() }, o.text("note"))
        }.sortedBy { it.code }
    }

    /** How often a voucher was used (booked, not cancelled) and what it took off */
    class VoucherUse(val uses: Int, val saved: Double)

    fun voucherUse(all: List<Appointment>, code: String): VoucherUse {
        val used = all.filter { !it.cancelled && it.discountCode.equals(code, ignoreCase = true) }
        return VoucherUse(used.size, used.sumOf { (it.originalPrice - it.price).coerceAtLeast(0.0) })
    }

    /** The clients whose name, phone or email has [query] in it (a phone matched by its digits) */
    fun search(clients: List<Client>, query: String): List<Client> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return clients
        // A number: its digits, with 04… also found as +614… (how the site keeps numbers)
        val digits = q.filter { it.isDigit() }.takeIf { it.length >= 3 && q.all { ch -> ch.isDigit() || ch == ' ' || ch == '+' } }
        val numbers = listOfNotNull(digits, digits?.takeIf { it.startsWith("0") }?.let { "61" + it.drop(1) })
        return clients.filter { c ->
            c.name.lowercase(Locale.ROOT).contains(q) || c.email.lowercase(Locale.ROOT).contains(q) ||
                numbers.any { dialable(c.phone).contains(it) }
        }
    }

    /** Booked appointments not over yet, soonest first */
    fun upcoming(all: List<Appointment>, now: Instant): List<Appointment> =
        all.filter { !it.cancelled && it.end > now }.sortedBy { it.start }

    /** Open times still to come, by day */
    fun freeDays(slots: List<Slot>, now: Instant): List<Pair<LocalDate, List<Slot>>> =
        slots.filter { it.start > now }.sortedBy { it.start }.groupBy { it.day }.toList()

    /** [clientId]'s appointments, latest first */
    fun ofClient(all: List<Appointment>, clientId: String): List<Appointment> =
        all.filter { it.clientId == clientId }.sortedByDescending { it.start }

    /** [clientId]'s visits so far: booked appointments that have started by [now] */
    fun visits(all: List<Appointment>, clientId: String, now: Instant): List<Appointment> =
        all.filter { it.clientId == clientId && !it.cancelled && it.start <= now }

    /** Bookings in a period: how many, what they paid, how many were a client's first and how many were cancelled */
    class Totals(val bookings: Int, val takings: Double, val newClients: Int, val cancelled: Int)

    /** The booked (not cancelled) appointments on days from [from] up to (not including) [until] */
    fun totals(all: List<Appointment>, from: LocalDate, until: LocalDate): Totals {
        val booked = all.filter { !it.cancelled }
        val inPeriod = booked.filter { it.day >= from && it.day < until }
        val firsts = booked.groupBy { it.clientId }.values.mapNotNull { list -> list.minByOrNull { it.start } }
        val cancelled = all.count { it.cancelled && it.day >= from && it.day < until }
        return Totals(inPeriod.size, inPeriod.sumOf { it.price }, firsts.count { it.day >= from && it.day < until }, cancelled)
    }

    /** What booked appointments paid, by day */
    fun takingsByDay(all: List<Appointment>): Map<LocalDate, Double> =
        all.filter { !it.cancelled }.groupBy { it.day }.mapValues { (_, list) -> list.sumOf { it.price } }

    /** "Relaxation", "Remedial" */
    fun treatmentName(treatment: String): String = treatment.replaceFirstChar { it.titlecase(Locale.ROOT) }

    fun money(amount: Double): String = Formats.price(Math.round(amount * 100))

    /** "+61400111222" or "0400 111 222" as a number to dial */
    fun dialable(phone: String): String = phone.filter { it.isDigit() || it == '+' }

    // --- Past and cancelled appointments ---

    /** Booked appointments that have ended, latest first */
    fun past(all: List<Appointment>, now: Instant): List<Appointment> =
        all.filter { !it.cancelled && it.end <= now }.sortedWith(compareByDescending<Appointment> { it.start }.thenBy { it.id })

    /** Cancelled appointments, latest first */
    fun cancelled(all: List<Appointment>): List<Appointment> =
        all.filter { it.cancelled }.sortedWith(compareByDescending<Appointment> { it.start }.thenBy { it.id })

    /** Which of Appointments' lists [a] is in */
    enum class Bucket(val key: String) { UPCOMING("upcoming"), PAST("past"), CANCELLED("cancelled") }

    fun bucket(a: Appointment, now: Instant): Bucket = when {
        a.cancelled -> Bucket.CANCELLED
        a.end <= now -> Bucket.PAST
        else -> Bucket.UPCOMING
    }

    /** [bucket]'s appointments in the order its list shows them */
    fun inBucket(all: List<Appointment>, bucket: Bucket, now: Instant): List<Appointment> = when (bucket) {
        Bucket.UPCOMING -> upcoming(all, now)
        Bucket.PAST -> past(all, now)
        Bucket.CANCELLED -> cancelled(all)
    }

    /** Clients by name, or ([byLastVisit]) the most recently seen first, never-seen last by name */
    fun sortClients(clients: List<Client>, all: List<Appointment>, byLastVisit: Boolean, now: Instant): List<Client> {
        val byName = clients.sortedWith(compareBy<Client> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id })
        if (!byLastVisit) return byName
        val last = all.filter { !it.cancelled && it.start <= now }.groupBy { it.clientId }.mapValues { (_, l) -> l.maxOf { it.start } }
        return byName.sortedWith(compareByDescending<Client> { last[it.id] ?: Instant.MIN })
    }

    /** Vouchers clients can use now: on, not expired and not used up */
    fun usable(v: Voucher, all: List<Appointment>, now: Instant): Boolean =
        v.active && !v.expired(now) && (v.maxUses == null || voucherUse(all, v.code).uses < v.maxUses)

    /** "Active", "Paused", "Expired" or "Used up", as the site's admin shows it */
    fun voucherStatus(v: Voucher, all: List<Appointment>, now: Instant): String = when {
        !v.active -> "Paused"
        v.expired(now) -> "Expired"
        v.maxUses != null && voucherUse(all, v.code).uses >= v.maxUses -> "Used up"
        else -> "Active"
    }

    // --- Voucher form (the same rules and messages as the site's admin, src/data.ts saveVoucher) ---

    /** The voucher form as typed: empty counts mean no limit, an empty expiry means none */
    class VoucherForm(
        val code: String,
        val percent: String,
        val active: Boolean = true,
        /** The last day it can be used (Melbourne); it runs out at the end of that day */
        val expires: LocalDate? = null,
        val maxUses: String = "",
        val perPerson: String = "",
        /** `relaxation`, `remedial` or null for either */
        val treatment: String? = null,
        val note: String = "",
    )

    /** A voucher's code as saved: trimmed, upper case */
    fun normalCode(code: String) = code.trim().uppercase(Locale.ROOT)

    /** The voucher [form] describes, or the message saying what to fix */
    fun checkVoucher(form: VoucherForm): Pair<Voucher?, String?> {
        val code = normalCode(form.code)
        if (code.isEmpty() || code.length > 40 || code.any { it.isWhitespace() })
            return null to "Enter a voucher code up to 40 characters without spaces."
        val percent = form.percent.trim().toIntOrNull()
        if (percent == null || percent !in 1..100) return null to "Discount percentage must be between 1 and 100."
        val maxUses = form.maxUses.trim().takeIf { it.isNotEmpty() }?.let { it.toIntOrNull() ?: 0 }
        if (maxUses != null && maxUses < 1) return null to "Total uses must be at least 1."
        val perPerson = form.perPerson.trim().takeIf { it.isNotEmpty() }?.let { it.toIntOrNull() ?: 0 }
        if (perPerson != null && perPerson < 1) return null to "Uses per person must be at least 1."
        if (form.treatment != null && form.treatment !in listOf("relaxation", "remedial")) return null to "Invalid massage type."
        val note = form.note.trim()
        if (note.length > 500) return null to "Note must be 500 characters or fewer."
        return Voucher(code, percent, form.active, form.expires?.let { endOfDay(it) }, maxUses, perPerson, form.treatment, note) to null
    }

    /** The form showing [v], to edit it */
    fun voucherForm(v: Voucher) = VoucherForm(v.code, v.percentOff.toString(), v.active, expiryDay(v.expires),
        v.maxUses?.toString().orEmpty(), v.maxUsesPerClient?.toString().orEmpty(), v.treatment, v.note)

    /** When a voucher lasting through [day] runs out: the start of the next day in Melbourne */
    fun endOfDay(day: LocalDate): Instant = day.plusDays(1).atStartOfDay(ZONE).toInstant()

    /** The last day a voucher running out at [expires] can be used */
    fun expiryDay(expires: Instant?): LocalDate? = expires?.minusSeconds(1)?.atZone(ZONE)?.toLocalDate()

    private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /** A new voucher code like the site's Generate button makes: "JM-" and 6 letters or digits, no look-alikes */
    fun generateCode(random: java.util.Random = java.security.SecureRandom()): String {
        val bytes = ByteArray(6).also { random.nextBytes(it) }
        return "JM-" + bytes.joinToString("") { CODE_CHARS[(it.toInt() and 0xff) % CODE_CHARS.length].toString() }
    }

    // --- Google Calendar link (the site's src/domain.ts googleCalendar, with the client's name) ---

    private val STAMP = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT)

    private fun calendarEnc(text: String) = java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        .replace("%21", "!").replace("%27", "'").replace("%28", "(").replace("%29", ")").replace("%7E", "~")

    /** The calendar.google.com link that adds [a] to a calendar, the same as the site's admin builds */
    fun calendarUrl(a: Appointment): String {
        val treatment = treatmentName(a.treatment)
        val name = a.clientName.trim()
        val text = if (name.isNotEmpty()) "$name - $treatment massage" else "James Massage - $treatment"
        val priceLine = if (a.price == 0.0) "Nothing to pay." else "Pay ${money(a.price)} AUD in person."
        val details = if (name.isNotEmpty()) "Client: $name. 60-minute $treatment massage. $priceLine Reference: ${a.reference}."
            else "60-minute appointment. $priceLine Booking reference: ${a.reference}."
        val dates = STAMP.format(a.start.atZone(ZONE)) + "/" + STAMP.format(a.end.atZone(ZONE))
        return "https://calendar.google.com/calendar/render?action=TEMPLATE" +
            "&text=${calendarEnc(text)}&dates=$dates&ctz=${ZONE.id}" +
            "&location=${calendarEnc("To be provided")}&details=${calendarEnc(details)}"
    }

    // --- Owner calls: what's sent (path and JSON body), built here so it's tested ---

    class Call(val path: String, val body: JSONObject)

    fun saveVoucherCall(v: Voucher, isNew: Boolean) = Call("/rest/v1/rpc/save_voucher", JSONObject()
        .put("p_code", v.code).put("p_percent_off", v.percentOff).put("p_active", v.active)
        .put("p_expires_at", v.expires?.toString() ?: JSONObject.NULL)
        .put("p_max_uses", v.maxUses ?: JSONObject.NULL).put("p_max_uses_per_client", v.maxUsesPerClient ?: JSONObject.NULL)
        .put("p_treatment", v.treatment ?: JSONObject.NULL).put("p_note", v.note).put("p_is_new", isNew))

    fun deleteVoucherCall(code: String) = Call("/rest/v1/rpc/delete_voucher", JSONObject().put("p_code", normalCode(code)))

    fun renameClientCall(clientId: String, name: String) =
        Call("/rest/v1/rpc/rename_client", JSONObject().put("p_client_id", clientId).put("p_name", name))

    fun missingFunction(body: String): Boolean = body.contains("PGRST202") || body.contains("42883")

    fun deleteClientCall(clientId: String, reopen: Boolean) =
        Call("/rest/v1/rpc/delete_client", JSONObject().put("p_client_id", clientId).put("p_reopen", reopen))

    /** [ignoreNotice]: the reopened time drops its minimum notice, so clients can book it at short notice */
    fun cancelCall(appointmentId: String, reopen: Boolean, ignoreNotice: Boolean = false) =
        Call("/rest/v1/rpc/cancel_appointment", JSONObject().put("p_id", appointmentId).put("p_reopen", reopen)
            .put("p_ignore_notice", reopen && ignoreNotice))

    fun addSlotsCall(date: LocalDate, hour: Int, minute: Int, weeks: Int, noticeDays: Int): Call {
        require(noticeDays in 0..MAX_NOTICE_DAYS) { "notice 0 to $MAX_NOTICE_DAYS days" }
        return Call("/rest/v1/rpc/add_slots", JSONObject().put("p_date", date.toString())
            .put("p_time", String.format(Locale.ROOT, "%02d:%02d", hour, minute)).put("p_weeks", weeks).put("p_notice_days", noticeDays))
    }

    /** Sets [slotId]'s minimum notice, or ([series]) its and the later weeks' of its run */
    fun setNoticeCall(slotId: String, noticeDays: Int, series: Boolean): Call {
        require(noticeDays in 0..MAX_NOTICE_DAYS) { "notice 0 to $MAX_NOTICE_DAYS days" }
        return Call("/rest/v1/rpc/set_slot_notice", JSONObject().put("p_slot_id", slotId).put("p_notice_days", noticeDays).put("p_series", series))
    }

    /** The site's calendar-cleanup function: removes the Google events of one appointment or of all a client's */
    fun calendarCleanupCall(appointmentId: String? = null, clientId: String? = null): Call {
        require((appointmentId == null) != (clientId == null)) { "one of appointmentId or clientId" }
        return Call("/functions/v1/calendar-cleanup",
            if (appointmentId != null) JSONObject().put("appointmentId", appointmentId) else JSONObject().put("clientId", clientId))
    }

    /** The error message a failed save_voucher reply carries, like the site shows */
    fun voucherError(code: Int, body: String): String {
        val o = runCatching { JSONObject(body) }.getOrNull()
        val sqlCode = o?.optString("code").orEmpty()
        val message = o?.optString("message").orEmpty()
        return when {
            sqlCode == "23505" -> "A voucher with that code already exists."
            sqlCode == "22023" && message.isNotEmpty() -> message
            code == 0 -> "Couldn’t save voucher. Check the connection and retry."
            else -> "Couldn’t save voucher. Please retry."
        }
    }
}
