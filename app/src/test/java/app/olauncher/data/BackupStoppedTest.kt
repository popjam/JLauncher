package app.olauncher.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupStoppedTest {

    private val now = 1_000_000_000_000L
    private val hour = 3_600_000L

    private fun stopped(hasFolder: Boolean = true, off: Boolean = false, unreadable: Boolean = false, failing: Boolean = false, hoursAgo: Long? = 1) =
        BackupManager.stopped(hasFolder, off, unreadable, failing, hoursAgo?.let { now - it * hour } ?: 0L, now)

    @Test fun `stopped only when backups ran before and weren't turned off`() {
        assertFalse(stopped())
        assertTrue(stopped(hasFolder = false))
        assertFalse(stopped(hasFolder = false, off = true))
        assertFalse(stopped(hasFolder = false, hoursAgo = null))
        assertTrue(stopped(unreadable = true))
    }

    @Test fun `a failed save counts after two days`() {
        assertFalse(stopped(failing = true, hoursAgo = 47))
        assertTrue(stopped(failing = true, hoursAgo = 49))
    }

    private fun backup(days: List<String>, stats: List<String>, purchases: Int) = JSONObject()
        .put("mood", JSONObject()
            .put("days", JSONObject().apply { days.forEach { put(it, JSONObject()) } })
            .put("stats", JSONArray(stats.map { JSONObject().put("id", it) })))
        .put("extras", JSONObject().put("spending", JSONObject().put("purchases",
            JSONObject().put("type", "string").put("value", JSONArray(List(purchases) { it }).toString()))))

    @Test fun `a backup is only written over when the phone has all of it`() {
        val old = backup(listOf("2026-01-01"), listOf("s"), 2)
        assertTrue(BackupManager.covers(backup(listOf("2026-01-01", "2026-01-02"), listOf("s", "t"), 3), old))
        assertFalse(BackupManager.covers(backup(listOf("2026-01-02"), listOf("s"), 3), old))
        assertFalse(BackupManager.covers(backup(listOf("2026-01-01"), emptyList(), 3), old))
        assertFalse(BackupManager.covers(backup(listOf("2026-01-01"), listOf("s"), 1), old))
    }
}
