package app.olauncher.assistant

import android.content.Context
import app.olauncher.data.MoodStore
import app.olauncher.data.Supplement
import app.olauncher.data.Supplements
import app.olauncher.tama.TamaSaves
import app.olauncher.tama.TamaSnapshots
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate

internal object Mood {

    const val KIND = "mood"

    fun <T> run(c: Ctx, block: (MoodStore) -> T): Pair<T, String?> {
        val store = MoodStore(c.context)
        val before = store.json()
        val value = block(store)
        val diff = MoodDiff.diff(before, store.json())
        if (diff.length() == 0) return value to null
        return value to Tombstones.put(c.context, KIND, JSONObject().put("diff", diff))
    }

    val restorer = Restorer(KIND) { c, data ->
        val diff = data.getJSONArray("diff")
        try {
            MoodStore(c.context).patch { json ->
                val out = MoodDiff.apply(diff, json)
                json.keys().asSequence().toList().forEach { json.remove(it) }
                out.keys().forEach { json.put(it, out.get(it)) }
            }
        } catch (e: MoodDiff.Conflict) {
            AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)
        }
        null
    }
}

internal object StatOps : OpArea {

    private val SCALES = setOf(2, 3, 5)

    fun statObj(s: MoodStore.Stat): JSONObject = JSONObject()
        .put("id", s.id)
        .put("name", s.name)
        .put("colour", s.color)
        .put("daily", s.daily)
        .put("scale", s.scale)
        .put("question", s.question)
        .put("labels", JSONArray(s.labels))
        .put("inverted", s.inverted)
        .put("phrases", JSONArray(s.phrases))
        .put("medicine", s.medicine)
        .put("nextDay", s.nextDay)

    private fun builtIns(d: MoodStore.Data): List<JSONObject> = listOf(
        JSONObject().put("id", MoodStore.MOOD).put("name", "Mood").put("builtIn", true).put("colour", d.moodColor)
            .put("question", d.moodQuestion).put("inverted", d.moodInverted),
        JSONObject().put("id", MoodStore.USAGE).put("name", "Screen time").put("builtIn", true).put("colour", d.usageColor)
            .put("inverted", d.usageInverted),
    )

    private fun objOf(d: MoodStore.Data, id: String): JSONObject? = d.stat(id)?.let(::statObj) ?: builtIns(d).firstOrNull { it.getString("id") == id }

    fun state(context: Context): JSONObject {
        val d = MoodStore(context).load()
        return JSONObject().put("stats", JSONArray((builtIns(d) + d.stats.map(::statObj)).map(::hashed)))
    }

    private fun stat(c: Ctx, d: MoodStore.Data = MoodStore(c.context).load()): JSONObject {
        val id = c.str("stat")
        return objOf(d, id) ?: d.stats.firstOrNull { it.name.equals(id, true) }?.let(::statObj) ?: AssistantRules.missing("There's no stat called $id on the phone.")
    }

    private fun strings(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }

    private fun listArg(o: JSONObject, k: String): List<String> =
        if (o.isNull(k)) emptyList() else o.optJSONArray(k)?.let(::strings) ?: o.optString(k).split(',').map { it.trim() }.filter { it.isNotEmpty() }

    data class StatEdit(val name: String, val color: Int, val daily: Boolean, val question: String, val labels: List<String>, val inverted: Boolean,
                        val phrases: List<String>, val medicine: Boolean, val nextDay: Boolean)

    fun edited(s: MoodStore.Stat, changes: JSONObject): StatEdit {
        var e = StatEdit(s.name, s.color, s.daily, s.question, s.labels, s.inverted, s.phrases, s.medicine, s.nextDay)
        changes.keys().forEach { k ->
            e = when (k) {
                "name" -> e.copy(name = changes.text(k).trim().ifEmpty { AssistantRules.invalid("name is empty") })
                "colour", "color" -> e.copy(color = changes.optInt(k))
                "daily" -> e.copy(daily = changes.optBoolean(k))
                "question" -> e.copy(question = changes.text(k))
                "labels" -> e.copy(labels = listArg(changes, k))
                "phrases" -> e.copy(phrases = listArg(changes, k))
                "inverted" -> e.copy(inverted = changes.optBoolean(k))
                "medicine" -> e.copy(medicine = changes.optBoolean(k))
                "nextDay" -> e.copy(nextDay = changes.optBoolean(k))
                "scale" -> AssistantRules.invalid("A stat's scale can't change once it's made.")
                else -> AssistantRules.invalid("A stat has no $k to change (name, colour, daily, question, labels, phrases, inverted, medicine, next day).")
            }
        }
        return e
    }

