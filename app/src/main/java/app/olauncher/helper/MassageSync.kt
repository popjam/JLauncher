package app.olauncher.helper

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * James Massage's database (the site's Supabase project) for the Massage project page. The open times
 * are public; appointments and clients need the owner's sign-in, made once on the phone: the password
 * goes to Supabase and is never kept, only the session's refresh token (renewed as it's used).
 *
 * What's fetched is kept in the app's no-backup folder (client details never leave the phone) and
 * fetched again only while the page is on screen, no more than every couple of minutes unless asked.
 * Calls here block: run them off the main thread.
 */
object MassageSync {

    const val SITE = "https://jamesmassage.com.au"
    const val ADMIN = "$SITE/#admin"

    /** The site's browser-safe connection values (public; the database's policies guard the records) */
    private const val API = "https://yowfvgehzqqzosbmwmfq.supabase.co"
    private const val KEY = "sb_publishable_kgUMX7bcO3KfRmygh-Oaig_LCjFt8NJ"

    private const val APPOINTMENTS = "appointments"
    private const val CLIENTS = "clients"
    private const val SLOTS = "slots"
    /** Signed in: every open time from the slots table, with its weekly run and notice */
    private const val OWNER_SLOTS = "owner-slots"
    private const val VOUCHERS = "vouchers"

    /** What's kept only while signed in */
    private val PRIVATE = listOf(APPOINTMENTS, CLIENTS, OWNER_SLOTS, VOUCHERS, "series")

    /** Everything kept, parsed */
    class Snapshot(
        val appointments: List<MassageData.Appointment>,
        val clients: List<MassageData.Client>,
        val slots: List<MassageData.Slot>,
        val vouchers: List<MassageData.Voucher>,
        /** When appointments and clients were last fetched (0: never) */
        val fetchedAt: Long,
    ) {
        fun client(id: String) = clients.firstOrNull { it.id == id }
        fun appointment(id: String) = appointments.firstOrNull { it.id == id }
    }

    enum class SignIn { OK, WRONG, OFFLINE }

    fun offline(context: Context) = prefs(context).getBoolean("offline", false)

    private fun prefs(context: Context) = context.getSharedPreferences("massage", Context.MODE_PRIVATE)

    fun signedIn(context: Context) = prefs(context).getString("refresh", null) != null

    /** The account signed in with */
    fun email(context: Context): String? = prefs(context).getString("email", null)

    /** Whether the last sign-in ran out (the session was ended elsewhere), so the page asks again */
    fun expired(context: Context) = prefs(context).getBoolean("expired", false)

    /** Signs in as the site's owner; keeps the session, not the password */
    fun signIn(context: Context, email: String, password: String): SignIn {
        val body = JSONObject().put("email", email).put("password", password).toString()
        val reply = runCatching { call("POST", "/auth/v1/token?grant_type=password", body, null) }.getOrNull() ?: return SignIn.OFFLINE
        if (reply.code !in 200..299) return if (reply.code in 400..499) SignIn.WRONG else SignIn.OFFLINE
        if (!keepSession(context, reply.body)) return SignIn.OFFLINE
        prefs(context).edit().putString("email", email).putBoolean("expired", false).apply()
        // Fetched afresh with the new account
        prefs(context).edit().putLong("at", 0).apply()
        return SignIn.OK
    }

    /** Signs out and forgets the appointments and clients kept on the phone */
    fun signOut(context: Context) {
        val access = prefs(context).getString("access", null)
        if (access != null) runCatching { call("POST", "/auth/v1/logout", "{}", access) }
        prefs(context).edit().clear().apply()
        PRIVATE.forEach { file(context, it).delete() }
        memo = null
        booked = null
    }

    private fun keepSession(context: Context, body: String): Boolean {
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return false
        val access = o.optString("access_token").takeIf { it.isNotEmpty() } ?: return false
        val refresh = o.optString("refresh_token").takeIf { it.isNotEmpty() } ?: return false
        val expires = System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000
        prefs(context).edit().putString("access", access).putString("refresh", refresh).putLong("expires", expires).apply()
        return true
    }

