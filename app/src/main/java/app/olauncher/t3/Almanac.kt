package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

data class AlmanacNews(val count: Int, val changedAt: String) {

    val mark: String get() = "$count $changedAt"

    companion object {
        fun parse(o: JSONObject?): AlmanacNews? {
            val at = o?.optString("changedAt")?.takeIf { it.isNotEmpty() } ?: return null
            return AlmanacNews(o.optInt("count"), at).takeIf { it.count > 0 }
        }
    }
}

data class AlmanacMood(val name: String, val label: String)

data class AlmanacEntry(val number: Int, val name: String, val what: String, val about: String?, val date: String, val avatar: String, val changedAt: String,
                        val look: AvatarDrawing, val moods: Int, val sounds: Int) {

    fun json(): JSONObject = JSONObject().put("number", number).put("name", name).put("what", what).put("date", date).put("avatar", avatar).put("changedAt", changedAt)
        .put("look", look.json()).put("moods", moods).put("sounds", sounds).apply { about?.let { put("about", it) } }

    companion object {
        fun parse(o: JSONObject?): AlmanacEntry? {
            val number = o?.optInt("number")?.takeIf { it > 0 } ?: return null
            val name = o.optString("name").takeIf { it.isNotBlank() } ?: return null
            val look = AvatarDrawing.parse(o.optJSONObject("look")) ?: return null
            return AlmanacEntry(number, name, o.optString("what"), o.optString("about").trim().ifEmpty { null }, o.optString("date"), o.optString("avatar"), o.optString("changedAt"),
                look, o.optInt("moods"), o.optInt("sounds"))
        }
    }
}

data class AlmanacSound(val id: String, val ms: Int)

data class AlmanacCharacter(val number: Int, val name: String, val changedAt: String, val moods: Map<String, AvatarDrawing>, val bubble: AvatarBubble?,
                            val sounds: Map<String, AlmanacSound>) {

    val normal: AvatarDrawing? get() = moods[T3Moods.NORMAL] ?: moods.values.firstOrNull()

    fun soundOf(mood: String): AlmanacSound? = sounds[mood]

    val mainSound: Pair<String, AlmanacSound>?
        get() = (sounds[T3Moods.NORMAL]?.let { T3Moods.NORMAL to it }) ?: sounds.entries.firstOrNull()?.let { it.key to it.value }

    companion object {
        private val ID = Regex("^[0-9a-f]{64}$")

        fun parse(body: String?): AlmanacCharacter? {
            val o = runCatching { JSONObject(body ?: return null) }.getOrNull() ?: return null
            val number = o.optInt("number").takeIf { it > 0 } ?: return null
            val moods = LinkedHashMap<String, AvatarDrawing>()
            o.optJSONObject("moods")?.let { all -> all.keys().forEach { id -> AvatarDrawing.parse(all.optJSONObject(id))?.let { moods[id] = it } } }
            if (moods.isEmpty()) return null
            val sounds = LinkedHashMap<String, AlmanacSound>()
            o.optJSONObject("sounds")?.let { all ->
                all.keys().forEach { mood ->
                    val sound = all.optJSONObject(mood)
                    sound?.optString("id")?.takeIf { ID.matches(it) }?.let { sounds[mood] = AlmanacSound(it, sound.optInt("ms")) }
                }
            }
            return AlmanacCharacter(number, o.optString("name"), o.optString("changedAt"), moods, AvatarBubble.parse(o.optJSONObject("bubble")), sounds)
        }
    }
}

data class AlmanacBack(val number: Int, val until: Long) {

    fun holds(now: Long): Boolean = now < until

    companion object {
        fun parse(body: String?): AlmanacBack? {
            val o = runCatching { JSONObject(body ?: return null).optJSONObject("back") }.getOrNull() ?: return null
            val number = o.optInt("number").takeIf { it > 0 } ?: return null
            val until = runCatching { java.time.OffsetDateTime.parse(o.optString("until")).toInstant().toEpochMilli() }.getOrNull() ?: return null
            return AlmanacBack(number, until)
        }
    }
}

data class AlmanacList(val characters: List<AlmanacEntry>, val moods: List<AlmanacMood>) {

