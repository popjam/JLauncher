package app.olauncher.assistant

import android.content.Context
import app.olauncher.data.Prefs
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownSync
import org.json.JSONObject

internal object AssistantState {

    const val TAMA = "tama"

    val areas: List<Pair<String, (Context) -> JSONObject>> by lazy {
        listOf(
            "lockdown" to ::lockdown,
            "settings" to { c: Context -> AssistantSettings.values(c) },
        )
    }

    fun lockdown(context: Context): JSONObject {
        val prefs = Prefs(context)
        val state = AssistantSync.lockState(context, prefs)
        return JSONObject()
            .put("assistantOn", LockdownSync.assistantOn(context))
            .put("on", state.on)
            .put("open", state.open)
            .put("timedEnd", state.timedEnd ?: JSONObject.NULL)
            .put("lockdownStamp", state.stamp)
            .put("changingApps", state.changingApps)
            .put("hiddenApps", state.hiddenApps)
            .put("why", Lockdown.why(context, prefs)?.name ?: JSONObject.NULL)
    }
}
