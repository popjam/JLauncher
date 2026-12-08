package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.util.Random

/** Past and cancelled lists, client sort, the voucher form and the owner calls' requests */
class MassageOwnerTest {

    private fun appt(id: String, client: String, start: String, cancelled: Boolean = false, price: Double = 100.0, code: String? = null) =
        MassageData.Appointment(id, "JM-$id", client, "Alex Example", "remedial", price, 120.0, code, if (code != null) 20 else 0,
            "", "", "", cancelled, Instant.parse(start), Instant.parse(start).plusSeconds(3600), null)

    private val now = Instant.parse("2026-12-08T00:00:00Z")
    private val all = listOf(
        appt("p1", "c1", "2026-11-01T00:00:00Z"),
        appt("p2", "c2", "2026-12-01T00:00:00Z"),
        appt("x1", "c1", "2026-11-20T00:00:00Z", cancelled = true),
        appt("x2", "c2", "2026-12-20T00:00:00Z", cancelled = true),
        // Started but not over: still upcoming
        appt("now", "c1", "2026-12-07T23:30:00Z"),
        appt("u1", "c3", "2026-12-15T00:00:00Z"),
    )

    @Test fun pastIsEndedAndBookedLatestFirst() {
        assertEquals(listOf("p2", "p1"), MassageData.past(all, now).map { it.id })
    }

    @Test fun cancelledIsLatestFirstWhetherPastOrNot() {
        assertEquals(listOf("x2", "x1"), MassageData.cancelled(all).map { it.id })
    }

    @Test fun eachAppointmentIsInOneBucket() {
        val buckets = all.associate { it.id to MassageData.bucket(it, now) }
        assertEquals(MassageData.Bucket.PAST, buckets["p1"])
        assertEquals(MassageData.Bucket.CANCELLED, buckets["x2"])
        assertEquals(MassageData.Bucket.UPCOMING, buckets["now"])
        assertEquals(listOf("now", "u1"), MassageData.inBucket(all, MassageData.Bucket.UPCOMING, now).map { it.id })
        val total = MassageData.Bucket.values().sumOf { MassageData.inBucket(all, it, now).size }
        assertEquals(all.size, total)
    }

    @Test fun clientsSortByNameOrLastVisit() {
        val clients = listOf(
            MassageData.Client("c1", "Bea", "", "", "", null),
            MassageData.Client("c2", "anna", "", "", "", null),
            MassageData.Client("c3", "Cy", "", "", "", null),
            MassageData.Client("c4", "Al", "", "", "", null),
        )
        assertEquals(listOf("c4", "c2", "c1", "c3"), MassageData.sortClients(clients, all, false, now).map { it.id })
        // c1 last came on the 7th (started), c2 on the 1st; c3 only has one to come, c4 none: by name after
        assertEquals(listOf("c1", "c2", "c4", "c3"), MassageData.sortClients(clients, all, true, now).map { it.id })
    }

    @Test fun voucherStatusAsTheSiteShowsIt() {
        fun v(active: Boolean = true, expires: Instant? = null, max: Int? = null) =
            MassageData.Voucher("TEN", 10, active, expires, max, null, null, "")
        val used = listOf(appt("a", "c1", "2026-11-01T00:00:00Z", code = "ten"), appt("b", "c1", "2026-11-02T00:00:00Z", cancelled = true, code = "TEN"))
        assertEquals("Paused", MassageData.voucherStatus(v(active = false), used, now))
        assertEquals("Expired", MassageData.voucherStatus(v(expires = now), used, now))
        assertEquals("Used up", MassageData.voucherStatus(v(max = 1), used, now))
        assertEquals("Active", MassageData.voucherStatus(v(max = 2), used, now))
        assertFalse(MassageData.usable(v(max = 1), used, now))
        assertTrue(MassageData.usable(v(), used, now))
    }

    private fun check(form: MassageData.VoucherForm) = MassageData.checkVoucher(form)

    @Test fun voucherFormRulesMatchTheSite() {
        assertEquals("Enter a voucher code up to 40 characters without spaces.", check(MassageData.VoucherForm(" ", "10")).second)
        assertEquals("Enter a voucher code up to 40 characters without spaces.", check(MassageData.VoucherForm("A B", "10")).second)
        assertEquals("Enter a voucher code up to 40 characters without spaces.", check(MassageData.VoucherForm("A".repeat(41), "10")).second)
        assertEquals("Discount percentage must be between 1 and 100.", check(MassageData.VoucherForm("X", "")).second)
        assertEquals("Discount percentage must be between 1 and 100.", check(MassageData.VoucherForm("X", "101")).second)
        assertEquals("Discount percentage must be between 1 and 100.", check(MassageData.VoucherForm("X", "2.5")).second)
        assertEquals("Total uses must be at least 1.", check(MassageData.VoucherForm("X", "10", maxUses = "0")).second)
        assertEquals("Uses per person must be at least 1.", check(MassageData.VoucherForm("X", "10", perPerson = "x")).second)
        assertEquals("Note must be 500 characters or fewer.", check(MassageData.VoucherForm("X", "10", note = "n".repeat(501))).second)
    }

