package app.olauncher.alarm

import org.json.JSONArray
import org.json.JSONObject

data class AlarmRules(
    val ringMs: Long = 60 * 60_000L,
    val firstCheckMs: Long = 5 * 60_000L,
    val secondCheckMs: Long = 15 * 60_000L,
    val answerMs: Long = 60_000L,
    val checkSteps: Int = 50,
    val walkMs: Long = 15 * 60_000L,
    val stillMs: Long = 5 * 60_000L,
)

data class AlarmRun(
    val alarm: Alarm,
    val rules: AlarmRules,
    val boot: Int,
    val phase: Phase,
    val until: Long,
    val tasks: List<AlarmTask>,
    val done: Int = 0,
    val progress: Int = 0,
    val snoozed: Int = 0,
    val checks: Int = 0,
    val finishedAt: Long = 0,
    val stirred: Long = 0,
    val up: Boolean = false,
    val fallback: Boolean = false,
) {
    enum class Phase { RINGING, SNOOZED, WAITING, ASKING, WALKING, WATCHING, OVER, MISSED }

    val task: AlarmTask? get() = tasks.getOrNull(done)
    val live get() = phase != Phase.OVER && phase != Phase.MISSED
    val rings get() = phase == Phase.RINGING
    val snoozesLeft get() = if (up) 0 else (alarm.snoozes - snoozed).coerceAtLeast(0)
    val watched get() = phase == Phase.WALKING || phase == Phase.WATCHING

    fun ring(now: Long): AlarmRun = copy(phase = Phase.RINGING, until = now + rules.ringMs, done = 0, progress = 0, up = false, fallback = false)

    fun getUp(now: Long): AlarmRun = when (phase) {
        Phase.RINGING -> copy(up = true)
        Phase.SNOOZED -> ring(now).copy(up = true)
        else -> this
    }

    fun snooze(now: Long): AlarmRun =
        if (!rings || snoozesLeft <= 0) this else copy(phase = Phase.SNOOZED, until = now + alarm.snoozeMinutes * 60_000L, snoozed = snoozed + 1)

    fun progressed(count: Int): AlarmRun = if (rings || phase == Phase.WALKING) copy(progress = maxOf(progress, count)) else this

    fun replaced(from: AlarmTask, to: AlarmTask): AlarmRun =
        if (task != from) this else copy(tasks = tasks.mapIndexed { i, t -> if (i == done) to else t }, progress = 0, fallback = from == AlarmTask.PHOTO)

    fun taskDone(now: Long): AlarmRun {
        if (!rings) return this
        val next = copy(done = done + 1, progress = 0, fallback = false)
        return if (next.task != null) next else next.finished(now)
    }

    private fun finished(now: Long): AlarmRun = when (alarm.check) {
        AlarmCheck.OFF -> copy(phase = Phase.OVER, until = now)
        AlarmCheck.TAP -> copy(phase = Phase.WAITING, until = now + rules.firstCheckMs, checks = 0, finishedAt = now)
        AlarmCheck.STEPS -> copy(phase = Phase.WALKING, until = now + rules.walkMs, finishedAt = now, progress = 0)
        AlarmCheck.STILL -> copy(phase = Phase.WATCHING, until = now + rules.walkMs, finishedAt = now, stirred = now)
    }

    fun answered(now: Long): AlarmRun = when {
        phase != Phase.ASKING -> this
        checks == 0 && finishedAt + rules.secondCheckMs > now -> copy(phase = Phase.WAITING, until = finishedAt + rules.secondCheckMs, checks = 1)
        else -> copy(phase = Phase.OVER, until = now)
    }

    fun walked(steps: Int, now: Long): AlarmRun = when {
        phase != Phase.WALKING -> this
        steps >= rules.checkSteps -> copy(phase = Phase.OVER, until = now)
        else -> progressed(steps)
    }

    fun moved(now: Long): AlarmRun = if (phase == Phase.WATCHING) copy(stirred = now) else this

    fun stillLeft(now: Long): Long = stirred + rules.stillMs - now

    fun nextAt(): Long = if (phase == Phase.WATCHING) minOf(until, stirred + rules.stillMs) else until

    fun tick(now: Long): AlarmRun = when (phase) {
        Phase.RINGING -> if (now >= until) copy(phase = Phase.MISSED) else this
        Phase.SNOOZED -> if (now >= until) ring(now) else this
        Phase.WAITING -> if (now >= until) copy(phase = Phase.ASKING, until = now + rules.answerMs) else this
        Phase.ASKING, Phase.WALKING -> if (now >= until) failed(now) else this
        Phase.WATCHING -> if (stillLeft(now) <= 0) failed(now) else if (now >= until) copy(phase = Phase.OVER) else this
        Phase.OVER, Phase.MISSED -> this
    }

    private fun failed(now: Long): AlarmRun = copy(snoozed = alarm.snoozes).ring(now)

    fun joined(other: Alarm, more: List<AlarmTask>, now: Long): AlarmRun {
        val left = if (rings) tasks.drop(done) else tasks
        val both = (left + more).distinct()
        val merged = alarm.copy(
            steps = maxOf(alarm.steps, other.steps), shakes = maxOf(alarm.shakes, other.shakes), sums = maxOf(alarm.sums, other.sums), hard = maxOf(alarm.hard, other.hard),
            code = if (AlarmTask.SCAN in left) alarm.code else other.code, photo = if (AlarmTask.PHOTO in left) alarm.photo else other.photo,
            tag = if (AlarmTask.TAG in left) alarm.tag else other.tag, snoozes = minOf(alarm.snoozes, maxOf(snoozed, other.snoozes)),
            check = if (alarm.check == AlarmCheck.OFF) other.check else alarm.check, volume = maxOf(alarm.volume, other.volume))
        val same = rings && left.isNotEmpty()
        return copy(alarm = merged, tasks = both).ring(now).let { if (same) it.copy(progress = progress, up = up) else it }
    }

    fun json(): JSONObject = JSONObject().put("alarm", alarm.json()).put("boot", boot).put("phase", phase.name).put("until", until)
        .put("tasks", JSONArray(tasks.map { it.id })).put("done", done).put("progress", progress).put("snoozed", snoozed).put("checks", checks)
        .put("finishedAt", finishedAt).put("stirred", stirred).put("up", up).put("fallback", fallback)
        .put("rules", JSONArray(listOf(rules.ringMs, rules.firstCheckMs, rules.secondCheckMs, rules.answerMs, rules.checkSteps.toLong(), rules.walkMs, rules.stillMs)))

    companion object {
        fun start(alarm: Alarm, rules: AlarmRules, boot: Int, tasks: List<AlarmTask>, now: Long): AlarmRun =
            AlarmRun(alarm, rules, boot, Phase.RINGING, now + rules.ringMs, tasks)

        fun read(text: String?, boot: Int): AlarmRun? = runCatching {
            val o = JSONObject(text ?: return null)
            if (o.getInt("boot") != boot) return null
            val r = o.getJSONArray("rules")
            val tasks = o.getJSONArray("tasks")
            AlarmRun(Alarm.of(o.getJSONObject("alarm")) ?: return null,
                AlarmRules(r.getLong(0), r.getLong(1), r.getLong(2), r.getLong(3), r.getInt(4), r.getLong(5), r.getLong(6)),
                boot, Phase.valueOf(o.getString("phase")), o.getLong("until"), (0 until tasks.length()).mapNotNull { AlarmTask.of(tasks.getString(it)) },
                o.getInt("done"), o.getInt("progress"), o.getInt("snoozed"), o.getInt("checks"), o.getLong("finishedAt"), o.getLong("stirred"), o.getBoolean("up"), o.getBoolean("fallback"))
        }.getOrNull()
    }
}
