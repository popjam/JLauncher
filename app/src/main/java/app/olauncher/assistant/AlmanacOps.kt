package app.olauncher.assistant

import android.content.Context
import android.content.Intent
import app.olauncher.MainActivity
import app.olauncher.helper.OwnIntents
import app.olauncher.t3.AlmanacStore
import app.olauncher.t3.T3Push
import app.olauncher.ui.AlmanacPages
import app.olauncher.ui.RowGate
import org.json.JSONArray
import org.json.JSONObject

internal object AlmanacOps : OpArea {

    override val ops: List<Op> = listOf(
        Op("almanac.open", offMain = true, locks = Locks.none("changes nothing: it opens a page, and refuses while that page is locked"), apply = ::open),
    )

    private fun open(c: Ctx): Applied {
        val number = if (c.has("number")) c.int("number") else null
        val moods = c.has("moods") && c.bool("moods")
        if (moods && number == null) AssistantRules.invalid("moods needs a character's number")
        val entry = number?.let { n -> AlmanacStore.index(c.context).entry(n) ?: AssistantRules.missing("Almanac on the phone has no character $n.") }
        val route = when {
            entry == null -> AlmanacPages.list(c.context)
            moods -> AlmanacPages.moods(entry.number)
            else -> AlmanacPages.character(entry.number)
        }
        if (RowGate.refusesQuietly(c.context, AlmanacPages.PATH) || RowGate.until(c.context, route) != null)
            AssistantRules.refuse(AssistantRules.Code.LOCKDOWN, "Almanac is locked on the phone.")
        val send = OwnIntents.marked(c.context, Intent(c.context, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(T3Push.EXTRA_OPEN, true).putExtra(T3Push.EXTRA_PAGE, route.destination).putExtra(T3Push.EXTRA_PAGE_ARGS, route.args)
        PhoneActionOps.launch(c.context, send, "Android blocked opening Almanac.", "Almanac didn't open.")
        return Applied(null, jsonOf("opened" to (entry?.name ?: "Almanac"), "moods" to moods))
    }

    fun state(context: Context): JSONObject {
        val index = AlmanacStore.index(context)
        return JSONObject().put("bytes", AlmanacStore.bytes(context)).put("characters", JSONArray(index.characters.map {
            jsonOf("number" to it.number, "name" to it.name, "what" to it.what, "date" to it.date, "moods" to it.moods, "sounds" to it.sounds,
                "onPhone" to (index.done[it.number] == it.changedAt))
        }))
    }
}
