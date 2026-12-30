package app.olauncher.assistant

import android.content.Context
import app.olauncher.alarm.Alarm
import app.olauncher.alarm.AlarmCheck
import app.olauncher.alarm.AlarmLook
import app.olauncher.alarm.AlarmPhone
import app.olauncher.alarm.AlarmRunner
import app.olauncher.alarm.AlarmStore
import app.olauncher.alarm.AlarmTask
import app.olauncher.alarm.AlarmTimes
import app.olauncher.ui.AlarmPages
import app.olauncher.ui.RowGate
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal object AlarmOps : OpArea {

    const val AREA = "alarms"
    private const val KIND = "alarm"
    private const val SHORTEST = 5
    private const val LONGEST = 24 * 60
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val HARD = listOf("easy", "medium", "hard")
    private val FIELDS = listOf("time", "days", "name", "tasks", "surprise", "steps", "shakes", "sums", "sumsLevel", "snoozes", "snoozeMinutes", "check", "volume", "louder", "vibrate", "screen")

    private fun stamp(ms: Long): String = STAMP.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    private fun clock(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

    private fun label(a: Alarm) = a.name.ifEmpty { "The ${clock(a.minute)} alarm" }

    fun obj(context: Context, a: Alarm, now: ZonedDateTime = ZonedDateTime.now()): JSONObject = jsonOf(
        "id" to a.id, "time" to clock(a.minute), "on" to a.on, "days" to JSONArray(a.days.sorted().map { PhoneRules.DAY_NAMES[it.value - 1] }),
        "next" to AlarmTimes.next(a, now)?.let(STAMP::format), "skipsNext" to AlarmTimes.skips(a, now), "name" to a.name,
        "tasks" to JSONArray(a.tasks.map { it.id }), "surprise" to a.surprise, "steps" to a.steps, "shakes" to a.shakes, "sums" to a.sums, "sumsLevel" to HARD[a.hard],
        "codeSaved" to (a.code != null), "photoSaved" to (a.photo != null), "tagSaved" to (a.tag != null),
        "snoozes" to a.snoozes, "snoozeMinutes" to a.snoozeMinutes, "check" to a.check.id, "volume" to a.volume, "louder" to a.louder, "vibrate" to a.vibrate, "screen" to a.look.id,
        "lockedUntil" to AlarmStore.lockedUntil(context, a.id)?.let(::stamp))

    fun state(context: Context): JSONObject {
        val now = ZonedDateTime.now()
        val all = AlarmTimes.ordered(AlarmStore.all(context), now)
        return JSONObject().put("ringing", AlarmRunner.run(context)?.live == true).put("alarms", JSONArray(all.map { hashed(obj(context, it, now)) }))
    }

    private fun find(c: Ctx): Alarm {
        val id = c.str("alarm")
        return AlarmStore.get(c.context, id) ?: AssistantRules.missing("There's no alarm called $id on the phone.")
    }

    private fun current(c: Ctx): Any? = AlarmStore.get(c.context, c.str("alarm"))?.let { obj(c.context, it) }

    private fun ref(a: Alarm) = listOf(RowRef(RowLockOps.ALARMS, a.id, label(a)))

    private fun row(c: Ctx) = ref(find(c))

    private fun quiet(c: Context, id: String) {
        if (AlarmStore.ringing(c, id)) AssistantRules.refuse(AssistantRules.Code.LOCKDOWN, "That alarm is ringing or being checked. Only James can stop it, on the phone.")
    }

    private fun kept(done: Boolean) {
        if (!done) AssistantRules.refuse(AssistantRules.Code.LOCKDOWN, "The phone refused: that alarm is locked or ringing.")
    }

    private fun note(c: Ctx, id: String, before: Alarm?) =
        Tombstones.put(c.context, KIND, JSONObject().put("id", id).put("before", before?.json() ?: JSONObject.NULL).put("after", AlarmStore.get(c.context, id)?.json()?.toString() ?: ""))

    private fun changed(c: Ctx, by: (Alarm) -> Alarm): Applied {
        val before = find(c)
        quiet(c.context, before.id)
        kept(AlarmStore.put(c.context, by(before)))
        val after = AlarmStore.get(c.context, before.id)
        return Applied(obj(c.context, before), after?.let { obj(c.context, it) }, if (after == before) null else note(c, before.id, before))
    }

    private fun days(names: List<String>?) = PhoneRules.days(names) ?: AssistantRules.invalid("days are mon to sun")

    private fun minute(text: String) = PhoneRules.time(text)?.let { (h, m) -> h * 60 + m } ?: AssistantRules.invalid("time must be HH:MM")

    fun edited(context: Context?, a: Alarm, changes: JSONObject, now: ZonedDateTime): Alarm {
        changes.keys().asSequence().firstOrNull { it !in FIELDS }?.let { AssistantRules.invalid("An alarm has no $it to change (${FIELDS.joinToString()}).") }
        fun number(name: String, was: Int, range: IntRange): Int {
            if (!changes.has(name)) return was
            val n = changes.optInt(name, Int.MIN_VALUE)
            if (n !in range) AssistantRules.invalid("$name must be ${range.first} to ${range.last}")
            return n
        }
        fun flag(name: String, was: Boolean) = if (!changes.has(name)) was else when (changes.optString(name).lowercase()) {
            "true", "on", "yes" -> true
            "false", "off", "no" -> false
            else -> AssistantRules.invalid("$name must be on or off")
        }
        val tasks = if (!changes.has("tasks")) a.tasks else changes.textList("tasks").map { t ->
            AlarmTask.of(t.lowercase()) ?: AssistantRules.invalid("$t isn't a task (${AlarmTask.entries.joinToString { it.id }}).")
        }.distinct().ifEmpty { AssistantRules.invalid("An alarm needs at least one task.") }
        (tasks - a.tasks.toSet()).forEach { t ->
            if (!a.ready(t)) AssistantRules.invalid("James has to save the ${when (t) { AlarmTask.SCAN -> "code"; AlarmTask.PHOTO -> "place"; else -> "tag" }} on the phone first (${label(a)} › Tasks).")
            if (context != null && !AlarmPhone.works(context, t)) AssistantRules.needsPermission("camera or NFC")
        }
        val out = a.copy(
            name = if (changes.has("name")) changes.text("name").trim().take(Alarm.NAME_MOST) else a.name,
            tasks = tasks, surprise = flag("surprise", a.surprise),
            steps = number("steps", a.steps, Alarm.STEPS), shakes = number("shakes", a.shakes, Alarm.SHAKES), sums = number("sums", a.sums, Alarm.SUMS),
            hard = if (changes.has("sumsLevel")) HARD.indexOf(changes.optString("sumsLevel").lowercase()).takeIf { it >= 0 } ?: AssistantRules.invalid("sumsLevel is easy, medium or hard") else a.hard,
            snoozes = number("snoozes", a.snoozes, Alarm.SNOOZES), snoozeMinutes = number("snoozeMinutes", a.snoozeMinutes, Alarm.SNOOZE_MINUTES),
            check = if (changes.has("check")) AlarmCheck.of(changes.optString("check").lowercase()) ?: AssistantRules.invalid("check is ${AlarmCheck.entries.joinToString { it.id }}") else a.check,
            volume = number("volume", a.volume, Alarm.VOLUME), louder = flag("louder", a.louder), vibrate = flag("vibrate", a.vibrate),
            look = if (changes.has("screen")) AlarmLook.of(changes.optString("screen").lowercase()) ?: AssistantRules.invalid("screen is ${AlarmLook.entries.joinToString { it.id }}") else a.look)
        if (!changes.has("time") && !changes.has("days")) return out
        return AlarmTimes.timed(out, if (changes.has("time")) minute(changes.optString("time")) else a.minute, if (changes.has("days")) days(changes.textList("days")) else a.days, now)
    }

    private fun made(a: Applied) = (a.after as? JSONObject)?.optString("id")?.takeIf { it.isNotEmpty() }?.let { listOf(RowRef(RowLockOps.ALARMS, it, "That alarm")) }.orEmpty()

    override val ops = listOf(
        Op("alarm.set", locks = Locks.undo { _, a -> made(a) }) { c ->
            val added = AlarmStore.add(c.context, minute(c.str("time")), days(c.optList("days")), c.optStr("label").orEmpty())
            val now = AlarmStore.get(c.context, added.alarm.id) ?: PhoneActionOps.failed("The alarm wasn't saved.")
            val next = AlarmTimes.next(now, ZonedDateTime.now()) ?: PhoneActionOps.failed("The alarm has no time to ring.")
            Applied(null, jsonOf("alarm" to STAMP.format(next), "confirmed" to true, "id" to now.id), note(c, now.id, added.before))
        },
        Op("alarm.edit", current = ::current, locks = Locks.both(::row)) { c -> changed(c) { edited(c.context, it, c.obj("changes"), ZonedDateTime.now()) } },
        Op("alarm.turn", current = ::current, locks = Locks.both(::row)) { c ->
            val on = c.bool("on")
            changed(c) { if (on) AlarmTimes.turnedOn(it, ZonedDateTime.now()) else it.copy(on = false, date = null, skip = null) }
        },
        Op("alarm.skip", current = ::current, locks = Locks.both(::row)) { c ->
            val skip = c.optBool("skip") ?: true
            changed(c) { a ->
                if (a.once || !a.on) AssistantRules.invalid("Only a repeating alarm that's on can skip its next time. Turn this one off instead.")
                if (skip) AlarmTimes.skipNext(a, ZonedDateTime.now()) else a.copy(skip = null)
            }
        },
        Op("alarm.delete", current = ::current, locks = Locks.both(::row)) { c ->
            val before = find(c)
            quiet(c.context, before.id)
            kept(AlarmStore.delete(c.context, before.id))
            Applied(obj(c.context, before), null, note(c, before.id, before))
        },
        Op("alarm.lock", locks = Locks.none("a locked row can be locked for longer")) { c ->
            val a = find(c)
            val minutes = c.optInt("minutes")
            if (minutes != null && minutes !in SHORTEST..LONGEST) AssistantRules.invalid("A lock is $SHORTEST minutes to 24 hours.")
            val before = AlarmStore.lockedUntil(c.context, a.id)
            val thing = RowGate.thing(c.context, AlarmPages.route(a.id)) ?: AssistantRules.invalid("That alarm can't be locked from here.")
            Applied(before?.let(::stamp), RowGate.lock(c.context, thing, label(a), minutes, buzz = false)?.let(::stamp))
        },
    )

    override val restorers = listOf(Restorer(KIND) { c, data ->
        val id = data.getString("id")
        quiet(c.context, id)
        val before = data.optJSONObject("before")?.let(Alarm::of)
        val now = AlarmStore.get(c.context, id)
        if (now?.json()?.toString().orEmpty() != data.optString("after")) AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)
        kept(if (before == null) now == null || AlarmStore.delete(c.context, id) else AlarmStore.put(c.context, revived(before, ZonedDateTime.now())))
        AlarmStore.get(c.context, id)?.let { obj(c.context, it) }
    })

    fun revived(a: Alarm, now: ZonedDateTime): Alarm = if (AlarmTimes.passed(a, now)) AlarmTimes.rang(a) else a
}
