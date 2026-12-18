package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** The pure parts of the release review's fixes: links, shared file names, the bounded copy, Stay open, Switch machine */
class T3ReleaseFixesTest {

    // --- Links ---

    @Test fun webAndMailLinksOpen() {
        assertEquals("https://example.com/a?b=1", T3Links.safe("https://example.com/a?b=1"))
        assertEquals("http://10.0.2.2:8787/x", T3Links.safe("http://10.0.2.2:8787/x"))
        assertEquals("HTTPS://Example.com", T3Links.safe("HTTPS://Example.com"))
        assertEquals("mailto:someone@example.com", T3Links.safe("mailto:someone@example.com"))
    }

    @Test fun linksWithoutASchemeAreHttps() {
        assertEquals("https://example.com/page", T3Links.safe("example.com/page"))
        assertEquals("https://example.com:8080/x", T3Links.safe("example.com:8080/x"))
        assertEquals("https://localhost:3000", T3Links.safe("localhost:3000"))
        assertEquals("https://cdn.example.com/a.png", T3Links.safe("//cdn.example.com/a.png"))
        assertEquals("https://example.com", T3Links.safe("  example.com  "))
    }

    @Test fun otherSchemesAreRefused() {
        assertNull(T3Links.safe("javascript:alert(1)"))
        assertNull(T3Links.safe("JavaScript:alert(1)"))
        assertNull(T3Links.safe("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(T3Links.safe("file:///sdcard/secret.txt"))
        assertNull(T3Links.safe("content://com.android.contacts/contacts"))
        assertNull(T3Links.safe("tel:123"))
        assertNull(T3Links.safe("com.example.app:open"))
        assertNull(T3Links.safe("data:text/html,<b>x</b>"))
    }

    @Test fun emptyOrBrokenLinksAreRefused() {
        assertNull(T3Links.safe(""))
        assertNull(T3Links.safe("   "))
        assertNull(T3Links.safe("https://"))
        assertNull(T3Links.safe("mailto:"))
        assertNull(T3Links.safe("https://exa\nmple.com"))
    }

    // --- Named copies for other apps ---

    @Test fun shareNamesKeepPlainCharacters() {
        assertEquals("report (final).pdf", T3ReplyMedia.shareName("report (final).pdf"))
        assertEquals("a_b_c.png", T3ReplyMedia.shareName("a/b\\c.png"))
        assertEquals("_.._etc_passwd", T3ReplyMedia.shareName("/../etc/passwd"))
        assertEquals(80, T3ReplyMedia.shareName("x".repeat(200)).length)
    }

    @Test fun shareNamesAreNeverDotsOrEmpty() {
        assertEquals("file", T3ReplyMedia.shareName("."))
        assertEquals("file", T3ReplyMedia.shareName(".."))
        assertEquals("file", T3ReplyMedia.shareName("..."))
        assertEquals("file", T3ReplyMedia.shareName(""))
        assertEquals("file", T3ReplyMedia.shareName("   "))
    }

    @Test fun shareFoldersAreTheCacheHash() {
        val name = T3ReplyMedia.cacheName("env", "t-1", "turn-1", "/tmp/a.png", T3ReplyMedia.Variant.ORIGINAL)
        val dir = T3ReplyMedia.shareDir(name)
        assertEquals(name.substringBefore('.'), dir)
        assertTrue(dir.all { it.isLetterOrDigit() })
        val other = T3ReplyMedia.cacheName("env", "t-2", "turn-1", "/tmp/a.png", T3ReplyMedia.Variant.ORIGINAL)
        assertFalse(dir == T3ReplyMedia.shareDir(other))
        assertEquals("x", T3ReplyMedia.shareDir("../.."))
    }

    // --- Added files ---

    @Test fun boundedCopyStopsPastTheLimit() {
        val out = ByteArrayOutputStream()
        assertEquals(-1L, T3FileRules.copyBounded(ByteArrayInputStream(ByteArray(200_000)), out, 100_000))
        assertTrue(out.size() <= 100_000)
    }

    @Test fun boundedCopyCopiesUpToTheLimit() {
        val bytes = ByteArray(100_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        assertEquals(100_000L, T3FileRules.copyBounded(ByteArrayInputStream(bytes), out, 100_000))
        assertTrue(bytes.contentEquals(out.toByteArray()))
        assertEquals(0L, T3FileRules.copyBounded(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream(), 10))
    }

    @Test fun onlyRasterImagesAreShrunk() {
        assertTrue(T3FileRules.raster("image/jpeg"))
        assertTrue(T3FileRules.raster("image/PNG"))
        assertTrue(T3FileRules.raster("image/webp"))
        assertTrue(T3FileRules.raster("image/heic"))
        assertFalse(T3FileRules.raster("image/svg+xml"))
        assertFalse(T3FileRules.raster("image/gif"))
        assertFalse(T3FileRules.raster("application/pdf"))
        // GIFs are still added as pictures; SVG is a file
        assertTrue(T3FileRules.picture("image/gif"))
        assertFalse(T3FileRules.picture("image/svg+xml"))
    }

    // --- Stay open ---

    private fun item(key: String, kind: T3Kind = T3Kind.DONE, thread: String = "t-1", at: String = "2026-12-19T10:00:30Z") =
        T3Item(id = key, kind = kind, threadId = thread, projectId = "p", projectTitle = "Personal Assistant", threadTitle = "T", at = at,
            requestId = if (kind == T3Kind.QUIZ) "r-$key" else null, key = key, iconId = T3Pa.ICON_ID, turnId = "turn-$key")

    private val sentAt = java.time.Instant.parse("2026-12-19T10:00:00Z").toEpochMilli()

    @Test fun stayOpenSkipsTheReplyThatWasThere() {
        val old = item("old", at = "2026-12-19T09:00:00Z")
        assertNull(T3QuickRules.stayOpenAnswer(listOf(old), "t-1", sentAt, setOf("old")))
        val fresh = item("new")
        assertEquals("new", T3QuickRules.stayOpenAnswer(listOf(old, fresh), "t-1", sentAt, setOf("old"))?.key)
    }

    @Test fun stayOpenSkipsRepliesFromWellBeforeTheSend() {
        // Not in the inbox when sent (read elsewhere, say) but long before it
        val stale = item("stale", at = "2026-12-19T09:00:00Z")
        assertNull(T3QuickRules.stayOpenAnswer(listOf(stale), "t-1", sentAt, emptySet()))
        // The computer's clock a little behind still counts
        val skewed = item("skewed", at = "2026-12-19T09:59:30Z")
        assertEquals("skewed", T3QuickRules.stayOpenAnswer(listOf(skewed), "t-1", sentAt, emptySet())?.key)
    }

    @Test fun stayOpenMatchesAQuizAndOnlyItsThread() {
        val quiz = item("q", kind = T3Kind.QUIZ)
        assertEquals(T3Kind.QUIZ, T3QuickRules.stayOpenAnswer(listOf(quiz), "t-1", sentAt, emptySet())?.kind)
        assertNull(T3QuickRules.stayOpenAnswer(listOf(item("other", thread = "t-2")), "t-1", sentAt, emptySet()))
        assertNull(T3QuickRules.stayOpenAnswer(listOf(item("a", kind = T3Kind.APPROVAL)), "t-1", sentAt, emptySet()))
        val stopped = item("s", kind = T3Kind.STOPPED)
        assertEquals("s", T3QuickRules.stayOpenAnswer(listOf(stopped), "t-1", sentAt, emptySet())?.key)
    }

    // --- Switch machine ---

    private val projects = listOf(
        T3Project("pc-1", "JLauncher", "jlauncher", "env-pc", listOf(
            T3ProjectMachine("env-pc", "pc-1", "PC", local = true, online = false),
            T3ProjectMachine("env-mac", "mac-9", "Mac", local = false, online = true),
        )),
        T3Project("pc-2", "Tama", "tama", "env-pc", listOf(T3ProjectMachine("env-pc", "pc-2", "PC", local = true, online = true))),
    )

    private fun out(projectId: String?, draftKey: String, env: String = "env-pc", reply: Boolean = false) =
        T3Outgoing("o", reply = reply, draftKey = draftKey, title = "x", draft = T3Draft("hi"), environmentId = env, projectId = projectId)

    @Test fun switchMachineFindsTheProjectOfASheetSend() {
        // The sheet's draft key is "quick": the project comes from its id
        assertEquals("pc-1", T3Queue.projectOf(out("pc-1", T3QuickRules.DRAFT_KEY), projects)?.id)
        // Sent to the Mac: its id there still finds it
        assertEquals("pc-1", T3Queue.projectOf(out("mac-9", T3QuickRules.DRAFT_KEY, env = "env-mac"), projects)?.id)
        assertEquals(listOf("env-pc"), T3Queue.otherMachines(out("mac-9", T3QuickRules.DRAFT_KEY, env = "env-mac"), projects).map { it.environmentId })
        assertEquals(listOf("env-mac"), T3Queue.otherMachines(out("pc-1", T3QuickRules.DRAFT_KEY), projects).map { it.environmentId })
    }

    @Test fun switchMachineFallsBackToTheDraftKeyAndSkipsReplies() {
        assertEquals("pc-2", T3Queue.projectOf(out(null, "pc-2"), projects)?.id)
        assertTrue(T3Queue.otherMachines(out(null, "pc-2"), projects).isEmpty())
        assertNull(T3Queue.projectOf(out("pc-1", "reply:t-1", reply = true), projects))
        assertNull(T3Queue.projectOf(out("gone", T3QuickRules.DRAFT_KEY), projects))
    }
}
