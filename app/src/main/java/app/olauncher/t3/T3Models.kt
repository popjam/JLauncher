package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// The phone API's data (`<server>/api/mods/jlauncher-quiz`, the contract in the T3 Mod spec): read from and
// written to JSON with org.json, no other library. Shapes are stable: the quiz screens build on them.

/** What an Inbox item is about; [wire] is the API's `kind` */
enum class T3Kind(val wire: String) {
    QUIZ("quiz"), APPROVAL("approval"), STOPPED("stopped"), DONE("done");

    companion object {
        fun of(wire: String?): T3Kind? = entries.firstOrNull { it.wire == wire }
    }
}

/** A project in T3, for starting an update in it; [iconId] is its icon in the shared set (an older server sends none) */
data class T3Project(val id: String, val title: String, val iconId: String? = null)

/** The size an update is started with; [wire] is the API's `size`, [label] what the chip says */
enum class T3Size(val wire: String, val label: String) {
    AUTO("auto", "Auto"), SMALL("small", "Small"), MODERATE("moderate", "Moderate"), LARGE("large", "Large");
}

/** One picture an option shows: HTML drawn on the phone or an image, fetched on its own ([T3Api.mockup]) */
data class T3Mockup(val id: String, val kind: String, val mime: String, val bytes: Long, val width: Int?, val height: Int?, val alt: String?) {
    val isHtml get() = kind == "html"
}

data class T3Option(val id: String, val label: String, val description: String?, val recommended: Boolean, val mockupId: String?)

/** A question as Ultraquiz asks it; [options] are in the order sent, [ordered] in `displayOrder` when it names one */
data class T3Question(
    val id: String,
    val header: String,
    val question: String,
    val group: String?,
    val multiSelect: Boolean,
    val allowCustomAnswer: Boolean,
    val preselectedOptionIds: List<String>,
    val displayOrder: List<String>?,
    val options: List<T3Option>,
) {
    /** The options as they're shown: `displayOrder` first (ids it doesn't know are skipped), then any it left out */
    val ordered: List<T3Option>
        get() {
            val order = displayOrder?.takeIf { it.isNotEmpty() } ?: return options
            val byId = options.associateBy { it.id }
            val first = order.mapNotNull { byId[it] }
            return first + options.filter { o -> first.none { it.id == o.id } }
        }

    /** Whether any option has a picture (then the question gets option cards, not a row) */
    val hasMockups get() = options.any { it.mockupId != null }
}

/** A quiz: its questions, its pictures by id, the shuffles still being made, and the user's Ultraquiz settings */
data class T3Quiz(
    val title: String?,
    val questions: List<T3Question>,
    val mockups: Map<String, T3Mockup>,
    val pendingShuffles: List<String>,
    val shuffleAvailable: Boolean,
    val showRecommended: Boolean,
    val notes: Boolean,
    val youDecide: Boolean,
)

/**
 * One Inbox row. The fields after the common ones belong to its [kind]: a quiz has [requestId] and [quiz]; an
 * approval [requestId], [approvalKind], [summary], [detail] and [canAlwaysAllow]; stopped and done [turnId],
 * [message], [needsYou] and (stopped) [reason].
 */
data class T3Item(
    val id: String,
    val kind: T3Kind,
    val threadId: String,
    val projectId: String,
    val projectTitle: String,
    val threadTitle: String,
    val at: String,
    val requestId: String? = null,
    val quiz: T3Quiz? = null,
    val approvalKind: String? = null,
    val summary: String? = null,
    val detail: String? = null,
    val canAlwaysAllow: Boolean = false,
    val turnId: String? = null,
    val message: String? = null,
    val needsYou: String? = null,
    val reason: String? = null,
    /** The shared inbox's fields: [key] is opaque (sent back as it is); the owner ([environmentId], [machine]) and whether it can be reached */
    val key: String = id,
    val environmentId: String? = null,
    val machine: String = "",
    val offline: Boolean = false,
    val snoozedUntil: String? = null,
    val iconId: String? = null,
) {
    /** "Massage · Vouchers": a notification's title */
    val title get() = listOf(projectTitle, threadTitle).filter { it.isNotBlank() }.joinToString(" · ")
}

/** One pick: an option and the note typed on it */
data class T3Pick(val optionId: String, val note: String? = null)

/** A label typed on a drawing: where ([x], [y]: 0–1 of the picture's width and height) and what */
data class T3Label(val x: Double, val y: Double, val text: String)

/** The mockup with strokes drawn on it ([png], base64, up to 2 MB) and the labels typed on it */
data class T3Drawing(val optionId: String, val mockupId: String?, val png: String, val labels: List<T3Label>)