    companion object {
        fun parse(body: String?): AlmanacList? {
            val o = runCatching { JSONObject(body ?: return null) }.getOrNull() ?: return null
            val all = o.optJSONArray("characters") ?: return null
            return AlmanacList((0 until all.length()).mapNotNull { AlmanacEntry.parse(all.optJSONObject(it)) }, moods(o.optJSONArray("moods")))
        }

        fun moods(a: JSONArray?): List<AlmanacMood> = (0 until (a?.length() ?: 0)).mapNotNull { i ->
            val o = a!!.optJSONObject(i)
            val name = o?.optString("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            AlmanacMood(name, o.optString("label").ifBlank { name })
        }
    }
}

data class AlmanacIndex(val characters: List<AlmanacEntry> = emptyList(), val moods: List<AlmanacMood> = emptyList(),
                        val drawn: Map<Int, String> = emptyMap(), val done: Map<Int, String> = emptyMap()) {

    val stamp: String? get() = characters.maxOfOrNull { it.changedAt }

    val newestDrawn: Int get() = characters.filter { drawn[it.number] == it.changedAt }.maxOfOrNull { it.number } ?: 0

    fun entry(number: Int): AlmanacEntry? = characters.firstOrNull { it.number == number }

    fun merged(list: AlmanacList, whole: Boolean): AlmanacIndex {
        val fresh = list.characters.associateBy { it.number }
        val all = (if (whole) fresh.values.toList() else characters.filter { it.number !in fresh } + fresh.values).sortedBy { it.number }
        val numbers = all.map { it.number }.toSet()
        return AlmanacIndex(all, list.moods.ifEmpty { moods }, drawn.filterKeys { it in numbers }, done.filterKeys { it in numbers })
    }

    fun toDraw(): List<AlmanacEntry> = characters.filter { drawn[it.number] != it.changedAt }.sortedByDescending { it.number }

    fun toHear(): List<AlmanacEntry> = characters.filter { drawn[it.number] == it.changedAt && done[it.number] != it.changedAt }.sortedByDescending { it.number }

    fun json(): JSONObject = JSONObject().put("characters", JSONArray(characters.map { it.json() }))
        .put("moods", JSONArray(moods.map { JSONObject().put("name", it.name).put("label", it.label) }))
        .put("drawn", JSONObject(drawn.mapKeys { it.key.toString() })).put("done", JSONObject(done.mapKeys { it.key.toString() }))

    companion object {
        private fun marks(o: JSONObject?): Map<Int, String> =
            o?.keys()?.asSequence()?.mapNotNull { k -> k.toIntOrNull()?.let { it to o.optString(k) } }?.toMap().orEmpty()

        fun parse(body: String?): AlmanacIndex? {
            val list = AlmanacList.parse(body) ?: return null
            val o = JSONObject(body!!)
            return AlmanacIndex(list.characters, list.moods, marks(o.optJSONObject("drawn")), marks(o.optJSONObject("done")))
        }
    }
}

object AlmanacRules {

    const val COLUMNS_MIN = 2
    const val COLUMNS_MAX = 4

    fun order(characters: List<AlmanacEntry>, newestFirst: Boolean): List<AlmanacEntry> =
        if (newestFirst) characters.sortedByDescending { it.number } else characters.sortedBy { it.number }

    fun empty(characters: List<AlmanacEntry>, columns: Int, newestFirst: Boolean): List<Int> {
        if (newestFirst || characters.isEmpty()) return emptyList()
        val last = characters.maxOf { it.number }
        val rest = (columns - characters.size % columns) % columns
        return (1..rest + columns).map { last + it }
    }

    fun moods(character: AlmanacCharacter, known: List<AlmanacMood>): List<AlmanacMood> {
        val listed = known.filter { it.name in character.moods }
        val names = listed.map { it.name }.toSet()
        return listed + character.moods.keys.filter { it !in names }.map { AlmanacMood(it, words(it)) }
    }

    fun past(characters: List<AlmanacEntry>, avatar: String?): List<AlmanacEntry> = characters.filter { it.avatar != avatar }

    fun words(mood: String): String = mood.replace('-', ' ').trim().replaceFirstChar { it.uppercase() }

    fun asks(news: AlmanacNews, asked: String?, unfinished: Boolean): Boolean = unfinished || news.mark != asked

    fun announces(newest: Int, seen: Int?): Boolean = seen != null && newest > seen
}
