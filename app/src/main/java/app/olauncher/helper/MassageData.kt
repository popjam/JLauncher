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
    ) {
        val day: LocalDate get() = start.atZone(ZONE).toLocalDate()
        val minutes: Long get() = java.time.Duration.between(start, end).toMinutes()
    }

    /** An open time; [seriesId] when it was added as one of a weekly run (known only signed in) */
    class Slot(val id: String, val start: Instant, val end: Instant, val seriesId: String? = null) {
        val day: LocalDate get() = start.atZone(ZONE).toLocalDate()
    }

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
            Slot(id, start, time(o.text("ends_at")) ?: start.plusSeconds(3600), runs[id])
        }.sortedBy { it.start }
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

    /** "$120", "$97.50" */
    fun money(amount: Double): String =
        if (amount == Math.floor(amount)) "$" + amount.toLong() else String.format(Locale.ROOT, "$%.2f", amount)

    /** "+61400111222" or "0400 111 222" as a number to dial */
    fun dialable(phone: String): String = phone.filter { it.isDigit() || it == '+' }
}
