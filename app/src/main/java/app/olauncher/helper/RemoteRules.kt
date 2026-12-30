package app.olauncher.helper

object RemoteRules {

    data class State(val on: Boolean, val never: Boolean, val timed: Boolean, val held: Boolean)

    fun refusesEnd(state: State, fromAssistant: Boolean) = if (fromAssistant) state.held else state.on && state.never

    fun refusesLoosening(state: State, fromAssistant: Boolean) =
        if (fromAssistant) state.held else state.on && (state.never || state.timed)

    fun loosens(key: String, old: String, new: String, phraseLength: Int): Boolean = when (key) {
        RemoteSettings.SCHEDULES -> Lockdown.coverageLost(Lockdown.parseSchedules(old), Lockdown.parseSchedules(new))
        RemoteSettings.TRIGGERS -> {
            val after = Lockdown.parseTriggers(new)
            Lockdown.parseTriggers(old).any { o -> after.none { it.until == o.until && it.minutes <= o.minutes } }
        }
        RemoteSettings.BREAKS -> Breaks.Config.decode(old).loosensTo(Breaks.Config.decode(new), phraseLength)
        RemoteSettings.CHALLENGE -> Challenge.loosens(Challenge.decode(old) ?: Challenge.DEFAULT, Challenge.decode(new) ?: Challenge.DEFAULT, phraseLength)
        RemoteSettings.PHRASE -> new.length < old.length
        else -> true
    }

    fun itemsLoosen(old: Map<String, BlockItems.Item>, new: Map<String, BlockItems.Item>): Boolean =
        old.any { (id, item) -> Lockdown.Device.values().any { BlockItems.loosens(BlockItems.state(item, it), BlockItems.state(new[id], it)) } }

    fun assistantLoosens(old: Map<String, BlockItems.Item>, new: Map<String, BlockItems.Item>): Boolean =
        old[AssistantLockdown.ID]?.let { itemsLoosen(mapOf(AssistantLockdown.ID to it), new) } == true

    fun keepAssistant(local: Map<String, BlockItems.Item>, merged: Map<String, BlockItems.Item>, now: Long): Map<String, BlockItems.Item> =
        local[AssistantLockdown.ID]?.let { strictest(mapOf(AssistantLockdown.ID to it), merged, now) } ?: merged

    fun strictest(local: Map<String, BlockItems.Item>, merged: Map<String, BlockItems.Item>, now: Long): Map<String, BlockItems.Item> {
        var out = merged
        local.forEach { (id, item) ->
            Lockdown.Device.values().forEach { device ->
                val had = BlockItems.state(item, device)
                if (BlockItems.loosens(had, BlockItems.state(out[id], device)))
                    out = out + (id to BlockItems.stamped(out[id] ?: item, device, had, now))
            }
        }
        return out
    }
}
