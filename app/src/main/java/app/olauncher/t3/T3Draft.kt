package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

// The New update page's and the summary reply's draft, the queue of sends waiting for a machine, and the projects' hand-set
// order: pure rules and their JSON, no Android (tested in T3DraftTest). Storage is T3Drafts / T3Outbox.

/** One thing added to an update or reply: an image or file (a copy kept on the phone at [path]) or a skill ([name]) */
data class T3Added(val id: String, val kind: Kind, val name: String, val path: String? = null, val mimeType: String = "", val sizeBytes: Long = 0) {
    enum class Kind(val wire: String) {
        IMAGE("image"), FILE("file"), SKILL("skill");

        companion object {
            fun of(wire: String?) = entries.firstOrNull { it.wire == wire }
        }
    }

    val isSkill get() = kind == Kind.SKILL

    fun json(): JSONObject = JSONObject().put("id", id).put("kind", kind.wire).put("name", name).apply {
        path?.let { put("path", it) }
        if (mimeType.isNotEmpty()) put("mimeType", mimeType)
        if (sizeBytes > 0) put("sizeBytes", sizeBytes)
    }

    companion object {
        fun of(o: JSONObject): T3Added? {
            val kind = Kind.of(o.optString("kind")) ?: return null
            val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return null
            val name = o.optString("name").takeIf { it.isNotEmpty() } ?: return null
            val path = o.optString("path").takeIf { it.isNotEmpty() }
            if (kind != Kind.SKILL && path == null) return null
            return T3Added(id, kind, name, path, o.optString("mimeType"), o.optLong("sizeBytes"))
        }
    }
}

/**
 * What's typed and chosen and not sent yet: [text], the [added] images, files and skills (in the order added), the machine
 * ([environmentId], null = the project's default), the agent ([model], null = the default there), [size] and [quizFirst].
 */
data class T3Draft(
    val text: String = "",
    val added: List<T3Added> = emptyList(),
    val environmentId: String? = null,
    val model: T3Model? = null,
    val size: T3Size = T3Size.AUTO,
    val quizFirst: Boolean = false,
) {
    val isEmpty get() = text.isBlank() && added.isEmpty() && environmentId == null && model == null && size == T3Size.AUTO && !quizFirst

    /** Something to send: text, or something added (the text may be empty then) */
    val canSend get() = text.isNotBlank() || added.isNotEmpty()

    val files get() = added.filter { !it.isSkill }
    val skills get() = added.filter { it.isSkill }.map { it.name }

    /** [item] added at the end; a skill already there isn't added twice */
    fun plus(item: T3Added): T3Draft = if (item.isSkill && item.name in skills) this else copy(added = added + item)

    fun minus(id: String): T3Draft = copy(added = added.filterNot { it.id == id })

    /** [other] put after this one: texts joined by a blank line, items after these (a sent draft coming back onto a new one) */
    fun merged(other: T3Draft): T3Draft {
        if (isEmpty) return other
        val joined = listOf(text.trim(), other.text.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")
        return copy(text = joined, added = other.added.fold(this) { d, a -> d.plus(a) }.added,
            quizFirst = quizFirst || other.quizFirst)
    }

    /** The added text [words]: after what's there, a space or a blank line apart */
    fun withText(words: String): T3Draft {
        val w = words.trim()
        if (w.isEmpty()) return this
        val now = text.trimEnd()
        return copy(text = if (now.isEmpty()) w else "$now\n\n$w")
    }

    fun json(): JSONObject = JSONObject().put("text", text).put("added", JSONArray(added.map { it.json() })).apply {
        environmentId?.let { put("environmentId", it) }
        model?.let { put("model", JSONObject().put("instanceId", it.instanceId).put("model", it.model).apply { it.label?.let { l -> put("label", l) } }) }
        if (size != T3Size.AUTO) put("size", size.wire)
        if (quizFirst) put("quizFirst", true)
    }

    companion object {
        /** Up to this many images and files go with one update or reply (skills don't count) */
        const val MAX_FILES = 10

        const val MAX_IMAGE_BYTES = 10L * 1024 * 1024
        const val MAX_FILE_BYTES = 50L * 1024 * 1024

        fun of(o: JSONObject?): T3Draft {
            o ?: return T3Draft()
            val added = o.optJSONArray("added")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(T3Added::of) } }.orEmpty()
            return T3Draft(
                text = o.optString("text"),
                added = added,
                environmentId = o.optString("environmentId").takeIf { it.isNotEmpty() },
                model = T3Models.model(o.optJSONObject("model")),
                size = T3Size.of(o.optString("size").takeIf { it.isNotEmpty() }),
                quizFirst = o.optBoolean("quizFirst", false),
            )
        }
    }
}

