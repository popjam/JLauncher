package app.olauncher.t3

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * What the phone keeps about T3: the paired server and token, the notification sounds, the last inbox read
 * (so lists draw at once, even offline), whether T3 Mod answered last time, drafts of updates not sent and
 * the turns opened here (hidden before the server's own read mark arrives).
 */
class T3Store(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    companion object {
        const val FILE = "t3"

        fun stats(context: Context): android.content.SharedPreferences =
            context.applicationContext.getSharedPreferences("t3stats", Context.MODE_PRIVATE)

        private const val MAX_READ = 200

        /** How a quiz question's options look */
        const val OPTION_PLAIN = 0
        const val OPTION_LINES = 1
        const val OPTION_BOXES = 2

        /** The notification kinds, each with its own channel and sound switch */
        val SOUND_KINDS = listOf(T3Kind.QUIZ, T3Kind.APPROVAL, T3Kind.WAITING, T3Kind.STOPPED, T3Kind.DONE)
    }

    /** The paired server's address as the QR gave it */
    var server: String?
        get() = prefs.getString("server", null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString("server", value).apply()

    var token: String?
        get() = prefs.getString("token", null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString("token", value).apply()

    val signedIn get() = server != null && token != null

    var backup: T3BackupRef?
        get() {
            val o = runCatching { JSONObject(prefs.getString("backup", null) ?: return null) }.getOrNull() ?: return null
            if (o.optString("server") != server) return null
            return T3BackupRef(o.optString("url"), o.optString("machine"))
        }
        set(value) = prefs.edit().apply {
            if (value == null) remove("backup")
            else putString("backup", JSONObject().put("server", server).put("url", value.url).put("machine", value.machine).toString())
        }.apply()

    /** Forgets the pairing and what was read with it */
    fun signOut() {
        SecretMemory.clearRequests()
        prefs.edit().remove("server").remove("token").remove("inbox").remove("inboxAt").remove("projects").remove("fcmSent").remove("fcmCert").remove("online")
            .remove("inboxSettings").remove("inboxSettingsAt").remove("serverSettings").remove("serverSettingsAt").remove("backup").apply()
        T3Settings.forget()
        T3AssistantStore.clear(appContext)
        T3BackupAnswers.clear(appContext)
        T3Restart.forget(appContext)
        T3OldMail.clear(appContext)
        stats(appContext).edit().clear().apply()
        T3Usage.clear(appContext)
    }

    /** Whether a sound is on for [kind]'s notifications (default: all four) */
    fun sound(kind: T3Kind): Boolean = prefs.getBoolean("sound.${kind.wire}", true)
    fun setSound(kind: T3Kind, on: Boolean) = prefs.edit().putBoolean("sound.${kind.wire}", on).apply()

    val optionStyle: Int
        get() {
            val shared = sharedOptionStyle
            return if (shared != null && shared != OPTION_PLAIN) shared else localOptionStyle ?: shared ?: OPTION_PLAIN
        }

    val sharedOptionStyle: Int?
        get() = runCatching {
            val quiz = JSONObject(inboxSettingsJson ?: return null).optJSONObject("settings")?.optJSONObject("quiz") ?: return null
            if (!quiz.has("optionStyle")) null else T3QuizSettings.OPTION_STYLES.indexOf(quiz.optString("optionStyle")).takeIf { it >= 0 } ?: OPTION_PLAIN
        }.getOrNull()

    val localOptionStyle: Int?
        get() = if (prefs.contains("optionStyle")) prefs.getInt("optionStyle", OPTION_PLAIN).coerceIn(OPTION_PLAIN, OPTION_BOXES) else null

    fun dropLocalOptionStyle() = prefs.edit().remove("optionStyle").apply()

    /** The last inbox as the server sent it, and when it was read (0: never) */
    var inboxJson: String?
        get() = prefs.getString("inbox", null)
        set(value) = prefs.edit().putString("inbox", value).putLong("inboxAt", if (value == null) 0 else System.currentTimeMillis()).apply()

    val inboxAt get() = prefs.getLong("inboxAt", 0)

    fun editInbox(json: String) = prefs.edit().putString("inbox", json).apply()

    /** The last answer of /status: true online, false offline, null never asked */
    var online: Boolean?
        get() = if (prefs.contains("online")) prefs.getBoolean("online", false) else null
        set(value) = prefs.edit().apply { if (value == null) remove("online") else putBoolean("online", value) }.apply()

    /** The shared inbox settings as `GET /inbox/settings` last sent them, and when (0: never) */
    var inboxSettingsJson: String?
        get() = prefs.getString("inboxSettings", null)
        set(value) {
            prefs.edit().putString("inboxSettings", value).putLong("inboxSettingsAt", if (value == null) 0 else System.currentTimeMillis()).apply()
            T3Lock.inboxSettingsChanged(appContext, value)
        }

    val inboxSettingsAt get() = prefs.getLong("inboxSettingsAt", 0)

    var serverSettingsJson: String?
        get() = prefs.getString("serverSettings", null)
        set(value) = prefs.edit().putString("serverSettings", value).putLong("serverSettingsAt", if (value == null) 0 else System.currentTimeMillis()).apply()

    val serverSettingsAt get() = prefs.getLong("serverSettingsAt", 0)

    /** The T3 projects as last read */
    var projectsJson: String?
        get() = prefs.getString("projects", null)
        set(value) = prefs.edit().putString("projects", value).apply()

    /** The push token the server was last given, so it isn't sent again for nothing */
    var fcmSent: String?
        get() = prefs.getString("fcmSent", null)
        set(value) = prefs.edit().putString("fcmSent", value).apply()

    var fcmCert: String?
        get() = prefs.getString("fcmCert", null)
        set(value) = prefs.edit().putString("fcmCert", value).apply()

    /** The update text typed and not started, per project ("": none) */
    fun draft(projectId: String): String = JSONObject(prefs.getString("drafts", "{}") ?: "{}").optString(projectId)

    fun setDraft(projectId: String, text: String) {
        val all = JSONObject(prefs.getString("drafts", "{}") ?: "{}")
        if (text.isBlank()) all.remove(projectId) else all.put(projectId, text)
        prefs.edit().putString("drafts", all.toString()).apply()
    }

    /** Done and stopped turns opened on this phone: "threadId/turnId", oldest first, the last [MAX_READ] kept */
    private fun readList(): List<String> {
        prefs.getString("readList", null)?.let { json ->
            return runCatching { org.json.JSONArray(json).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
        }
        // Kept as an unordered set by older builds
        return prefs.getStringSet("read", emptySet()).orEmpty().toList()
    }

    fun readTurns(): Set<String> = readList().toSet()

    fun unmarkReadHere(threadId: String, turnId: String) {
        val key = "$threadId/$turnId"
        prefs.edit().putString("readList", org.json.JSONArray(readList().filter { it != key }).toString()).remove("read").apply()
    }

    fun markReadHere(threadId: String, turnId: String?) {
        if (turnId == null) return
        val key = "$threadId/$turnId"
        val next = (readList().filter { it != key } + key).takeLast(MAX_READ)
        prefs.edit().putString("readList", org.json.JSONArray(next).toString()).remove("read").apply()
    }
}
