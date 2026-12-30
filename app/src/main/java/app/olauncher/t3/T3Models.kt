package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// The phone API's data (`<server>/api/mods/jlauncher-quiz`, the contract in the T3 Mod spec): read from and
// written to JSON with org.json, no other library. Shapes are stable: the quiz screens build on them.

enum class T3Kind(val wire: String) {
    QUIZ("quiz"), APPROVAL("approval"), STOPPED("stopped"), DONE("done"), WAITING("waiting"), SECRET("secret"), YESNO("yesno");

    companion object {
        fun of(wire: String?): T3Kind? = entries.firstOrNull { it.wire == wire }
    }
}

/** One machine that has a project: the project's id there ([projectId]), the machine's name, whether it is the server the phone talks to ([local]) */
data class T3ProjectMachine(val environmentId: String, val projectId: String, val machine: String, val local: Boolean, val online: Boolean)

/**
 * A project in T3, for starting an update in it; [iconId] is its icon in the shared set (an older server sends none). [id] is its id
 * on [defaultEnvironmentId]; [machines] every machine that has it (empty from an older server: then only the PC, under [id]).
 */
data class T3Project(
    val id: String,
    val title: String,
    val iconId: String? = null,
    val defaultEnvironmentId: String? = null,
    val machines: List<T3ProjectMachine> = emptyList(),
) {
    /** Where an update goes by default: [defaultEnvironmentId]'s entry, else the first */
    val defaultMachine: T3ProjectMachine? get() = machines.firstOrNull { it.environmentId == defaultEnvironmentId } ?: machines.firstOrNull()

    /** The project's id on [environmentId] (null = the server the phone talks to) */
    fun projectIdOn(environmentId: String?): String? =
        if (environmentId == null) machines.firstOrNull { it.local }?.projectId ?: id else machines.firstOrNull { it.environmentId == environmentId }?.projectId
}

/** A machine the server knows of (`GET /projects` `machines`) */
data class T3MachineInfo(val environmentId: String, val name: String, val local: Boolean, val online: Boolean)

/** `GET /projects`: the projects grouped across machines, and the machines */
data class T3ProjectList(val projects: List<T3Project>, val machines: List<T3MachineInfo>)

/** The size an update is started with; [wire] is the API's `size`, [label] what the chip says */
enum class T3Size(val wire: String, val label: String) {
    AUTO("auto", "Auto"), SMALL("small", "Small"), MODERATE("moderate", "Moderate"), LARGE("large", "Large"), LONG_RUNNING("long-running", "Long-running");

    /** The next size when Size is tapped: Auto → Small → Moderate → Large → Long-running → Auto */
    val next get() = entries[(ordinal + 1) % entries.size]

    companion object {
        fun of(wire: String?): T3Size = entries.firstOrNull { it.wire == wire } ?: AUTO
    }
}

/** An agent a machine offers: [instanceId] and [model] are what is sent back; [label] what the phone shows ("Claude Opus 5.5") */
data class T3Model(val instanceId: String, val model: String, val label: String? = null, val driver: String? = null) {
    val name get() = label?.takeIf { it.isNotBlank() } ?: model
    fun sameAs(other: T3Model?) = other != null && other.instanceId == instanceId && other.model == model
}

/** `GET /models`: a machine's models and the project's default there (null when none can be found) */
data class T3ModelList(val models: List<T3Model>, val default: T3Model?)

/** A skill a machine has (`$name`) */
data class T3Skill(val name: String, val description: String? = null)

/** `GET /skills`: [offline] when the machine asked for is offline and these are the PC's own */
data class T3SkillList(val skills: List<T3Skill>, val offline: Boolean)

/** An uploaded file (`POST /attachments`): good on its machine for 6 hours, for one update or reply */
data class T3Attachment(val id: String, val type: String, val name: String, val mimeType: String, val sizeBytes: Long) {
    val isImage get() = type == "image"
}

/**
 * What `POST /updates` sends. [text] may be empty when [skills] or [attachmentIds] are given; [environmentId] null = the PC;
 * [model] null = the project's default there; [clientRequestId] is the same on every retry, so a retried send starts one thread.
 */
data class T3UpdateRequest(
    val projectId: String,
    val text: String,
    val size: T3Size = T3Size.AUTO,
    val environmentId: String? = null,
    val model: T3Model? = null,
    val quizFirst: Boolean = false,
    val skills: List<String> = emptyList(),
    val attachmentIds: List<String> = emptyList(),
    val clientRequestId: String? = null,
)

