package app.olauncher.t3

import org.json.JSONObject

object T3Requests {

    val KINDS = setOf(T3Kind.SECRET, T3Kind.YESNO, T3Kind.APPROVAL)
    const val NOTE_MAX = 2_000
    const val YES = "yes"
    const val NO = "no"

    fun isRequest(item: T3Item) = item.kind in KINDS && item.requestId != null

    fun pending(items: List<T3Item>, threadId: String): List<T3Item> = items.withIndex()
        .filter { it.value.threadId == threadId && isRequest(it.value) }
        .sortedWith(compareBy<IndexedValue<T3Item>> { T3Inbox.millis(it.value.at) ?: Long.MAX_VALUE }.thenBy { it.index })
        .map { it.value }

    fun pendingFor(items: List<T3Item>, threadId: String): T3Item? = pending(items, threadId).firstOrNull()

    fun body(item: T3Item): String? {
        val own = when (item.kind) {
            T3Kind.SECRET -> item.reason
            T3Kind.YESNO -> item.quiz?.detail
            T3Kind.APPROVAL -> item.detail?.takeIf { it != item.summary }
            else -> null
        }
        return own?.takeIf { it.isNotBlank() } ?: item.message?.takeIf { it.isNotBlank() }
    }

    fun question(item: T3Item): String? = item.quiz?.questions?.firstOrNull()?.question?.takeIf { it.isNotBlank() }

    fun fields(item: T3Item): List<T3SecretField> =
        item.fields.ifEmpty { listOf(T3SecretField("", null, null, secret = true)) }

    fun placeholder(item: T3Item, field: T3SecretField): String = when {
        item.fields.isEmpty() -> item.label?.takeIf { it.isNotBlank() } ?: item.placeholder?.takeIf { it.isNotBlank() }.orEmpty()
        else -> field.label?.takeIf { it.isNotBlank() } ?: field.placeholder?.takeIf { it.isNotBlank() } ?: field.name
    }

    fun note(text: String?): String? = text?.trim()?.takeIf { it.isNotEmpty() }?.take(NOTE_MAX)

    sealed class SecretBody {
        class Ready(val json: String) : SecretBody()
        data class Missing(val label: String?) : SecretBody()
    }

    fun secretBody(item: T3Item, values: List<String>, note: String?): SecretBody {
        val fields = fields(item)
        val blank = fields.indices.filter { !fields[it].optional && values.getOrNull(it).isNullOrBlank() }
        if (blank.isNotEmpty()) return SecretBody.Missing(if (fields.size == 1) placeholder(item, fields[0]).ifBlank { null } else null)
        val o = JSONObject().put("answer", "save")
        if (item.fields.isEmpty()) o.put("secret", values[0])
        else o.put("values", JSONObject().apply { fields.forEachIndexed { i, f -> values.getOrNull(i)?.takeIf { !f.optional || it.isNotBlank() }?.let { put(f.name, it) } } })
        note(note)?.let { o.put("note", it) }
        return SecretBody.Ready(o.toString())
    }

    fun declineBody(): String = JSONObject().put("answer", "decline").toString()

    fun yesNoAnswers(item: T3Item, pick: String?, note: String?): List<T3Answer> {
        val q = item.quiz?.questions?.firstOrNull()
        val qid = q?.id ?: "q"
        val optionId = pick?.let { p -> q?.options?.firstOrNull { it.id == p }?.id ?: p }
        return listOf(T3Answer(qid, T3Status.ANSWERED, picks = listOfNotNull(optionId?.let { T3Pick(it) }), customAnswer = note(note)))
    }

    fun approvalBody(decision: String, note: String?): JSONObject =
        JSONObject().put("decision", decision).apply { note(note)?.let { put("note", it) } }

    const val INSECURE_LINK = "insecure_link"

    enum class Outcome(val keeps: Boolean = false) {
        SENT, ALREADY, STOPPED, GONE, OFFLINE(true), FAILED(true), OUTDATED(true), INSECURE(true)
    }

    fun outcome(status: Int, message: String?, reason: String? = null): Outcome = when {
        status in 200..299 -> Outcome.SENT
        status == 0 || status == 503 -> Outcome.OFFLINE
        reason == "agent_stopped" -> Outcome.STOPPED
        reason == "already_answered" -> Outcome.ALREADY
        reason == "not_found" -> Outcome.GONE
        reason == "outdated" -> Outcome.OUTDATED
        reason == INSECURE_LINK -> Outcome.INSECURE
        status == 410 -> Outcome.STOPPED
        status == 409 -> closedReason(message)
        else -> Outcome.FAILED
    }

    fun closedReason(message: String?): Outcome {
        val m = message.orEmpty().lowercase()
        return when {
            "stopped" in m -> Outcome.STOPPED
            "already" in m || m == "answered" -> Outcome.ALREADY
            else -> Outcome.GONE
        }
    }

    fun safeForSecrets(server: String?, debug: Boolean): Boolean {
        val s = server?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (s.startsWith("https://", ignoreCase = true)) return true
        if (!s.startsWith("http://", ignoreCase = true) && s.contains("://")) return false
        val host = host(s) ?: return false
        if (host == "localhost" || host.endsWith(".ts.net")) return true
        if (debug && host == "10.0.2.2") return true
        ipv4(host)?.let { (a, b) -> return a == 127 || (a == 100 && b in 64..127) }
        val v6 = host.removePrefix("[").removeSuffix("]")
        if (v6 == "::1" || v6 == "0:0:0:0:0:0:0:1") return true
        return v6.startsWith("fd7a:115c:a1e0:")
    }

    fun needsVpn(server: String?, debug: Boolean): Boolean? {
        val s = server?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val host = host(s) ?: return null
        val ip = ipv4(host)
        return when {
            host.endsWith(".ts.net") || ip != null && ip.first == 100 && ip.second in 64..127 || host.startsWith("[fd7a:115c:a1e0:") -> true
            debug && host == "10.0.2.2" -> false
            s.startsWith("https://", ignoreCase = true) && ip == null -> false
            else -> null
        }
    }

    private fun host(url: String): String? {
        val rest = url.substringAfter("://", url).substringBefore('/').substringBefore('?').substringAfter('@')
        val host = if (rest.startsWith("[")) rest.substringBefore(']') + "]" else rest.substringBefore(':')
        return host.lowercase().takeIf { it.isNotEmpty() }
    }

    private fun ipv4(host: String): Pair<Int, Int>? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val n = parts.map { it.toIntOrNull()?.takeIf { v -> v in 0..255 } ?: return null }
        return n[0] to n[1]
    }
}