/** Why something can't be added: [TOO_MANY] past [T3Draft.MAX_FILES], [TOO_LARGE] past the size limit */
enum class T3AddRefusal { TOO_MANY, TOO_LARGE }

object T3DraftRules {

    /** Whether one more file may be added to [draft] ([bytes] its size, [image] after shrinking); null = yes */
    fun refusal(draft: T3Draft, bytes: Long, image: Boolean): T3AddRefusal? = when {
        draft.files.size >= T3Draft.MAX_FILES -> T3AddRefusal.TOO_MANY
        bytes > (if (image) T3Draft.MAX_IMAGE_BYTES else T3Draft.MAX_FILE_BYTES) -> T3AddRefusal.TOO_LARGE
        else -> null
    }

    /**
     * The amber line under the title: every choice that isn't the default, then how many things are added, e.g.
     * "Quiz · Mac · Opus · Large · 2 added", or just "2 added"; null when there's nothing to say. [machine] is the chosen
     * machine's name when it isn't the default one; [agent] the chosen agent's label when it isn't the default.
     */
    fun line(draft: T3Draft, machine: String?, agent: String?, words: T3LineWords): String? {
        val parts = listOfNotNull(
            words.quiz.takeIf { draft.quizFirst },
            machine?.takeIf { it.isNotBlank() },
            agent?.let { agentName(it) }?.takeIf { it.isNotBlank() },
            words.size(draft.size).takeIf { draft.size != T3Size.AUTO },
            draft.added.size.takeIf { it > 0 }?.let(words.added),
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** An agent's label made short for the line: "Claude Opus 5.5" → "Opus", "Gemini 4 Neon" → "Neon", "gpt-5" stays */
    fun agentName(label: String): String {
        val words = label.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2) return label.trim()
        val kept = words.filterIndexed { i, w -> !(i == 0 && w.lowercase() in PROVIDERS) && w.any { it.isLetter() } }
        return kept.ifEmpty { words }.joinToString(" ")
    }

    private val PROVIDERS = setOf("claude", "gemini", "chatgpt", "openai", "gpt")

    /**
     * Skills shown in the hand-set [order] (names), then the rest in the order the machine sent (by name). Names in [order]
     * the machine doesn't have are skipped.
     */
    fun <T> ordered(items: List<T>, order: List<String>, key: (T) -> String): List<T> {
        val byKey = items.associateBy(key)
        val first = order.mapNotNull { byKey[it] }.distinct()
        return first + items.filter { it !in first }
    }

    /** [order] with [moved] (the keys of a list just reordered) put in their new order, keys not in it kept where they were */
    fun reordered(order: List<String>, moved: List<String>): List<String> {
        val rest = order.filter { it !in moved }
        return moved + rest
    }

    /** The key a project is known by in the hand-set order ([T3ProjectOrder.key], the same on every machine) */
    fun projectKey(p: T3Project): String = T3ProjectOrder.key(p)

    /** Skills of [draft] the machine doesn't have ([have]); a list from an offline machine drops none */
    fun skillsMissing(draft: T3Draft, have: T3SkillList): List<String> =
        if (have.offline) emptyList() else draft.skills.filter { s -> have.skills.none { it.name == s } }
}

/** The words of the amber line: Quiz me first's, a size's and "N added" */
class T3LineWords(val quiz: String, val size: (T3Size) -> String, val added: (Int) -> String)

/** Where a send waiting in the queue stands */
enum class T3OutState(val wire: String) {
    /** Being sent right now (or was, when the app stopped: sent again) */
    SENDING("sending"),
    /** Its machine was offline: sent again when the inbox refreshes, the app comes to the front or the network returns */
    WAITING("waiting"),
    /** Refused (a 4xx): not tried again; tapping it reopens the draft */
    NOT_SENT("notSent");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: WAITING
    }
}

/**
 * An update or a reply on its way: [id] is its clientRequestId (the same on every retry, so a retried update starts one
 * thread). An update has [projectId] (on [environmentId]); a reply [threadId]. [draftKey] is the draft it came from and goes
 * back to. [title] names its row; [machine] is [environmentId]'s name ("" unknown). [error] is why it wasn't sent.
 */
