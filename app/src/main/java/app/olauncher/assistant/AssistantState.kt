package app.olauncher.assistant

import android.content.Context
import app.olauncher.data.Prefs
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownSync
import app.olauncher.helper.VoiceLog
import org.json.JSONObject

internal object AssistantState {

    const val TAMA = "tama"

    const val LOCKDOWN = "lockdown"
    const val CLOCK = "clock"
    const val UPDATE = "update"
    const val ALMANAC = "almanac"
    const val SETTINGS = "settings"

    class Area(val name: String, val every: Long = AssistantRules.FAST_EVERY_MS, val build: (Context) -> JSONObject)

    val areas: List<Area> by lazy {
        listOf(
            Area(LOCKDOWN, 0L, ::lockdown),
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
            Area(CLOCK, build = PhoneActionOps::clockState),
            Area(AlarmOps.AREA, build = AlarmOps::state),
            Area(WorkoutOps.AREA, build = WorkoutOps::state),
            Area(ALMANAC, AssistantRules.SLOW_EVERY_MS, AlmanacOps::state),
            Area("voice", build = VoiceLog::state),
            Area(UPDATE, build = app.olauncher.t3.T3AutoInstall::state),
            Area(TAMA, AssistantRules.TAMA_EVERY_MS, TamaState::state),
        )
    }

    fun touched(op: String, args: JSONObject): Set<String> {
        val all = names - TAMA
        return when (op.substringBefore('.')) {
            "setting" -> when (args.optString("id").substringBefore('.')) {
                "home", "gestures" -> setOf(LOCKDOWN, "home")
                "lists" -> setOf(LOCKDOWN, "lists", "people", "projects")
                "lockdown" -> setOf(LOCKDOWN, "defensive", "limits")
                "checkIn" -> setOf(LOCKDOWN, "checkin")
                else -> setOf(LOCKDOWN)
            }
            "home" -> if (op == "home.app.look") setOf(LOCKDOWN, "home", "apps") else setOf(LOCKDOWN, "home")
            "defensive" -> setOf(LOCKDOWN, "defensive", "limits")
            "apps" -> setOf(LOCKDOWN, "apps", "home", "limits")
            "limits", "pauses" -> setOf(LOCKDOWN, "limits")
            "lockdown" -> setOf(LOCKDOWN, "places")
            "lists", "cards" -> setOf(LOCKDOWN, "lists", "people", "projects")
            "places" -> setOf(LOCKDOWN, "places", "lists")
            "money" -> setOf(LOCKDOWN, "money", "lists")
            "stats" -> setOf(LOCKDOWN, "stats", "checkin", "lists")
            "supplements" -> setOf(LOCKDOWN, "checkin")
            "journal", "sound", "volume", "brightness", "torch", "dnd" -> setOf(LOCKDOWN)
            "almanac" -> setOf(LOCKDOWN, ALMANAC)
            "alarm" -> setOf(LOCKDOWN, CLOCK, AlarmOps.AREA)
            "workout" -> setOf(LOCKDOWN, WorkoutOps.AREA, "stats", "checkin")
            "timer" -> setOf(LOCKDOWN, CLOCK)
            else -> all
        }
    }

    val names = setOf(LOCKDOWN, "home", "apps", "limits", "defensive", "lists", "places", "people", "projects", "money", "stats", "checkin", CLOCK, AlarmOps.AREA, WorkoutOps.AREA, ALMANAC, "voice", UPDATE, TAMA)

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
