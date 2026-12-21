package app.olauncher.assistant

import android.content.Context
import app.olauncher.data.Prefs
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownSync
import org.json.JSONObject

internal object AssistantState {

    const val TAMA = "tama"

    class Area(val name: String, val every: Long = 0L, val build: (Context) -> JSONObject)

    val areas: List<Area> by lazy {
        listOf(
            Area("lockdown", build = ::lockdown),
            Area("settings") { c -> AssistantSettings.values(c) },
            Area("home", build = HomeOps::state),
            Area("apps", AssistantRules.SLOW_EVERY_MS, AppOps::state),
            Area("limits", AssistantRules.SLOW_EVERY_MS, LimitOps::state),
            Area("defensive", build = DefensiveState::state),
            Area("lists", AssistantRules.SLOW_EVERY_MS, ListOps::state),
            Area("places", AssistantRules.SLOW_EVERY_MS, PlaceOps::state),
            Area("people", AssistantRules.SLOW_EVERY_MS, ListOps::people),
            Area("projects", build = ListOps::projects),
            Area("money", AssistantRules.SLOW_EVERY_MS, MoneyOps::state),
            Area("stats", build = StatOps::state),
            Area("checkin", build = SupplementOps::state),
            Area(TAMA, AssistantRules.TAMA_EVERY_MS, TamaState::state),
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