/** How a question was answered; [wire] is the API's `status` */
enum class T3Status(val wire: String) { ANSWERED("answered"), YOU_DECIDE("you_decide"), SKIPPED("skipped") }

/** Fill the rest: every question not answered gets the recommended option, or "you decide" */
enum class T3Fill(val wire: String) { RECOMMENDED("recommended"), YOU_DECIDE("you_decide") }

/** An answer to one question, as `POST …/answers` takes it (Ultraquiz's own answer wire) */
data class T3Answer(
    val questionId: String,
    val status: T3Status,
    val picks: List<T3Pick> = emptyList(),
    val customAnswer: String? = null,
    val fillTheRest: T3Fill? = null,
    val drawings: List<T3Drawing> = emptyList(),
)

object T3Models {

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }
    private fun JSONObject.int(name: String): Int? = if (isNull(name) || !has(name)) null else optInt(name)

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { i -> optString(i).takeIf { it.isNotEmpty() } }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /** `{ projects: [{ id, title }] }` */
    fun projects(body: String): List<T3Project> = JSONObject(body).optJSONArray("projects").objects().mapNotNull { p ->
        val id = p.str("id") ?: return@mapNotNull null
        T3Project(id, p.str("title") ?: id, p.str("iconId"))
    }

    /** `{ items: [Item] }`; an item that isn't readable is left out, the rest kept */
    fun inbox(body: String): List<T3Item> = JSONObject(body).optJSONArray("items").objects().mapNotNull { runCatching { item(it) }.getOrNull() }

    fun item(o: JSONObject): T3Item? {
        val kind = T3Kind.of(o.str("kind")) ?: return null
        val threadId = o.str("threadId") ?: return null
        val id = o.str("id") ?: o.str("key") ?: "$threadId/${o.str("requestId") ?: o.str("turnId") ?: kind.wire}"
        return T3Item(
            id = id,
            kind = kind,
            threadId = threadId,
            projectId = o.str("projectId").orEmpty(),
            projectTitle = o.str("projectTitle").orEmpty(),
            threadTitle = o.str("threadTitle").orEmpty(),
            at = o.str("at").orEmpty(),
            requestId = o.str("requestId"),
            quiz = if (kind == T3Kind.QUIZ) o.optJSONObject("quiz")?.let { quiz(it) } else null,
            approvalKind = o.str("approvalKind"),
            summary = o.str("summary"),
            detail = o.str("detail"),
            canAlwaysAllow = o.optBoolean("canAlwaysAllow", false),
            turnId = o.str("turnId"),
            message = o.str("message"),
            needsYou = o.str("needsYou"),
            reason = o.str("reason"),
            key = o.str("key") ?: id,
            environmentId = o.str("environmentId"),
            machine = o.str("machine").orEmpty(),
            offline = o.optBoolean("offline", false),
            snoozedUntil = o.str("snoozedUntil"),
            iconId = o.str("iconId"),
        ).takeIf { kind != T3Kind.QUIZ || (it.quiz != null && it.requestId != null) }
    }

    fun quiz(o: JSONObject): T3Quiz {
        val mockups = o.optJSONObject("mockups")?.let { m ->
            m.keys().asSequence().mapNotNull { id ->
                val x = m.optJSONObject(id) ?: return@mapNotNull null
                id to T3Mockup(id, x.str("kind") ?: "image", x.str("mime").orEmpty(), x.optLong("bytes"), x.int("width"), x.int("height"), x.str("alt"))
            }.toMap()
        }.orEmpty()
        return T3Quiz(
            title = o.str("title"),
            questions = o.optJSONArray("questions").objects().mapNotNull { question(it) },
            mockups = mockups,
            pendingShuffles = o.optJSONArray("pendingShuffles").strings(),
            shuffleAvailable = o.optBoolean("shuffleAvailable", false),
            showRecommended = o.optBoolean("showRecommended", true),
            notes = o.optBoolean("notes", true),
            youDecide = o.optBoolean("youDecide", true),
        )
    }

    private fun question(o: JSONObject): T3Question? {
        val id = o.str("id") ?: return null
        val options = o.optJSONArray("options").objects().mapNotNull { x ->
            val oid = x.str("id") ?: return@mapNotNull null
            T3Option(oid, x.str("label") ?: oid, x.str("description"), x.optBoolean("recommended", false), x.str("mockupId"))
        }
        return T3Question(
            id = id,
            header = o.str("header").orEmpty(),
            question = o.str("question").orEmpty(),
            group = o.str("group"),
            multiSelect = o.optBoolean("multiSelect", false),
            allowCustomAnswer = o.optBoolean("allowCustomAnswer", false),
            preselectedOptionIds = o.optJSONArray("preselectedOptionIds").strings(),
            displayOrder = o.optJSONArray("displayOrder")?.strings(),
            options = options,
        )
    }

    /** The body of `POST …/answers` */
    fun answersJson(answers: List<T3Answer>): JSONObject = JSONObject().put("answers", JSONArray(answers.map { answerJson(it) }))

    fun answerJson(a: T3Answer): JSONObject = JSONObject().apply {
        put("questionId", a.questionId)
        put("status", a.status.wire)
        put("picks", JSONArray(a.picks.map { p -> JSONObject().put("optionId", p.optionId).apply { p.note?.takeIf { it.isNotBlank() }?.let { put("note", it) } } }))
        a.customAnswer?.takeIf { it.isNotBlank() }?.let { put("customAnswer", it) }
        a.fillTheRest?.let { put("fillTheRest", it.wire) }
        if (a.drawings.isNotEmpty()) put("drawings", JSONArray(a.drawings.map { d ->
            JSONObject().put("optionId", d.optionId).apply { d.mockupId?.let { put("mockupId", it) } }
                .put("png", d.png)
                .put("labels", JSONArray(d.labels.map { l -> JSONObject().put("x", l.x).put("y", l.y).put("text", l.text) }))
        }))
    }

    /** The body of `POST /shuffle` */
    fun shuffleJson(questionId: String, steer: String?): JSONObject =
        JSONObject().put("questionId", questionId).apply { steer?.takeIf { it.isNotBlank() }?.let { put("steer", it) } }

    /** The body of `POST /updates`: a size other than Auto puts `Size: <Size>.` on its own line before the text (the server does it too, so the phone sends the text as typed) */
    fun updateJson(projectId: String, text: String, size: T3Size): JSONObject =
        JSONObject().put("projectId", projectId).put("text", text).put("size", size.wire)

    /** `{ error }` of a failed call, else null */
    fun errorOf(body: String?): String? = try {
        body?.takeIf { it.isNotBlank() }?.let { JSONObject(it).str("error") }
    } catch (_: JSONException) {
        null
    }
}