    /** A usable access token, renewed if it's about to run out; null when signed out or it can't be renewed */
    @Synchronized
    private fun access(context: Context, renew: Boolean = false): String? {
        val prefs = prefs(context)
        val refresh = prefs.getString("refresh", null) ?: return null
        val access = prefs.getString("access", null)
        if (!renew && access != null && prefs.getLong("expires", 0) - System.currentTimeMillis() > 60_000) return access
        val reply = runCatching { call("POST", "/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", refresh).toString(), null) }
            .getOrNull() ?: return null
        if (reply.code in 400..499) {
            // The session's gone (signed out elsewhere, or the token was used up): ask again
            prefs.edit().remove("access").remove("refresh").putBoolean("expired", true).apply()
            return null
        }
        if (reply.code !in 200..299 || !keepSession(context, reply.body)) return null
        return prefs.getString("access", null)
    }

    /** A GET (or other call) needing the owner's sign-in, renewing the session once if it's refused */
    private fun authed(context: Context, method: String, path: String, body: String?): Reply? {
        val token = access(context) ?: return null
        val reply = runCatching { call(method, path, body, token) }.getOrNull() ?: return null
        if (reply.code != 401) return reply
        val again = access(context, renew = true) ?: return null
        return runCatching { call(method, path, body, again) }.getOrNull()
    }

    @Volatile private var memo: Pair<String, Snapshot>? = null

    /** What's kept, parsed (once per fetch) */
    fun cached(context: Context): Snapshot {
        val at = prefs(context).getLong("at", 0)
        val stamp = (listOf(at, prefs(context).getLong("slotsAt", 0)) + (PRIVATE + SLOTS).flatMap { listOf(file(context, it).lastModified(), file(context, it).length()) })
            .joinToString("/")
        memo?.takeIf { it.first == stamp }?.let { return it.second }
        val appointments = appointments(context)
        // Signed in, the owner's list (it keeps times closed by their notice, which the public one leaves out)
        val owner = read(context, OWNER_SLOTS)?.takeIf { signedIn(context) }
        val snapshot = Snapshot(
            appointments,
            MassageData.clients(read(context, CLIENTS)),
            if (owner != null) MassageData.ownerSlots(owner, appointments) else MassageData.slots(read(context, SLOTS)),
            MassageData.vouchers(read(context, VOUCHERS)),
            at,
        )
        memo = stamp to snapshot
        return snapshot
    }

    @Volatile private var booked: Triple<Long, Long, List<MassageData.Appointment>>? = null

    fun appointments(context: Context): List<MassageData.Appointment> {
        val kept = file(context, APPOINTMENTS)
        ReadInputs.file(kept)
        val (changed, size) = kept.lastModified() to kept.length()
        booked?.takeIf { it.first == changed && it.second == size }?.let { return it.third }
        return MassageData.appointments(read(context, APPOINTMENTS)).also { booked = Triple(changed, size, it) }
    }

    /** Whether it's time to fetch again */
    fun due(context: Context): Boolean = WebCache.due(prefs(context).getLong("tried", 0), System.currentTimeMillis())

    /**
     * Fetches the open times and (signed in) the appointments and clients, unless fetched within a
     * couple of minutes and not [force]d; returns what's kept either way. A failure keeps the old.
     */
    fun fetch(context: Context, force: Boolean = false): Snapshot {
        if (!force && !due(context)) return cached(context)
        val prefs = prefs(context)
        val now = System.currentTimeMillis()
        prefs.edit().putLong("tried", now).apply()
        val open = runCatching { call("POST", "/rest/v1/rpc/available_slots", "{}", null) }.getOrNull()?.takeIf { it.code in 200..299 }
        open?.let {
            write(context, SLOTS, it.body)
            prefs.edit().putLong("slotsAt", now).apply()
        }
        var reached = open != null
        if (signedIn(context)) {
            val appointments = all(context, "/rest/v1/appointments?select=" +
                enc("*,slots(starts_at,ends_at,notice_days),clients(name)") + "&order=created_at,id")
            val clients = all(context, "/rest/v1/clients?select=*&order=name,id")
            // The open times as the site's admin sees them: with their weekly run and notice, closed ones too
            val owned = all(context, "/rest/v1/slots?select=id,starts_at,ends_at,series_id,notice_days&active=eq.true&starts_at=gt." +
                enc(java.time.Instant.ofEpochMilli(now).toString()) + "&order=starts_at,id")
            val vouchers = all(context, "/rest/v1/discount_codes?select=*&order=code")
            reached = appointments != null && clients != null
            if (appointments != null && clients != null) {
                write(context, APPOINTMENTS, appointments)
                write(context, CLIENTS, clients)
                owned?.let { write(context, OWNER_SLOTS, it) }
                vouchers?.let { write(context, VOUCHERS, it) }
                prefs.edit().putLong("at", now).apply()
            }
        }
        prefs.edit().putBoolean("offline", !reached && (signedIn(context) || open == null)).apply()
        return cached(context)
    }

    /** Every row of a table, a thousand at a time, as one JSON array; null if any page failed */
    private fun all(context: Context, path: String): String? {
        val rows = org.json.JSONArray()
        var offset = 0
        while (true) {
            val reply = authed(context, "GET", "$path&limit=$PAGE&offset=$offset", null) ?: return null
            if (reply.code !in 200..299) return null
            val page = runCatching { org.json.JSONArray(reply.body) }.getOrNull() ?: return null
            for (i in 0 until page.length()) rows.put(page.get(i))
            if (page.length() < PAGE) return rows.toString()
            offset += PAGE
        }
    }

    /** Saves a client's private notes ([client]) or an appointment's session notes; true if saved */
    fun saveNotes(context: Context, id: String, text: String, client: Boolean): Boolean {
        val table = if (client) CLIENTS else APPOINTMENTS
        val field = if (client) "private_notes" else "session_notes"
        val reply = authed(context, "PATCH", "/rest/v1/$table?id=eq.${enc(id)}", JSONObject().put(field, text).toString()) ?: return false
        if (reply.code !in 200..299) return false
        // The kept copy changed the same way, so the page shows it at once
        synchronized(this) {
            val rows = runCatching { org.json.JSONArray(read(context, table)) }.getOrNull()
            if (rows != null) {
                for (i in 0 until rows.length()) rows.optJSONObject(i)?.takeIf { it.optString("id") == id }?.put(field, text)
                write(context, table, rows.toString())
            }
        }
        return true
    }

    enum class Done { OK, OVERLAP, FAILED }

    /** Calls one of the site's owner functions; then fetches everything again so the pages show the change */
    private fun rpc(context: Context, call: MassageData.Call): Done = done(context, send(context, call))

    private fun send(context: Context, call: MassageData.Call): Reply? = authed(context, "POST", call.path, call.body.toString())

    private fun done(context: Context, reply: Reply?): Done {
        reply ?: return Done.FAILED
        val done = when {
            reply.code in 200..299 -> Done.OK
            // The exclusion constraint: the time overlaps another
            reply.body.contains("23P01") -> Done.OVERLAP
            else -> Done.FAILED
        }
        if (done == Done.OK) fetch(context, force = true)
        return done
    }

    /**
     * Removes the Google Calendar event(s) of an appointment or of all a client's appointments (the site's
     * calendar-cleanup function); false if any may remain. Never stops the cancel or delete it goes with.
     */
    fun cleanupCalendar(context: Context, appointmentId: String? = null, clientId: String? = null): Boolean {
        val reply = send(context, MassageData.calendarCleanupCall(appointmentId, clientId)) ?: return false
        return reply.code in 200..299
    }

    /** What an owner action did: [calendarCleaned] false when a Google Calendar event may be left behind */
    class Outcome(val done: Done, val calendarCleaned: Boolean = true)

    /** Cancels an appointment ([reopen] makes its time free to book again), then removes its calendar event */
    fun cancel(context: Context, id: String, reopen: Boolean, ignoreNotice: Boolean = false): Outcome {
        val reply = send(context, MassageData.cancelCall(id, reopen, ignoreNotice))
        if (reply == null || reply.code !in 200..299) return Outcome(done(context, reply))
        val cleaned = cleanupCalendar(context, appointmentId = id)
        return Outcome(done(context, reply), cleaned)
    }

    /**
     * Deletes a client and their appointments ([reopen]: their booked times to come are free again).
     * Their calendar events are removed first, while the appointments still exist.
     */
    fun deleteClient(context: Context, id: String, reopen: Boolean): Outcome {
        val cleaned = cleanupCalendar(context, clientId = id)
        return Outcome(rpc(context, MassageData.deleteClientCall(id, reopen)), cleaned)
    }

    enum class Renamed { OK, OLD_SITE, FAILED }

    fun renameClient(context: Context, id: String, name: String): Renamed {
        val reply = send(context, MassageData.renameClientCall(id, name)) ?: return Renamed.FAILED
        return when {
            done(context, reply) == Done.OK -> Renamed.OK
            MassageData.missingFunction(reply.body) -> Renamed.OLD_SITE
            else -> Renamed.FAILED
        }
    }

    /** Opens an hour at [time] on [date] (Melbourne), and at the same time for [weeks] weeks in all, each needing [noticeDays] of notice */
    fun addSlots(context: Context, date: java.time.LocalDate, time: java.time.LocalTime, weeks: Int, noticeDays: Int) =
        rpc(context, MassageData.addSlotsCall(date, time.hour, time.minute, weeks, noticeDays))

    /** Sets an open time's minimum notice, or ([series]) its and the later weeks' of its run */
    fun setNotice(context: Context, id: String, noticeDays: Int, series: Boolean) =
        rpc(context, MassageData.setNoticeCall(id, noticeDays, series))

    /** Removes an open time, or ([series]) it and the later weeks of its run that aren't booked */
    fun removeSlots(context: Context, id: String, series: Boolean) =
        rpc(context, MassageData.Call("/rest/v1/rpc/remove_slots", JSONObject().put("p_slot_id", id).put("p_series", series)))

    /** Creates ([isNew]) or changes a voucher; null when saved, else the message saying why not */
    fun saveVoucher(context: Context, v: MassageData.Voucher, isNew: Boolean): String? {
        val reply = send(context, MassageData.saveVoucherCall(v, isNew))
        if (reply != null && reply.code in 200..299) {
            fetch(context, force = true)
            return null
        }
        return MassageData.voucherError(reply?.code ?: 0, reply?.body.orEmpty())
    }

    /** Turns a voucher on or off, keeping the rest of it */
    fun setVoucherActive(context: Context, v: MassageData.Voucher, active: Boolean) =
        rpc(context, MassageData.saveVoucherCall(MassageData.Voucher(v.code, v.percentOff, active, v.expires, v.maxUses,
            v.maxUsesPerClient, v.treatment, v.note), isNew = false))

    fun deleteVoucher(context: Context, code: String) = rpc(context, MassageData.deleteVoucherCall(code))

    // --- HTTP ---

    private class Reply(val code: Int, val body: String)

    private const val PAGE = 1000

    private fun enc(text: String) = URLEncoder.encode(text, "UTF-8")

    private fun call(method: String, path: String, body: String?, token: String?): Reply {
        val connection = URL(API + path).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.requestMethod = method
            connection.setRequestProperty("apikey", KEY)
            connection.setRequestProperty("Accept", "application/json")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (method == "PATCH") connection.setRequestProperty("Prefer", "return=minimal")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            return Reply(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }

    // --- Kept files ---

    private fun file(context: Context, name: String) = File(File(context.noBackupFilesDir, "massage"), "$name.json")

    private fun read(context: Context, name: String): String? {
        ReadInputs.file(file(context, name))
        return runCatching { file(context, name).takeIf { it.exists() }?.readText() }.getOrNull()
    }

    private fun write(context: Context, name: String, text: String) {
        runCatching {
            val f = file(context, name).apply { parentFile?.mkdirs() }
            val tmp = File(f.parentFile, "$name.tmp")
            tmp.writeText(text)
            tmp.renameTo(f)
        }
    }
}
