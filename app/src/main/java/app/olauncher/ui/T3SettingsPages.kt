package app.olauncher.ui

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.olauncher.R
import app.olauncher.helper.Lists
import app.olauncher.helper.showToast
import app.olauncher.t3.AssistantList
import app.olauncher.t3.AvatarPause
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Backup
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Moods
import app.olauncher.t3.T3Sync
import app.olauncher.t3.T3Pa
import app.olauncher.t3.T3ServerSetting
import app.olauncher.t3.T3ServerSettings
import app.olauncher.t3.T3ServerSettingsRules
import app.olauncher.t3.T3SettingEdit
import app.olauncher.t3.T3SettingOption
import app.olauncher.t3.T3Settings
import app.olauncher.t3.T3Store
import app.olauncher.ui.t3ui.AvatarMotion
import kotlin.concurrent.thread

internal object T3SettingsLists {

    const val SETTINGS = "t3.settings"
    const val PATH = "t3/set"

    fun groupPath(id: String) = "$PATH/$id"

    fun isGroupPath(path: String) = path == PATH || path.startsWith("$PATH/")

    fun groupOf(path: String) = path.removePrefix(PATH).removePrefix("/").substringBefore('/')

    fun settingOf(path: String) = path.removePrefix(PATH).removePrefix("/").substringAfter('/', "").takeIf { it.isNotEmpty() }

    fun isAvatar(path: String) = isGroupPath(path) && groupOf(path) == AvatarSettings.GROUP

    fun route(from: Fragment, group: String): NavRoute =
        if (group == AvatarSettings.GROUP) AvatarSettings.route(from) else Routes.itemSettings(from, SettingsFragment.PROJECTS, groupPath(group))

    fun settingPath(group: String, id: String) = "$PATH/$group/$id"

    fun kept(context: Context): T3ServerSettings? = T3Settings.shown(context)

    fun icon(id: String): String = when (id) {
        "models" -> ProjectArt.T3
        "inbox" -> T3Icons.INBOX
        "quizzes" -> T3Icons.QUESTION
        "machines" -> T3Icons.CHIP
        "watchdog" -> FolderIcons.CLOCK
        "updates" -> FolderIcons.PROGRESS
        "assistant" -> T3Pa.GRID
        AvatarSettings.GROUP -> StatIcons.MOOD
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
        kept = { context, _ -> if (T3Store(context).signedIn) kept(context)?.let { groupRows(context, it) } else null },
        load = { context, _ ->
            if (!T3Store(context).signedIn) emptyList()
            else {
                val fresh = T3Settings.refresh(context)
                val settings = fresh ?: kept(context)
                if (settings == null) listOf(DataRow("unavailable", context.getString(R.string.t3_settings_unavailable), section = true, wrap = true))
                else groupRows(context, settings)
            }
        },
    )

    private fun groupRows(context: Context, settings: T3ServerSettings): List<DataRow> = settings.groups.map { g ->
        DataRow(g.id, if (g.id == "assistant") T3AssistantStore.name(context) else g.label, icon(g.id), ProjectRegistry.T3_AMBER, g.value,
            onTap = { f -> Nav.open(f, route(f, g.id)) })
    }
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
        T3SettingsLists.kept(context)?.groups?.filter { it.id != AvatarSettings.GROUP }?.map { T3SettingsLists.groupPath(it.id) }.orEmpty()

    private val pulling = java.util.concurrent.atomic.AtomicBoolean(false)
    private var pulledAt = 0L

    private fun pull(page: SettingsFragment) {
        val app = page.requireContext().applicationContext
        if (System.currentTimeMillis() - pulledAt < 10_000 || !pulling.compareAndSet(false, true)) return
        thread(name = "t3-settings-pull") {
            val style = T3AssistantStore.style(app)
            val fresh = try {
                T3AssistantStore.refresh(app)
                if (T3AssistantStore.style(app) != style) page.view?.post { if (page.isAdded) page.render() }
                T3Settings.refresh(app)
            } finally {
                pulledAt = System.currentTimeMillis()
                pulling.set(false)
            }
            if (fresh != null) page.view?.post { if (page.isAdded) renderChanged(page) }
        }
    }

    private val drawn = java.util.WeakHashMap<SettingsFragment, T3ServerSettings>()

    private fun renderChanged(page: SettingsFragment) {
        if (T3Settings.shown(page.requireContext()) != drawn[page]) page.render()
    }

