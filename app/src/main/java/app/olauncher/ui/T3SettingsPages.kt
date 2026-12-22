package app.olauncher.ui

import android.content.Context
import android.text.InputType
import android.widget.EditText
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3Pa
import app.olauncher.t3.T3ServerSetting
import app.olauncher.t3.T3ServerSettings
import app.olauncher.t3.T3ServerSettingsRules
import app.olauncher.t3.T3SettingOption
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import kotlin.concurrent.thread

internal object T3SettingsLists {

    const val SETTINGS = "t3.settings"
    const val PATH = "t3/set"

    fun groupPath(id: String) = "$PATH/$id"

    fun isGroupPath(path: String) = path == PATH || path.startsWith("$PATH/")

    fun groupOf(path: String) = path.removePrefix(PATH).removePrefix("/").substringBefore('/')

    fun settingOf(path: String) = path.removePrefix(PATH).removePrefix("/").substringAfter('/', "").takeIf { it.isNotEmpty() }

    fun settingPath(group: String, id: String) = "$PATH/$group/$id"

    fun kept(context: Context): T3ServerSettings? = T3ServerSettingsRules.parse(T3Store(context).serverSettingsJson)

    fun refresh(context: Context): T3ServerSettings? {
        val api = T3Api.from(context) ?: return null
        return try {
            val json = api.settingsJson()
            val parsed = T3ServerSettingsRules.parse(json) ?: return null
            T3Store(context).serverSettingsJson = json
            parsed
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(context)
            null
        }
    }

    fun icon(id: String): String = when (id) {
        "models" -> ProjectArt.T3
        "inbox" -> T3Icons.INBOX
        "quizzes" -> T3Icons.QUESTION
        "machines" -> T3Icons.CHIP
        "watchdog" -> FolderIcons.CLOCK
        "updates" -> FolderIcons.PROGRESS
        "assistant" -> T3Pa.GRID
        else -> StatIcons.GEAR
    }

    fun source() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3_settings_title) },
        icon = { _, _ -> StatIcons.GEAR },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "t3") } },
        settings = { f, _ -> Routes.itemSettings(f, SettingsFragment.PROJECTS, ProjectRegistry.T3) },
        searchable = { false },
        loadsWhenShown = { true },
        load = { context, _ ->
            if (!T3Store(context).signedIn) emptyList()
            else {
                val fresh = refresh(context)
                val settings = fresh ?: kept(context)
                if (settings == null) listOf(DataRow("unavailable", context.getString(R.string.t3_settings_unavailable), section = true))
                else settings.groups.map { g ->
                    DataRow(g.id, if (g.id == "assistant") T3AssistantStore.name(context) else g.label, icon(g.id), ProjectRegistry.T3_AMBER, g.value,
                        onTap = { f -> Nav.open(f, Routes.itemSettings(f, SettingsFragment.PROJECTS, groupPath(g.id))) })
                }
            }
        },
    )
}

internal object T3SettingsPage {

    fun title(context: Context, path: String): String {
        val kept = T3SettingsLists.kept(context)
        T3SettingsLists.settingOf(path)?.let { id -> kept?.get(id)?.let { return T3ServerSettingsRules.rowLabel(it, kept.machines) } }
        val id = T3SettingsLists.groupOf(path)
        if (id == "assistant") return T3AssistantStore.name(context)
        return kept?.groups?.firstOrNull { it.id == id }?.label ?: context.getString(R.string.t3_settings_title)
    }

    fun siblings(context: Context): List<String> =
        T3SettingsLists.kept(context)?.groups?.map { T3SettingsLists.groupPath(it.id) }.orEmpty()

    private val pulling = java.util.concurrent.atomic.AtomicBoolean(false)
    private var pulledAt = 0L

    private fun pull(page: SettingsFragment) {
        val app = page.requireContext().applicationContext
        if (System.currentTimeMillis() - pulledAt < 10_000 || !pulling.compareAndSet(false, true)) return
        thread(name = "t3-settings-pull") {
            val before = T3Store(app).serverSettingsJson
            val fresh = try {
                T3SettingsLists.refresh(app)
            } finally {
                pulledAt = System.currentTimeMillis()
                pulling.set(false)
            }
            if (fresh != null && T3Store(app).serverSettingsJson != before) page.view?.post { if (page.isAdded) page.render() }
        }
    }