data class T3Outgoing(
    val id: String,
    val reply: Boolean,
    val draftKey: String,
    val title: String,
    val draft: T3Draft,
    val environmentId: String?,
    val machine: String = "",
    val projectId: String? = null,
    val projectTitle: String = "",
    val iconId: String? = null,
    val threadId: String? = null,
    val itemKey: String? = null,
    val state: T3OutState = T3OutState.SENDING,
    val error: String? = null,
    val at: Long = 0,
    /** Sent from the quick sheet (a reply goes back to its draft, not the sheet's, but is remembered as sent here) */
    val fromSheet: Boolean = false,
    val payload: String? = null,
    val assistant: Boolean = false,
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("reply", reply).put("draftKey", draftKey).put("title", title)
        .put("draft", draft.json()).put("machine", machine).put("projectTitle", projectTitle).put("state", state.wire).put("at", at).apply {
            if (fromSheet) put("fromSheet", true)
            if (assistant) put("assistant", true)
            payload?.let { put("payload", it) }
            environmentId?.let { put("environmentId", it) }
            projectId?.let { put("projectId", it) }
            iconId?.let { put("iconId", it) }
            threadId?.let { put("threadId", it) }
            itemKey?.let { put("itemKey", it) }
            error?.let { put("error", it) }
        }

    companion object {
        fun of(o: JSONObject): T3Outgoing? {
            val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return null
            val reply = o.optBoolean("reply", false)
            fun str(name: String) = o.optString(name).takeIf { it.isNotEmpty() }
            val payload = str("payload")
            val assistant = o.optBoolean("assistant", false)
            if (!assistant && payload == null && reply && str("threadId") == null) return null
            if (!assistant && payload == null && !reply && str("projectId") == null) return null
            return T3Outgoing(id, reply, str("draftKey") ?: return null, o.optString("title"), T3Draft.of(o.optJSONObject("draft")),
                str("environmentId"), o.optString("machine"), str("projectId"), o.optString("projectTitle"), str("iconId"), str("threadId"),
                str("itemKey"), T3OutState.of(str("state")), str("error"), o.optLong("at"), o.optBoolean("fromSheet", false), payload, assistant)
        }

        fun list(json: String?): List<T3Outgoing> = runCatching {
            val a = JSONArray(json ?: "[]")
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::of) }
        }.getOrDefault(emptyList())

        fun listJson(list: List<T3Outgoing>): String = JSONArray(list.map { it.json() }).toString()
    }
}

/** What becomes of a send after an answer */
enum class T3SendOutcome {
    /** Gone through: the entry and its files go */
    SENT,
    /** Its machine (or the PC) can't be reached: it waits in the queue */
    WAIT,
    /** Refused: a first send's draft comes back; a queued one becomes Not sent */
    REFUSED,
}

/** The queue's rules */
object T3Queue {

    /**
     * What a send's answer means. A first send (from the page) queues only on 503 (its machine offline); anything else
     * failing brings the draft back. A queued send keeps waiting through 503s, the PC being unreachable and sign-in
     * trouble, and stops on a refusal (a 4xx).
     */
    fun outcome(status: Int?, queued: Boolean, unreachableWaits: Boolean = false): T3SendOutcome = when {
        status == null -> T3SendOutcome.SENT
        status == 503 -> T3SendOutcome.WAIT
        // The quick sheet closes at once: the PC being out of reach queues it too (resolution 4)
        unreachableWaits && status == 0 -> T3SendOutcome.WAIT
        !queued -> T3SendOutcome.REFUSED
        status == 0 || status == 401 || status == 403 || status == 408 || status == 429 || status >= 500 -> T3SendOutcome.WAIT
        else -> T3SendOutcome.REFUSED
    }

    /** The rows at the top of the Inbox: newest first */
    fun rows(list: List<T3Outgoing>): List<T3Outgoing> = list.sortedByDescending { it.at }

    /** Those to send now, oldest first: waiting, and any left "sending" when the app stopped ([inFlight] are being sent) */
    fun due(list: List<T3Outgoing>, inFlight: Set<String>): List<T3Outgoing> =
        list.filter { it.state != T3OutState.NOT_SENT && it.id !in inFlight }.sortedBy { it.at }

    /** A row's hint: "Waiting for Mac", "Waiting" (machine unknown), "Not sent" */
    fun hint(o: T3Outgoing, words: T3QueueWords, restarting: Boolean = false): String = when {
        o.state == T3OutState.NOT_SENT -> words.notSent
        restarting -> words.sendsAfterRestart
        else -> o.machine.takeIf { it.isNotBlank() }?.let(words.waitingFor) ?: words.waiting
    }

    /** A row's name: a reply's thread, else the update's first line, else its project */
    fun name(o: T3Outgoing): String = if (o.reply) o.title.ifBlank { o.projectTitle }
    else o.draft.text.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(80) ?: o.projectTitle.ifBlank { o.title }

    /**
     * The project a queued update is for: by its [T3Outgoing.projectId], which may be the project's id on any of its machines
     * (the quick sheet's sends too, whose draft isn't the project's), else by its draft's key (New update's drafts are keyed by
     * the project's id). Replies have none.
     */
    fun projectOf(o: T3Outgoing, projects: List<T3Project>): T3Project? {
        if (o.reply) return null
        val ids = listOfNotNull(o.projectId, o.draftKey).filter { it.isNotBlank() }
        for (id in ids) projects.firstOrNull { p -> p.id == id || p.machines.any { it.projectId == id } }?.let { return it }
        return null
    }

