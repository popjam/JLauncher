package app.olauncher.t3

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class T3Failure(val status: Int, message: String, val reason: String? = null, val until: String? = null) : Exception(message) {
    val restarting get() = status == 503 && reason == RESTARTING

    /** Already answered elsewhere (409) */
    val answered get() = status == 409

    /** The item's machine can't be reached from the PC (503): answering waits until it's back, the answers are kept */
    val ownerOffline get() = status == 503

    val agentStopped get() = status == 410

    val unauthorized get() = status == 401

    /** Too large for the server (413) */
    val tooLarge get() = status == 413

    /** Refused for good (a 4xx other than sign-in): a queued send stops retrying */
    val refused get() = status in 400..499 && !unauthorized && status != 408 && status != 429

    /** The PC can't be reached (off, no network, the official app running instead) */
    val offline get() = status == 0 || status == 404 || status in 502..504

    companion object {
        const val RESTARTING = "restarting"

        fun of(status: Int, body: String) =
            T3Failure(status, T3Models.errorOf(body) ?: "HTTP $status", T3Models.reasonOf(body), T3Models.untilOf(body))
    }
}

fun T3Failure.machineWords(context: Context, machine: String?): String = context.getString(
    if (restarting) app.olauncher.R.string.t3_machine_restarting else app.olauncher.R.string.t3_machine_offline, machine?.ifBlank { null } ?: "T3")

/** The JLauncher build T3 Mod publishes: its hash and size */
class T3AppInfo(val sha256: String, val size: Long, val tested: Boolean = false, val commitAt: String? = null)

/** A reply's picture or file as it arrives: its type, length (-1 unknown) and whether the computer shrank it */
class T3MediaBody(val contentType: String, val length: Long, val resized: Boolean)

/** A mockup's raw body with its content type */
class T3Body(val contentType: String, val bytes: ByteArray)

/**
 * The phone API of T3 Mod (Settings › Mods › JLauncher), `<server>/api/mods/jlauncher-quiz`: JSON in and out,
 * a bearer token on every call but [pair]. Every call blocks and throws [T3Failure]: call it off the main thread.
 */