    fun rows(page: SettingsFragment, path: String): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        pull(page)
        val settings = T3SettingsLists.kept(context) ?: return SettingsBaseFragment.Rows()
        drawn[page] = settings
        T3SettingsLists.settingOf(path)?.let { id -> settings.get(id)?.let { return subRows(page, settings, it) } }
        return groupRows(page, T3SettingsLists.groupOf(path))
    }

    fun groupRows(page: SettingsFragment, group: String, after: Map<String, SettingItem?> = emptyMap()): SettingsBaseFragment.Rows {
        if (!indexingSettings) pull(page)
        val settings = T3SettingsLists.kept(page.requireContext()) ?: return SettingsBaseFragment.Rows()
        if (!indexingSettings) drawn[page] = settings
        val own = if (group == "assistant") assistantRows(page) else emptyList()
        return SettingsBaseFragment.Rows(own + T3ServerSettingsRules.sections(settings.inGroup(group).filter { T3ServerSettingsRules.applies(it, settings) }).flatMap { (heading, inside) ->
            val rows = inside.flatMap { listOf(row(page, settings, it), after[it.id]) }.filterNotNull()
            val parent = heading.isEmpty() && inside.size > 1 && inside.first().section.equals(inside.first().label, ignoreCase = true)
            listOf<SettingItem?>(SettingLabel(heading)) + when {
                parent -> rows.take(1) + page.grouped(rows.drop(1))
                heading.isNotEmpty() -> page.grouped(rows)
                else -> rows
            }
        })
    }

    private const val MOVES = "assistant.avatarMoves"
    private const val IN_SAVER = "assistant.avatarBatterySaver"

    private val pauses = java.util.WeakHashMap<SettingsFragment, AvatarPause?>()
    private val watched = java.util.WeakHashMap<LifecycleOwner, Boolean>()

    private fun pause(context: Context, s: T3ServerSetting): AvatarPause? =
        T3Moods.paused(s.value as? String, AvatarNow.portrait(context), AvatarMotion.batterySaver(context),
            T3SettingsLists.kept(context)?.get(IN_SAVER)?.value as? Boolean ?: true)

    private fun movesValue(page: SettingsFragment, s: T3ServerSetting): String? {
        val context = page.requireContext()
        val pause = pause(context, s)
        if (!indexingSettings) {
            pauses[page] = pause
            watchPause(page)
        }
        return when (pause) {
            AvatarPause.BATTERY_SAVER -> context.getString(R.string.t3_moves_battery_saver, s.valueLabel)
            AvatarPause.STILL_MOOD -> context.getString(R.string.t3_moves_still_mood, s.valueLabel)
            null -> s.valueLabel
        }
    }

    private fun watchPause(page: SettingsFragment) {
        val owner = page.viewLifecycleOwner
        if (watched.put(owner, true) == true) return
        val watch = AvatarWatch(page.requireContext()) { pauseChanged(page) }
        owner.lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    watch.on(true)
                    pauseChanged(page)
                }
                Lifecycle.Event.ON_PAUSE -> watch.on(false)
                else -> Unit
            }
        })
    }

    private fun pauseChanged(page: SettingsFragment) {
        if (!page.isAdded || page.view == null) return
        val context = page.requireContext()
        val setting = T3SettingsLists.kept(context)?.get(MOVES) ?: return
        if (pause(context, setting) != pauses[page]) page.render()
    }

    private fun assistantRows(page: SettingsFragment): List<SettingItem?> {
        val context = page.requireContext()
        val lists = listOf<SettingItem?>(SettingLabel(context.getString(R.string.al_lists))) + page.grouped(AssistantList.entries.map { list ->
            page.rowText("t3.lists.${list.wire}", AssistantListPages.title(context, list), null, control = Control.Opens) {
                AssistantListPages.open(page, list.wire)
            }?.copy(icon = AssistantListPages.icon(list))
        })
        val style = T3AssistantStore.style(context) ?: return lists
        return lists + listOf(
            page.rowText("t3.assistant.look", context.getString(R.string.t3a_look), null, value = style.name, control = Control.Opens) {
                pick(page, context.getString(R.string.t3a_look), style.saved.map { T3SettingOption(it, it) }, style.name) { name, _ -> look(page, name) }
            },
        )
    }

    private fun look(page: SettingsFragment, name: String) {
        val app = page.requireContext().applicationContext
        thread(name = "t3-assistant-look") {
            val failure = try {
                T3Backup.call(app) { api, _ -> api.assistantStyle(name) }
                T3AssistantStore.refresh(app)
                null
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                e.message?.takeIf { e.status != 0 } ?: app.getString(R.string.t3_cant_reach)
            }
            page.activity?.runOnUiThread {
                if (failure != null) app.showToast(failure)
                if (page.isAdded && page.view != null) page.render()
            }
        }
    }

    private fun row(page: SettingsFragment, all: T3ServerSettings, s: T3ServerSetting): SettingItem? {
        if (Lists.on(page.requireContext()) && T3ServerSettingsRules.editable(s)) inRow(page, all, s)?.let { return it }
        val key = "t3.set.${s.id}"
        val label = T3ServerSettingsRules.rowLabel(s, all.machines)
        val shown = if (s.id == MOVES) movesValue(page, s) else s.valueLabel
        return when {
            s.type.kind == "switch" -> page.rowText(key, label, s.help, control = Control.Switch(s.value == true, inPlace = true) { on -> change(page, T3SettingEdit.Put(s.id, on), redraw = false) })
            !T3ServerSettingsRules.editable(s) -> page.rowText(key, label, s.help, value = shown)
            s.type.kind in OPENS -> page.rowText(key, label, s.help, value = shown, control = Control.Opens) {
                Nav.open(page, Routes.itemSettings(page, SettingsFragment.PROJECTS, T3SettingsLists.settingPath(s.group, s.id)))
            }
            else -> page.rowText(key, label, s.help, value = shown, control = Control.Opens) { edit(page, all, s) }.copy(valueLines = if (s.id == MOVES) 3 else 1)
        }
    }

    private fun inRow(page: SettingsFragment, all: T3ServerSettings, s: T3ServerSetting): SettingItem? {
        val key = "t3.set.${s.id}"
        val label = T3ServerSettingsRules.rowLabel(s, all.machines)
        return when (s.type.kind) {
            "choice", "machine" -> {
                val options = T3ServerSettingsRules.optionsOf(s, all.machines)
                val names = options.map { it.label.ifBlank { page.getString(R.string.t3_setting_automatic) } }
                val at = options.indexOfFirst { it.value == s.value }.let { if (it < 0 && s.type.kind == "machine") 0 else it }
                if (s.id == MOVES || at < 0) null
                else page.picked(page.rowText(key, label, s.help), names, at) { change(page, T3SettingEdit.Put(s.id, options[it].value, names[it])) }
            }
            "number" -> {
                val now = (s.value as? Number)?.takeIf { s.type.none == null || it.toInt() != 0 }
                val clear = if (s.type.none == null) null else ({ change(page, T3SettingEdit.Put(s.id, null)) })
                page.rowText(key, label, s.help, value = s.valueLabel).copy(control = Control.Number(now?.toDouble(), (s.type.min ?: 0).toDouble(),
                    (s.type.max ?: Int.MAX_VALUE).toDouble(), 0, clear) { change(page, T3SettingEdit.Put(s.id, it.toInt())) })
            }
            "text" -> {
                val most = s.type.max ?: 0
                page.textRow(TextRow(key, label, s.value as? String ?: "", s.help.orEmpty(), hint = s.type.none, maxLength = most.takeIf { it > 0 },
                    lines = if (most > LONG_TEXT) 8 else 1) { text ->
                    change(page, T3SettingEdit.Put(s.id, text.trim()), redraw = false) { if (page.isAdded) typed(page, label, s, text) }
                })
            }
            else -> null
        }
    }

    private val OPENS = setOf("list", "models", "machines", "levels")

    private fun subRows(page: SettingsFragment, all: T3ServerSettings, s: T3ServerSetting): SettingsBaseFragment.Rows {
        if (T3ServerSettingsRules.draggable(s)) return orderedRows(page, all, s)
        if (s.type.kind == "levels") return levelRows(page, s)
        val current = T3ServerSettingsRules.texts(s.value)
        return SettingsBaseFragment.Rows(s.type.options.map { o ->
            page.rowText("t3.set.${s.id}.${o.value}", o.label, null, control = Control.Switch(o.value in current, inPlace = true) { on ->
                change(page, T3SettingEdit.Toggle(s.id, o.value, on), redraw = false)
            })
        })
    }

    private fun levelRows(page: SettingsFragment, s: T3ServerSetting): SettingsBaseFragment.Rows {
        val levels = T3ServerSettingsRules.levelsOf(s).toMutableMap()
        val shown = LinkedHashMap<String, TextView>()
        val words = { kind: String -> T3ServerSettingsRules.levelWords(s.type, levels, kind) }
        fun all(key: String, label: Int, level: String) = page.rowText("t3.set.${s.id}.$key", page.getString(label), null) {
            change(page, T3SettingEdit.Level(s.id, null, level))
        }
        val top = listOf(all("equal", R.string.t3_setting_all_equal, s.type.usual.orEmpty()), all("off", R.string.t3_setting_all_off, T3ServerSettingsRules.LEVEL_OFF))
        return SettingsBaseFragment.Rows(top + s.type.options.map { o ->
            val at = s.type.levels.indexOfFirst { it.value == levels[o.value] }.coerceAtLeast(0)
            SettingView(page.levelRow(o.label, at, s.type.levels.lastIndex, { s.type.levels[it].label }, { shown[o.value] = it }, onMove = { i ->
                levels[o.value] = s.type.levels[i].value
                shown.forEach { (kind, view) -> view.text = words(kind) }
            }) { i -> change(page, T3SettingEdit.Level(s.id, o.value, s.type.levels[i].value), redraw = false) }.also { shown[o.value]?.text = words(o.value) }, "t3.set.${s.id}.${o.value}")
        })
    }

    private fun orderedRows(page: SettingsFragment, all: T3ServerSettings, s: T3ServerSetting): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        val models = s.type.kind == "models"
        val entries = T3ServerSettingsRules.entryLabels(s, all.machines)
        val current = entries.map { it.first }
        val removable = s.type.kind != "list"
        fun key(value: String) = "t3.set.${s.id}.$value"
        val items = ArrayList<SettingItem?>(entries.map { (value, label) -> page.rowText(key(value), label, null) })
        val left = if (models) emptyList() else T3ServerSettingsRules.optionsOf(s, all.machines).filter { it.value !in current }
        val full = s.type.max?.let { current.size >= it } == true
        if (!full && (models || left.isNotEmpty())) items.add(if (Lists.on(context)) 0 else items.size, page.rowText("t3.set.${s.id}.add", context.getString(R.string.add), null, control = Control.Opens) {
            val chosen = { value: String, _: String -> change(page, T3SettingEdit.Add(s.id, value)) }
            if (models) pickModel(page, context.getString(R.string.add), s.id, null, chosen)
            else pick(page, context.getString(R.string.add), left, null, chosen)
        })
        val hold = HoldList<String>(onReorder = { values -> if (values != current) change(page, T3SettingEdit.Order(s.id, values)) })
        return SettingsBaseFragment.Rows(items) { views ->
            val first = entries.firstOrNull() ?: return@Rows
            page.run { views.listHolding(key(first.first)) }?.let { hold.attach(it, page.scrollView()) }
            entries.forEach { (value, label) ->
                val view = views[key(value)] ?: return@forEach
                hold.item(view, value, label, selectable = false, actions = if (!removable) emptyList() else listOf(
                    HoldList.Action(context.getString(R.string.remove)) { change(page, T3SettingEdit.Remove(s.id, value)) },
                ))
            }
        }
    }

    private fun change(page: SettingsFragment, edit: T3SettingEdit, redraw: Boolean = true, refused: () -> Unit = {}) {
        val context = page.requireContext().applicationContext
        T3Settings.edit(context, edit) { failure ->
            if (failure != null) context.showToast(failure.message?.takeIf { failure.status != 0 && it.isNotBlank() } ?: context.getString(R.string.t3_cant_reach))
            if (page.isAdded && page.view != null) {
                renderChanged(page)
                pauseChanged(page)
                if (failure != null) refused()
            }
        }
        if (redraw) page.view?.post { if (page.isAdded) page.render() }
        else {
            T3Settings.shown(context)?.let { drawn[page] = it }
            page.view?.post { pauseChanged(page) }
        }
    }

    private fun edit(page: SettingsFragment, all: T3ServerSettings, s: T3ServerSetting) {
        val context = page.requireContext()
        val label = T3ServerSettingsRules.rowLabel(s, all.machines)
        when (s.type.kind) {
            "model" -> pickModel(page, label, s.id, s.value as? String) { value, name -> change(page, T3SettingEdit.Put(s.id, value, name)) }
            "choice", "machine", "project" -> pick(page, label, T3ServerSettingsRules.optionsOf(s, all.machines, projects(context)), s.value as? String) { value, name -> change(page, T3SettingEdit.Put(s.id, value, name)) }
            "time" -> {
                val now = (s.value as? String).orEmpty().split(":")
                Sheet.pickTime(context, label, (now.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (now.getOrNull(1)?.toIntOrNull() ?: 0)) { m ->
                    change(page, T3SettingEdit.Put(s.id, "%02d:%02d".format(m / 60, m % 60)))
                }
            }
            "number", "numbers", "text", "texts" -> typed(page, label, s, typedNow(s))
        }
    }

    private fun typedNow(s: T3ServerSetting): String = when (s.type.kind) {
        "number" -> if (s.type.none != null && (s.value == null || s.value == 0)) "" else s.value?.toString().orEmpty()
        "numbers" -> T3ServerSettingsRules.numbers(s.value).joinToString(", ") { it.toString() }
        "texts" -> T3ServerSettingsRules.texts(s.value).joinToString("\n")
        else -> s.value as? String ?: ""
    }

    private fun save(page: SettingsFragment, label: String, s: T3ServerSetting, text: String) {
        val context = page.requireContext()
        val again = { if (page.isAdded) typed(page, label, s, text) }
        fun put(value: Any?) = change(page, T3SettingEdit.Put(s.id, value), refused = again)
        fun refuse(words: Int) {
            context.showToast(context.getString(words))
            page.view?.post(again)
        }
        when (s.type.kind) {
            "number" -> {
                val n = text.trim().toIntOrNull()
                if (text.isBlank() && s.type.none != null) put(null) else if (n != null) put(n) else refuse(R.string.t3_setting_number_only)
            }
            "numbers" -> T3ServerSettingsRules.parseNumbers(text, s.type.min)?.let { put(it) } ?: refuse(R.string.t3_setting_numbers_only)
            "text" -> put(text.trim())
            else -> put(text.split('\n').map { it.trim() }.filter { it.isNotEmpty() })
        }
    }

    private fun entryOf(s: T3ServerSetting) = when (s.type.kind) {
        "number" -> Entry.NUMBER
        "numbers" -> Entry.NUMBERS
        "texts" -> Entry.LINES
        else -> if ((s.type.max ?: 0) > LONG_TEXT) Entry.LONG else Entry.TEXT
    }

    private const val LONG_TEXT = 120

    private enum class Entry { NUMBER, NUMBERS, TEXT, LONG, LINES }

    private fun projects(context: Context): List<T3SettingOption> =
        runCatching { T3OrderList.kept(context).map { T3SettingOption(app.olauncher.t3.T3ProjectOrder.key(it), it.title) } }.getOrDefault(emptyList())

    private fun pick(page: SettingsFragment, label: String, options: List<T3SettingOption>, current: String?, onPick: (String, String) -> Unit) {
        val context = page.requireContext()
        if (options.isEmpty()) return
        val names = options.map { it.label.ifBlank { context.getString(R.string.t3_setting_automatic) } }.toTypedArray()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label)
            .setSingleChoiceItems(names, options.indexOfFirst { it.value == current }) { d, i ->
                onPick(options[i].value, names[i])
                d.dismiss()
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun pickModel(page: SettingsFragment, label: String, id: String, current: String?, onPick: (String, String) -> Unit) {
        val context = page.requireContext()
        val newest = T3ServerSettingsRules.newestFor(id).map { T3SettingOption("newest:$it", T3ServerSettingsRules.newestLabel(it)) }
        val exact = T3SettingOption("exact", context.getString(R.string.t3_setting_exact_model))
        val options = newest + exact
        val names = options.map { it.label }.toTypedArray()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label)
            .setSingleChoiceItems(names, if (current == null || current.startsWith("newest:")) options.indexOfFirst { it.value == current } else options.indexOfFirst { it.value == current }.let { if (it < 0) options.lastIndex else it }) { d, i ->
                d.dismiss()
                if (options[i].value != "exact") onPick(options[i].value, names[i]) else exactModels(page, label, id, current, onPick)
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun exactModels(page: SettingsFragment, label: String, id: String, current: String?, onPick: (String, String) -> Unit) {
        val context = page.requireContext()
        val app = context.applicationContext
        thread(name = "t3-models") {
            val models = runCatching { T3Api.from(app)?.models(null, "")?.models.orEmpty() }.getOrDefault(emptyList())
                .filter { T3ServerSettingsRules.offersModel(id, it) }
            page.view?.post {
                if (!page.isAdded) return@post
                if (models.isEmpty()) return@post app.showToast(app.getString(R.string.t3_cant_reach))
                val values = models.map { "${it.instanceId}/${it.model}" }
                Sheet(page.requireContext()).setMascot(Mascot.SETTINGS).setTitle(label)
                    .setSingleChoiceItems(models.map { it.name }.toTypedArray(), values.indexOf(current)) { d, i ->
                        onPick(values[i], models[i].name)
                        d.dismiss()
                    }
                    .setNegativeButton(R.string.cancel, null).show()
            }
        }
    }

    private fun typed(page: SettingsFragment, label: String, s: T3ServerSetting, now: String) {
        val context = page.requireContext()
        val entry = entryOf(s)
        val box = EditText(context).apply {
            setText(now)
            s.type.none?.let { hint = it }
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
            .setPositiveButton(R.string.save) { _, _ -> save(page, label, s, box.text.toString()) }
            .show()
    }
}