    /** The machines a queued update could move to: its project's others */
    fun otherMachines(o: T3Outgoing, projects: List<T3Project>): List<T3ProjectMachine> =
        projectOf(o, projects)?.machines.orEmpty().filter { it.environmentId != o.environmentId }

    /** [o] moved to [machine] (environment [env], the project's id there [projectId]): the agent goes back to the default */
    fun switched(o: T3Outgoing, env: String, machine: String, projectId: String): T3Outgoing =
        o.copy(environmentId = env, machine = machine, projectId = projectId, draft = o.draft.copy(environmentId = env, model = null),
            state = T3OutState.WAITING, error = null)
}

/** The words of a queued row's hint */
class T3QueueWords(val waitingFor: (String) -> String, val waiting: String, val notSent: String, val sendsAfterRestart: String = waiting)

/** A finished update's text cut at its headings, for Summary cards = Per heading */
object T3Sections {
    private val HEADING = Regex("^ {0,3}#{1,6}\\s+(.*?)\\s*#*\\s*$")
    private val FENCE = Regex("^ {0,3}(```|~~~).*")

    /** (heading, body) pairs: the text before the first heading has a null heading (left out when empty); headings in code stay text */
    fun split(markdown: String): List<Pair<String?, String>> {
        val out = ArrayList<Pair<String?, String>>()
        var title: String? = null
        val body = StringBuilder()
        var fenced = false
        fun flush() {
            val text = body.toString().trim('\n')
            if (title != null || text.isNotBlank()) out += title to text
            body.setLength(0)
        }
        for (line in markdown.lines()) {
            if (FENCE.matches(line)) fenced = !fenced
            val h = if (fenced) null else HEADING.matchEntire(line)
            if (h != null) {
                flush()
                title = T3Markdown.oneLine(h.groupValues[1]).ifBlank { h.groupValues[1].trim() }
            } else body.append(line).append('\n')
        }
        flush()
        return out
    }
}

object T3ItemJson {
    fun of(i: T3Item): JSONObject = JSONObject().put("id", i.id).put("kind", i.kind.wire).put("threadId", i.threadId)
        .put("projectId", i.projectId).put("projectTitle", i.projectTitle).put("threadTitle", i.threadTitle).put("at", i.at)
        .put("key", i.key).put("machine", i.machine).put("offline", i.offline).apply {
            i.turnId?.let { put("turnId", it) }
            i.message?.let { put("message", it) }
            i.needsYou?.let { put("needsYou", it) }
            i.reason?.let { put("reason", it) }
            i.environmentId?.let { put("environmentId", it) }
            i.iconId?.let { put("iconId", it) }
            i.shortMessage?.let { put("shortMessage", it) }
            if (i.ongoing) put("ongoing", true)
            i.userMessage?.let { put("userMessage", it) }
            i.media?.let { put("media", T3ReplyMedia.toJson(it)) }
            i.model?.let { m -> put("model", JSONObject().put("instanceId", m.instanceId).put("model", m.model).apply { m.label?.let { put("label", it) } }) }
            i.requestId?.let { put("requestId", it) }
            i.label?.let { put("label", it) }
            i.url?.let { put("url", it) }
            i.placeholder?.let { put("placeholder", it) }
            i.delivery?.let { put("delivery", it) }
            i.approvalKind?.let { put("approvalKind", it) }
            i.summary?.let { put("summary", it) }
            i.detail?.let { put("detail", it) }
            if (i.canAlwaysAllow) put("canAlwaysAllow", true)
            if (i.fields.isNotEmpty()) put("fields", org.json.JSONArray(i.fields.map { f ->
                JSONObject().put("name", f.name).put("secret", f.secret).apply {
                    f.label?.let { put("label", it) }
                    f.placeholder?.let { put("placeholder", it) }
                }
            }))
            if (i.kind == T3Kind.YESNO) i.quiz?.let { q -> put("quiz", yesNoJson(q)) }
        }

    private fun yesNoJson(q: T3Quiz): JSONObject = JSONObject().put("yesNo", true).apply {
        q.title?.let { put("title", it) }
        q.detail?.let { put("detail", it) }
        put("questions", org.json.JSONArray(q.questions.map { question ->
            JSONObject().put("id", question.id).put("header", question.header).put("question", question.question)
                .put("options", org.json.JSONArray(question.options.map { o -> JSONObject().put("id", o.id).put("label", o.label) }))
        }))
    }
}
