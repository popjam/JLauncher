package app.olauncher.assistant

import app.olauncher.helper.Defensive
import app.olauncher.helper.DefensiveCheck
import app.olauncher.helper.DefensiveStore
import app.olauncher.ui.DefensivePrompt

internal object DefensiveOps : OpArea {

    const val ANSWER = "defensive.answer"
    private const val ANSWERED = "That suggestion was already answered."

    override val ops = listOf(Op(ANSWER, locks = Locks.none("only adds locks"), apply = { c ->
        val id = c.str("id")
        if (id in DefensiveStore.answered(c.context)) AssistantRules.refuse(AssistantRules.Code.CONFLICT, ANSWERED)
        val s = DefensiveCheck.open(c.context)?.takeIf { it.id == id }
            ?: AssistantRules.missing("That suggestion isn't open any more.")
        val other = c.args.optJSONObject("fix")
        val pick = c.optStr("pick")
        val taken = when {
            other != null -> {
                val checked = DefensiveCheck.check(c.context, s, other)
                val fix = checked.fix ?: AssistantRules.invalid(checked.why)
                DefensiveCheck.acceptOther(c.context, s, fix, Defensive.CHAT) to Defensive.label(fix)
            }
            pick == "not-now" -> DefensiveCheck.decline(c.context, s, Defensive.CHAT) to "Not now"
            pick == "tomorrow" -> DefensiveCheck.decline(c.context, s, Defensive.CHAT, Defensive.TOMORROW) to "Tomorrow"
            else -> {
                val index = s.options.indexOfFirst { it.id == pick }
                if (index < 0) AssistantRules.invalid("That isn't one of the suggestion's options.")
                DefensiveCheck.accept(c.context, s, index, Defensive.CHAT) to s.options[index].label
            }
        }
        if (!taken.first) AssistantRules.refuse(AssistantRules.Code.CONFLICT, ANSWERED)
        DefensivePrompt.closeIf(id)
        Applied(null, jsonOf("label" to taken.second))
    }))
}
