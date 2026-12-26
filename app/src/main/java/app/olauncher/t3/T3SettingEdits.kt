package app.olauncher.t3

sealed class T3SettingEdit {
    abstract val id: String

    data class Put(override val id: String, val value: Any?, val label: String? = null) : T3SettingEdit()
    data class Toggle(override val id: String, val value: String, val on: Boolean) : T3SettingEdit()
    data class Add(override val id: String, val value: String) : T3SettingEdit()
    data class Remove(override val id: String, val value: String) : T3SettingEdit()
    data class Order(override val id: String, val values: List<String>, val addMissing: Boolean = false) : T3SettingEdit()

    data class Level(override val id: String, val kind: String?, val level: String) : T3SettingEdit()

    val buildsOnLatest get() = this !is Put
}

object T3SettingEdits {

    fun apply(edit: T3SettingEdit, setting: T3ServerSetting?): Any? {
        val now = T3ServerSettingsRules.texts(setting?.value)
        return when (edit) {
            is T3SettingEdit.Put -> edit.value
            is T3SettingEdit.Toggle ->
                if (setting?.type?.ordered == true) now.filter { it != edit.value } + listOfNotNull(edit.value.takeIf { edit.on })
                else T3ServerSettingsRules.toggled(setting?.type?.options.orEmpty(), now, edit.value, edit.on)
            is T3SettingEdit.Add -> if (edit.value in now) now else now + edit.value
            is T3SettingEdit.Remove -> now.filter { it != edit.value }
            is T3SettingEdit.Order -> reordered(now, edit.values) + if (edit.addMissing) edit.values.filter { it !in now } else emptyList()
            is T3SettingEdit.Level -> setting?.let { T3ServerSettingsRules.levelsOf(it) }.orEmpty().map { (kind, level) -> "$kind=${if (edit.kind == null || edit.kind == kind) edit.level else level}" }
        }
    }

    fun reordered(now: List<String>, wanted: List<String>): List<String> {
        val moved = ArrayDeque(wanted.filter { it in now }.distinct())
        val known = moved.toSet()
        return now.map { if (it in known) moved.removeFirst() else it }
    }

    fun overlay(settings: T3ServerSettings, pending: List<T3SettingEdit>): T3ServerSettings {
        if (pending.isEmpty()) return settings
        val changed = LinkedHashMap<String, T3ServerSetting>()
        for (edit in pending) {
            val s = changed[edit.id] ?: settings.get(edit.id) ?: continue
            val value = apply(edit, s)
            val label = (edit as? T3SettingEdit.Put)?.label ?: label(s, value, settings.machines)
            changed[edit.id] = s.copy(value = value, valueLabel = label)
        }
        return settings.copy(settings = settings.settings.map { changed[it.id] ?: it })
    }

    private fun label(s: T3ServerSetting, value: Any?, machines: List<T3Machine>): String {
        val type = s.type
        val entries = T3ServerSettingsRules.entryLabels(s, machines).toMap()
        fun joined(name: (String) -> String) = T3ServerSettingsRules.texts(value).joinToString(", ", transform = name)
        return when (type.kind) {
            "switch" -> if (value == true) "On" else "Off"
            "list", "models", "machines" -> joined { entries[it] ?: T3ServerSettingsRules.entryLabel(s, it, machines) }.ifEmpty { "None" }
            "machine" -> if (value?.toString().isNullOrEmpty()) "Automatic" else entries[value] ?: machines.firstOrNull { it.environmentId == value }?.name.orEmpty()
            "texts" -> joined { it }
            "levels" -> T3ServerSettingsRules.levelsLabel(s, T3ServerSettingsRules.levelsOf(s.copy(value = value)))
            "numbers" -> joined { listOfNotNull(it, type.unit).joinToString(" ") }
            "number" -> when {
                value == null || (type.none != null && value == 0) -> type.none.orEmpty()
                type.unit == null || type.unit == "%" -> "$value${type.unit.orEmpty()}"
                else -> "$value ${type.unit}"
            }
            "choice" -> type.options.firstOrNull { it.value == value }?.label ?: value?.toString().orEmpty()
            "model" -> T3ServerSettingsRules.modelLabel(value?.toString().orEmpty())
            else -> value?.toString().orEmpty()
        }
    }
}
