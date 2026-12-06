package app.olauncher.helper

import app.olauncher.helper.NewsletterShelf.CardKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsletterShelfTest {

    private fun issue(profile: String, date: String) =
        NewsletterSync.Issue("${profile}_${date.replace(' ', '_').replace(':', '-')}.epub", profile, date, 0L)

    @Test
    fun `each card keeps its own profile`() {
        assertEquals("daily", NewsletterShelf.profileOf(CardKind.SCHEDULE, null))
        assertEquals("weekly", NewsletterShelf.profileOf(CardKind.SCHEDULE, "weekly"))
        // Custom is only on the shelf
        assertEquals("daily", NewsletterShelf.profileOf(CardKind.SCHEDULE, "custom"))
        assertEquals("daily", NewsletterShelf.profileOf(CardKind.SUBREDDITS, "custom"))
        assertEquals("custom", NewsletterShelf.profileOf(CardKind.SHELF, "custom"))
        assertEquals("daily", NewsletterShelf.profileOf(CardKind.SHELF, "nonsense"))
        // Kept apart
        assertEquals(3, CardKind.values().map { NewsletterShelf.prefKey(it) }.toSet().size)
        assertEquals(listOf("daily", "weekly", "custom"), CardKind.SHELF.options)
        assertEquals(listOf("daily", "weekly"), CardKind.SCHEDULE.options)
    }

    @Test
    fun `the shelf shows the profile's issues newest first without deleted ones`() {
        val drive = listOf(issue("daily", "2026-12-01 21:40"), issue("weekly", "2026-12-02 07:15"), issue("daily", "2026-12-04 21:40"),
            issue("custom", "2026-12-03 10:00"))
        val phone = listOf(issue("daily", "2026-12-04 21:40"), issue("daily", "2026-11-20 21:40"))
        val daily = NewsletterShelf.issues(drive, phone, deleted = setOf(drive[0].file), profile = "daily")
        assertEquals(listOf("2026-12-04 21:40", "2026-11-20 21:40"), daily.map { it.date })
        assertEquals(listOf("2026-12-03 10:00"), NewsletterShelf.issues(drive, phone, emptySet(), "custom").map { it.date })
    }

    @Test
    fun `the status says when an issue waits for Google Drive and whether it was emailed`() {
        val waiting = NewsletterSync.parse("""{"status": {"state": "sent", "profile": "custom", "waitingForDrive": true, "emailed": false}}""").status!!
        assertTrue(waiting.waitingForDrive)
        assertFalse(waiting.emailed)
        val sent = NewsletterSync.parse("""{"status": {"state": "sent", "profile": "daily", "waitingForDrive": null}}""").status!!
        assertFalse(sent.waitingForDrive)
        assertTrue(sent.emailed)
    }

    @Test
    fun `the card shows the newest three and says when there are more`() {
        val all = (1..5).map { issue("daily", "2026-12-0$it 21:40") }.reversed()
        val (shown, more) = NewsletterShelf.shelf(all)
        assertEquals(3, shown.size)
        assertEquals("2026-12-05 21:40", shown.first().date)
        assertTrue(more)
        val (few, none) = NewsletterShelf.shelf(all.take(3))
        assertEquals(3, few.size)
        assertFalse(none)
        assertEquals(0 to false, NewsletterShelf.shelf(emptyList()).let { it.first.size to it.second })
    }
}
