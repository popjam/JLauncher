package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PeopleListTest {

    private val today = LocalDate.of(2026, 11, 30)

    private fun day(from: Map<String, Int> = emptyMap(), talked: Map<String, Long> = emptyMap(), calls: Map<String, Int> = emptyMap()) =
        People.Day(calls.values.sum(), talked.values.sum(), 0, from.values.sum(), 0, 0, from, talked, calls)

    @Test
    fun oneNameAcrossMessagesAndCallsIsOnePerson() {
        val days = mapOf(
            today to day(from = mapOf("Mum" to 2)),
            today.minusDays(1) to day(talked = mapOf("mum " to 60_000L), calls = mapOf("mum " to 1)),
        )
        val people = PeopleList.byPerson(days)
        assertEquals(setOf("mum"), people.keys)
        val mum = people.getValue("mum")
        assertEquals(2, mum.getValue(today).messages)
        assertEquals(1, mum.getValue(today.minusDays(1)).calls)
        assertEquals(60_000L, mum.getValue(today.minusDays(1)).talkMs)
        // Written "Mum" twice and "mum " once
        assertEquals("Mum", PeopleList.names(days)["mum"])
    }

    @Test
    fun oneOffSendersAreLeftOut() {
        val days = mapOf(
            today to day(from = mapOf("Sam" to 1, "Alex" to 2)),
            today.minusDays(3) to day(from = mapOf("Alex" to 1)),
        )
        val people = PeopleList.people(days, today)
        assertEquals(listOf("alex"), people.map { it.key })
        assertEquals(3, people.first().recent)
    }

    @Test
    fun savedContactsAreListedEvenWhenRare() {
        val days = mapOf(
            today.minusDays(200) to day(talked = mapOf("Grandpa" to 300_000L), calls = mapOf("Grandpa" to 1)),
            today.minusDays(5) to day(talked = mapOf("+61 400 000 000" to 30_000L), calls = mapOf("+61 400 000 000" to 1)),
        )
        val people = PeopleList.people(days, today)
        assertEquals(listOf("grandpa"), people.map { it.key })
        assertTrue(people.first().saved)
        assertEquals(today.minusDays(200), people.first().last)
    }

    @Test
    fun contactsOlderThanNinetyDaysDontCountAsRecent() {
        val days = mapOf(
            today.minusDays(95) to day(from = mapOf("Jo" to 10)),
            today.minusDays(1) to day(from = mapOf("Jo" to 1)),
        )
        assertTrue(PeopleList.people(days, today).isEmpty())
    }

    @Test
    fun mostRecentlyInTouchFirst() {
        val days = mapOf(
            today.minusDays(4) to day(from = mapOf("Kim" to 5, "Lee" to 3)),
            today to day(from = mapOf("Lee" to 1)),
        )
        assertEquals(listOf("lee", "kim"), PeopleList.people(days, today).map { it.key })
    }

    @Test
    fun numbersArentNames() {
        assertTrue(PeopleList.isNumber("+61 (02) 9999-0000"))
        assertFalse(PeopleList.isNumber("Mum"))
    }
}
