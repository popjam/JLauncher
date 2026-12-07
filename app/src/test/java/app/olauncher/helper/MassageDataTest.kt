package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class MassageDataTest {

    private val appointments = """
        [
          {"id":"a2","reference":"JM-2","client_id":"c1","treatment":"remedial","price":108,"discount_code":"TEN","discount_percent":10,
           "intake_notes":"Sore neck","body_parts":"Neck","session_notes":null,"status":"confirmed","created_at":"2026-12-01T01:00:00+00:00",
           "slots":{"starts_at":"2026-12-09T23:00:00+00:00","ends_at":"2026-12-10T00:00:00+00:00"},"clients":{"name":"Alex Example"}},
          {"id":"a1","reference":"JM-1","client_id":"c1","treatment":"relaxation","price":100,"discount_code":null,"discount_percent":0,
           "intake_notes":"","body_parts":"","session_notes":"Went well","status":"confirmed","created_at":"2026-11-20T01:00:00+00:00",
           "slots":{"starts_at":"2026-11-30T22:00:00+00:00","ends_at":"2026-11-30T23:00:00+00:00"},"clients":{"name":"Alex Example"}},
          {"id":"a3","reference":"JM-3","client_id":"c2","treatment":"relaxation","price":100,"status":"cancelled",
           "slots":{"starts_at":"2026-12-11T00:00:00+00:00","ends_at":"2026-12-11T01:00:00+00:00"},"clients":{"name":"Sam"}},
          {"id":"broken","client_id":"c2","slots":null}
        ]
    """.trimIndent()

    @Test fun parsesAppointmentsInTimeOrder() {
        val all = MassageData.appointments(appointments)
        assertEquals(listOf("a1", "a2", "a3"), all.map { it.id })
        val a2 = all[1]
        assertEquals("Alex Example", a2.clientName)
        assertEquals(108.0, a2.price, 0.0)
        assertEquals("TEN", a2.discountCode)
        assertEquals("", a2.sessionNotes)
        assertEquals(60L, a2.minutes)
        // 23:00 UTC on the 9th is 10am on the 10th in Melbourne (daylight saving)
        assertEquals(LocalDate.of(2026, 12, 10), a2.day)
        assertTrue(all[2].cancelled)
    }

    @Test fun upcomingLeavesOutPastAndCancelled() {
        val all = MassageData.appointments(appointments)
        val now = Instant.parse("2026-12-05T00:00:00Z")
        assertEquals(listOf("a2"), MassageData.upcoming(all, now).map { it.id })
        // One under way still counts
        assertEquals(listOf("a2"), MassageData.upcoming(all, Instant.parse("2026-12-09T23:30:00Z")).map { it.id })
    }

    @Test fun totalsCountBookedOnlyAndFirstVisits() {
        val all = MassageData.appointments(appointments)
        val dec = MassageData.totals(all, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1))
        assertEquals(2, dec.bookings)
        assertEquals(208.0, dec.takings, 0.0)
        // Alex's first visit (1 Dec in Melbourne) is in December; Sam only cancelled
        assertEquals(1, dec.newClients)
        val nov = MassageData.totals(all, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))
        assertEquals(0, nov.bookings)
    }

    @Test fun freeDaysGroupFutureSlotsByMelbourneDay() {
        val slots = MassageData.slots("""[
            {"id":"s1","starts_at":"2026-12-09T22:00:00+00:00","ends_at":"2026-12-09T23:00:00+00:00"},
            {"id":"s2","starts_at":"2026-12-10T01:00:00+00:00","ends_at":"2026-12-10T02:00:00+00:00"},
            {"id":"s0","starts_at":"2026-12-01T01:00:00+00:00","ends_at":"2026-12-01T02:00:00+00:00"},
            {"id":"s3","starts_at":"2026-12-10T13:30:00+00:00","ends_at":"2026-12-10T14:30:00+00:00"}
        ]""")
        val days = MassageData.freeDays(slots, Instant.parse("2026-12-05T00:00:00Z"))
        assertEquals(listOf(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11)), days.map { it.first })
        assertEquals(listOf("s1", "s2"), days[0].second.map { it.id })
    }

    @Test fun clientsByNameAndHistoryLatestFirst() {
        val clients = MassageData.clients("""[{"id":"c2","name":"sam","private_notes":null},{"id":"c1","name":"Alex","phone":"0400 111 222"}]""")
        assertEquals(listOf("c1", "c2"), clients.map { it.id })
        assertEquals("", clients[1].notes)
        assertEquals(listOf("a2", "a1"), MassageData.ofClient(MassageData.appointments(appointments), "c1").map { it.id })
    }

    @Test fun moneyAndPhone() {
        assertEquals("$120", MassageData.money(120.0))
        assertEquals("$97.50", MassageData.money(97.5))
        assertEquals("0400111222", MassageData.dialable("0400 111 222"))
        assertEquals("Remedial", MassageData.treatmentName("remedial"))
        assertTrue(MassageData.appointments("not json").isEmpty())
    }
}
