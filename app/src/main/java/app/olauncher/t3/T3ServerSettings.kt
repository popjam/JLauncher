package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

data class T3SettingGroup(val id: String, val label: String, val value: String?)

data class T3SettingOption(val value: String, val label: String)

data class T3SettingLevel(val value: String, val label: String, val weight: Int)

data class T3SettingType(
    val kind: String,
    val options: List<T3SettingOption> = emptyList(),
    val min: Int? = null,
    val max: Int? = null,
    val unit: String? = null,
    val none: String? = null,
    val ordered: Boolean = false,
    val levels: List<T3SettingLevel> = emptyList(),
    val usual: String? = null,
)

data class T3OnlyWhen(val id: String, val values: List<String>)

data class T3ServerSetting(
    val id: String,
    val label: String,
    val group: String,
    val section: String?,
    val machine: T3Machine?,
    val shared: Boolean,
    val type: T3SettingType,
    val value: Any?,
    val valueLabel: String,
    val default: Any?,
    val help: String? = null,
    val onlyWhen: T3OnlyWhen? = null,
)

data class T3ServerSettings(val groups: List<T3SettingGroup>, val settings: List<T3ServerSetting>, val machines: List<T3Machine>, val pages: T3Pages? = null) {

    private val byId by lazy { settings.associateBy { it.id } }

    fun inGroup(id: String) = settings.filter { it.group == id }

    fun get(id: String): T3ServerSetting? = byId[id] ?: pages?.ownTypes?.get(id)
}

object T3ServerSettingsRules {

    val EDITABLE = setOf("switch", "choice", "list", "number", "numbers", "time", "text", "texts", "model", "models", "machine", "machines", "project", "levels")

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    private fun any(o: JSONObject, name: String): Any? = if (!o.has(name) || o.isNull(name)) null else o.get(name).let { v ->
        if (v is JSONArray) (0 until v.length()).map { v.get(it) } else v
    }

    private fun JSONObject.int(name: String): Int? = if (!has(name) || isNull(name)) null else optInt(name)

    private fun machineOf(s: JSONObject): T3Machine? {
        val o = s.optJSONObject("machine") ?: return s.str("machine")?.let { T3Machine(it, "") }
        val env = o.str("environmentId") ?: return null
        return T3Machine(env, o.optString("name"))
    }

    private fun onlyWhen(s: JSONObject): T3OnlyWhen? {
        val o = s.optJSONObject("onlyWhen") ?: return null
        val values = o.optJSONArray("is") ?: return null
        return T3OnlyWhen(o.str("id") ?: return null, (0 until values.length()).map { values.optString(it) })
    }

    fun applies(setting: T3ServerSetting, all: T3ServerSettings): Boolean {
        val rule = setting.onlyWhen ?: return true
        val other = all.get(rule.id) ?: return true
        return other.value?.toString() in rule.values && (other.id == setting.id || applies(other, all))
    }

    fun type(type: JSONObject): T3SettingType {
        val options = type.optJSONArray("options")?.let { o ->
            (0 until o.length()).mapNotNull { o.optJSONObject(it) }.map { T3SettingOption(it.optString("value"), it.optString("label")) }
        }.orEmpty()
        val levels = type.optJSONArray("levels")?.let { o ->
            (0 until o.length()).mapNotNull { o.optJSONObject(it) }.map { T3SettingLevel(it.optString("value"), it.optString("label"), it.optInt("weight")) }
        }.orEmpty()
        return T3SettingType(type.optString("kind"), options, type.int("min"), type.int("max"),
            type.str("unit"), type.str("none"), type.optBoolean("ordered", false), levels, type.str("usual"))
    }

