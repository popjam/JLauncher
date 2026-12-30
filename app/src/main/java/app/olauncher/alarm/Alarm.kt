package app.olauncher.alarm

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek

enum class AlarmTask(val id: String) {
    SCAN("scan"), PHOTO("photo"), SUMS("sums"), STEPS("steps"), SHAKE("shake"), TYPE("type"), TAG("tag");

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

enum class AlarmCheck(val id: String) {
    OFF("off"), TAP("tap"), STEPS("steps"), STILL("still");

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

enum class AlarmLook(val id: String) {
    CHARACTER("character"), PLAIN("plain"), SUNRISE("sunrise"), RED("red"), CHECKLIST("checklist");

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

data class Alarm(
    val id: String,
    val minute: Int,
    val on: Boolean = true,
    val days: Set<DayOfWeek> = emptySet(),
    val date: Long? = null,
    val skip: Long? = null,
    val name: String = "",
    val tasks: List<AlarmTask> = listOf(AlarmTask.STEPS),
    val surprise: Boolean = false,
    val steps: Int = 30,
    val shakes: Int = 30,
    val sums: Int = 3,
    val hard: Int = 1,
    val code: String? = null,
    val photo: String? = null,
    val tag: String? = null,
    val snoozes: Int = 1,
    val snoozeMinutes: Int = 5,
    val check: AlarmCheck = AlarmCheck.TAP,
    val sound: String? = null,
    val soundName: String? = null,
    val volume: Int = 100,
    val louder: Boolean = true,
    val vibrate: Boolean = true,
    val look: AlarmLook = AlarmLook.CHARACTER,
) {
    val once get() = days.isEmpty()

    fun ready(task: AlarmTask): Boolean = when (task) {
        AlarmTask.SCAN -> code != null
        AlarmTask.PHOTO -> photo != null
        AlarmTask.TAG -> tag != null
        else -> true
    }

    fun json(): JSONObject = JSONObject()
        .put("id", id).put("minute", minute).put("on", on)
        .put("days", JSONArray(days.sorted().map { it.value }))
        .putOpt("date", date).putOpt("skip", skip).put("name", name)
        .put("tasks", JSONArray(tasks.map { it.id })).put("surprise", surprise)
        .put("steps", steps).put("shakes", shakes).put("sums", sums).put("hard", hard)
        .putOpt("code", code).putOpt("photo", photo).putOpt("tag", tag)
        .put("snoozes", snoozes).put("snoozeMinutes", snoozeMinutes).put("check", check.id)
        .putOpt("sound", sound).putOpt("soundName", soundName).put("volume", volume)
        .put("louder", louder).put("vibrate", vibrate).put("look", look.id)

    companion object {
        val STEPS = 5..500
        val SHAKES = 5..300
        val SUMS = 1..20
        val HARD = 0..2
        val SNOOZES = 0..10
        val SNOOZE_MINUTES = 1..30
        val VOLUME = 30..100
        const val NAME_MOST = 40

        private fun JSONObject.word(name: String): String? = if (isNull(name)) null else optString(name).ifEmpty { null }

        private fun JSONObject.day(name: String): Long? = if (isNull(name)) null else optLong(name, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }

        private fun JSONArray?.words(): List<String> = this?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()

        fun of(o: JSONObject): Alarm? {
            val id = o.word("id") ?: return null
            val minute = o.optInt("minute", -1).takeIf { it in 0 until 1440 } ?: return null
            val first = Alarm(id, minute)
            fun number(name: String, start: Int, range: IntRange) = o.optInt(name, start).coerceIn(range)
            return Alarm(
                id, minute, o.optBoolean("on", false),
                o.optJSONArray("days").words().mapNotNull { it.toIntOrNull()?.takeIf { d -> d in 1..7 }?.let(DayOfWeek::of) }.toSet(),
                o.day("date"), o.day("skip"), o.optString("name").take(NAME_MOST),
                o.optJSONArray("tasks").words().mapNotNull { AlarmTask.of(it) }.distinct().ifEmpty { first.tasks },
                o.optBoolean("surprise", false),
                number("steps", first.steps, STEPS), number("shakes", first.shakes, SHAKES), number("sums", first.sums, SUMS), number("hard", first.hard, HARD),
                o.word("code"), o.word("photo"), o.word("tag"),
                number("snoozes", first.snoozes, SNOOZES), number("snoozeMinutes", first.snoozeMinutes, SNOOZE_MINUTES),
                AlarmCheck.of(o.optString("check")) ?: first.check,
                o.word("sound"), o.word("soundName"), number("volume", first.volume, VOLUME),
                o.optBoolean("louder", first.louder), o.optBoolean("vibrate", first.vibrate),
                AlarmLook.of(o.optString("look")) ?: first.look,
            )
        }

        fun write(all: List<Alarm>): String = JSONArray(all.map { it.json() }).toString()

        fun read(text: String?): List<Alarm> {
            val a = runCatching { JSONArray(text ?: "[]") }.getOrNull() ?: return emptyList()
            return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::of) }.distinctBy { it.id }
        }
    }
}
