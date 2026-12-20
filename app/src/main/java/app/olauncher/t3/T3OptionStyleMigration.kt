package app.olauncher.t3

import android.content.Context
import org.json.JSONObject

object T3OptionStyleMigration {

    @Volatile private var triedThisRun = false

    fun run(context: Context) {
        val app = context.applicationContext
        val store = T3Store(app)
        val local = store.localOptionStyle ?: return
        if (local == T3Store.OPTION_PLAIN) return store.dropLocalOptionStyle()
        if (store.inboxSettingsJson == null) {
            val json = runCatching { T3Api.from(app)?.inboxSettingsJson() }.getOrNull() ?: return
            store.inboxSettingsJson = json
        }
        val shared = store.sharedOptionStyle ?: return
        if (shared != T3Store.OPTION_PLAIN) return store.dropLocalOptionStyle()
        synchronized(this) {
            if (triedThisRun) return
            triedThisRun = true
        }
        val api = T3Api.from(app) ?: return
        try {
            val reply = api.patchInboxSettings(T3InboxPatch.quiz("optionStyle", T3QuizSettings.OPTION_STYLES[local]))
            store.inboxSettingsJson = reply
            val kept = runCatching { JSONObject(reply).optJSONObject("settings")?.optJSONObject("quiz")?.has("optionStyle") }.getOrNull() == true
            if (kept) store.dropLocalOptionStyle()
        } catch (_: T3Failure) {
            triedThisRun = false
        }
    }
}