    fun rows(page: SettingsFragment, path: String): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        pull(page)
        val settings = T3SettingsLists.kept(context) ?: return SettingsBaseFragment.Rows()
        T3SettingsLists.settingOf(path)?.let { id -> settings.get(id)?.let { return subRows(page, settings, it) } }
        val group = T3SettingsLists.groupOf(path)
        val items = ArrayList<SettingItem?>()
        var section: String? = null
        var first = true
        for (s in settings.inGroup(group)) {
            if (first || s.section != section) {
                section = s.section
                if (section != null) items += SettingLabel(section)
            }
            first = false
            items += row(page, settings, s)
        }
        return SettingsBaseFragment.Rows(items)
    }

    private fun row(page: SettingsFragment, all: T3ServerSettings, s: T3ServerSetting): SettingItem? {
        val key = "t3.set.${s.id}"
        val label = T3ServerSettingsRules.rowLabel(s, all.machines)
        val shown = if (s.type.kind == "models") T3ServerSettingsRules.texts(s.value).joinToString(", ") { T3ServerSettingsRules.modelLabel(it) } else s.valueLabel
        return when {
            s.type.kind == "switch" -> page.rowText(key, label, s.help, control = Control.Switch(s.value == true) { on -> change(page, s, on) })
            !T3ServerSettingsRules.editable(s) -> page.rowText(key, label, s.help, value = shown)
            s.type.kind in OPENS -> page.rowText(key, label, s.help, value = shown, control = Control.Opens) {
                Nav.open(page, Routes.itemSettings(page, SettingsFragment.PROJECTS, T3SettingsLists.settingPath(s.group, s.id)))
            }
            else -> page.rowText(key, label, s.help, value = shown, control = Control.Opens) { edit(page, all, s) }
        }
    }

    private val OPENS = setOf("list", "models", "machines")

    private fun subRows(page: SettingsFragment, all: T3ServerSettings, s: T3ServerSetting): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        return when (s.type.kind) {
            "list" -> {
                val current = T3ServerSettingsRules.texts(s.value)
                SettingsBaseFragment.Rows(s.type.options.map { o ->
                    page.rowText("t3.set.${s.id}.${o.value}", o.label, null, control = Control.Switch(o.value in current) { on ->
                        change(page, s, T3ServerSettingsRules.toggled(s.type.options, T3ServerSettingsRules.texts(latest(context, s.id)?.value ?: s.value), o.value, on))
                    })
                })
            }
            else -> orderedRows(page, all, s)
        }
    }

    private fun latest(context: Context, id: String) = T3SettingsLists.kept(context)?.get(id)

    private fun orderedRows(page: SettingsFragment, all: T3ServerSettings, s: T3ServerSetting): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        val models = s.type.kind == "models"
        val current = T3ServerSettingsRules.texts(s.value)
        fun label(v: String) = if (models) T3ServerSettingsRules.modelLabel(v) else T3ServerSettingsRules.machineLabel(v, all.machines).ifBlank { context.getString(R.string.t3_setting_automatic) }
        val items = ArrayList<SettingItem?>()
        current.forEachIndexed { i, v ->
            items += page.rowText("t3.set.${s.id}.$i", label(v), null, value = "${i + 1}", control = Control.Opens) {
                val names = listOf(R.string.t3_move_up, R.string.t3_move_down, R.string.t3_remove).map { context.getString(it) }.toTypedArray()
                Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label(v))
                    .setSingleChoiceItems(names, -1) { d, which ->
                        d.dismiss()
                        val now = T3ServerSettingsRules.texts(latest(context, s.id)?.value ?: s.value)
                        val at = now.indexOf(v)
                        change(page, s, when (which) {
                            0 -> T3ServerSettingsRules.moved(now, at, -1)
                            1 -> T3ServerSettingsRules.moved(now, at, 1)
                            else -> now.filterIndexed { n, _ -> n != at }
                        })
                    }
                    .setNegativeButton(R.string.cancel, null).show()
            }
        }
        val full = s.type.max?.let { current.size >= it } == true
        if (!full) items += page.rowText("t3.set.${s.id}.add", context.getString(R.string.add), null, control = Control.Opens) {
            val chosen = { value: String ->
                val now = T3ServerSettingsRules.texts(latest(context, s.id)?.value ?: s.value)
                if (value !in now) change(page, s, now + value)
            }
            if (models) pickModel(page, context.getString(R.string.add), null, chosen)
            else pick(page, context.getString(R.string.add), T3ServerSettingsRules.optionsOf(s, all.machines).filter { it.value !in current }, null, chosen)
        }
        return SettingsBaseFragment.Rows(items)
    }

    private fun change(page: SettingsFragment, s: T3ServerSetting, value: Any?) {
        val context = page.requireContext().applicationContext
        val api = T3Api.from(context) ?: return
        thread(name = "t3-settings") {
            val failure = try {
                T3Store(context).serverSettingsJson = api.patchSettings(mapOf(s.id to value))
                if (s.id.startsWith("assistant.")) T3AssistantStore.refresh(context)
                null
            } catch (e: T3Failure) {
                e
            }
            page.view?.post {
                if (failure != null) context.showToast(failure.message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.t3_cant_reach))
                if (page.isAdded) page.render()
            }
        }
    }

    private fun edit(page: SettingsFragment, all: T3ServerSettings, s: T3ServerSetting) {
        val context = page.requireContext()
        val label = T3ServerSettingsRules.rowLabel(s, all.machines)
        when (s.type.kind) {
            "model" -> pickModel(page, label, s.value as? String) { change(page, s, it) }
            "choice", "machine", "project" -> pick(page, label, T3ServerSettingsRules.optionsOf(s, all.machines, projects(context)), s.value as? String) { change(page, s, it) }
            "time" -> {
                val now = (s.value as? String).orEmpty().split(":")
                Sheet.pickTime(context, label, (now.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (now.getOrNull(1)?.toIntOrNull() ?: 0)) { m ->
                    change(page, s, "%02d:%02d".format(m / 60, m % 60))
                }
            }
            "number" -> typed(page, label, s.value?.toString().orEmpty(), Entry.NUMBER) { text ->
                val n = text.trim().toIntOrNull()
                if (text.isBlank() && s.type.none != null) change(page, s, null) else if (n != null) change(page, s, n)
                else context.showToast(context.getString(R.string.t3_setting_number_only))
            }
            "numbers" -> typed(page, label, T3ServerSettingsRules.numbers(s.value).joinToString(", ") { it.toString() }, Entry.NUMBERS) { text ->
                val list = T3ServerSettingsRules.parseNumbers(text, s.type.min)
                if (list == null) context.showToast(context.getString(R.string.t3_setting_numbers_only)) else change(page, s, list)
            }
            "text" -> typed(page, label, s.value as? String ?: "", if ((s.type.max ?: 0) > LONG_TEXT) Entry.LONG else Entry.TEXT) { change(page, s, it.trim()) }
            "texts" -> typed(page, label, T3ServerSettingsRules.texts(s.value).joinToString("\n"), Entry.LINES) { text ->
                change(page, s, text.split('\n').map { it.trim() }.filter { it.isNotEmpty() })
            }
        }
    }

    private const val LONG_TEXT = 120

    private enum class Entry { NUMBER, NUMBERS, TEXT, LONG, LINES }

    private fun projects(context: Context): List<T3SettingOption> =
        runCatching { T3OrderList.kept(context).map { T3SettingOption(app.olauncher.t3.T3ProjectOrder.key(it), it.title) } }.getOrDefault(emptyList())

    private fun pick(page: SettingsFragment, label: String, options: List<T3SettingOption>, current: String?, onPick: (String) -> Unit) {
        val context = page.requireContext()
        if (options.isEmpty()) return
        val names = options.map { it.label.ifBlank { context.getString(R.string.t3_setting_automatic) } }.toTypedArray()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label)
            .setSingleChoiceItems(names, options.indexOfFirst { it.value == current }) { d, i ->
                onPick(options[i].value)
                d.dismiss()
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun pickModel(page: SettingsFragment, label: String, current: String?, onPick: (String) -> Unit) {
        val context = page.requireContext()
        val newest = T3ServerSettingsRules.NEWEST.map { T3SettingOption("newest:$it", T3ServerSettingsRules.newestLabel(it)) }
        val exact = T3SettingOption("exact", context.getString(R.string.t3_setting_exact_model))
        val options = newest + exact
        val names = options.map { it.label }.toTypedArray()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label)
            .setSingleChoiceItems(names, options.indexOfFirst { it.value == current }) { d, i ->
                d.dismiss()
                if (options[i].value != "exact") onPick(options[i].value) else exactModels(page, label, current, onPick)
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun exactModels(page: SettingsFragment, label: String, current: String?, onPick: (String) -> Unit) {
        val context = page.requireContext()
        val app = context.applicationContext
        thread(name = "t3-models") {
            val models = runCatching {
                val projectId = T3Models.projects(T3Store(app).projectsJson ?: "{}").firstOrNull()?.id ?: ""
                T3Api.from(app)?.models(null, projectId)?.models.orEmpty()
            }.getOrDefault(emptyList())
            page.view?.post {
                if (!page.isAdded) return@post
                if (models.isEmpty()) return@post app.showToast(app.getString(R.string.t3_cant_reach))
                val values = models.map { "${it.instanceId}/${it.model}" }
                Sheet(page.requireContext()).setMascot(Mascot.SETTINGS).setTitle(label)
                    .setSingleChoiceItems(models.map { it.name }.toTypedArray(), values.indexOf(current)) { d, i ->
                        onPick(values[i])
                        d.dismiss()
                    }
                    .setNegativeButton(R.string.cancel, null).show()
            }
        }
    }

    private fun typed(page: SettingsFragment, label: String, now: String, entry: Entry, onDone: (String) -> Unit) {
        val context = page.requireContext()
        val box = EditText(context).apply {
            setText(now)
            when (entry) {
                Entry.NUMBER -> { setSingleLine(); inputType = InputType.TYPE_CLASS_NUMBER }
                Entry.NUMBERS -> { setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT }
                Entry.TEXT -> { setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT }
                Entry.LONG, Entry.LINES -> {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    minLines = 3
                    maxLines = 8
                    gravity = android.view.Gravity.TOP
                }
            }
            setSelection(text.length)
        }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label).setView(box).showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ -> onDone(box.text.toString()) }
            .show()
    }
}