    private fun after(c: Ctx, id: String) = objOf(MoodStore(c.context).load(), id)

    private fun row(stat: JSONObject) = listOf(RowRef(ListOps.STATS, stat.getString("id"), stat.getString("name")))

    private fun made(a: Applied) = (a.after as? JSONObject)?.let(::row).orEmpty()

    override val ops = listOf(
        Op("stats.create", locks = Locks.undo { _, a -> made(a) }) { c ->
            val scale = c.optInt("scale") ?: 5
            if (scale !in SCALES) AssistantRules.invalid("scale must be 2, 3 or 5")
            val name = MoodStore.sanitizeName(c.str("name"))
            if (name.isEmpty()) AssistantRules.invalid("name is empty")
            val d = MoodStore(c.context).load()
            val color = c.optInt("color") ?: MoodStore.NEW_STAT_COLORS[d.stats.size % MoodStore.NEW_STAT_COLORS.size]
            val (stat, t) = Mood.run(c) { store ->
                store.addStat(name, color, c.optBool("daily") ?: true, scale, c.optStr("question").orEmpty(), c.optList("labels").orEmpty(),
                    c.optBool("inverted") ?: false, c.optList("phrases").orEmpty(), c.optBool("medicine") ?: false, c.optBool("nextDay") ?: false)
            }
            Applied(null, statObj(stat), t)
        },
        Op("stats.edit", current = { c -> stat(c) }, locks = Locks.both { c -> if (c.obj("changes").has("name")) row(stat(c)) else emptyList() }) { c ->
            val d = MoodStore(c.context).load()
            val before = stat(c, d)
            val id = before.getString("id")
            val changes = c.obj("changes")
            val (_, t) = Mood.run(c) { store ->
                val custom = d.stat(id)
                if (custom != null) {
                    val e = edited(custom, changes)
                    store.editStat(id, e.name, e.color, e.daily, e.question, e.labels, e.inverted, e.phrases, e.medicine, e.nextDay)
                } else {
                    changes.keys().forEach { k -> if (k !in setOf("colour", "color", "question", "inverted")) AssistantRules.invalid("Only the colour, question and inverted can change for ${before.getString("name")}.") }
                    store.editBuiltIn(id, changes.optInt("colour", changes.optInt("color", before.getInt("colour"))),
                        if (changes.has("question")) changes.text("question") else before.optString("question"),
                        changes.optBoolean("inverted", before.optBoolean("inverted")))
                }
            }
            Applied(before, after(c, id), t)
        },
        Op("stats.delete", current = { c -> stat(c) }, locks = Locks.now { c -> row(stat(c)) }) { c ->
            val before = stat(c)
            if (before.optBoolean("builtIn")) AssistantRules.invalid("${before.getString("name")} is built in and can't be deleted.")
            val (_, t) = Mood.run(c) { it.deleteStat(before.getString("id")) }
            Applied(before, null, t)
        },
    )

    override val restorers = listOf(Mood.restorer)
}

internal object SupplementOps : OpArea {

    fun scheduleObj(s: Supplement.Schedule): JSONObject = JSONObject().put("kind", s.kind.name.lowercase()).put("on", s.on).put("off", s.off)
        .put("weekdays", JSONArray(s.weekdays.sorted().map { it.name.lowercase().take(3) }))

