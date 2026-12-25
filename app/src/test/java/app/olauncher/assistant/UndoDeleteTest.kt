package app.olauncher.assistant

import app.olauncher.helper.JournalSync
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoDeleteTest {

    private fun item(id: String) = JSONObject().put("id", id).put("name", "Made up $id")

    private fun store(): JSONObject = JSONObject()
        .put("stats", JSONArray(listOf(item("a"), item("b"), item("c"))))
        .put("supplements", JSONArray(listOf(item("s1"), item("s2"), item("s3"))))
        .put("order", JSONArray(listOf("a", "supplements", "b", "c")))
        .put("days", JSONObject()
            .put("2026-12-01", JSONObject().put("note", "made-up note").put("values", JSONObject().put("a", 1).put("b", 2)))
            .put("2026-12-02", JSONObject().put("note", "another")))

    private fun without(json: JSONObject, key: String, id: String): JSONObject = JSONObject(json.toString()).apply {
        val a = getJSONArray(key)
        put(key, JSONArray((0 until a.length()).map { a.getJSONObject(it) }.filter { it.getString("id") != id }))
        val order = getJSONArray("order")
        put("order", JSONArray((0 until order.length()).map { order.getString(it) }.filter { it != id }))
        val days = getJSONObject("days")
        days.keys().forEach { days.getJSONObject(it).optJSONObject("values")?.remove(id) }
    }

    private fun kept(diff: JSONArray) = JSONArray(diff.toString())

    private fun same(a: JSONObject, b: JSONObject) = assertEquals(AssistantRules.canonical(a), AssistantRules.canonical(b))

    @Test
    fun `several deletes undone last first bring everything back where it was`() {
        val start = store()
        val one = without(start, "supplements", "s1")
        val two = without(one, "supplements", "s2")
        val three = without(two, "stats", "a")
        val undo = listOf(kept(MoodDiff.diff(start, one)), kept(MoodDiff.diff(one, two)), kept(MoodDiff.diff(two, three)))
        same(start, undo.reversed().fold(three) { now, diff -> MoodDiff.apply(diff, now) })
    }

    @Test
    fun `a note's undo leaves what was written meanwhile alone`() {
        val start = store()
        val gone = JSONObject(start.toString()).apply { getJSONObject("days").remove("2026-12-02") }
        val diff = kept(MoodDiff.diff(start, gone))
        gone.getJSONObject("days").getJSONObject("2026-12-01").put("note", "written since")
        val back = MoodDiff.apply(diff, gone).getJSONObject("days")
        assertEquals("another", back.getJSONObject("2026-12-02").getString("note"))
        assertEquals("written since", back.getJSONObject("2026-12-01").getString("note"))
    }

    @Test
    fun `the copy of a note is removed by a delete and sent again by its undo`() {
        val note = JSONObject().put("text", "made-up note")
        val sent = mapOf("2026-12-01" to JournalSync.fingerprint(note))
        val deleted = JournalSync.changes(emptyMap(), sent)
        assertTrue(deleted.isNull("2026-12-01"))
        val restored = JournalSync.changes(mapOf("2026-12-01" to note), emptyMap())
        assertEquals("made-up note", restored.getJSONObject("2026-12-01").getString("text"))
        assertEquals(0, JournalSync.changes(mapOf("2026-12-01" to note), sent).length())
    }
}