/** What `POST /threads/{id}/reply` sends: as an update, without a size */
data class T3ReplyRequest(
    val text: String,
    val model: T3Model? = null,
    val quizFirst: Boolean = false,
    val skills: List<String> = emptyList(),
    val attachmentIds: List<String> = emptyList(),
    val clientRequestId: String? = null,
)

/** A started update: its thread and the machine it runs on */
data class T3Started(val threadId: String, val environmentId: String?)

/** A shuffle still being made: [kind] is "shuffle" (new options) or "mockups" (the same options, new pictures) */
data class T3PendingShuffle(val questionId: String, val kind: String = SHUFFLE) {
    val isMockups get() = kind == MOCKUPS

    companion object {
        const val SHUFFLE = "shuffle"
        const val MOCKUPS = "mockups"
    }
}

/** An earlier list of a question's options ([set] 0 = the first); the current list is the question's options */
data class T3OptionSet(val set: Int, val options: List<T3Option>)

/**
 * The shared quiz settings (`mods.inbox.quiz`): after a shuffle the question [shuffleStays] (else it moves to the back); after
 * Mock it up it [mockupsStay] (else it moves on); [sendRest] = Unfinished shuffle "Send rest now" (else Wait); [followUps] on.
 */
data class T3QuizSettings(
    val shuffleStays: Boolean = true,
    val mockupsStay: Boolean = false,
    val sendRest: Boolean = false,
    val followUps: Boolean = true,
    val questionPictures: String = "screens",
    val explanations: Boolean = true,
    val showRecommended: Boolean = false,
    val notes: Boolean = true,
    val youDecide: Boolean = true,
    val defaultMockupCount: Int = 4,
    val mockupEagerness: String = "normal",
    val maxQuestionsPerRound: Int? = null,
    val writeConventionsToAgentsMd: Boolean = true,
    val forwardChildQuizzes: Boolean = true,
    val optionStyle: String = "plain",
) {
    companion object {
        val PICTURES = listOf("never", "whenNeeded", "screens", "always")
        val EAGERNESS = listOf("low", "normal", "high")
        val OPTION_STYLES = listOf("plain", "lines", "boxes")
    }
}

/** One picture an option shows: HTML drawn on the phone or an image, fetched on its own ([T3Api.mockup]) */
data class T3Mockup(val id: String, val kind: String, val mime: String, val bytes: Long, val width: Int?, val height: Int?, val alt: String?) {
    val isHtml get() = kind == "html"
}

data class T3Explanation(val term: String, val text: String)

data class T3SecretField(val name: String, val label: String?, val placeholder: String?, val secret: Boolean, val optional: Boolean = false)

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
    /** A follow-up: shown right after its parent question only while [parentOptionId] is ticked (in any set) */
    val parentQuestionId: String? = null,
    val parentOptionId: String? = null,
    val pictureId: String? = null,
    val explanations: List<T3Explanation> = emptyList(),
) {
    val isFollowUp get() = parentQuestionId != null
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

data class T3Quiz(
    val title: String?,
    val questions: List<T3Question>,
    val mockups: Map<String, T3Mockup>,
    val pendingShuffles: List<String>,
    val shuffleAvailable: Boolean,
    val showRecommended: Boolean,
    val notes: Boolean,
    val youDecide: Boolean,
    val pendingShuffleKinds: List<T3PendingShuffle> = pendingShuffles.map { T3PendingShuffle(it) },
    val shuffleHistory: Map<String, List<T3OptionSet>> = emptyMap(),
    val yesNo: Boolean = false,
    val detail: String? = null,
) {
    /** Every option [questionId] has had, earlier lists first then the current one (picks may name any of them) */
    fun allOptions(questionId: String): List<T3Option> =
        shuffleHistory[questionId].orEmpty().flatMap { it.options } + questions.firstOrNull { it.id == questionId }?.options.orEmpty()
}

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
    /** Done/stopped: the plain-English rewrite of [message] (null while it is made, when off or failed, or when [message] is short) */
    val shortMessage: String? = null,
    /** Done, but the reply only reports work still going on (being built, handed to another thread): not a finished report */
    val ongoing: Boolean = false,
    /** Done/stopped: the thread's current model (Change agent's default) */
    val model: T3Model? = null,
    /** Done/stopped: what the user said that started this turn (plain, capped), for the quick sheet's bubble */
    val userMessage: String? = null,
    /** Done/stopped: the pictures and files the full reply shows (the server's manifest); null from a server without one */
    val media: List<T3Media>? = null,
    val earlier: T3ReplyPictures? = null,
    val progress: T3Progress? = null,
    val label: String? = null,
    val url: String? = null,
    val placeholder: String? = null,
    val fields: List<T3SecretField> = emptyList(),
    val delivery: String? = null,
    val shortName: String? = null,
    val closesAt: String? = null,
    val runEnded: Boolean = false,
) {
    val threadName get() = shortName ?: threadTitle.ifBlank { projectTitle }
    val pageName get() = shortName ?: title
    /** What a summary shows first: the short one when there is one */
    val summaryText get() = shortMessage?.takeIf { it.isNotBlank() } ?: message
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
    val attachmentIds: List<String> = emptyList(),
    val deferredShuffle: Boolean = false,
    val deferredKind: String? = null,
    val deferredSteer: String? = null,
)