    fun schedule(o: JSONObject): Supplement.Schedule {
        val kind = Supplement.Kind.values().firstOrNull { it.name.equals(o.optString("kind", "daily"), true) }
            ?: AssistantRules.invalid("schedule kind must be daily, days, weeks or weekdays")
        val days = o.optJSONArray("weekdays")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().map { w ->
            DayOfWeek.values().firstOrNull { it.name.startsWith(w.trim().uppercase().take(3)) && w.trim().length >= 3 } ?: AssistantRules.invalid("$w isn't a day of the week")
        }.toSet()
        val on = o.optInt("on", 1)
        val off = o.optInt("off", 0)
        if (on < 1 || off < 0) AssistantRules.invalid("Days on must be at least 1, and days off at least 0.")
        if (kind == Supplement.Kind.WEEKDAYS && days.isEmpty()) AssistantRules.invalid("Give the weekdays it's taken on.")
        return Supplement.Schedule(kind, on, off, days)
    }

    fun obj(s: Supplement, today: LocalDate): JSONObject {
        val change = s.changeOn(today) ?: s.changes.lastOrNull()
        return JSONObject()
            .put("id", s.id)
            .put("name", s.name)
            .put("unit", s.unit)
            .put("colour", s.color)
            .put("amount", change?.amount?.toDouble() ?: JSONObject.NULL)
            .put("schedule", change?.schedule?.let(::scheduleObj) ?: JSONObject.NULL)
            .put("stopped", s.isStopped(today))
            .put("startsLater", s.changes.isNotEmpty() && s.changes.first().from > today)
    }

    fun state(context: Context): JSONObject {
        val d = MoodStore(context).load()
        val today = LocalDate.now()
        return JSONObject()
            .put("on", d.promptEnabled)
            .put("time", d.promptMinutes)
            .put("missedDay", d.catchUpEnabled)
            .put("missedUntil", d.catchUpMinutes)
            .put("asks", JSONArray(d.stats.filter { it.daily }.map { it.id }))
            .put("supplements", JSONArray(d.supplements.map { hashed(obj(it, today)) }))
    }

    private fun find(c: Ctx): Supplement {
        val id = c.str("supplement")
        val list = MoodStore(c.context).load().supplements
        return list.firstOrNull { it.id == id } ?: list.firstOrNull { it.name.equals(id, true) } ?: AssistantRules.missing("There's no supplement called $id on the phone.")
    }

    private fun current(c: Ctx): Any? = runCatching { obj(find(c), LocalDate.now()) }.getOrNull()

    fun applyChanges(s: Supplement, changes: JSONObject, today: LocalDate): Supplement {
        var out = s
        changes.keys().forEach { k ->
            if (k !in setOf("name", "unit", "amount", "schedule", "stopped")) AssistantRules.invalid("A supplement has no $k to change (name, unit, amount, schedule, stopped).")
        }
        if (changes.has("name")) out = out.copy(name = MoodStore.sanitizeName(changes.text("name")).ifEmpty { AssistantRules.invalid("name is empty") })
        if (changes.has("unit")) out = out.copy(unit = MoodStore.sanitizeUnit(changes.text("unit")))
        val now = out.changeOn(today) ?: out.changes.lastOrNull()
        val stop = if (changes.has("stopped")) changes.optBoolean("stopped") else null
        if (stop == true) return Supplements.stop(out, today)
        if (changes.has("amount") || changes.has("schedule") || stop == false) {
            val amount = if (changes.has("amount")) changes.optDouble("amount").toFloat().also { if (it.isNaN() || it <= 0f) AssistantRules.invalid("amount must be more than 0") }
                else now?.amount ?: 1f
            val schedule = changes.optJSONObject("schedule")?.let(::schedule) ?: now?.schedule ?: Supplement.Schedule(Supplement.Kind.DAILY)
            out = Supplements.change(out, today, amount, schedule)
        }
        return out
    }

    fun dayFixed(s: Supplement, date: LocalDate, taken: Boolean): Supplement {
        if (!s.isActive(date)) AssistantRules.invalid("${s.name} wasn't being taken on $date.")
        return s.copy(fixes = if (taken == s.isScheduled(date)) s.fixes - date else s.fixes + (date to taken))
    }

