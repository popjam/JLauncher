package app.olauncher.t3

import android.content.Context
import app.olauncher.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

object T3Held {

    private const val DIR = "t3-held"

    private fun dir(app: Context) = File(app.filesDir, DIR).also { it.mkdirs() }

    fun holds(context: Context) = T3Restart.holds(context)

    private fun entry(app: Context, item: T3Item, payload: JSONObject, files: List<T3Added>): T3Outgoing {
        T3Outbox.list(app).filter { it.payload != null && it.itemKey == item.key }.forEach { T3Outbox.cancel(app, it.id); forget(it) }
        val id = UUID.randomUUID().toString()
        val file = File(dir(app), "$id.json")
        file.writeText(payload.toString())
        return T3Outgoing(id, reply = false, draftKey = "held:$id", title = item.title, draft = T3Draft(added = files),
            environmentId = item.environmentId, machine = item.machine, projectTitle = item.projectTitle, iconId = item.iconId,
            threadId = item.threadId, itemKey = item.key, state = T3OutState.WAITING, at = System.currentTimeMillis(), payload = file.absolutePath)
    }

    private fun keep(app: Context, files: Map<String, List<T3Added>>): Map<String, List<T3Added>> = files.mapValues { (_, list) ->
        list.map { a ->
            val source = File(a.path ?: return@map a)
            val copy = File(T3Files.dir(app), "${UUID.randomUUID()}-${source.name}")
            if (source.isFile) runCatching { source.copyTo(copy) }.fold({ a.copy(path = copy.absolutePath) }, { a }) else a
        }
    }

    fun holdAnswers(app: Context, item: T3Item, answers: List<T3Answer>, loose: Map<String, List<T3Added>>): T3Outgoing {
        val files = keep(app, loose)
        val payload = JSONObject().put("type", "answers").put("threadId", item.threadId).put("requestId", item.requestId.orEmpty())
            .put("body", T3Models.answersJson(answers))
            .put("files", JSONObject().also { o -> files.forEach { (q, list) -> o.put(q, JSONArray(list.map { it.json() })) } })
        val out = entry(app, item, payload, files.values.flatten())
        T3Outbox.put(app, out)
        return out
    }

    fun holdApproval(app: Context, item: T3Item, decision: String, note: String?): T3Outgoing {
        val payload = JSONObject().put("type", "approval").put("threadId", item.threadId).put("requestId", item.requestId.orEmpty())
            .put("decision", decision).apply { note?.let { put("note", it) } }
        val out = entry(app, item, payload, emptyList())
        T3Outbox.put(app, out)
        return out
    }

    fun forget(o: T3Outgoing) {
        o.payload?.let { runCatching { File(it).delete() } }
    }

    fun deliver(app: Context, api: T3Api, o: T3Outgoing): T3Failure? {
        val file = File(o.payload ?: return null)
        val payload = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        val thread = payload.optString("threadId")
        val request = payload.optString("requestId")
        return try {
            when (payload.optString("type")) {
                "approval" -> api.approve(thread, request, payload.optString("decision"), o.environmentId, payload.optString("note").takeIf { it.isNotBlank() })
                "answers" -> {
                    val body = payload.getJSONObject("body")
                    val files = payload.optJSONObject("files") ?: JSONObject()
                    val answers = body.getJSONArray("answers")
                    for (i in 0 until answers.length()) {
                        val answer = answers.getJSONObject(i)
                        val list = files.optJSONArray(answer.optString("questionId")) ?: continue
                        val ids = JSONArray()
                        for (j in 0 until list.length()) {
                            val added = T3Added.of(list.getJSONObject(j)) ?: continue
                            val local = File(added.path ?: "")
                            if (!local.isFile) throw T3Failure(400, app.getString(R.string.t3p_file_gone, added.name))
                            ids.put(api.uploadAttachment(o.environmentId, added.name, added.mimeType.ifBlank { T3Files.guessMime(added.name) }, local.length()) { out ->
                                local.inputStream().use { it.copyTo(out) }
                            }.id)
                        }
                        if (ids.length() > 0) answer.put("attachmentIds", ids)
                    }
                    api.answerBody(thread, request, body, o.environmentId)
                }
            }
            T3Sync.dropRequest(app, thread, request, discard = true)
            null
        } catch (e: T3Failure) {
            if (e.answered || e.status == 404 || e.status == 410) {
                T3Sync.dropRequest(app, thread, request, discard = true)
                return null
            }
            e
        }
    }
}