    @Test fun voucherFormGivesTheVoucherToSave() {
        val (v, error) = check(MassageData.VoucherForm(" welcome20 ", " 20 ", expires = LocalDate.of(2026, 12, 31),
            maxUses = "", perPerson = "1", treatment = "remedial", note = "  For regulars "))
        assertNull(error)
        v!!
        assertEquals("WELCOME20", v.code)
        assertEquals(20, v.percentOff)
        assertNull(v.maxUses)
        assertEquals(1, v.maxUsesPerClient)
        assertEquals("For regulars", v.note)
        // Lasts through the 31st in Melbourne (daylight saving, UTC+11): runs out at midnight there
        assertEquals(Instant.parse("2026-12-31T13:00:00Z"), v.expires)
        // And back to the form, the expiry shows as the 31st again
        assertEquals(LocalDate.of(2026, 12, 31), MassageData.voucherForm(v).expires)
    }

    @Test fun generatedCodesLookLikeTheSites() {
        val random = Random(7)
        repeat(50) {
            val code = MassageData.generateCode(random)
            assertTrue(code, Regex("JM-[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}").matches(code))
            assertNull(check(MassageData.VoucherForm(code, "10")).second)
        }
    }

    @Test fun saveVoucherSendsTheSitesArguments() {
        val v = MassageData.Voucher("TEN", 10, false, Instant.parse("2026-12-31T13:00:00Z"), null, 2, null, "n")
        val call = MassageData.saveVoucherCall(v, isNew = true)
        assertEquals("/rest/v1/rpc/save_voucher", call.path)
        val b = call.body
        assertEquals(setOf("p_code", "p_percent_off", "p_active", "p_expires_at", "p_max_uses", "p_max_uses_per_client",
            "p_treatment", "p_note", "p_is_new"), b.keys().asSequence().toSet())
        assertEquals("TEN", b.getString("p_code"))
        assertEquals(10, b.getInt("p_percent_off"))
        assertFalse(b.getBoolean("p_active"))
        assertEquals("2026-12-31T13:00:00Z", b.getString("p_expires_at"))
        assertTrue(b.isNull("p_max_uses"))
        assertEquals(2, b.getInt("p_max_uses_per_client"))
        assertTrue(b.isNull("p_treatment"))
        assertTrue(b.getBoolean("p_is_new"))
    }

    @Test fun otherOwnerCalls() {
        MassageData.deleteVoucherCall(" ten ").let {
            assertEquals("/rest/v1/rpc/delete_voucher", it.path)
            assertEquals("TEN", it.body.getString("p_code"))
        }
        MassageData.deleteClientCall("c1", true).let {
            assertEquals("/rest/v1/rpc/delete_client", it.path)
            assertEquals("c1", it.body.getString("p_client_id"))
            assertTrue(it.body.getBoolean("p_reopen"))
        }
        MassageData.cancelCall("a1", false).let {
            assertEquals("/rest/v1/rpc/cancel_appointment", it.path)
            assertEquals("a1", it.body.getString("p_id"))
            assertFalse(it.body.getBoolean("p_reopen"))
        }
        MassageData.calendarCleanupCall(appointmentId = "a1").let {
            assertEquals("/functions/v1/calendar-cleanup", it.path)
            assertEquals(setOf("appointmentId"), it.body.keys().asSequence().toSet())
        }
        assertEquals(setOf("clientId"), MassageData.calendarCleanupCall(clientId = "c1").body.keys().asSequence().toSet())
    }

    @Test(expected = IllegalArgumentException::class) fun cleanupNeedsExactlyOneTarget() {
        MassageData.calendarCleanupCall("a1", "c1")
    }

    @Test fun voucherErrorsLikeTheSite() {
        assertEquals("A voucher with that code already exists.", MassageData.voucherError(409, """{"code":"23505","message":"x"}"""))
        assertEquals("Invalid massage type.", MassageData.voucherError(400, """{"code":"22023","message":"Invalid massage type."}"""))
        assertEquals("Couldn’t save voucher. Please retry.", MassageData.voucherError(500, "oops"))
    }

    @Test fun calendarLinkMatchesTheSite() {
        // The site's googleCalendar() for this appointment, with the client's name
        val a = appt("a1", "c1", "2026-12-09T23:00:00Z", price = 96.0)
        assertEquals(
            "https://calendar.google.com/calendar/render?action=TEMPLATE" +
                "&text=Alex%20Example%20-%20Remedial%20massage&dates=20261210T100000/20261210T110000&ctz=Australia/Melbourne" +
                "&location=To%20be%20provided" +
                "&details=Client%3A%20Alex%20Example.%2060-minute%20Remedial%20massage.%20Pay%20%2496%20AUD%20in%20person.%20Reference%3A%20JM-a1.",
            MassageData.calendarUrl(a),
        )
    }
}