    private fun row(c: Ctx) = find(c).let { listOf(RowRef(RowLockOps.SUPPLEMENTS, it.id, it.name)) }

    private fun made(a: Applied) = (a.after as? JSONObject)?.let { listOf(RowRef(RowLockOps.SUPPLEMENTS, it.getString("id"), it.getString("name"))) }.orEmpty()

    override val ops = listOf(
        Op("supplements.add", locks = Locks.undo { _, a -> made(a) }) { c ->
            val today = LocalDate.now()
            val amount = c.optDouble("amount")?.toFloat() ?: 1f
            if (amount <= 0f) AssistantRules.invalid("amount must be more than 0")
            val schedule = if (c.has("schedule")) schedule(c.obj("schedule")) else Supplement.Schedule(Supplement.Kind.DAILY)
            val (s, t) = Mood.run(c) { store ->
                store.addSupplement(c.str("name"), c.optStr("unit").orEmpty(), amount, schedule, today).also { if (it != null) store.markSupplementsChanged(today) }
            }
            Applied(null, s?.let { obj(it, today) }, t)
        },
        Op("supplements.edit", current = ::current, locks = Locks.both(::row)) { c ->
            val today = LocalDate.now()
            val s = find(c)
            val changes = c.obj("changes")
            val new = applyChanges(s, changes, today)
            val (_, t) = Mood.run(c) { store ->
                store.editSupplement(s.id) { new }
                if (changes.has("stopped") && !changes.optBoolean("stopped") && s.isStopped(today)) store.markSupplementsChanged(today)
            }
            Applied(obj(s, today), obj(new, today), t)
        },
        Op("supplements.delete", current = ::current, locks = Locks.now(::row)) { c ->
            val s = find(c)
            val (_, t) = Mood.run(c) { it.deleteSupplement(s.id) }
            Applied(obj(s, LocalDate.now()), null, t)
        },
        Op("supplements.day.set", current = ::current, locks = Locks.none("records whether it was taken")) { c ->
            val s = find(c)
            val date = runCatching { LocalDate.parse(c.str("date")) }.getOrNull() ?: AssistantRules.invalid("date must be YYYY-MM-DD")
            val new = dayFixed(s, date, c.bool("taken"))
            val (_, t) = Mood.run(c) { store -> store.editSupplement(s.id) { new } }
            Applied(s.isTaken(date), new.isTaken(date), t)
        },
    )

    override val restorers = listOf(Mood.restorer)
}

internal object JournalOps : OpArea {

    private fun date(c: Ctx): LocalDate = runCatching { LocalDate.parse(c.str("date")) }.getOrNull() ?: AssistantRules.invalid("date must be YYYY-MM-DD")

    private fun row(c: Ctx) = date(c).let { listOf(RowRef(RowLockOps.JOURNAL, it.toString(), it.toString())) }

    override val ops = listOf(
        Op("journal.replace", locks = Locks.both(::row)) { c ->
            val date = date(c)
            val text = c.str("text")
            val before = MoodStore(c.context).getDay(date)?.note
            val (_, t) = Mood.run(c) { it.setNote(date, text) }
            Applied(before, MoodStore(c.context).getDay(date)?.note, t)
        },
        Op("journal.delete", locks = Locks.now(::row)) { c ->
            val date = date(c)
            val before = MoodStore(c.context).getDay(date)?.note ?: AssistantRules.missing("There's no journal entry for $date.")
            val (_, t) = Mood.run(c) { it.setNote(date, null) }
            Applied(before, null, t)
        },
    )

    override val restorers = listOf(Mood.restorer)
}

internal object TamaState {
    fun state(context: Context): JSONObject {
        val out = JSONObject()
        runCatching { TamaSaves.read(context).newest?.stamp }.getOrNull()?.let { out.put("lastSaved", it.timestampMs) }
        runCatching { TamaSnapshots.list(context) }.getOrNull()?.let { list ->
            out.put("snapshots", JSONArray(list.map { JSONObject().put("id", it.id).put("name", it.name).put("created", it.created).put("ageSeconds", it.ageSeconds) }))
        }
        return out
    }
}
