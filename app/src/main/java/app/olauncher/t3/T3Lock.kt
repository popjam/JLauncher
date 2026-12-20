package app.olauncher.t3

import android.content.Context
import org.json.JSONObject

object T3Lock {

    const val FAMILY = "com.t3tools.t3code"
    const val MAC_BUNDLE = "com.t3tools.t3mod"

    enum class Notify(val wire: String) {
        NORMAL("normal"), SILENT("silent"), HOLD("hold"), URGENT("urgent"), BY_TYPE("byType");
        companion object { fun of(w: String?) = entries.firstOrNull { it.wire == w } ?: URGENT }
    }

    enum class KindRule(val wire: String) {
        NORMAL("normal"), SILENT("silent"), HOLD("hold");
        companion object { fun of(w: String?, fallback: KindRule) = entries.firstOrNull { it.wire == w } ?: fallback }
    }

    data class Settings(
        val quickSheet: Boolean = true,
        val paReplies: Boolean = true,
        val browser: Boolean = true,
        val raycast: Boolean = true,
        val notifications: Notify = Notify.URGENT,
        val finished: KindRule = KindRule.HOLD,
        val questions: KindRule = KindRule.HOLD,
        val approvals: KindRule = KindRule.NORMAL,
    ) {
        fun json(): JSONObject = JSONObject()
            .put("quickSheet", quickSheet).put("paReplies", paReplies).put("browser", browser).put("raycast", raycast)
            .put("notifications", notifications.wire)
            .put("byType", JSONObject().put("finished", finished.wire).put("questions", questions.wire).put("approvals", approvals.wire))

        companion object {
            fun of(o: JSONObject?): Settings {
                if (o == null) return Settings()
                val by = o.optJSONObject("byType")
                return Settings(
                    o.optBoolean("quickSheet", true), o.optBoolean("paReplies", true), o.optBoolean("browser", true), o.optBoolean("raycast", true),
                    Notify.of(o.optString("notifications").ifBlank { null }),
                    KindRule.of(by?.optString("finished"), KindRule.HOLD),
                    KindRule.of(by?.optString("questions"), KindRule.HOLD),
                    KindRule.of(by?.optString("approvals"), KindRule.NORMAL),
                )
            }
        }
    }

    data class State(val until: Long?, val byLockdown: Boolean, val settings: Settings, val startedAt: Long)

    fun current(context: Context): State? = null
}