/**
 * A push (FCM data message): what it says and which item it is about. [key] is the item's (notifications are numbered by it),
 * [environmentId] and [machine] its owner, [iconId] its project's icon. [quiet]: quiet hours, a new notification without a
 * sound; [updateOnly]: news of a notification already there (a shuffle), never a new one. A `digest` has no thread.
 */
data class T3PushMessage(
    val kind: String,
    val threadId: String?,
    val requestId: String?,
    val turnId: String?,
    val updateOnly: Boolean,
    val title: String,
    val body: String,
    val key: String? = null,
    val environmentId: String? = null,
    val machine: String? = null,
    val iconId: String? = null,
    val quiet: Boolean = false,
) {
    /** "resolved": a quiz or approval was answered elsewhere */
    val resolved get() = kind == "resolved"

    /** "digest": finished runs that gave no alert, summed up; it opens the Inbox */
    val digest get() = kind == DIGEST

    /** The item kind it announces; null for "resolved", "digest" or something unknown */
    val itemKind get() = T3Kind.of(kind)

    /** Kept for older pushes */
    val silent get() = updateOnly

    companion object {
        const val DIGEST = "digest"

        /**
         * The message in [data] (an FCM data map: every value text), or null when it isn't one of ours. An older server's
         * `silent` means [updateOnly]; a newer one sends `updateOnly` (and `silent` too, for older builds), so that one counts.
         */
        fun parse(data: Map<String, String>): T3PushMessage? {
            fun get(name: String) = data[name]?.takeIf { it.isNotBlank() }
            val kind = get("kind")?.takeIf { it == "resolved" || it == DIGEST || T3Kind.of(it) != null } ?: return null
            val threadId = get("threadId")
            if (threadId == null && kind != DIGEST) return null
            // The server sends updateOnly only when true; a quiet-hours push is a new notification even if it says silent
            val quiet = data["quiet"] == "true"
            val updateOnly = data["updateOnly"] == "true" || (!data.containsKey("updateOnly") && !quiet && data["silent"] == "true")
            return T3PushMessage(kind, threadId, get("requestId"), get("turnId"), updateOnly && kind != DIGEST,
                data["title"].orEmpty(), data["body"].orEmpty(), get("key"), get("environmentId"), get("machine"), get("iconId"),
                quiet)
        }
    }
}
