package app.olauncher.t3

import android.content.Context
import android.content.SharedPreferences
import app.olauncher.helper.VoiceNotes
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * What the quick Personal Assistant sheet keeps (its own prefs file): the project it's on, the threads sent from it (for
 * "Sent here" and the bubble's text when the server sends none), the last reply it showed, and its settings
 * (Settings › Projects › T3 › Personal Assistant). Its draft is [T3Drafts]' `quick` ([T3QuickRules.DRAFT_KEY]).
 */
object T3QuickStore {

    private const val FILE = "t3quick"
    private const val MAX_SENT = 60

    private fun prefs(context: Context): SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** The project the sheet is on (a [T3ProjectOrder] key); null = Personal Assistant */
    fun project(context: Context): String? = prefs(context).getString("project", null)
    fun setProject(context: Context, key: String?) = prefs(context).edit().putString("project", key).apply()

    /** When the last reply the sheet showed was made (ms), for Newest only */
    fun lastShownAt(context: Context): Long = prefs(context).getLong("lastShownAt", 0)
    fun setLastShownAt(context: Context, at: Long) = prefs(context).edit().putLong("lastShownAt", maxOf(at, lastShownAt(context))).apply()

    // --- Threads sent from the sheet ---

    private fun sentList(context: Context): List<JSONObject> = runCatching {
        val a = JSONArray(prefs(context).getString("sent", "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }.getOrDefault(emptyList())

    /** A message sent from the sheet started (or went to) [threadId]: kept with its [text] for the bubble */
    fun sent(context: Context, threadId: String, text: String) {
        if (threadId.isBlank()) return
        val next = sentList(context).filter { it.optString("t") != threadId } +
            JSONObject().put("t", threadId).put("m", text.take(2000)).put("at", System.currentTimeMillis())
        prefs(context).edit().putString("sent", JSONArray(next.takeLast(MAX_SENT)).toString()).putLong("sending", 0).apply()
    }

    /** The thread the sheet sent to last */
    fun lastSent(context: Context): String? = sentList(context).lastOrNull()?.optString("t")?.takeIf { it.isNotEmpty() }

    /** Threads sent from the sheet */
    fun sentHere(context: Context): Set<String> = sentList(context).map { it.optString("t") }.filter { it.isNotEmpty() }.toSet()

    /** The last text sent from the sheet to [threadId] */
    fun sentText(context: Context, threadId: String): String? =
        sentList(context).lastOrNull { it.optString("t") == threadId }?.optString("m")?.takeIf { it.isNotBlank() }

    /** A message from the sheet is on its way to Personal Assistant (the face shows Working until its reply or a minute or two) */
    fun setSending(context: Context) = prefs(context).edit().putLong("sending", System.currentTimeMillis()).apply()
    fun sending(context: Context): Boolean = System.currentTimeMillis() - prefs(context).getLong("sending", 0) < 2 * 60_000L

    private fun waitingKey(key: String) = if (key == T3QuickRules.DRAFT_KEY) "wordsWaiting" else "wordsWaiting:$key"
    fun wordsWaiting(context: Context, key: String = T3QuickRules.DRAFT_KEY) = prefs(context).getBoolean(waitingKey(key), false)
    fun setWordsWaiting(context: Context, on: Boolean, key: String = T3QuickRules.DRAFT_KEY) {
        if (wordsWaiting(context, key) != on) prefs(context).edit().putBoolean(waitingKey(key), on).apply()
    }

    fun sideButton(context: Context): T3SideButton {
        val p = prefs(context)
        if (!p.getBoolean("overlayCame", false)) p.edit().putBoolean("overlayCame", true)
            .apply { if (p.getString("sideButton", null) == T3SideButton.CHAT.wire) remove("sideButton") }.apply()
        if (!p.getBoolean("glassCame", false)) p.edit().putBoolean("glassCame", true)
            .apply { if (T3QuickRules.turnsGlass(p.getString("sideButton", null))) putString("sideButton", T3SideButton.GLASS.wire) }.apply()
        return T3SideButton.of(p.getString("sideButton", null))
    }
    fun setSideButton(context: Context, b: T3SideButton) = prefs(context).edit().putString("sideButton", b.wire).putBoolean("overlayCame", true).putBoolean("glassCame", true).apply()

    fun glassLook(context: Context) = GlassLook.of(prefs(context).getString("glassLook", null))
    fun setGlassLook(context: Context, look: GlassLook) = prefs(context).edit().putString("glassLook", look.wire).apply()

    fun screenOnOpen(context: Context) = prefs(context).getBoolean("screenOnOpen", true)
    fun setScreenOnOpen(context: Context, on: Boolean) = prefs(context).edit().putBoolean("screenOnOpen", on).apply()

    fun privateEdits(context: Context) = SightRules.Edits(
        prefs(context).getStringSet("privateAdded", null).orEmpty().toSet(), prefs(context).getStringSet("privateRemoved", null).orEmpty().toSet())
    fun setPrivateEdits(context: Context, e: SightRules.Edits) =
        prefs(context).edit().putStringSet("privateAdded", e.added).putStringSet("privateRemoved", e.removed).apply()

    fun autoShot(context: Context): String? = prefs(context).getString("autoShot", null)
    fun setAutoShot(context: Context, id: String?) = prefs(context).edit().putString("autoShot", id).apply()

    fun chatShot(context: Context): String? = prefs(context).getString("chatShot", null)
    fun setChatShot(context: Context, id: String?) = prefs(context).edit().putString("chatShot", id).apply()

    fun shot(context: Context, key: String): String? = if (key == T3QuickRules.DRAFT_KEY) autoShot(context) else chatShot(context)
    fun setShot(context: Context, key: String, id: String?) = if (key == T3QuickRules.DRAFT_KEY) setAutoShot(context, id) else setChatShot(context, id)

    fun iconsOpen(context: Context) = prefs(context).getBoolean("iconsOpen", true)
    fun setIconsOpen(context: Context, on: Boolean) = prefs(context).edit().putBoolean("iconsOpen", on).apply()

    fun iconNames(context: Context) = prefs(context).getBoolean("iconNames", false)
    fun setIconNames(context: Context, on: Boolean) = prefs(context).edit().putBoolean("iconNames", on).apply()

    fun pills(context: Context) = prefs(context).getBoolean("pills", true)
    fun setPills(context: Context, on: Boolean) = prefs(context).edit().putBoolean("pills", on).apply()

    fun pillStyle(context: Context) = T3PillStyle.of(prefs(context).getString("pillStyle", null))
    fun setPillStyle(context: Context, s: T3PillStyle) = prefs(context).edit().putString("pillStyle", s.wire).apply()

    fun pillsOff(context: Context): Set<String> = prefs(context).getStringSet("pillsOff", null).orEmpty().toSet()
    fun setPill(context: Context, pill: T3ChatPill, on: Boolean) =
        prefs(context).edit().putStringSet("pillsOff", if (on) pillsOff(context) - pill.id else pillsOff(context) + pill.id).apply()

    /** After sending: stay open showing Working until the reply comes (else the sheet closes) */
    fun stayOpen(context: Context) = prefs(context).getBoolean("stayOpen", false)
    fun setStayOpen(context: Context, on: Boolean) = prefs(context).edit().putBoolean("stayOpen", on).apply()

    fun replies(context: Context) = T3QuickReplies.of(prefs(context).getString("replies", null))
    fun setReplies(context: Context, r: T3QuickReplies) = prefs(context).edit().putString("replies", r.wire).apply()

    fun several(context: Context) = T3QuickSeveral.of(prefs(context).getString("several", null))
    fun setSeveral(context: Context, s: T3QuickSeveral) = prefs(context).edit().putString("several", s.wire).apply()

    /** Opens during lockdown (default); off, the sheet follows lockdown */
    fun recordOnOpen(context: Context) = prefs(context).getBoolean("recordOnOpen", true)
    fun setRecordOnOpen(context: Context, on: Boolean) = prefs(context).edit().putBoolean("recordOnOpen", on).apply()

    fun micAllowed(context: Context): Boolean {
        if (VoiceNotes.canRecord(context)) return true
        if (prefs(context).getBoolean("micAsked", false)) return false
        prefs(context).edit().putBoolean("micAsked", true).apply()
        return true
    }

    fun sendInBackground(context: Context) = prefs(context).getBoolean("sendInBackground", true)
    fun setSendInBackground(context: Context, on: Boolean) = prefs(context).edit().putBoolean("sendInBackground", on).apply()

    fun openInLockdown(context: Context) = prefs(context).getBoolean("openInLockdown", true)
    fun setOpenInLockdown(context: Context, on: Boolean) = prefs(context).edit().putBoolean("openInLockdown", on).apply()

    /**
     * The side key caught by JLauncher's accessibility service (for phones whose key can't open a second app entry): the
     * key's code, learned by pressing it; 0 = off
     */
    fun keyCode(context: Context) = prefs(context).getInt("keyCode", 0)
    fun setKeyCode(context: Context, code: Int) = prefs(context).edit().putInt("keyCode", code).apply()

    /** How long learning the key waits for a press */
    const val LEARN_MS = 10_000L

    /** Learning the key until then (ms): the next key press is taken as it; 0 = not learning */
    @Volatile private var learningUntil = 0L

    /** Learning the key (for at most [LEARN_MS], so a later volume key is never swallowed) */
    val learning: Boolean get() = learningUntil != 0L && System.currentTimeMillis() < learningUntil

    fun startLearning() { learningUntil = System.currentTimeMillis() + LEARN_MS }
    fun stopLearning() { learningUntil = 0L }
}

/**
 * The shared project order (resolution 2): set on the phone, kept in T3 Mod's shared settings (`projectOrder`) so T3 Mod and
 * Raycast show it too. Dragging keeps it here at once and sends it; the server's copy is taken when it's read.
 */
object T3OrderSync {

    /** The order after a drag in any project list: kept, then sent (off the main thread) */
    fun dragged(context: Context, projects: List<T3Project>, moved: List<String>) {
        val app = context.applicationContext
        val order = T3ProjectOrder.dragged(T3Drafts.projectOrder(app), projects, moved)
        T3Drafts.setProjectOrder(app, order)
        app.getSharedPreferences("t3quick", Context.MODE_PRIVATE).edit().putBoolean("orderDirty", true).apply()
        thread(name = "t3-order") { push(app) }
    }

    /** Sends the kept order if it hasn't gone yet. Blocks. */
    fun push(context: Context) {
        val app = context.applicationContext
        val p = app.getSharedPreferences("t3quick", Context.MODE_PRIVATE)
        if (!p.getBoolean("orderDirty", false)) return
        val api = T3Api.from(app) ?: return
        val order = T3Drafts.projectOrder(app)
        try {
            val reply = api.patchInboxSettings(JSONObject().put("projectOrder", JSONArray(order)))
            T3Store(app).inboxSettingsJson = reply
            p.edit().putBoolean("orderDirty", false).apply()
        } catch (_: T3Failure) {
        }
    }

    /** Takes the server's order (from `GET /inbox/settings`) unless one set here hasn't been sent yet */
    fun adopt(context: Context, settingsJson: String?) {
        val app = context.applicationContext
        if (app.getSharedPreferences("t3quick", Context.MODE_PRIVATE).getBoolean("orderDirty", false)) return
        val order = runCatching { JSONObject(settingsJson ?: return).optJSONObject("settings")?.optJSONArray("projectOrder") }.getOrNull() ?: return
        val keys = (0 until order.length()).mapNotNull { order.optString(it).takeIf { k -> k.isNotBlank() } }
        if (keys.isNotEmpty() && keys != T3Drafts.projectOrder(app)) T3Drafts.setProjectOrder(app, keys)
    }

    /** Reads the shared settings now and then (at most every few minutes) for the order. Blocks. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        val store = T3Store(app)
        push(app)
        if (System.currentTimeMillis() - store.inboxSettingsAt < 3 * 60_000L) return adopt(app, store.inboxSettingsJson)
        val api = T3Api.from(app) ?: return
        val json = runCatching { api.inboxSettingsJson() }.getOrNull() ?: return
        store.inboxSettingsJson = json
        adopt(app, json)
    }
}
