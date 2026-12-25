package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Formats
import app.olauncher.helper.Sleep
import app.olauncher.helper.Social
import app.olauncher.helper.StatInfo
import app.olauncher.helper.StatKind
import app.olauncher.helper.allStats
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

internal class OverviewFigures(val context: Context) {

    private val store = MoodStore(context)
    private val resources = context.resources

    var data = MoodStore.Data()
        private set
    var stats = emptyList<StatInfo>()
        private set
    var scores = emptyMap<String, Map<LocalDate, Int>>()
        private set

    val shown: List<StatInfo> get() = stats.filter { it.id !in data.hiddenInGraph }

    private val dates = java.util.concurrent.ConcurrentHashMap<String, java.util.Optional<LocalDate>>()

    private fun dateOf(key: String): LocalDate? =
        dates.getOrPut(key) { java.util.Optional.ofNullable(runCatching { LocalDate.parse(key) }.getOrNull()) }.orElse(null)

    init {
        data = store.load()
        stats = context.allStats(data)
        val prefs = context.getSharedPreferences(PREFS, 0)
        if (!prefs.getBoolean(PICKED, false)) {
            prefs.edit().putBoolean(PICKED, true).apply()
            if (data.hiddenInGraph.isEmpty() && stats.size > FIRST_PICK) {
                store.setHiddenInGraph(stats.drop(FIRST_PICK).map { it.id }.toSet())
                data = store.load()
            }
        }
        val known = prefs.getStringSet(KNOWN, null)
        val ids = stats.map { it.id }.toSet()
        if (known != null && !StatsHomeFragment.showsNewStats(context)) {
            val added = ids - known
            if (added.isNotEmpty()) {
                store.setHiddenInGraph(data.hiddenInGraph + added)
                data = store.load()
            }
        }
        if (known != ids) prefs.edit().putStringSet(KNOWN, ids).apply()
        scores = stats.associate { stat ->
            stat.id to data.days.entries.mapNotNull { (key, day) ->
                val face = day.face(stat.id) ?: return@mapNotNull null
                val date = dateOf(key) ?: return@mapNotNull null
                date to MoodStore.score(face, stat.inverted)
            }.toMap()
        }
    }

