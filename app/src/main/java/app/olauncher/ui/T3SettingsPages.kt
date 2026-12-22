package app.olauncher.ui

import android.content.Context
import android.text.InputType
import android.widget.EditText
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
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

    fun groupOf(path: String) = path.removePrefix(PATH).removePrefix("/")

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
                    DataRow(g.id, g.label, icon(g.id), ProjectRegistry.T3_AMBER, g.value,
                        onTap = { f -> Nav.open(f, Routes.itemSettings(f, SettingsFragment.PROJECTS, groupPath(g.id))) })
                }
            }
        },
    )
}

internal object T3SettingsPage {

    fun title(context: Context, path: String): String {
        val id = T3SettingsLists.groupOf(path)
        return T3SettingsLists.kept(context)?.groups?.firstOrNull { it.id == id }?.label ?: context.getString(R.string.t3_settings_title)
    }

    fun siblings(context: Context): List<String> =
        T3SettingsLists.kept(context)?.groups?.map { T3SettingsLists.groupPath(it.id) }.orEmpty()

    fun rows(page: SettingsFragment, path: String): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        val settings = T3SettingsLists.kept(context) ?: return SettingsBaseFragment.Rows()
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
        val context = page.requireContext()
        val key = "t3.set.${s.id}"
        val label = T3ServerSettingsRules.rowLabel(s, all.machines)
        val about = R.string.info_t3_server_setting
        return when {
            s.type.kind == "switch" -> page.switch(key, label, about, s.value == true) { on -> change(page, s, on) }
            !T3ServerSettingsRules.editable(s) -> page.row(key, label, about, value = s.valueLabel)
            else -> page.row(key, label, about, value = s.valueLabel, control = Control.Opens) { edit(page, all, s) }
        }
    }

    private fun change(page: SettingsFragment, s: T3ServerSetting, value: Any?) {
        val context = page.requireContext().applicationContext
        val api = T3Api.from(context) ?: return
        thread(name = "t3-settings") {
            val failure = try {
                T3Store(context).serverSettingsJson = api.patchSettings(mapOf(s.id to value))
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
            "choice", "machine", "model", "project" -> pick(page, label, T3ServerSettingsRules.optionsOf(s, all.machines, projects(context)), s.value as? String) { change(page, s, it) }
            "list" -> multi(page, label, s.type.options, (s.value as? List<*>).orEmpty().map { it.toString() }.toSet()) { change(page, s, it) }
            "time" -> {
                val now = (s.value as? String).orEmpty().split(":")
                Sheet.pickTime(context, label, (now.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (now.getOrNull(1)?.toIntOrNull() ?: 0)) { m ->
                    change(page, s, "%02d:%02d".format(m / 60, m % 60))
                }
            }
            "number" -> typed(page, label, s.value?.toString().orEmpty(), true, s.type.none) { text ->
                val n = text.trim().toIntOrNull()
                if (text.isBlank() && s.type.none != null) change(page, s, null) else if (n != null) change(page, s, n)
            }
            "text" -> typed(page, label, s.value as? String ?: "", false, null) { change(page, s, it) }
        }
    }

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

    private fun multi(page: SettingsFragment, label: String, options: List<T3SettingOption>, chosen: Set<String>, onDone: (List<String>) -> Unit) {
        val context = page.requireContext()
        val checked = BooleanArray(options.size) { options[it].value in chosen }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label)
            .setMultiChoiceItems(options.map { it.label }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ -> onDone(options.filterIndexed { i, _ -> checked[i] }.map { it.value }) }
            .show()
    }

    private fun typed(page: SettingsFragment, label: String, now: String, numeric: Boolean, none: String?, onDone: (String) -> Unit) {
        val context = page.requireContext()
        val box = EditText(context).apply {
            setText(now)
            setSingleLine()
            inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
            setSelection(text.length)
        }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label).setView(box).showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ -> onDone(box.text.toString()) }
            .show()
    }
}
