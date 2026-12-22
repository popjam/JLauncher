package app.olauncher.t3

import android.content.Context
import app.olauncher.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

object T3HeldRules {

    fun refused(failure: T3Failure): Boolean = !T3Requests.outcome(failure.status, failure.message, failure.reason).keeps

    fun shown(o: T3Outgoing, inboxKeys: Set<String>): Boolean =
        o.payload == null || o.state == T3OutState.NOT_SENT || o.itemKey !in inboxKeys

    fun item(threadId: String, requestId: String, key: String?, environmentId: String?, machine: String?, title: String, iconId: String?): T3Item {
        val (project, thread) = T3NotifyRules.split(title)
        val id = key?.takeIf { it.isNotBlank() } ?: "$threadId/$requestId"
        return T3Item(id = id, kind = T3Kind.APPROVAL, threadId = threadId, projectId = "", projectTitle = project.orEmpty(), threadTitle = thread,
            at = "", requestId = requestId, key = id, environmentId = environmentId, machine = machine.orEmpty(), iconId = iconId)
    }
}

object T3Held {

    private const val DIR = "t3-held"

    private fun dir(app: Context) = File(app.filesDir, DIR).also { it.mkdirs() }

    fun holds(context: Context, environmentId: String? = null) = T3Restart.holds(context, environmentId)

    private fun entry(app: Context, item: T3Item, payload: JSONObject, files: List<T3Added>): T3Outgoing {
        val id = UUID.randomUUID().toString()
        val file = File(dir(app), "$id.json")
        val tmp = File(dir(app), "$id.tmp")
        tmp.writeText(payload.toString())
        if (!tmp.renameTo(file)) file.writeText(payload.toString())
        T3Outbox.dropHeld(app, item.key)
        return T3Outgoing(id, reply = false, draftKey = "held:$id", title = item.title, draft = T3Draft(added = files),
            environmentId = item.environmentId, machine = item.machine, projectTitle = item.projectTitle, iconId = item.iconId,
            threadId = item.threadId, itemKey = item.key, state = T3OutState.WAITING, at = System.currentTimeMillis(), payload = file.absolutePath)
    }

    private fun keep(app: Context, files: Map<String, List<T3Added>>): Map<String, List<T3Added>> = files.mapValues { (_, list) ->
        list.map { a ->
            val source = File(a.path ?: return@map a)
            val copy = File(T3Files.dir(app), "${UUID.randomUUID()}-${source.name.takeLast(80)}")
            if (source.isFile) runCatching { source.copyTo(copy) }.fold({ a.copy(path = copy.absolutePath) }, { a }) else a
        }
    }

    fun holdAnswers(app: Context, item: T3Item, answers: List<T3Answer>, loose: Map<String, List<T3Added>>, text: String? = null): T3Outgoing {
        val files = keep(app, loose)
        val payload = JSONObject().put("type", "answers").put("threadId", item.threadId).put("requestId", item.requestId.orEmpty())
            .put("body", T3Models.answersJson(answers))
            .put("files", JSONObject().also { o -> files.forEach { (q, list) -> o.put(q, JSONArray(list.map { it.json() })) } })
            .apply { text?.takeIf { it.isNotBlank() }?.let { put("text", it) } }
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

    private fun read(o: T3Outgoing): JSONObject? = o.payload?.let { path -> runCatching { JSONObject(File(path).readText()) }.getOrNull() }

    fun requestId(o: T3Outgoing): String? = read(o)?.optString("requestId")?.takeIf { it.isNotEmpty() }

    fun asReply(o: T3Outgoing): T3Outgoing? {
        val text = read(o)?.optString("text")?.takeIf { it.isNotBlank() } ?: return null
        val thread = o.threadId ?: return null
        val kept = o.draft.added.take(T3Draft.MAX_FILES)
        return o.copy(id = UUID.randomUUID().toString(), reply = true, draftKey = T3Drafts.replyKey(thread), draft = T3Draft(text = text, added = kept),
            state = T3OutState.SENDING, error = null, payload = null, at = System.currentTimeMillis())
    }

    fun deliver(app: Context, api: T3Api, o: T3Outgoing): T3Failure? {
        val payload = read(o) ?: return T3Failure(400, app.getString(R.string.t3_held_unreadable))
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
                else -> return T3Failure(400, app.getString(R.string.t3_held_unreadable))
            }
            T3Sync.dropRequest(app, thread, request, discard = true)
            null
        } catch (e: T3Failure) {
            if (!T3HeldRules.refused(e)) return e
            T3Sync.dropRequest(app, thread, request, discard = true)
            T3Failure(e.status, app.getString(when (T3Requests.outcome(e.status, e.message, e.reason)) {
                T3Requests.Outcome.ALREADY -> R.string.t3_already_answered
                T3Requests.Outcome.STOPPED -> R.string.t3r_agent_stopped
                else -> R.string.t3_item_gone
            }), e.reason)
        } catch (e: org.json.JSONException) {
            T3Failure(400, app.getString(R.string.t3_held_unreadable))
        }
    }
}
