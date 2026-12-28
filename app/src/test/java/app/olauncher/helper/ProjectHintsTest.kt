package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class ProjectHintsTest {

    private val sydney = ZoneId.of("Australia/Sydney")
    private val today = LocalDate.of(2026, 12, 6)

    private fun update(percent: Int, updated: String? = null) =
        GoosepipeUpdates.Update("u$percent", 0, 0, percent, null, null, updated)

    private fun status(state: String, percent: Int = 0, finishedAt: Long = 0) =
        NewsletterSync.Status(state, "daily", null, null, null, null, percent, 0, finishedAt, null, null)

    @Test
    fun goosepipeShowsTheRunningUpdateClosestToDone() {
        val hint = ProjectHints.goosepipe(listOf(update(29), update(100, "2026-12-05T07:28:00Z"), update(88), update(3)), sydney)
        assertEquals(ProjectHints.Hint.Percent(88), hint)
    }

    @Test
    fun goosepipeWithNoneRunningShowsWhenTheLastFinished() {
        val hint = ProjectHints.goosepipe(listOf(update(100, "2026-12-01T10:00:00Z"), update(100, "2026-12-03T20:00:00Z"), update(100, null)), sydney)
        // 20:00 UTC on the 3rd is the 4th in Sydney
        assertEquals(ProjectHints.Hint.Ago(LocalDate.of(2026, 12, 4)), hint)
    }

    @Test
    fun goosepipeHintOpensTheUpdateItIsAbout() {
        val running = listOf(update(29), update(100, "2026-12-05T07:28:00Z"), update(88), update(3))
        assertEquals("u88", ProjectHints.goosepipeUpdate(running, sydney)?.name)
        val first = GoosepipeUpdates.Update("first", 0, 0, 100, null, null, "2026-12-01T10:00:00Z")
        val last = GoosepipeUpdates.Update("last", 0, 0, 100, null, null, "2026-12-03T20:00:00Z")
        assertEquals("last", ProjectHints.goosepipeUpdate(listOf(first, last, update(100, null)), sydney)?.name)
        assertNull(ProjectHints.goosepipeUpdate(listOf(update(100, null)), sydney))
    }

    @Test
    fun goosepipeHintSkipsPausedUpdates() {
        val paused = GoosepipeUpdates.Update("paused", 4, 5, 90, null, null, null, pausedFlag = true)
        assertEquals("u30", ProjectHints.goosepipeUpdate(listOf(paused, update(30)), sydney)?.name)
        assertNull(ProjectHints.goosepipeUpdate(listOf(paused), sydney))
    }

    @Test
    fun goosepipeHintSkipsUpdatesWaitingOnYou() {
        val waiting = GoosepipeUpdates.Update("waiting", 4, 5, 90, null, null, null, waiting = "Open the Mac.")
        assertEquals("u30", ProjectHints.goosepipeUpdate(listOf(waiting, update(30)), sydney)?.name)
        assertEquals("waiting", ProjectHints.goosepipeUpdate(listOf(waiting, update(100, "2026-12-05T07:28:00Z")), sydney)?.name)
    }

    @Test
    fun goosepipeWithNothingKnownHasNoHint() {
        assertNull(ProjectHints.goosepipe(emptyList(), sydney))
        assertNull(ProjectHints.goosepipe(listOf(update(100, null)), sydney))
    }

    @Test
    fun newsletterRunningShowsItsPercent() {
        val issues = listOf(NewsletterSync.Issue("a.epub", "daily", "2026-12-01 06:00", 1))
        assertEquals(ProjectHints.Hint.Percent(42), ProjectHints.newsletter(status("running", 42), issues, sydney))
    }

    @Test
    fun newsletterIdleShowsTheNewestIssue() {
        val issues = listOf(
            NewsletterSync.Issue("a.epub", "daily", "2026-11-23 21:40", 1),
            NewsletterSync.Issue("b.epub", "weekly", "2026-12-02 07:00", 1),
            NewsletterSync.Issue("c.epub", "daily", "not a date", 1),
        )
        assertEquals(ProjectHints.Hint.Ago(LocalDate.of(2026, 12, 2)), ProjectHints.newsletter(status("sent"), issues, sydney))
    }

    @Test
    fun newsletterWithoutIssuesFallsBackToTheLastSentRun() {
        val at = LocalDate.of(2026, 12, 5).atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(ProjectHints.Hint.Ago(LocalDate.of(2026, 12, 5)), ProjectHints.newsletter(status("sent", finishedAt = at), emptyList(), sydney))
        assertNull(ProjectHints.newsletter(status("failed", finishedAt = at), emptyList(), sydney))
        assertNull(ProjectHints.newsletter(null, emptyList(), sydney))
    }

    @Test
    fun textIsCompact() {
        fun ago(days: Long) = ProjectHints.text(ProjectHints.Hint.Ago(today.minusDays(days)), today)
        assertEquals(ProjectHints.Text.Percent(88), ProjectHints.text(ProjectHints.Hint.Percent(88), today))
        assertEquals(ProjectHints.Text.Today, ago(0))
        assertEquals(ProjectHints.Text.Today, ago(-1))
        assertEquals(ProjectHints.Text.Yesterday, ago(1))
        assertEquals(ProjectHints.Text.DaysAgo(3), ago(3))
        assertEquals(ProjectHints.Text.DaysAgo(13), ago(13))
        assertEquals(ProjectHints.Text.Date(today.minusDays(14), false), ago(14))
        assertEquals(ProjectHints.Text.Date(LocalDate.of(2025, 11, 30), true), ago(371))
    }

    @Test
    fun daysReadFromIsoTimes() {
        assertEquals(LocalDate.of(2026, 12, 6), ProjectHints.day("2026-12-06T02:53:07Z", sydney))
        assertEquals(LocalDate.of(2026, 12, 6), ProjectHints.day("2026-12-06T02:53:07", sydney))
        assertNull(ProjectHints.day("", sydney))
        assertNull(ProjectHints.day("soon", sydney))
    }
}