    private fun getString(id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun decimal(value: Float) = Formats.decimal(value)

    fun hide(ids: Set<String>) {
        context.getSharedPreferences(PREFS, 0).edit().putBoolean(PICKED, true).apply()
        store.setHiddenInGraph(ids)
        data = store.load()
    }

    fun defaultPicks(): Set<String> =
        stats.filter { it.id == MoodStore.MOOD || it.id == MoodStore.USAGE || it.name.lowercase() in DEFAULT_NAMES }.map { it.id }.toSet()

    fun dates(): List<LocalDate> = data.days.keys.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.sorted()

    fun faceName(stat: StatInfo, face: Int): String {
        val place = stat.faces.indexOf(face)
        stat.labels.getOrNull(place)?.takeIf { it.isNotEmpty() }?.let { return it }
        return when {
            stat.id == MoodStore.MOOD -> resources.getStringArray(R.array.mood_names)[face]
            stat.id == MoodStore.USAGE -> resources.getStringArray(R.array.usage_faces)[face]
            stat.isBlank(face) -> getString(R.string.none_taken)
            stat.medicine && stat.faces.size == 2 -> getString(R.string.taken)
            stat.medicine -> getString(R.string.dose_number, place)
            else -> MoodStore.score(face, stat.inverted).toString()
        }
    }

    fun remembered(today: LocalDate): Pair<LocalDate, String>? {
        val old = data.days.entries.mapNotNull { (key, day) ->
            val note = day.note ?: return@mapNotNull null
            val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
            (date to note).takeIf { date < today.minusDays(REMEMBER_AFTER_DAYS) }
        }.sortedBy { it.first }
        return if (old.isEmpty()) null else old[Random(today.toEpochDay()).nextInt(old.size)]
    }

    class WeekRow(val stat: StatInfo, val now: Float, val before: Float?) {
        val change: Float? get() = before?.let { now - it }
    }

    fun thisWeek(): List<WeekRow> {
        val today = LocalDate.now()
        val monday = app.olauncher.helper.Week.start(today)
        return shown.filter { !it.isMedicine && it.kind != StatKind.WORK }.mapNotNull { stat ->
            val byDate = scores[stat.id].orEmpty()
            val now = byDate.filterKeys { it >= monday && it <= today }.values.takeIf { it.isNotEmpty() }?.average() ?: return@mapNotNull null
            val before = byDate.filterKeys { it >= monday.minusDays(7) && it < monday }.values.takeIf { it.isNotEmpty() }?.average()
            WeekRow(stat, now.toFloat(), before?.toFloat())
        }.sortedWith(compareBy<WeekRow> { it.before == null }.thenByDescending { it.change ?: 0f })
    }

    internal enum class ValueKind { SCORE, AMOUNT, YES_NO }

    internal class Measured(
        val key: String,
        val name: String,
        val color: Int,
        val icon: String,
        val kind: ValueKind,
        val values: Map<LocalDate, Float>,
        val format: (Float) -> String,
        val yesNo: Pair<String, String> = "no" to "yes",
        val scoreLabel: (Int) -> String = { it.toString() },
    ) {
        var cond: (label: String, short: Boolean) -> String = { label, short -> if (short) label else label }

        var outcome: (amount: String, up: Boolean) -> String = { amount, up -> "$name ${if (up) "+" else "−"}$amount" }

        var before = false

        var fromSleep = false

        var says: ((Boolean) -> String)? = null

        var opens: String? = null
    }



    internal fun hoursText(v: Float) = String.format(Locale.getDefault(), "%.1fh", v)

    internal fun numberText(v: Float) = if (abs(v - Math.round(v)) < 0.05f) Math.round(v).toString() else String.format(Locale.getDefault(), "%.1f", v)

    internal val comparables: List<Measured> by lazy(LazyThreadSafetyMode.PUBLICATION) { buildComparables() }

    internal fun buildComparables(): List<Measured> {
        val context = context
        val list = mutableListOf<Measured>()
        fun parse(key: String) = dateOf(key)
        stats.forEach { stat ->
            val icon = StatIcons.forStat(stat)
            val faces = data.days.entries.mapNotNull { (key, day) -> day.face(stat.id)?.let { f -> parse(key)?.let { it to f } } }.toMap()
            fun amount(values: Map<LocalDate, Float>, format: (Float) -> String) =
                list.add(Measured(stat.id, stat.name, stat.color, icon, ValueKind.AMOUNT, values, format))
            when (stat.kind) {
                app.olauncher.helper.StatKind.SCREEN -> amount(data.days.entries.mapNotNull { (k, d) -> d.totalUsageMs?.let { ms -> parse(k)?.let { it to ms / 3_600_000f } } }.toMap(), ::hoursText)
                app.olauncher.helper.StatKind.SLEEP -> app.olauncher.helper.Sleep.nights(context).takeIf { it.isNotEmpty() }
                    ?.let { n -> amount(n.mapValues { it.value.asleepMs / 3_600_000f }, ::hoursText) }
                    ?: list.add(scoreComparable(stat, icon))
                app.olauncher.helper.StatKind.MUSIC -> {
                    val played = app.olauncher.helper.Music.days(context).mapValues { it.value.ms / 3_600_000f }
                    amount(played + faces.keys.filter { it !in played }.associateWith { 0f }, ::hoursText)
                }
                app.olauncher.helper.StatKind.VIBECODING -> amount(app.olauncher.helper.Vibecoding.timeDays(context).mapValues { it.value.minutes / 60f }, ::hoursText)
                app.olauncher.helper.StatKind.MONEY -> {
                    val since = app.olauncher.helper.Spending.trackedSince(context)
                    if (since == null) list.add(scoreComparable(stat, icon)) else {
                        val spent = app.olauncher.helper.Spending.dailyCents(context)
                        val today = LocalDate.now()
                        amount((0..ChronoUnit.DAYS.between(since, today)).associate { since.plusDays(it) to (spent[since.plusDays(it)] ?: 0L) / 100f }) { "$" + Math.round(it) }
                    }
                }
                app.olauncher.helper.StatKind.SOCIAL -> {
                    val today = LocalDate.now()
                    amount(app.olauncher.helper.Social.days(context).filter { (d, day) -> d == today || day.trackedMs >= 12 * 3_600_000L }
                        .mapValues { it.value.outMs / 3_600_000f }, ::hoursText)
                }
                StatKind.WEATHER -> amount(app.olauncher.helper.WeatherHistory.days(context).mapValues { it.value.max }) { app.olauncher.helper.WeatherHistory.tempText(context, it) }
                StatKind.LOCKDOWN -> amount(app.olauncher.helper.LockdownStats.hoursByDay(app.olauncher.helper.LockdownLog.days(app.olauncher.data.Prefs(context)), LocalDate.now()), ::hoursText)
                StatKind.PEOPLE -> amount(app.olauncher.helper.People.days(context).mapValues { it.value.messages.toFloat() }, ::numberText)
                app.olauncher.helper.StatKind.WORK -> list.add(Measured(stat.id, stat.name, stat.color, icon, ValueKind.YES_NO,
                    faces.mapValues { if (stat.isBlank(it.value)) 0f else 1f }, ::percentText, getString(R.string.compare_off) to getString(R.string.compare_worked)))
                else -> if (stat.medicine) {
                    val numbers = stat.faces.indices.map { place -> stat.labels.getOrNull(place)?.let { Regex("""\d+(\.\d+)?""").find(it)?.value?.toFloatOrNull() } }
                    val numeric = numbers.all { it != null }
                    val unit = stat.labels.firstOrNull { Regex("""\d""").containsMatchIn(it) }?.replace(Regex("""[\d.\s]+"""), "")?.trim().orEmpty()
                    val doseText: (Float) -> String = { v ->
                        if (!numeric) numberText(v) else if (unit.length <= 2) numberText(v) + unit else numberText(v) + " " + unit.lowercase(Locale.getDefault())
                    }
                    val many = stat.faces.size > 2
                    if (many) list.add(Measured("${stat.id}:dose", if (stat.isMedicine) getString(R.string.compare_dose, stat.name) else stat.name, stat.color, icon,
                        ValueKind.AMOUNT, faces.mapValues { (_, f) -> stat.faces.indexOf(f).let { place -> if (numeric) numbers[place]!! else place.toFloat() } }, doseText))
                    if (stat.isMedicine || !many) list.add(Measured(stat.id, if (many) getString(R.string.compare_taken, stat.name) else stat.name, stat.color, icon,
                        ValueKind.YES_NO, faces.mapValues { if (stat.isBlank(it.value)) 0f else 1f }, ::percentText,
                        if (stat.isMedicine) getString(R.string.compare_not_taken) to getString(R.string.compare_taken_short) else getString(R.string.compare_none) to getString(R.string.compare_some)))
                } else list.add(scoreComparable(stat, icon))
            }
        }
        list.forEach { phrase(it) }
        supplementComparables(list)
        val steps = app.olauncher.helper.Steps.days(context)
        if (steps.isNotEmpty()) list.add(Measured(STEPS_KEY, getString(R.string.steps_title), Style.Palette.TEAL, StatIcons.STEPS, ValueKind.AMOUNT,
            steps.mapValues { it.value.toFloat() }, { v -> if (v >= 1000) String.format(Locale.getDefault(), "%.1fk", v / 1000) else Math.round(v).toString() }).also {
            it.cond = { label, short -> if (short) getString(R.string.cond_short_with, label) else getString(R.string.cond_steps, label) }
            it.outcome = { amount, up -> getString(R.string.out_steps, amount, getString(if (up) R.string.word_more else R.string.word_fewer)) }
        })
        return list
    }

    internal fun percentText(v: Float) = "${Math.round(v * 100)}%"

    internal fun supplementComparables(list: MutableList<Measured>) {
        val today = LocalDate.now()
        data.supplements.forEach { s ->
            val (taken, not) = app.olauncher.data.Supplements.takenAndNot(s, today)
            if (taken.isEmpty()) return@forEach
            val key = SUPPLEMENT_KEY + s.id
            list.add(Measured(key, s.name, s.color, StatIcons.TABLET, ValueKind.YES_NO, taken.associateWith { 1f } + not.associateWith { 0f },
                ::percentText, getString(R.string.compare_not_taken) to getString(R.string.compare_taken_short)).also { m ->
                m.cond = { label, short ->
                    getString(if (label == m.yesNo.second) R.string.cond_medicine_yes else R.string.cond_medicine_no, s.name)
                        .let { if (short) getString(R.string.cond_short_on, it) else it }
                }
            })
            val amounts = taken.associateWith { s.amountOn(it) ?: 0f }
            if (amounts.values.distinct().size >= 2) list.add(Measured("$key:amount", getString(R.string.compare_supplement_amount, s.name), s.color,
                StatIcons.TABLET, ValueKind.AMOUNT, amounts, { v -> SupplementDialog.amountText(s, v) }).also { m ->
                m.cond = { label, short -> if (short) getString(R.string.cond_short_on, label) else getString(R.string.cond_dose, label, s.name) }
                m.outcome = { amount, up -> getString(R.string.out_dose, amount, getString(if (up) R.string.word_more else R.string.word_less), s.name) }
                m.says = { high -> getString(if (high) R.string.ins_supplement_more else R.string.ins_supplement_less, s.name) }
            })
        }
    }

    internal fun supplementStartInsights(outcomes: List<Measured>): List<Insight> {
        val found = mutableListOf<Insight>()
        val last = lastDay()
        val dateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
        data.supplements.forEach { s ->
            val index = s.changes.indices.lastOrNull { i ->
                val c = s.changes[i]
                !c.stopped && (i == 0 || s.changes[i - 1].stopped) && c.from <= last
            } ?: return@forEach
            val start = s.changes[index].from
            val stop = s.changes.drop(index + 1).firstOrNull { it.stopped }?.from?.minusDays(1)
            val end = minOf(listOfNotNull(last, stop).min(), start.plusDays(DOSE_WINDOW - 1))
            val from = start.minusDays(DOSE_WINDOW)
            outcomes.forEach { y ->
                val was = y.values.filterKeys { it >= from && it < start }.values.toList()
                val now = y.values.filterKeys { it >= start && it <= end }.values.toList()
                if (was.size < INSIGHT_DAYS || now.size < INSIGHT_DAYS) return@forEach
                val strength = strengthOf(now, was)
                if (strength < INSIGHT_STRENGTH) return@forEach
                val text = getString(R.string.ins_supplement_started, s.name, start.format(dateFormat), feel(y, average(now) > average(was)))
                val detail = getString(R.string.ins_detail_before, y.name, y.format(average(now)), y.format(average(was)), now.size, was.size)
                val id = s.id
                found += Insight(StatIcons.TABLET, s.color, strength, text, detail, "start:" + s.id, stat = SUPPLEMENT_KEY + id)
            }
        }
        return found
    }


    internal fun phrase(m: Measured) {
        val stat = stats.firstOrNull { it.id == m.key.substringBefore(':') } ?: return
        val lower = stat.name.lowercase(Locale.getDefault())
        val name = if (stat.isMedicine) stat.name else lower
        fun more(up: Boolean) = getString(if (up) R.string.word_more else R.string.word_less)
        val dose = m.key.endsWith(":dose")
        when {
            m.kind == ValueKind.YES_NO -> {
                val (yes, no) = when (stat.kind) {
                    app.olauncher.helper.StatKind.WORK -> getString(R.string.cond_work_yes) to getString(R.string.cond_work_no)
                    app.olauncher.helper.StatKind.EXERCISE -> getString(R.string.cond_exercise_yes) to getString(R.string.cond_exercise_no)
                    app.olauncher.helper.StatKind.MEDITATION -> getString(R.string.cond_meditation_yes) to getString(R.string.cond_meditation_no)
                    app.olauncher.helper.StatKind.MEDICINE -> getString(R.string.cond_medicine_yes, name) to getString(R.string.cond_medicine_no, name)
                    else -> getString(R.string.cond_with, name) to getString(R.string.cond_without, name)
                }
                m.cond = { label, short -> (if (label == m.yesNo.second) yes else no).let { if (short) getString(R.string.cond_short_on, it) else it } }
            }
            m.kind == ValueKind.SCORE -> {
                m.cond = { label, short -> if (short) getString(R.string.cond_score_short, label.lowercase(Locale.getDefault())) else getString(R.string.cond_score, name, label.lowercase(Locale.getDefault())) }
                m.outcome = { amount, up -> getString(R.string.out_score, name, amount, getString(if (up) R.string.word_better else R.string.word_worse)) }
            }
            dose -> {
                m.cond = { label, short -> if (short) getString(R.string.cond_short_on, label) else getString(R.string.cond_dose, label, name) }
                m.outcome = { amount, up -> getString(R.string.out_dose, amount, more(up), name) }
            }
            else -> when (stat.kind) {
                app.olauncher.helper.StatKind.SCREEN -> {
                    m.cond = { label, short -> if (short) getString(R.string.cond_short_with, label) else getString(R.string.cond_amount, label, getString(R.string.noun_screen)) }
                    m.outcome = { amount, up -> getString(R.string.out_screen, amount, more(up)) }
                }
                app.olauncher.helper.StatKind.SLEEP -> {
                    m.before = true
                    m.cond = { label, short -> if (short) getString(R.string.cond_sleep_short, label) else getString(R.string.cond_sleep, label) }
                    m.outcome = { amount, up -> getString(R.string.out_sleep, amount, more(up)) }
                }
                app.olauncher.helper.StatKind.MUSIC -> {
                    m.cond = { label, short -> if (short) getString(R.string.cond_short_with, label) else getString(R.string.cond_amount, label, getString(R.string.noun_music)) }
                    m.outcome = { amount, up -> getString(R.string.out_music, amount, more(up)) }
                }
                app.olauncher.helper.StatKind.VIBECODING -> {
                    m.cond = { label, short -> if (short) getString(R.string.cond_short_with, label) else getString(R.string.cond_amount, label, getString(R.string.noun_vibecoding)) }
                    m.outcome = { amount, up -> getString(R.string.out_vibecoding, amount, more(up)) }
                }
                app.olauncher.helper.StatKind.MONEY -> {
                    m.cond = { label, short -> if (short) getString(R.string.cond_money_short, label) else getString(R.string.cond_money, label) }
                    m.outcome = { amount, up -> getString(R.string.out_money, amount, more(up)) }
                }
                app.olauncher.helper.StatKind.SOCIAL -> {
                    m.cond = { label, short -> if (short) getString(R.string.cond_social_short, label) else getString(R.string.cond_social, label) }
                    m.outcome = { amount, up -> getString(R.string.out_social, amount, more(up)) }
                }
                else -> {
                    m.cond = { label, short -> if (short) getString(R.string.cond_short_with, label.lowercase(Locale.getDefault())) else getString(R.string.cond_count, label.lowercase(Locale.getDefault()), name) }
                    m.outcome = { amount, up -> getString(R.string.out_count, amount, more(up), name) }
                }
            }
        }
    }

    internal fun scoreComparable(stat: StatInfo, icon: String) = Measured(stat.id, stat.name, stat.color, icon, ValueKind.SCORE,
        scores[stat.id].orEmpty().mapValues { it.value.toFloat() }, ::decimal, scoreLabel = { score ->
            stat.faces.firstOrNull { MoodStore.score(it, stat.inverted) == score }?.let { faceName(stat, it) } ?: score.toString()
        })

    internal class Group(val label: String, val values: List<Float>) {
        val average: Float? get() = values.takeIf { it.size >= MIN_GROUP }?.average()?.toFloat()
    }

    internal fun groups(x: Measured, y: Measured, lag: Int): List<Group> {
        fun after(date: LocalDate) = y.values[if (lag == 0) date else date.plusDays(lag.toLong())]
        val pairs by lazy(LazyThreadSafetyMode.NONE) { x.values.mapNotNull { (date, xv) -> after(date)?.let { xv to it } } }
        return when (x.kind) {
            ValueKind.YES_NO -> {
                val no = ArrayList<Float>()
                val yes = ArrayList<Float>()
                x.values.forEach { (date, xv) -> after(date)?.let { if (xv >= 0.5f) yes += it else if (xv < 0.5f) no += it } }
                listOf(Group(x.yesNo.first, no), Group(x.yesNo.second, yes))
            }
            ValueKind.SCORE -> x.values.values.map { Math.round(it) }.distinct().sorted().map { score ->
                Group(x.scoreLabel(score), pairs.filter { Math.round(it.first) == score }.map { it.second })
            }
            ValueKind.AMOUNT -> CompareGroups.amountBuckets(pairs.map { it.first }).map { bucket ->
                val label = when {
                    bucket.exact != null -> x.format(bucket.exact)
                    bucket.from == null -> getString(R.string.compare_up_to, x.format(bucket.to!!))
                    bucket.to == null -> getString(R.string.compare_over, x.format(bucket.from))
                    else -> x.format(bucket.from) + "–" + x.format(bucket.to)
                }
                Group(label, pairs.filter { bucket.contains(it.first) }.map { it.second })
            }
        }
    }

    internal fun sentence(x: Measured, y: Measured, lag: Int, valid: List<Group>): String {
        val first = valid.first()
        val last = valid.last()
        val diff = last.average!! - first.average!!
        val small = when (y.kind) {
            ValueKind.SCORE -> abs(diff) < 0.15f
            ValueKind.YES_NO -> abs(diff) < 0.05f
            ValueKind.AMOUNT -> abs(diff) < 0.05f * maxOf(abs(first.average!!), abs(last.average!!), 0.01f)
        }
        val amount = when (y.kind) {
            ValueKind.SCORE -> decimal(abs(diff))
            ValueKind.YES_NO -> Math.round(abs(diff) * 100).let { resources.getQuantityString(R.plurals.compare_points, it, it) }
            ValueKind.AMOUNT -> y.format(abs(diff))
        }
        val counts = " " + getString(R.string.insight_counts, last.values.size, first.values.size)
        fun one(days: String) = when {
            days.startsWith("days ") -> "a day " + days.removePrefix("days ")
            days.endsWith(" days") -> "a " + days.removeSuffix("s")
            else -> days
        }
        val hi = x.cond(last.label, false)
        if (small) {
            val text = if (x.kind == ValueKind.YES_NO) getString(R.string.insight_barely_yes_no, y.name, hi, x.cond(first.label, false))
            else getString(R.string.insight_barely, y.name, x.name.lowercase(Locale.getDefault()))
            return text + counts
        }
        val outcome = y.outcome(amount, diff > 0)
        val text = when {
            x.before -> getString(R.string.insight_after, hi, outcome, x.cond(first.label, true))
            lag == 1 -> getString(R.string.insight_next_day, one(hi), outcome,
                if (x.kind == ValueKind.YES_NO) one(x.cond(first.label, false)) else getString(R.string.insight_one, x.cond(first.label, true)))
            else -> getString(R.string.insight_same_day, hi, outcome, x.cond(first.label, true))
        }
        return text.replaceFirstChar { it.uppercase() } + counts
    }

    internal fun kindOf(m: Measured) = stats.firstOrNull { it.id == m.key.substringBefore(':') }?.kind

    internal class Insight(
        val icon: String,
        val color: Int,
        val strength: Float,
        val text: String,
        val detail: String,
        val group: String,
        val headline: Boolean = false,
        val stat: String? = null,
        val compare: Triple<String, String, Int>? = null,
        val held: String? = null,
    )

    internal fun isOutcome(m: Measured) = m.kind == ValueKind.SCORE || (m.kind == ValueKind.AMOUNT && kindOf(m) == StatKind.SLEEP)

    internal fun baseOf(m: Measured) = m.key.substringBefore(':')

    internal fun inSentence(m: Measured): String {
        val stat = stats.firstOrNull { it.id == baseOf(m) }
        return if (stat?.isMedicine == true) m.name else m.name.lowercase(Locale.getDefault())
    }

    internal fun feel(y: Measured, good: Boolean): String {
        val name = inSentence(y)
        return when {
            y.key == MoodStore.MOOD -> getString(if (good) R.string.ins_mood else R.string.ins_mood_worse)
            kindOf(y) == StatKind.SLEEP -> getString(if (good) R.string.ins_sleep else R.string.ins_sleep_worse)
            "energy" in name -> getString(if (good) R.string.ins_energy else R.string.ins_energy_worse)
            "anxi" in name || "stress" in name -> getString(if (good) R.string.ins_anxiety else R.string.ins_anxiety_worse)
            else -> getString(if (good) R.string.ins_score else R.string.ins_score_worse, name)
        }
    }

    internal fun feelPast(y: Measured, good: Boolean): String {
        val name = inSentence(y)
        return when {
            y.key == MoodStore.MOOD -> getString(if (good) R.string.ins_past_mood else R.string.ins_past_mood_worse)
            kindOf(y) == StatKind.SLEEP -> getString(if (good) R.string.ins_past_sleep else R.string.ins_past_sleep_worse)
            "energy" in name -> getString(if (good) R.string.ins_past_energy else R.string.ins_past_energy_worse)
            "anxi" in name || "stress" in name -> getString(if (good) R.string.ins_past_anxiety else R.string.ins_past_anxiety_worse)
            else -> getString(if (good) R.string.ins_past_score else R.string.ins_past_score_worse, name)
        }
    }

    internal fun whenX(x: Measured, high: Boolean): String {
        x.says?.let { return it(high) }
        val name = inSentence(x)
        val stat = stats.firstOrNull { it.id == baseOf(x) }
        return when (x.kind) {
            ValueKind.YES_NO -> getString(R.string.ins_on, x.cond(if (high) x.yesNo.second else x.yesNo.first, false))
            ValueKind.SCORE -> getString(if (high) R.string.ins_when_better else R.string.ins_when_worse, name)
            ValueKind.AMOUNT -> when {
                x.key == STEPS_KEY -> getString(if (high) R.string.ins_steps_more else R.string.ins_steps_less)
                else -> when (stat?.kind) {
                    StatKind.SCREEN -> getString(if (high) R.string.ins_screen_more else R.string.ins_screen_less)
                    StatKind.SLEEP -> getString(if (high) R.string.ins_sleep_more else R.string.ins_sleep_less)
                    StatKind.MUSIC -> getString(if (high) R.string.ins_music_more else R.string.ins_music_less)
                    StatKind.VIBECODING -> getString(if (high) R.string.ins_vibe_more else R.string.ins_vibe_less)
                    StatKind.MONEY -> getString(if (high) R.string.ins_money_more else R.string.ins_money_less)
                    StatKind.SOCIAL -> getString(if (high) R.string.ins_social_more else R.string.ins_social_less)
                    StatKind.WEATHER -> getString(if (high) R.string.ins_warmer else R.string.ins_cooler)
                    StatKind.LOCKDOWN -> getString(if (high) R.string.ins_lockdown_more else R.string.ins_lockdown_less)
                    StatKind.PEOPLE -> getString(if (high) R.string.ins_people_more else R.string.ins_people_less)
                    else -> getString(if (high) R.string.ins_count_more else R.string.ins_count_less, name)
                }
            }
        }
    }

    internal fun average(values: List<Float>) = values.average().toFloat()

    internal fun strengthOf(a: List<Float>, b: List<Float>, spreadFrom: List<Float> = a + b): Float {
        if (a.isEmpty() || b.isEmpty() || spreadFrom.size < 2) return 0f
        val mean = average(spreadFrom)
        val spread = Math.sqrt(spreadFrom.sumOf { ((it - mean) * (it - mean)).toDouble() } / spreadFrom.size).toFloat()
        return if (spread <= 0f) 0f else abs(average(a) - average(b)) / spread
    }

    internal fun capital(text: String) = text.replaceFirstChar { it.uppercase() }



    internal fun findInsights(all: List<Measured>): List<Insight> {
        val context = context
        val comparables = all.map { finished(it) }
        val outcomes = comparables.filter { isOutcome(it) }
        val found = mutableListOf<Insight>()
        fun safely(block: () -> List<Insight>) { found += runCatching(block).getOrDefault(emptyList()) }
        safely { pairInsights(comparables, outcomes, extraMeasures(context).map { finished(it) }) }
        safely { doseChangeInsights(outcomes) }
        safely { missedDoseInsights(comparables, outcomes) }
        safely { supplementStartInsights(outcomes) }
        safely { lowDayInsights(context, comparables) }
        safely { weekdayInsights(outcomes) }
        safely { stretchInsights(outcomes) }
        safely { recordInsights(outcomes) }
        val best = found.groupBy { it.group }.values.map { same -> same.maxBy { it.strength } }
        val headlines = best.filter { it.headline }.sortedBy { it.group != STRETCH }
        return headlines + best.filter { !it.headline }.sortedByDescending { it.strength }.take(INSIGHTS_SHOWN - headlines.size)
    }

    internal fun lastDay() = LocalDate.now().minusDays(1)

    internal fun finished(m: Measured): Measured {
        val last = lastDay()
        return Measured(m.key, m.name, m.color, m.icon, m.kind, m.values.filterKeys { it <= last }, m.format, m.yesNo, m.scoreLabel).also {
            it.cond = m.cond
            it.outcome = m.outcome
            it.before = m.before
            it.fromSleep = m.fromSleep
            it.says = m.says
            it.opens = m.opens
        }
    }

    internal fun pairInsights(comparables: List<Measured>, outcomes: List<Measured>, extras: List<Measured>): List<Insight> {
        val found = mutableListOf<Insight>()
        for (y in outcomes) for (x in comparables + extras) {
            app.olauncher.helper.OnPhone.goOn()
            if (baseOf(x) == baseOf(y) || setOf(kindOf(x), kindOf(y)) in MADE_FROM) continue
            if (x.key.endsWith(":dose") && kindOf(x) == StatKind.MEDICINE) continue
            if (x.fromSleep && kindOf(y) == StatKind.SLEEP) continue
            val lag = if (kindOf(y) == StatKind.SLEEP && !x.before) 1 else 0
            val groups = groups(x, y, lag)
            val valid = groups.filter { it.values.size >= INSIGHT_DAYS }
            if (valid.size < 2) continue
            val low = valid.first()
            val high = valid.last()
            val strength = strengthOf(high.values, low.values, groups.flatMap { it.values })
            if (strength < INSIGHT_STRENGTH) continue
            val highBetter = average(high.values) > average(low.values)
            val (best, other) = if (highBetter) high to low else low to high
            val text = if (x.kind == ValueKind.SCORE && y.kind == ValueKind.SCORE) {
                if (highBetter) getString(R.string.ins_together, inSentence(y), inSentence(x))
                else getString(R.string.ins_opposite, inSentence(x), inSentence(y))
            } else getString(R.string.ins_sentence, feel(y, true), whenX(x, highBetter).let { w ->
                if (lag == 1 && w.startsWith(getString(R.string.ins_on_word) + " ")) getString(R.string.ins_after_word) + w.substring(getString(R.string.ins_on_word).length) else w
            })
            val detail = getString(R.string.ins_detail, y.name, y.format(average(best.values)), y.format(average(other.values)), best.values.size, other.values.size)
            val opens = x.opens
            val xKey = x.key
            val yKey = y.key
            found += Insight(x.icon, x.color, strength, capital(text), detail, "pair:" + listOf(baseOf(x), baseOf(y)).sorted().joinToString(),
                stat = opens, compare = if (opens != null) null else Triple(xKey, yKey, lag), held = if (opens != null) null else xKey.substringBefore(':'))
        }
        return found
    }

    internal fun extraMeasures(context: android.content.Context): List<Measured> {
        val list = mutableListOf<Measured>()
        val social = stats.firstOrNull { it.kind == StatKind.SOCIAL }
        val sleep = stats.firstOrNull { it.kind == StatKind.SLEEP }
        val nights = Sleep.nights(context)
        if (sleep != null && nights.size >= 2 * INSIGHT_DAYS) {
            val icon = StatIcons.forStat(sleep)
            fun night(key: String, values: Map<LocalDate, Float>, says: (Boolean) -> String) =
                list.add(Measured("night:$key", sleep.name, sleep.color, icon, ValueKind.YES_NO, values, ::percentText).also {
                    it.before = true
                    it.fromSleep = true
                    it.opens = sleep.id
                    it.says = says
                })
            fun minutes(n: Sleep.Night) = n.bedtime.let { ((it.hour + 24 - BEDTIME_FROM) % 24) * 60 + it.minute }
            val usual = nights.values.map { minutes(it) }.sorted().let { it[it.size / 2] }
            val by = (usual + 15) / 30 * 30
            val clock = LocalTime.of(BEDTIME_FROM, 0).plusMinutes(by.toLong())
            val time = if (clock == LocalTime.MIDNIGHT) getString(R.string.ins_midnight)
            else Formats.time(context, clock)
            night("bed", nights.mapValues { if (minutes(it.value) <= by) 1f else 0f }) { early ->
                getString(if (early) R.string.ins_asleep_by else R.string.ins_asleep_after, time)
            }
            val checks = nights.values.map { it.checks }.sorted()
            val none = checks.count { it == 0 } >= INSIGHT_DAYS && checks.count { it > 0 } >= INSIGHT_DAYS
            val most = if (none) 0 else checks[checks.size / 2]
            night("checks", nights.mapValues { if (it.value.checks <= most) 1f else 0f }) { few ->
                getString(when {
                    none && few -> R.string.ins_no_checks
                    none -> R.string.ins_checks
                    few -> R.string.ins_fewer_checks
                    else -> R.string.ins_more_checks
                })
            }
            val late = nights.values.map { it.lateMs }.sorted().let { it[it.size / 2] }
            night("late", nights.mapValues { if (it.value.lateMs <= late) 1f else 0f }) { little ->
                getString(if (little) R.string.ins_late_less else R.string.ins_late_more)
            }
        }
        val socialDays = Social.days(context)
        val today = LocalDate.now()
        val tracked = socialDays.filter { (date, day) -> date == today || day.trackedMs >= 12 * 3_600_000L }
        val wentOn = app.olauncher.helper.PlaceList.wentOn(tracked)
        if (social != null) app.olauncher.helper.Places.all(context).filter { !it.isHome && wentOn[it.id].orEmpty().size >= INSIGHT_DAYS }.forEach { place ->
            val there = wentOn.getValue(place.id)
            val went = tracked.mapValues { (date, _) -> if (date in there) 1f else 0f }
            list.add(Measured("place:" + place.id, place.name, place.color, StatIcons.forStat(social), ValueKind.YES_NO, went, ::percentText).also {
                it.opens = social.id
                it.says = { yes -> getString(if (yes) R.string.ins_at_place else R.string.ins_not_at_place, place.name) }
            })
        }
        val weather = stats.firstOrNull { it.kind == StatKind.WEATHER }
        val skies = app.olauncher.helper.WeatherHistory.days(context)
        if (weather != null && skies.isNotEmpty()) {
            val icon = StatIcons.forStat(weather)
            fun sky(key: String, kind: ValueKind, values: Map<LocalDate, Float>, format: (Float) -> String, says: (Boolean) -> String) =
                list.add(Measured(weather.id + ":" + key, weather.name, weather.color, icon, kind, values, format).also {
                    it.opens = weather.id
                    it.says = says
                })
            sky("rain", ValueKind.YES_NO, skies.mapValues { if (it.value.rainy) 1f else 0f }, ::percentText) { rainy ->
                getString(if (rainy) R.string.ins_rainy else R.string.ins_dry)
            }
            sky("daylight", ValueKind.AMOUNT, skies.mapValues { it.value.daylightHours }, ::hoursText) { more ->
                getString(if (more) R.string.ins_daylight_more else R.string.ins_daylight_less)
            }
            sky("sun", ValueKind.AMOUNT, skies.mapValues { it.value.sunHours }, ::hoursText) { sunny ->
                getString(if (sunny) R.string.ins_sun_more else R.string.ins_sun_less)
            }
        }
        val homes = app.olauncher.helper.Places.homes(context)
        val first = homes.getOrNull(0)
        val second = homes.getOrNull(1)
        if (social != null && first != null && second != null) {
            val days = Social.days(context).mapNotNull { (date, day) -> day.mainHome?.let { date to if (it == second.id) 1f else if (it == first.id) 0f else null } }
                .mapNotNull { (date, v) -> v?.let { date to it } }.toMap()
            list.add(Measured("home", social.name, social.color, StatIcons.forStat(social), ValueKind.YES_NO, days, ::percentText).also {
                it.opens = social.id
                it.says = { atSecond -> getString(R.string.ins_at_home, if (atSecond) second.name else first.name) }
            })
        }
        return list
    }

    internal fun doseChangeInsights(outcomes: List<Measured>): List<Insight> {
        val found = mutableListOf<Insight>()
        val today = lastDay()
        val dateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
        stats.filter { it.isMedicine && it.faces.size > 2 }.forEach { med ->
            val taken = data.days.entries.mapNotNull { (key, day) ->
                val face = day.face(med.id)?.takeIf { !med.isBlank(it) } ?: return@mapNotNull null
                runCatching { LocalDate.parse(key) }.getOrNull()?.takeIf { it <= today }?.let { it to face }
            }.sortedBy { it.first }
            if (taken.isEmpty()) return@forEach
            class Run(val face: Int, val from: LocalDate, var to: LocalDate)
            val runs = mutableListOf<Run>()
            taken.forEach { (date, face) ->
                val last = runs.lastOrNull()
                if (last != null && last.face == face) last.to = date else runs += Run(face, date, date)
            }
            val settled = mutableListOf<Run>()
            runs.filter { ChronoUnit.DAYS.between(it.from, it.to) >= DOSE_SETTLED - 1 }.forEach { run ->
                val last = settled.lastOrNull()
                if (last != null && last.face == run.face) last.to = run.to else settled += Run(run.face, run.from, run.to)
            }
            if (settled.size < 2) return@forEach
            val before = settled[settled.size - 2]
            val after = settled.last()
            val end = minOf(if (runs.last().face == after.face) today else after.to, after.from.plusDays(DOSE_WINDOW - 1))
            val start = maxOf(before.from, after.from.minusDays(DOSE_WINDOW))
            fun amount(face: Int) = med.labels.getOrNull(med.faces.indexOf(face))?.let { Regex("""\d+(\.\d+)?""").find(it)?.value?.toFloatOrNull() }
                ?: med.faces.indexOf(face).toFloat()
            val dose = med.labels.getOrNull(med.faces.indexOf(after.face)).orEmpty()
            val up = amount(after.face) > amount(before.face)
            val icon = StatIcons.forStat(med)
            outcomes.forEach { y ->
                val was = y.values.filterKeys { it >= start && it < after.from }.values.toList()
                val now = y.values.filterKeys { it >= after.from && it <= end }.values.toList()
                if (was.size < INSIGHT_DAYS || now.size < INSIGHT_DAYS) return@forEach
                val strength = strengthOf(now, was)
                if (strength < INSIGHT_STRENGTH) return@forEach
                val how = feel(y, average(now) > average(was))
                val date = after.from.format(dateFormat)
                val text = if (dose.isBlank()) getString(R.string.ins_dose_changed, med.name, date, how)
                else getString(if (up) R.string.ins_dose_up else R.string.ins_dose_down, dose, med.name, date, how)
                val detail = getString(R.string.ins_detail_before, y.name, y.format(average(now)), y.format(average(was)), now.size, was.size)
                found += Insight(icon, med.color, strength, text, detail, "dose:" + med.id, stat = med.id)
            }
        }
        return found
    }

    internal fun missedDoseInsights(comparables: List<Measured>, outcomes: List<Measured>): List<Insight> {
        val found = mutableListOf<Insight>()
        comparables.filter { x -> x.kind == ValueKind.YES_NO && stats.firstOrNull { it.id == x.key }?.isMedicine == true }.forEach { x ->
            val med = stats.first { it.id == x.key }
            outcomes.filter { kindOf(it) != StatKind.SLEEP && baseOf(it) != x.key }.forEach { y ->
                val groups = groups(x, y, 1)
                val skipped = groups[0].values
                val taken = groups[1].values
                if (skipped.size < MISSED_DAYS || taken.size < INSIGHT_DAYS || average(skipped) >= average(taken)) return@forEach
                val strength = strengthOf(skipped, taken)
                if (strength < INSIGHT_STRENGTH) return@forEach
                val text = getString(R.string.ins_after_skip, med.name, feel(y, false))
                val detail = getString(R.string.ins_detail_skip, y.name, y.format(average(skipped)), y.format(average(taken)), skipped.size, taken.size)
                val xKey = x.key
                val yKey = y.key
                found += Insight(x.icon, x.color, strength, text, detail, "skip:" + x.key,
                    compare = Triple(xKey, yKey, 1), held = xKey)
            }
        }
        return found
    }

    internal fun lowDayInsights(context: android.content.Context, comparables: List<Measured>): List<Insight> {
        val mood = comparables.firstOrNull { it.key == MoodStore.MOOD } ?: return emptyList()
        val things = mutableListOf<Pair<Measured, Int>>()
        comparables.firstOrNull { it.kind == ValueKind.AMOUNT && kindOf(it) == StatKind.MONEY }?.let { things += it to R.string.ins_spend_on }
        val libido = stats.firstOrNull { it.kind == StatKind.LIBIDO }
        val mac = DeviceTime.days(context, DeviceTime.Device.MAC)
        if (libido != null && mac.isNotEmpty() && DeviceTime.pornOn(context)) {
            val minutes = mac.filterKeys { it <= lastDay() }
                .mapValues { (_, day) -> day.apps.entries.filter { it.key.contains("VLC", ignoreCase = true) }.sumOf { it.value }.toFloat() }
            things += Measured(PORN_KEY, getString(R.string.ins_porn_name), libido.color, StatIcons.forStat(libido), ValueKind.AMOUNT, minutes,
                { getString(R.string.ins_minutes, Math.round(it)) }).also { it.opens = libido.id } to R.string.ins_porn_on
        }
        return things.mapNotNull { (y, line) ->
            val valid = groups(mood, y, 0).filter { it.values.size >= INSIGHT_DAYS }
            if (valid.size < 2) return@mapNotNull null
            val low = valid.first().values
            val good = valid.last().values
            val strength = strengthOf(low, good)
            if (strength < INSIGHT_STRENGTH) return@mapNotNull null
            val onLow = average(low) > average(good)
            val (more, less) = if (onLow) low to good else good to low
            val text = getString(line, getString(if (onLow) R.string.ins_low_days else R.string.ins_good_days))
            val detail = getString(R.string.ins_detail, y.name, y.format(average(more)), y.format(average(less)), more.size, less.size)
            val opens = y.opens
            val yKey = y.key
            Insight(y.icon, y.color, strength, text, detail, "low:" + y.key,
                stat = opens, compare = if (opens != null) null else Triple(MoodStore.MOOD, yKey, 0), held = if (opens != null) null else yKey)
        }
    }

    internal fun weekdayInsights(outcomes: List<Measured>): List<Insight> {
        val mood = outcomes.firstOrNull { it.key == MoodStore.MOOD } ?: return emptyList()
        val byDay = mood.values.entries.groupBy({ it.key.dayOfWeek }, { it.value }).filterValues { it.size >= INSIGHT_DAYS }
        if (byDay.size < 7) return emptyList()
        val averages = byDay.mapValues { average(it.value) }
        return listOf(averages.minBy { it.value }.key to false, averages.maxBy { it.value }.key to true).mapNotNull { (day, best) ->
            val these = byDay.getValue(day)
            val rest = mood.values.filterKeys { it.dayOfWeek != day }.values.toList()
            val strength = strengthOf(these, rest)
            if (strength < INSIGHT_STRENGTH) return@mapNotNull null
            val name = day.getDisplayName(TextStyle.FULL, Locale.getDefault())
            val text = getString(if (best) R.string.ins_best_weekday else R.string.ins_low_weekday, name)
            val detail = getString(R.string.ins_detail_others, mood.name, mood.format(average(these)), mood.format(average(rest)), these.size, rest.size)
            Insight(mood.icon, mood.color, strength, text, detail, "weekday:$best", stat = MoodStore.MOOD)
        }
    }

    internal fun stretchInsights(outcomes: List<Measured>): List<Insight> {
        val today = lastDay()
        return outcomes.mapNotNull { y ->
            val recent = y.values.filterKeys { it > today.minusDays(14) && it <= today }.values.toList()
            val before = y.values.filterKeys { it > today.minusDays(28) && it <= today.minusDays(14) }.values.toList()
            if (recent.size < STRETCH_DAYS || before.size < STRETCH_DAYS) return@mapNotNull null
            val strength = strengthOf(recent, before, y.values.values.toList())
            if (strength < INSIGHT_STRENGTH) return@mapNotNull null
            val text = getString(R.string.ins_stretch, capital(feelPast(y, average(recent) > average(before))))
            val detail = getString(R.string.ins_detail_before, y.name, y.format(average(recent)), y.format(average(before)), recent.size, before.size)
            val id = baseOf(y)
            Insight(y.icon, y.color, strength, text, detail, STRETCH, headline = true, stat = id)
        }
    }

    internal fun recordInsights(outcomes: List<Measured>): List<Insight> {
        val today = LocalDate.now()
        val lastWeek = app.olauncher.helper.Week.start(today).minusWeeks(1)
        return outcomes.mapNotNull { y ->
            val weeks = y.values.entries.groupBy({ app.olauncher.helper.Week.start(it.key) }, { it.value })
                .filterValues { it.size >= RECORD_WEEK_DAYS }.mapValues { average(it.value) }
            val last = weeks[lastWeek] ?: return@mapNotNull null
            val earlier = weeks.filterKeys { it < lastWeek }
            if (earlier.size < RECORD_WEEKS) return@mapNotNull null
            val beaten = earlier.filterValues { it >= last }.keys.maxOrNull()
            val gap = beaten?.let { ChronoUnit.WEEKS.between(it, lastWeek) } ?: 1000L
            if (gap <= RECORD_WEEKS) return@mapNotNull null
            val name = inSentence(y)
            val text = if (beaten == null) getString(R.string.ins_record_yet, name) else {
                val month = beaten.plusDays(3)
                val words = month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + if (month.year != today.year) " " + month.year else ""
                getString(R.string.ins_record_since, name, words)
            }
            val detail = getString(R.string.ins_detail_record, y.name, y.format(last), y.format(average(earlier.values.toList())))
            val id = baseOf(y)
            Insight(y.icon, y.color, gap.toFloat(), text, detail, RECORD, headline = true, stat = id)
        }
    }

    companion object {
        const val MIN_GROUP = 3
        const val INSIGHT_DAYS = 5
        const val INSIGHT_STRENGTH = 0.45f
        const val INSIGHTS_SHOWN = 7
        val MADE_FROM = setOf(setOf(app.olauncher.helper.StatKind.WORK, app.olauncher.helper.StatKind.SOCIAL))
        val DEFAULT_NAMES = setOf("energy", "libido", "anxiety")
        const val MISSED_DAYS = 3
        const val DOSE_SETTLED = 7
        const val DOSE_WINDOW = 42L
        const val SUPPLEMENT_KEY = "supplement."
        const val STRETCH_DAYS = 7
        const val RECORD_WEEK_DAYS = 4
        const val RECORD_WEEKS = 6
        const val BEDTIME_FROM = 18
        const val STRETCH = "stretch"
        const val RECORD = "record"
        const val PORN_KEY = "porn"
        const val STEPS_KEY = "steps"
        const val REMEMBER_AFTER_DAYS = 7L
        const val FIRST_PICK = 5
        const val PREFS = "stats_home"
        const val PICKED = "picked"
        const val KNOWN = "known"
    }
}