class T3Api(server: String, private val token: String? = null, private val connectMs: Int = CONNECT_MS,
            private val answered: () -> Unit = {}) {

    private val base = base(server)

    companion object {
        const val PATH = "/api/mods/jlauncher-quiz"
        private const val CONNECT_MS = 5_000
        private const val READ_MS = 20_000
        private const val LINE_READ_MS = 240_000
        private const val RECEIPT_MS = 4_000
        private const val UPLOAD_READ_MS = 120_000
        private const val USAGE_READ_MS = 50_000
        private const val LIVE_READ_MS = 100_000

        /** [server] (an address or URL, as the QR gives it) as the API's base: no trailing slash, the path added once */
        fun base(server: String): String {
            val s = server.trim().trimEnd('/')
            val withScheme = if (s.startsWith("http://") || s.startsWith("https://")) s else "http://$s"
            return if (withScheme.endsWith(PATH)) withScheme else withScheme + PATH
        }

        private val writesNow = java.util.concurrent.atomic.AtomicInteger()

        val writing get() = writesNow.get() > 0

        fun from(context: Context): T3Api? {
            val store = T3Store(context)
            val url = store.server ?: return null
            val token = store.token ?: return null
            return T3Api(url, token, answered = app.olauncher.helper.Reach::serverAnswered)
        }

        /** What the QR holds: `t3jl://pair?url=<base>&code=<code>`; null when [text] isn't one */
        fun parsePairing(text: String): Pair<String, String>? {
            val t = text.trim()
            if (!t.startsWith("t3jl://pair", ignoreCase = true)) return null
            val query = t.substringAfter('?', "")
            val params = query.split('&').mapNotNull { part ->
                val key = part.substringBefore('=', "")
                if (key.isEmpty()) null else key to java.net.URLDecoder.decode(part.substringAfter('=', ""), "UTF-8")
            }.toMap()
            val url = params["url"]?.takeIf { it.isNotBlank() } ?: return null
            val code = params["code"]?.takeIf { it.isNotBlank() } ?: return null
            return url to code
        }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        /** "?env=<id>" for a thread call to the item's machine; nothing without one (the server looks the item up) */
        fun envQuery(env: String?): String = env?.takeIf { it.isNotBlank() }?.let { "?env=${enc(it)}" }.orEmpty()

        /** "a=1&b=2" of the pairs that have a value */
        fun query(vararg pairs: Pair<String, String?>): String =
            pairs.filter { !it.second.isNullOrBlank() }.joinToString("&") { "${it.first}=${enc(it.second!!)}" }
    }

    /** `POST /pair`: trades the one-time [code] for this phone's token */
    fun pair(code: String, deviceName: String): String {
        val body = JSONObject().put("code", code).put("deviceName", deviceName)
        val reply = JSONObject(call("POST", "/pair", body.toString(), auth = false))
        return reply.optString("token").takeIf { it.isNotEmpty() } ?: throw T3Failure(0, "No token")
    }

    /** `PUT /device`: the push token for this session */
    fun pushReceived(pushId: String, priority: Int?, originalPriority: Int?) {
        val body = JSONObject().put("pushId", pushId)
        if (priority != null) body.put("priority", priority)
        if (originalPriority != null) body.put("originalPriority", originalPriority)
        raw("POST", "/push/received", body.toString(), timeoutMs = RECEIPT_MS)
    }

    fun putDevice(fcmToken: String, replyBubble: Boolean) {
        call("PUT", "/device", JSONObject().put("fcmToken", fcmToken).put("replyBubble", replyBubble).toString())
    }

    /** `DELETE /device`: signs this phone out (its session is revoked) */
    fun signOut() {
        call("DELETE", "/device")
    }

    fun projects(): List<T3Project> = T3Models.projects(projectsJson())

    /** `GET /projects`: the projects grouped across machines, with the machines */
    fun projectList(): T3ProjectList = T3Models.projectList(projectsJson())

    /** `GET /models`: [env]'s models and [projectId]'s default there; 503 when that machine is offline */
    fun models(env: String?, projectId: String): T3ModelList =
        T3Models.models(call("GET", "/models?${query("env" to env, "project" to projectId)}"))

    /** `GET /skills`: [env]'s skills (the PC's own, marked offline, when it is offline) */
    fun skills(env: String?, projectId: String): T3SkillList =
        T3Models.skills(call("GET", "/skills?${query("env" to env, "project" to projectId)}"))

    /**
     * `POST /attachments`: uploads one file to [env] as it is read ([write] writes exactly [length] bytes; the file is never held
     * in memory). [T3Failure.tooLarge] over the limit (images 10 MB, files 50 MB); 503 when that machine is offline.
     */
    fun uploadAttachment(env: String?, name: String, mimeType: String, length: Long, write: (java.io.OutputStream) -> Unit): T3Attachment {
        val conn = try {
            (URL("$base/attachments${envQuery(env)}").openConnection() as HttpURLConnection)
        } catch (e: Exception) {
            throw T3Failure(0, e.message ?: "Bad address")
        }
        writesNow.incrementAndGet()
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = connectMs
            conn.readTimeout = UPLOAD_READ_MS
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(length)
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Content-Type", mimeType.ifBlank { "application/octet-stream" })
            conn.setRequestProperty("X-File-Name", enc(name).replace("+", "%20"))
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            conn.outputStream.use(write)
            val status = conn.responseCode
            heard(status)
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
            if (status !in 200..299) throw T3Failure.of(status, text)
            return T3Models.attachment(text)
        } catch (e: T3Failure) {
            throw e
        } catch (e: Exception) {
            throw T3Failure(0, e.message ?: "Can't reach T3")
        } finally {
            writesNow.decrementAndGet()
            conn.disconnect()
        }
    }

    /** `POST /updates` with machine, agent, skills, attachments and Quiz me first */
    fun start(request: T3UpdateRequest): T3Started = T3Models.started(call("POST", "/updates", T3Models.updateJson(request).toString()))

    /** `POST /threads/{id}/reply`: continues a thread on its machine; 404 gone, 409 busy with another model, 503 offline */
    fun reply(threadId: String, env: String?, request: T3ReplyRequest) {
        call("POST", "/threads/${enc(threadId)}/reply${envQuery(env)}", T3Models.replyJson(request).toString())
    }

    fun renameThread(threadId: String, env: String?, title: String) {
        call("POST", "/threads/${enc(threadId)}/title${envQuery(env)}", JSONObject().put("title", title).toString())
    }

    fun renameProject(project: T3Project, title: String) {
        val machines = org.json.JSONArray(project.machines.map { JSONObject().put("environmentId", it.environmentId).put("projectId", it.projectId) })
        call("POST", "/projects/rename", JSONObject().put("title", title).put("machines", machines).toString())
    }

    /** `GET /projects` as the server sent it */
    fun projectsJson(): String = call("GET", "/projects")

    fun statsJson(env: String? = null, maxAgeSeconds: Long? = null): String =
        call("GET", "/stats?${query("env" to env, "maxAge" to maxAgeSeconds?.toString())}".removeSuffix("?"))

    fun statsHistoryJson(env: String, measure: String, range: String): String =
        call("GET", "/stats/history?${query("env" to env, "measure" to measure, "range" to range)}")

    fun numbersJson(maxAgeSeconds: Long): String = call("GET", "/numbers?maxAge=$maxAgeSeconds")

    fun usageJson(provider: String?, refresh: Boolean): String {
        val query = listOfNotNull(if (refresh) "refresh=1" else null, provider?.let { "provider=${enc(it)}" }).joinToString("&")
        return call("GET", "/usage" + (if (query.isEmpty()) "" else "?$query"), readMs = USAGE_READ_MS)
    }

    fun usageReset(provider: String, creditId: String?): String =
        call("POST", "/usage/reset", JSONObject().put("provider", provider).apply { creditId?.let { put("creditId", it) } }.toString(),
            readMs = UPLOAD_READ_MS)

    /** `POST /updates`: starts a thread; its id */
    fun startUpdate(projectId: String, text: String, size: T3Size): String =
        JSONObject(call("POST", "/updates", T3Models.updateJson(projectId, text, size).toString())).optString("threadId")

    fun inbox(): List<T3Item> = T3Models.inbox(inboxJson())

    /** The inbox as the server sent it (what [T3Sync] keeps) */
    fun inboxJson(): String = call("GET", "/inbox?chat=1")

    /** `GET …/mockups/{id}`: the picture's raw body */
    fun mockup(threadId: String, requestId: String, mockupId: String, env: String? = null): T3Body =
        raw("GET", "/quizzes/${enc(threadId)}/${enc(requestId)}/mockups/${enc(mockupId)}${envQuery(env)}", null)

    /** `POST …/answers`; [T3Failure.answered] when it was answered elsewhere first */
    fun answer(threadId: String, requestId: String, answers: List<T3Answer>, env: String? = null) {
        call("POST", "/quizzes/${enc(threadId)}/${enc(requestId)}/answers${envQuery(env)}", T3Models.answersJson(answers).toString())
    }

    fun answerBody(threadId: String, requestId: String, body: JSONObject, env: String? = null) {
        call("POST", "/quizzes/${enc(threadId)}/${enc(requestId)}/answers${envQuery(env)}", body.toString())
    }

    /** `POST …/shuffle`: more options for one question; they show up in the next [inbox] */
    fun shuffle(threadId: String, requestId: String, questionId: String, steer: String?, env: String? = null, kind: String = T3PendingShuffle.SHUFFLE) {
        call("POST", "/quizzes/${enc(threadId)}/${enc(requestId)}/shuffle${envQuery(env)}", T3Models.shuffleJson(questionId, steer, kind).toString())
    }

    fun progress(threadId: String, requestId: String, answers: List<T3ProgressAnswer>, env: String? = null) {
        call("POST", "/quizzes/${enc(threadId)}/${enc(requestId)}/progress${envQuery(env)}", T3Models.progressJson(answers).toString())
    }

    fun approve(threadId: String, requestId: String, decision: String, env: String? = null, note: String? = null) {
        call("POST", "/approvals/${enc(threadId)}/${enc(requestId)}${envQuery(env)}", T3Requests.approvalBody(decision, note).toString())
    }

    fun answerSecret(threadId: String, requestId: String, body: String, env: String? = null) {
        raw("POST", "/secrets/${enc(threadId)}/${enc(requestId)}${envQuery(env)}", body)
    }

    /** `POST /read/{threadId}`: marks a done or stopped turn read, on every phone */
    fun markRead(threadId: String, turnId: String, env: String? = null) {
        call("POST", "/read/${enc(threadId)}${envQuery(env)}", JSONObject().put("turnId", turnId).toString())
    }

    /** `POST /items/snooze`: snoozes the item [key] for [minutes], or wakes it (null) */
    fun updatesJson(): String = call("GET", "/updates")

    fun updateOrder(ids: List<String>) {
        call("POST", "/updates/order", JSONObject().put("ids", org.json.JSONArray(ids)).toString())
    }

    fun updateControl(threadId: String, env: String?, action: String, at: String? = null) {
        call("POST", "/updates/control${envQuery(env)}", JSONObject().put("threadId", threadId).put("action", action).apply { at?.let { put("at", it) } }.toString())
    }

    fun waitAct(id: String, env: String?, action: String) {
        call("POST", "/waits/${enc(id)}${envQuery(env)}", JSONObject().put("action", action).toString())
    }

    fun buildAct(leaseId: String, env: String?, action: String) {
        call("POST", "/builds/${enc(leaseId)}${envQuery(env)}", JSONObject().put("action", action).toString())
    }

    fun oldMailJson(): String = call("GET", "/inbox/old")

    fun oldUnread(threadId: String, turnId: String, env: String?) {
        call("POST", "/old/unread/${enc(threadId)}${envQuery(env)}", JSONObject().put("turnId", turnId).toString())
    }

    fun oldRemove(threadId: String, turnId: String, env: String?) {
        call("POST", "/old/remove/${enc(threadId)}${envQuery(env)}", JSONObject().put("turnId", turnId).toString())
    }

    fun snooze(key: String, minutes: Int?) {
        call("POST", "/items/snooze", JSONObject().put("key", key).put("minutes", minutes ?: JSONObject.NULL).toString())
    }

    fun drop(key: String) {
        call("POST", "/items/drop", JSONObject().put("key", key).toString())
    }

    fun dismiss(key: String) {
        call("POST", "/items/dismiss", JSONObject().put("key", key).toString())
    }

    fun assistantJson(): String = call("GET", "/assistant")

    fun assistantLive(opened: (HttpURLConnection) -> Unit): java.io.InputStream {
        val conn = try {
            (URL("$base/assistant/live").openConnection() as HttpURLConnection)
        } catch (e: Exception) {
            throw T3Failure(0, e.message ?: "Bad address")
        }
        try {
            conn.connectTimeout = connectMs
            conn.readTimeout = LIVE_READ_MS
            conn.setRequestProperty("Accept", "text/event-stream")
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            opened(conn)
            val status = conn.responseCode
            heard(status)
            if (status != 200) {
                val body = conn.errorStream?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
                throw T3Failure.of(status, body)
            }
            if (!T3Live.eventStream(conn.contentType)) throw T3Failure(status, "Not a live line")
            return conn.inputStream
        } catch (e: T3Failure) {
            conn.disconnect()
            throw e
        } catch (e: Exception) {
            conn.disconnect()
            throw T3Failure(0, e.message ?: "Can't reach T3")
        }
    }

    fun assistantLists(have: String?): String = call("GET", "/assistant/lists?" + query("have" to have))

    fun assistantListsAct(body: JSONObject): String = call("POST", "/assistant/lists", body.toString())

    fun assistantAvatar(name: String): String = call("GET", "/assistant/avatars?name=" + java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20"))

    fun almanac(since: String?): String = call("GET", "/assistant/almanac" + (since?.let { "?since=" + enc(it) } ?: ""))

    fun avatarBack(number: Int?): String = call("POST", "/assistant/avatar/back", JSONObject().put("number", number ?: JSONObject.NULL).toString())

    fun almanacCharacter(number: Int): String = call("GET", "/assistant/almanac/$number")

    fun avatarSound(id: String): T3Body = raw("GET", "/assistant/avatar-sound?id=${enc(id)}", null)

    fun assistantLine(ask: LineAsk): String = call("POST", "/assistant/line", ask.json().toString(), readMs = LINE_READ_MS)

    fun assistantSignals(body: String) {
        call("POST", "/assistant/signals", body)
    }

    fun assistantSend(text: String, clientRequestId: String, attachmentIds: List<String>, tapped: String? = null): String {
        val body = JSONObject().put("text", text).put("clientRequestId", clientRequestId)
        tapped?.let { body.put("tapped", it) }
        if (attachmentIds.isNotEmpty()) body.put("attachmentIds", org.json.JSONArray(attachmentIds))
        return call("POST", "/assistant/messages", body.toString())
    }

    fun assistantRead(upTo: String) {
        call("POST", "/assistant/read", JSONObject().put("upTo", upTo).toString())
    }

    fun assistantSnooze(minutes: Int?) {
        call("POST", "/assistant/snooze", JSONObject().put("minutes", minutes ?: JSONObject.NULL).toString())
    }

    fun assistantStyle(name: String) {
        call("POST", "/assistant/style", JSONObject().put("name", name).toString())
    }



    fun screen(id: String, body: ByteArray, contentType: String) {
        raw("POST", "/screen/${enc(id)}", null, bytes = body, type = contentType)
    }

    fun waitingJobsJson(): String = call("GET", "/waiting-jobs")

    fun removeWaitingJob(id: String): String = call("POST", "/waiting-jobs/remove", JSONObject().put("id", id).toString())

    fun testAlert(): String = call("POST", "/push/test", "{}")

    fun settingsJson(): String = call("GET", "/settings?pages=1")

    fun patchSettings(changes: Map<String, Any?>): String = call("PATCH", "/settings?pages=1", T3ServerSettingsRules.patch(changes).toString())

    /** `GET /inbox/settings`: the shared settings with the machines and projects they name */
    fun inboxSettingsJson(): String = call("GET", "/inbox/settings")

    /** `PATCH /inbox/settings` with only what changed; the whole new copy */
    fun patchInboxSettings(patch: JSONObject): String = call("PATCH", "/inbox/settings", patch.toString())

    /** `GET /app`: the published JLauncher build, or null when there is none */
    fun appInfo(): T3AppInfo? {
        val json = try {
            JSONObject(call("GET", "/app"))
        } catch (e: T3Failure) {
            if (e.status == 404) return null else throw e
        }
        return T3AppInfo(json.getString("sha256"), json.getLong("size"), json.optBoolean("tested", false),
            if (json.isNull("commitAt")) null else json.optString("commitAt").takeIf { it.isNotEmpty() })
    }

    fun appInstalled(sha256: String, points: List<String>, byItself: Boolean) {
        call("POST", "/app/installed", JSONObject().put("sha256", sha256).put("points", org.json.JSONArray(points)).put("byItself", byItself).toString())
    }

    /** `GET /app.apk`: hands the body to [read] as it arrives (too big to hold in memory) */
    fun downloadApp(read: (java.io.InputStream) -> Unit) {
        val conn = try {
            (URL("$base/app.apk").openConnection() as HttpURLConnection)
        } catch (e: Exception) {
            throw T3Failure(0, e.message ?: "Bad address")
        }
        try {
            conn.connectTimeout = connectMs
            conn.readTimeout = READ_MS
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            val status = conn.responseCode
            heard(status)
            if (status !in 200..299) throw T3Failure(status, "HTTP $status")
            conn.inputStream.use(read)
        } catch (e: T3AppUpdate.Stopped) {
            throw e
        } catch (e: T3Failure) {
            throw e
        } catch (e: Exception) {
            throw T3Failure(0, e.message ?: "Can't reach T3")
        } finally {
            conn.disconnect()
        }
    }

    /**
     * GET /media: one picture or file a reply shows ([source] as the manifest has it), handed to [read] as it arrives with its
     * type, length (-1 when unknown) and whether the computer shrank it ([maxPx]: longest edge, pictures only)
     */
    fun media(env: String?, threadId: String, turnId: String?, source: String, maxPx: Int?, read: (T3MediaBody, java.io.InputStream) -> Unit) {
        val q = query("env" to env, "thread" to threadId, "turn" to turnId, "path" to source, "maxPx" to maxPx?.toString())
        val conn = try {
            (URL("$base/media?$q").openConnection() as HttpURLConnection)
        } catch (e: Exception) {
            throw T3Failure(0, e.message ?: "Bad address")
        }
        try {
            conn.connectTimeout = connectMs
            conn.readTimeout = UPLOAD_READ_MS
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            val status = conn.responseCode
            heard(status)
            if (status !in 200..299) {
                val err = conn.errorStream?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
                throw T3Failure.of(status, err)
            }
            val body = T3MediaBody(conn.contentType.orEmpty(), conn.contentLengthLong, conn.getHeaderField("x-t3-resized") == "1")
            conn.inputStream.use { read(body, it) }
        } catch (e: T3Failure) {
            throw e
        } catch (e: Exception) {
            throw T3Failure(0, e.message ?: "Can't reach T3")
        } finally {
            conn.disconnect()
        }
    }

    private fun heard(status: Int) {
        if (status in 200..299 || status in 400..499 && status != 404) answered()
    }

    private fun call(method: String, path: String, body: String? = null, auth: Boolean = true, readMs: Int = READ_MS): String {
        val writes = method != "GET"
        if (writes) writesNow.incrementAndGet()
        try {
            return String(raw(method, path, body, auth, readMs = readMs).bytes, Charsets.UTF_8).ifBlank { "{}" }
        } finally {
            if (writes) writesNow.decrementAndGet()
        }
    }

    private fun raw(method: String, path: String, body: String?, auth: Boolean = true, timeoutMs: Int? = null, readMs: Int = READ_MS,
                    bytes: ByteArray? = null, type: String = "application/json"): T3Body {
        val conn = try {
            (URL(base + path).openConnection() as HttpURLConnection)
        } catch (e: Exception) {
            throw T3Failure(0, e.message ?: "Bad address")
        }
        try {
            try {
                conn.requestMethod = method
            } catch (_: java.net.ProtocolException) {
                // A connection that doesn't know PATCH sends it as a POST that says so
                conn.requestMethod = "POST"
                conn.setRequestProperty("X-HTTP-Method-Override", method)
            }
            conn.connectTimeout = timeoutMs ?: connectMs
            conn.readTimeout = timeoutMs ?: readMs
            conn.setRequestProperty("Accept", "application/json, */*")
            if (auth && token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            val sent = bytes ?: body?.toByteArray(Charsets.UTF_8)
            if (sent != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", type)
                conn.outputStream.use { it.write(sent) }
            }
            val status = conn.responseCode
            heard(status)
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val reply = stream?.use { s ->
                ByteArrayOutputStream().also { out -> s.copyTo(out) }.toByteArray()
            } ?: ByteArray(0)
            if (status !in 200..299) {
                throw T3Failure.of(status, String(reply, Charsets.UTF_8))
            }
            return T3Body(conn.contentType.orEmpty(), reply)
        } catch (e: T3Failure) {
            throw e
        } catch (e: Exception) {
            throw T3Failure(0, e.message ?: "Can't reach T3")
        } finally {
            conn.disconnect()
        }
    }
}