    fun parse(body: String?): T3ServerSettings? {
        val root = runCatching { JSONObject(body ?: return null) }.getOrNull() ?: return null
        val groupsArray = root.optJSONArray("groups") ?: return null
        val groups = (0 until groupsArray.length()).mapNotNull { groupsArray.optJSONObject(it) }.mapNotNull { g ->
            T3SettingGroup(g.str("id") ?: return@mapNotNull null, g.optString("label"), g.str("value"))
        }
        val settings = root.optJSONArray("settings")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { s ->
                val id = s.str("id") ?: return@mapNotNull null
                val type = s.optJSONObject("type") ?: return@mapNotNull null
                T3ServerSetting(
                    id, s.optString("label"), s.optString("group"), s.str("section"), machineOf(s), s.optBoolean("shared", true),
                    type(type),
                    any(s, "value"), s.optString("valueLabel"), any(s, "default"), s.str("help"), onlyWhen(s),
                )
            }
        }.orEmpty()
        val machines = root.optJSONArray("machines")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { m ->
                val env = m.str("environmentId") ?: return@mapNotNull null
                T3Machine(env, m.optString("name").ifBlank { env })
            }
        }.orEmpty()
        return T3ServerSettings(groups, settings, machines, T3PageRules.parse(root))
    }

    fun patch(changes: Map<String, Any?>): JSONObject = JSONObject().put("changes", JSONObject().also { o ->
        changes.forEach { (k, v) -> o.put(k, if (v is Collection<*>) JSONArray(v) else v ?: JSONObject.NULL) }
    })

    fun editable(setting: T3ServerSetting) = setting.type.kind in EDITABLE

    fun errorOf(body: String?): Pair<String?, String?> = runCatching {
        val o = JSONObject(body ?: return null to null)
        o.str("error") to o.str("id")
    }.getOrDefault(null to null)

    fun rowLabel(setting: T3ServerSetting, machines: List<T3Machine>): String {
        val machine = setting.machine ?: return setting.label
        val name = machine.name.ifBlank { machines.firstOrNull { it.environmentId == machine.environmentId }?.name ?: machine.environmentId }
        return "${setting.label} · $name"
    }

    fun optionsOf(setting: T3ServerSetting, machines: List<T3Machine>, projects: List<T3SettingOption> = emptyList()): List<T3SettingOption> = when (setting.type.kind) {
        "machine" -> listOf(T3SettingOption("", "")) + machines.map { T3SettingOption(it.environmentId, it.name) }
        "machines" -> machines.map { T3SettingOption(it.environmentId, it.name) }
        "project" -> projects
        "model", "models" -> newestFor(setting.id).map { T3SettingOption("newest:$it", newestLabel(it)) }
        else -> setting.type.options
    }

    val NEWEST = listOf("opus", "sonnet", "haiku", "neon")

    const val JOURNAL = "models.journal"
    const val COMPUTER_USE = "models.computerUse"

    private val JOURNAL_NEWEST = listOf("opus", "sonnet", "haiku")

    fun newestFor(id: String): List<String> = when (id) {
        JOURNAL -> JOURNAL_NEWEST
        COMPUTER_USE -> NEWEST + "astra"
        else -> NEWEST
    }

    fun offersModel(id: String, model: T3Model): Boolean = id != JOURNAL || model.model.startsWith("claude-")

    fun entryLabel(setting: T3ServerSetting, value: String, machines: List<T3Machine>): String = when (setting.type.kind) {
        "models" -> modelLabel(value)
        "machines" -> machineLabel(value, machines)
        "list" -> setting.type.options.firstOrNull { it.value == value }?.label ?: value
        else -> value
    }

    fun entryLabels(setting: T3ServerSetting, machines: List<T3Machine>): List<Pair<String, String>> {
        val values = texts(setting.value)
        val served = setting.valueLabel.split(", ")
        return values.mapIndexed { i, v ->
            v to if (setting.type.kind == "models" && served.size == values.size) served[i] else entryLabel(setting, v, machines)
        }
    }

    fun sections(settings: List<T3ServerSetting>): List<Pair<String, List<T3ServerSetting>>> {
        val out = ArrayList<Pair<String?, MutableList<T3ServerSetting>>>()
        for (s in settings) {
            if (out.isEmpty() || out.last().first != s.section) out += s.section to mutableListOf()
            out.last().second += s
        }
        return out.map { (name, inside) -> name.orEmpty().takeIf { n -> inside.none { it.label.equals(n, ignoreCase = true) } }.orEmpty() to inside }
    }

    fun draggable(setting: T3ServerSetting) = setting.type.kind == "models" || setting.type.kind == "machines" || (setting.type.kind == "list" && setting.type.ordered)

    fun newestLabel(role: String) = "Newest ${role.replaceFirstChar { c -> c.uppercase() }}"

    fun modelLabel(value: String): String =
        if (value.startsWith("newest:")) newestLabel(value.removePrefix("newest:")) else value.substringAfter('/', value)

    fun machineLabel(value: String, machines: List<T3Machine>): String =
        if (value.isEmpty()) "" else machines.firstOrNull { it.environmentId == value }?.name ?: value

    fun texts(value: Any?): List<String> = (value as? List<*>).orEmpty().map { it.toString() }

    const val LEVEL_OFF = "off"

    fun levelsOf(setting: T3ServerSetting): Map<String, String> {
        val said = texts(setting.value).associate { it.substringBefore('=') to it.substringAfter('=', "") }
        return setting.type.options.associate { it.value to (said[it.value]?.takeIf { l -> l.isNotEmpty() } ?: setting.type.usual.orEmpty()) }
    }

    fun levelWords(type: T3SettingType, levels: Map<String, String>, kind: String): String {
        fun weight(level: String?) = type.levels.firstOrNull { it.value == level }?.weight ?: 0
        val label = type.levels.firstOrNull { it.value == levels[kind] }?.label.orEmpty()
        val own = weight(levels[kind])
        if (own == 0) return label
        val share = 100.0 * own / levels.values.sumOf { weight(it) }
        return "$label · ${if (share < 1) "<1" else Math.round(share).toString()}%"
    }

    fun levelsLabel(setting: T3ServerSetting, levels: Map<String, String>): String {
        fun name(level: String) = setting.type.levels.firstOrNull { it.value == level }?.label.orEmpty()
        levels.values.distinct().singleOrNull()?.let { return "All ${name(it)}" }
        return setting.type.options.filter { levels[it.value] != setting.type.usual }.joinToString(", ") { "${it.label} ${name(levels[it.value].orEmpty())}" }
    }

    fun numbers(value: Any?): List<Number> = (value as? List<*>).orEmpty().mapNotNull { it as? Number }

    fun parseNumbers(text: String, min: Int?): List<Int>? {
        val parts = text.split(',', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        val numbers = parts.map { it.toIntOrNull() ?: return null }
        return if (min != null && numbers.any { it < min }) null else numbers
    }

    fun toggled(options: List<T3SettingOption>, current: List<String>, value: String, on: Boolean): List<String> {
        val next = current.filter { it != value }.toMutableList()
        if (on) next += value
        return (options.map { it.value }.filter { it in next } + next.filter { n -> options.none { it.value == n } }).distinct()
    }

    fun valueOf(settings: T3ServerSettings?, id: String): Any? = settings?.get(id)?.value

    fun hasSharedQuiet(settings: T3ServerSettings?): Boolean = settings?.settings?.any { it.id.lowercase().startsWith("quiet") } == true

    fun intValue(settings: T3ServerSettings?, id: String, fallback: Int): Int = (valueOf(settings, id) as? Number)?.toInt() ?: fallback
}