data class T3ProgressAnswer(
    val questionId: String,
    val status: T3Status,
    val picks: List<T3Pick> = emptyList(),
    val customAnswer: String? = null,
    val hasDrawing: Boolean = false,
    val hasFiles: Boolean = false,
)

data class T3Progress(val updatedAt: String?, val answers: List<T3ProgressAnswer>)

object T3Models {

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }
    private fun JSONObject.int(name: String): Int? = if (isNull(name) || !has(name)) null else optInt(name)

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { i -> optString(i).takeIf { it.isNotEmpty() } }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /** `{ projects: [{ id, title, iconId, defaultEnvironmentId, machines }] }` */
    fun projects(body: String): List<T3Project> = projectList(body).projects

    /** `GET /projects` with its machines */
    fun projectList(body: String): T3ProjectList {
        val o = JSONObject(body)
        val projects = o.optJSONArray("projects").objects().mapNotNull { p ->
            val id = p.str("id") ?: return@mapNotNull null
            val machines = p.optJSONArray("machines").objects().mapNotNull { m ->
                T3ProjectMachine(m.str("environmentId") ?: return@mapNotNull null, m.str("projectId") ?: return@mapNotNull null,
                    m.str("machine").orEmpty(), m.optBoolean("local", false), m.optBoolean("online", true))
            }
            T3Project(id, p.str("title") ?: id, p.str("iconId"), p.str("defaultEnvironmentId"), machines)
        }
        val machines = o.optJSONArray("machines").objects().mapNotNull { m ->
            T3MachineInfo(m.str("environmentId") ?: return@mapNotNull null, m.str("name").orEmpty(), m.optBoolean("local", false), m.optBoolean("online", true))
        }
        return T3ProjectList(projects, machines)
    }

    fun model(o: JSONObject?): T3Model? {
        o ?: return null
        return T3Model(o.str("instanceId") ?: return null, o.str("model") ?: return null, o.str("label"), o.str("driver"))
    }

    private fun modelJson(m: T3Model) = JSONObject().put("instanceId", m.instanceId).put("model", m.model)

    /** `GET /models`: `{ models: [...], default: {instanceId, model} | null }` */
    fun models(body: String): T3ModelList {
        val o = JSONObject(body)
        val models = o.optJSONArray("models").objects().mapNotNull { model(it) }
        // The default as listed (with its label) when it is in the list
        val default = model(o.optJSONObject("default"))?.let { d -> models.firstOrNull { it.sameAs(d) } ?: d }
        return T3ModelList(models, default)
    }

    /** `GET /skills`: `{ skills: [{ name, description }], offline }` */
    fun skills(body: String): T3SkillList {
        val o = JSONObject(body)
        return T3SkillList(o.optJSONArray("skills").objects().mapNotNull { s -> T3Skill(s.str("name") ?: return@mapNotNull null, s.str("description")) },
            o.optBoolean("offline", false))
    }

    /** `POST /attachments`' reply */
    fun attachment(body: String): T3Attachment {
        val o = JSONObject(body)
        return T3Attachment(o.str("id") ?: throw JSONException("no id"), o.str("type") ?: "file", o.str("name").orEmpty(), o.str("mimeType").orEmpty(), o.optLong("sizeBytes"))
    }

    /** `{ shuffle, mockups, unfinishedShuffle, followUps }` (the inbox's `quiz`, or the settings' `quiz`); defaults when absent */
    fun quizSettings(o: JSONObject?): T3QuizSettings {
        o ?: return T3QuizSettings()
        return T3QuizSettings(
            shuffleStays = o.optString("shuffle", "stay") != "move",
            mockupsStay = o.optString("mockups", "move") == "stay",
            sendRest = o.optString("unfinishedShuffle", "wait") == "sendRest",
            followUps = o.optBoolean("followUps", true),
            questionPictures = o.optString("questionPictures").takeIf { it in T3QuizSettings.PICTURES } ?: "screens",
            explanations = o.optBoolean("explanations", true),
            showRecommended = o.optBoolean("showRecommended", false),
            notes = o.optBoolean("notes", true),
            youDecide = o.optBoolean("youDecide", true),
            defaultMockupCount = o.optInt("defaultMockupCount", 4).coerceIn(1, 12),
            mockupEagerness = o.optString("mockupEagerness").takeIf { it in T3QuizSettings.EAGERNESS } ?: "normal",
            maxQuestionsPerRound = if (!o.has("maxQuestionsPerRound") || o.isNull("maxQuestionsPerRound")) null
                else o.optInt("maxQuestionsPerRound", 0).takeIf { it > 0 },
            writeConventionsToAgentsMd = o.optBoolean("writeConventionsToAgentsMd", true),
            forwardChildQuizzes = o.optBoolean("forwardChildQuizzes", true),
            optionStyle = o.optString("optionStyle").takeIf { it in T3QuizSettings.OPTION_STYLES } ?: "plain",
        )
    }

    /** The shared quiz settings the inbox (`GET /inbox`) carries */
    fun inboxQuizSettings(inboxBody: String): T3QuizSettings =
        quizSettings(runCatching { JSONObject(inboxBody).optJSONObject("quiz") }.getOrNull())

    /** The same as a PATCH body's `quiz` */
    fun quizSettingsJson(s: T3QuizSettings): JSONObject = JSONObject()
        .put("shuffle", if (s.shuffleStays) "stay" else "move")
        .put("mockups", if (s.mockupsStay) "stay" else "move")
        .put("unfinishedShuffle", if (s.sendRest) "sendRest" else "wait")
        .put("followUps", s.followUps)
        .put("questionPictures", s.questionPictures)
        .put("explanations", s.explanations)
        .put("showRecommended", s.showRecommended)
        .put("notes", s.notes)
        .put("youDecide", s.youDecide)
        .put("defaultMockupCount", s.defaultMockupCount)
        .put("mockupEagerness", s.mockupEagerness)
        .put("maxQuestionsPerRound", s.maxQuestionsPerRound ?: JSONObject.NULL)
        .put("writeConventionsToAgentsMd", s.writeConventionsToAgentsMd)
        .put("forwardChildQuizzes", s.forwardChildQuizzes)
        .put("optionStyle", s.optionStyle)

    /** `{ items: [Item] }`; an item that isn't readable is left out, the rest kept */
    fun inbox(body: String): List<T3Item> = JSONObject(body).optJSONArray("items").objects().mapNotNull { runCatching { item(it) }.getOrNull() }

    fun item(o: JSONObject): T3Item? {
        val wire = T3Kind.of(o.str("kind")) ?: return null
        val kind = if (wire == T3Kind.QUIZ && o.optJSONObject("quiz")?.optBoolean("yesNo", false) == true) T3Kind.YESNO else wire
        val threadId = o.str("threadId") ?: return null
        val id = o.str("id") ?: o.str("key") ?: "$threadId/${o.str("requestId") ?: o.str("turnId") ?: kind.wire}"
        val named = o.str("title")?.takeIf { kind == T3Kind.WAITING && o.str("threadTitle") == null }?.let { t ->
            t.indexOf(" · ").takeIf { it > 0 }?.let { t.substring(0, it) to t.substring(it + 3) } ?: ("" to t)
        }
        return T3Item(
            id = id,
            kind = kind,
            threadId = threadId,
            projectId = o.str("projectId").orEmpty(),
            projectTitle = o.str("projectTitle") ?: named?.first.orEmpty(),
            threadTitle = o.str("threadTitle") ?: named?.second.orEmpty(),
            at = o.str("at").orEmpty(),
            requestId = o.str("requestId"),
            quiz = if (kind == T3Kind.QUIZ || kind == T3Kind.YESNO) o.optJSONObject("quiz")?.let { quiz(it) } else null,
            approvalKind = o.str("approvalKind"),
            summary = o.str("summary"),
            detail = o.str("detail"),
            canAlwaysAllow = o.optBoolean("canAlwaysAllow", false),
            turnId = o.str("turnId"),
            message = o.str("message") ?: o.str("body").takeIf { kind == T3Kind.WAITING },
            needsYou = o.str("needsYou"),
            reason = o.str("reason"),
            key = o.str("key") ?: id,
            environmentId = o.str("environmentId"),
            machine = o.str("machine").orEmpty(),
            offline = o.optBoolean("offline", false),
            snoozedUntil = o.str("snoozedUntil"),
            iconId = o.str("iconId"),
            shortMessage = o.str("shortMessage"),
            ongoing = kind == T3Kind.DONE && o.optBoolean("ongoing", false),
            model = model(o.optJSONObject("model")),
            userMessage = o.str("userMessage"),
            media = T3ReplyMedia.parse(o.optJSONArray("media")),
            earlier = T3ReplyMedia.pictures(o.optJSONObject("earlier")),
            progress = if (kind == T3Kind.QUIZ) (o.optJSONObject("progress") ?: o.optJSONObject("quiz")?.optJSONObject("progress"))?.let { progress(it) } else null,
            label = o.str("label"),
            url = o.str("url"),
            placeholder = o.str("placeholder"),
            fields = o.optJSONArray("fields").objects().mapNotNull { f ->
                val name = f.str("name") ?: return@mapNotNull null
                T3SecretField(name, f.str("label"), f.str("placeholder"), f.optBoolean("secret", true), f.optBoolean("optional", false))
            },
            delivery = o.str("delivery"),
            shortName = o.str("shortName")?.trim()?.takeIf { it.isNotEmpty() },
            closesAt = o.str("closesAt"),
            runEnded = o.optBoolean("runEnded", false),
        ).takeIf {
            when (kind) {
                T3Kind.QUIZ, T3Kind.YESNO -> it.quiz != null && it.requestId != null
                T3Kind.SECRET, T3Kind.APPROVAL -> it.requestId != null
                else -> true
            }
        }
    }

    fun quiz(o: JSONObject): T3Quiz {
        val mockups = o.optJSONObject("mockups")?.let { m ->
            m.keys().asSequence().mapNotNull { id ->
                val x = m.optJSONObject(id) ?: return@mapNotNull null
                id to T3Mockup(id, x.str("kind") ?: "image", x.str("mime").orEmpty(), x.optLong("bytes"), x.int("width"), x.int("height"), x.str("alt"))
            }.toMap()
        }.orEmpty()
        // An older server lists the question ids; a newer one objects with their kind
        val pending = o.optJSONArray("pendingShuffles").let { a ->
            if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
                a.optJSONObject(i)?.let { p -> p.str("questionId")?.let { T3PendingShuffle(it, p.str("kind") ?: T3PendingShuffle.SHUFFLE) } }
                    ?: a.optString(i).takeIf { it.isNotEmpty() && a.optJSONObject(i) == null }?.let { T3PendingShuffle(it) }
            }
        }
        val history = o.optJSONObject("shuffleHistory")?.let { h ->
            h.keys().asSequence().associateWith { qid ->
                h.optJSONArray(qid).objects().mapIndexed { n, set -> T3OptionSet(set.optInt("set", n), set.optJSONArray("options").objects().mapNotNull { option(it) }) }
            }
        }.orEmpty()
        return T3Quiz(
            title = o.str("title"),
            questions = o.optJSONArray("questions").objects().mapNotNull { question(it) },
            mockups = mockups,
            pendingShuffles = pending.map { it.questionId },
            pendingShuffleKinds = pending,
            shuffleHistory = history,
            shuffleAvailable = o.optBoolean("shuffleAvailable", false),
            showRecommended = o.optBoolean("showRecommended", true),
            notes = o.optBoolean("notes", true),
            youDecide = o.optBoolean("youDecide", true),
            yesNo = o.optBoolean("yesNo", false),
            detail = o.str("detail"),
        )
    }

    private fun question(o: JSONObject): T3Question? {
        val id = o.str("id") ?: return null
        val options = o.optJSONArray("options").objects().mapNotNull { option(it) }
        return T3Question(
            id = id,
            header = o.str("header").orEmpty(),
            question = o.str("question").orEmpty(),
            group = o.str("group"),
            multiSelect = o.optBoolean("multiSelect", false),
            allowCustomAnswer = o.optBoolean("allowCustomAnswer", true),
            preselectedOptionIds = o.optJSONArray("preselectedOptionIds").strings(),
            displayOrder = o.optJSONArray("displayOrder")?.strings(),
            options = options,
            parentQuestionId = o.str("parentQuestionId"),
            parentOptionId = o.str("parentOptionId"),
            pictureId = o.str("pictureId"),
            explanations = o.optJSONArray("explanations").objects().mapNotNull { e ->
                val term = e.str("term")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                T3Explanation(term, e.str("text").orEmpty())
            },
        )
    }

    private fun option(x: JSONObject): T3Option? {
        val oid = x.str("id") ?: return null
        return T3Option(oid, x.str("label") ?: oid, x.str("description"), x.optBoolean("recommended", false), x.str("mockupId"))
    }

    fun progress(o: JSONObject): T3Progress = T3Progress(
        updatedAt = o.str("updatedAt"),
        answers = o.optJSONArray("answers").objects().mapNotNull { a ->
            val qid = a.str("questionId") ?: return@mapNotNull null
            val status = T3Status.values().firstOrNull { it.wire == a.str("status") } ?: return@mapNotNull null
            T3ProgressAnswer(
                questionId = qid,
                status = status,
                picks = a.optJSONArray("picks").objects().mapNotNull { p -> p.str("optionId")?.let { T3Pick(it, p.str("note")) } },
                customAnswer = a.str("customAnswer"),
                hasDrawing = a.optBoolean("hasDrawing", false),
                hasFiles = a.optBoolean("hasFiles", false),
            )
        },
    )

    fun progressJson(answers: List<T3ProgressAnswer>): JSONObject = JSONObject().put("answers", JSONArray(answers.map { a ->
        JSONObject().put("questionId", a.questionId).put("status", a.status.wire)
            .put("picks", JSONArray(a.picks.map { p -> JSONObject().put("optionId", p.optionId).apply { p.note?.takeIf { it.isNotBlank() }?.let { put("note", it) } } }))
            .apply {
                a.customAnswer?.takeIf { it.isNotBlank() }?.let { put("customAnswer", it) }
                if (a.hasDrawing) put("hasDrawing", true)
                if (a.hasFiles) put("hasFiles", true)
            }
    }))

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
        if (a.attachmentIds.isNotEmpty()) put("attachmentIds", JSONArray(a.attachmentIds))
        if (a.deferredShuffle && a.status == T3Status.SKIPPED) {
            put("deferredShuffle", true)
            a.deferredKind?.let { put("deferredKind", it) }
            a.deferredSteer?.takeIf { it.isNotBlank() }?.let { put("deferredSteer", it) }
        }
    }

    /** The body of `POST /shuffle`; [kind] "mockups" = the same options with new pictures (Mock it up, New mockups) */
    fun shuffleJson(questionId: String, steer: String?, kind: String = T3PendingShuffle.SHUFFLE): JSONObject =
        JSONObject().put("questionId", questionId).apply {
            steer?.takeIf { it.isNotBlank() }?.let { put("steer", it) }
            if (kind != T3PendingShuffle.SHUFFLE) put("kind", kind)
        }

    /** The body of `POST /updates`: a size other than Auto puts `Size: <Size>.` on its own line before the text (the server does it too, so the phone sends the text as typed) */
    fun updateJson(projectId: String, text: String, size: T3Size): JSONObject = updateJson(T3UpdateRequest(projectId, text, size))

    /** The body of `POST /updates` with the newer fields, each only when set */
    fun updateJson(r: T3UpdateRequest): JSONObject = JSONObject().put("projectId", r.projectId).put("text", r.text).put("size", r.size.wire).apply {
        r.environmentId?.let { put("environmentId", it) }
        extras(this, r.model, r.quizFirst, r.skills, r.attachmentIds, r.clientRequestId)
    }

    /** The body of `POST /threads/{id}/reply` */
    fun replyJson(r: T3ReplyRequest): JSONObject = JSONObject().put("text", r.text).apply {
        extras(this, r.model, r.quizFirst, r.skills, r.attachmentIds, r.clientRequestId)
    }

    private fun extras(o: JSONObject, model: T3Model?, quizFirst: Boolean, skills: List<String>, attachmentIds: List<String>, clientRequestId: String?) {
        model?.let { o.put("model", modelJson(it)) }
        if (quizFirst) o.put("quizFirst", true)
        if (skills.isNotEmpty()) o.put("skills", JSONArray(skills))
        if (attachmentIds.isNotEmpty()) o.put("attachmentIds", JSONArray(attachmentIds))
        clientRequestId?.let { o.put("clientRequestId", it) }
    }

    /** `POST /updates`' reply */
    fun started(body: String): T3Started = JSONObject(body).let { T3Started(it.optString("threadId"), it.str("environmentId")) }

    /** `{ error }` of a failed call, else null */
    fun reasonOf(body: String?): String? = try {
        body?.takeIf { it.isNotBlank() }?.let { JSONObject(it).str("reason") }
    } catch (_: JSONException) {
        null
    }

    fun untilOf(body: String?): String? = runCatching { body?.takeIf { it.isNotBlank() }?.let { JSONObject(it).str("until") } }.getOrNull()

    fun errorOf(body: String?): String? = try {
        body?.takeIf { it.isNotBlank() }?.let { JSONObject(it).str("error") }
    } catch (_: JSONException) {
        null
    }
}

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
    val pushId: String? = null,
    val yesNo: Boolean = false,
    val until: String? = null,
    val messageId: String? = null,
    val face: String? = null,
    val fromAssistant: Boolean = false,
    val messageKind: String? = null,
    val replyTo: List<String> = emptyList(),
    val shortPending: Boolean = false,
    val short: String? = null,
) {
    val restarting get() = kind == RESTARTING

    val settings get() = kind == SETTINGS

    val assistantFace get() = kind == ASSISTANT_FACE

    val ref get() = T3ShownRef(key, requestId, turnId)

    val assistant get() = kind == ASSISTANT || (resolved && key == ASSISTANT)

    val card get() = fromAssistant && !assistant && !key.isNullOrEmpty()

    /** "resolved": a quiz or approval was answered elsewhere */
    val resolved get() = kind == "resolved"

    /** "digest": finished runs that gave no alert, summed up; it opens the Inbox */
    val digest get() = kind == DIGEST

        val itemKind get() = T3Kind.of(kind)?.let { if (it == T3Kind.QUIZ && yesNo) T3Kind.YESNO else it }

    /** Kept for older pushes */
    val silent get() = updateOnly

    companion object {
        const val DIGEST = "digest"
        const val RESTARTING = "restarting"
        const val SETTINGS = "settings"
        const val ASSISTANT = "assistant"
        const val ASSISTANT_FACE = "assistant-face"

        private fun ids(json: String?): List<String> = runCatching {
            val a = org.json.JSONArray(json.orEmpty())
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())

        fun parse(data: Map<String, String>): T3PushMessage? {
            fun get(name: String) = data[name]?.takeIf { it.isNotBlank() }
            val kind = get("kind")?.takeIf { it == "resolved" || it == DIGEST || it == RESTARTING || it == SETTINGS || it == ASSISTANT || it == ASSISTANT_FACE || T3Kind.of(it) != null } ?: return null
            val threadId = get("threadId")
            if (threadId == null && kind != DIGEST && kind != RESTARTING && kind != SETTINGS && kind != ASSISTANT && kind != ASSISTANT_FACE && !(kind == "resolved" && (get("key") == ASSISTANT || (data["assistant"] == "true" && get("key") != null)))) return null
            // The server sends updateOnly only when true; a quiet-hours push is a new notification even if it says silent
            val quiet = data["quiet"] == "true"
            val updateOnly = data["updateOnly"] == "true" || (!data.containsKey("updateOnly") && !quiet && data["silent"] == "true")
            return T3PushMessage(kind, threadId, get("requestId"), get("turnId"), updateOnly && kind != DIGEST,
                data["title"].orEmpty(), data["body"].orEmpty(), get("key"), get("environmentId"), get("machine"), get("iconId"),
                quiet, get("pushId"), data["yesNo"] == "true", get("until"), get("messageId"), get("face"), data["assistant"] == "true",
                get("messageKind"), ids(get("replyTo")), data["shortPending"] == "true", get("short"))
        }
    }
}
