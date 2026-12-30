package app.olauncher.assistant

import app.olauncher.assistant.AssistantRules.Guard

internal class Restorer(val kind: String, val guard: (Ctx, org.json.JSONObject) -> Guard = { _, _ -> Guard.NONE }, val run: (Ctx, org.json.JSONObject) -> Any?)

internal interface OpArea {
    val ops: List<Op>
    val restorers: List<Restorer> get() = emptyList()
}

internal object AssistantOps {

    private val areas: List<OpArea> by lazy {
        listOf(AssistantSettings.op, HomeOps, AlarmOps, HomeLookOps, AppOps, LimitOps, LockdownPlaceOps, ListOps, RowLockOps, RowNameOps, PlaceOps, MoneyOps, StatOps, SupplementOps, JournalOps, PhoneActionOps, DefensiveOps, AlmanacOps, WorkoutOps)
    }

    val restorers: Map<String, Restorer> by lazy { areas.flatMap { it.restorers }.associateBy { it.kind } }

    private val restore = Op(
        name = "restore",
        locks = Locks.none("checked from the rows of the change it takes back"),
        guard = { c -> Tombstones.peek(c.context, c.str("tombstone"))?.let { (kind, data) -> restorers[kind]?.guard?.invoke(c, data) } ?: Guard.NONE },
        apply = { c ->
            val id = c.str("tombstone")
            val (kind, data) = Tombstones.peek(c.context, id) ?: AssistantRules.missing("Nothing to restore: it's over 30 days old or already restored.")
            RowLockOps.refuseLocked(c.context, Tombstones.rows(c.context, id))
            val restorer = restorers[kind] ?: AssistantRules.refuse(AssistantRules.Code.OLD_BUILD, AssistantRules.Messages.OLD_BUILD)
            val after = restorer.run(c, data)
            Tombstones.take(c.context, id)
            Applied(null, after)
        },
    )

    val all: Map<String, Op> by lazy { (areas.flatMap { it.ops } + restore).associateBy { it.name } }

    val names: List<String> get() = all.keys.sorted()
}
