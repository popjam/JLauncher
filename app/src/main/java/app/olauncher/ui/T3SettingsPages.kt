package app.olauncher.ui

import android.content.Context
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.assistant.AssistantSettings
import app.olauncher.assistant.SettingDef
import app.olauncher.assistant.SettingType
import app.olauncher.assistant.SettingValues
import app.olauncher.data.Prefs
import app.olauncher.helper.HomeColors
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.AssistantList
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Backup
import app.olauncher.t3.T3Block
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Icon
import app.olauncher.t3.T3InboxPatch
import app.olauncher.t3.T3InboxSettings
import app.olauncher.t3.T3LineControl
import app.olauncher.t3.T3LineOption
import app.olauncher.t3.T3LineShow
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3LockSync
import app.olauncher.t3.T3LockLines
import app.olauncher.t3.T3OptionStyleMigration
import app.olauncher.t3.T3OrderSync
import app.olauncher.t3.T3Page
import app.olauncher.t3.T3PageHeading
import app.olauncher.t3.T3PageLine
import app.olauncher.t3.T3PageRow
import app.olauncher.t3.T3PageRules
import app.olauncher.t3.T3PageValues
import app.olauncher.t3.T3Pages
import app.olauncher.t3.T3PhoneValue
import app.olauncher.t3.T3ProjectOrder
import app.olauncher.t3.T3ProjectRule
import app.olauncher.t3.T3ServerSetting
import app.olauncher.t3.T3ServerSettings
import app.olauncher.t3.T3ServerSettingsRules
import app.olauncher.t3.T3SettingEdit
import app.olauncher.t3.T3SettingOption
import app.olauncher.t3.T3Settings
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal object T3SettingsLists {

    const val PATH = "t3/set"
    const val AVATAR = "avatar"

    private val MOVED = mapOf("inbox" to "notif", "quizzes" to "quiz", "machines" to "comp", "assistant" to "assist", "watchdog" to "health")

    fun groupPath(id: String) = if (id == T3PageRules.MAIN) PATH else "$PATH/$id"

    fun isGroupPath(path: String) = path == PATH || path.startsWith("$PATH/")

    fun groupOf(path: String): String {
        val id = path.removePrefix(PATH).removePrefix("/").substringBefore('/').ifEmpty { T3PageRules.MAIN }
        return MOVED[id] ?: id
    }

    fun settingOf(path: String) = path.removePrefix(PATH).removePrefix("/").substringAfter('/', "").takeIf { it.isNotEmpty() }

    fun isAvatar(path: String) = isGroupPath(path) && groupOf(path) == AVATAR && settingOf(path) == null

    fun route(from: Fragment, id: String): NavRoute = when (id) {
        AVATAR -> AvatarSettings.route(from)
        AssistantList.CHANGES.wire -> AssistantListPages.route(AssistantList.CHANGES)
        else -> Routes.itemSettings(from, SettingsFragment.PROJECTS, groupPath(id))
    }

    fun kept(context: Context): T3ServerSettings? = T3Settings.shown(context)

    fun icon(name: String): String = when (name) {
        "bell" -> T3Icons.BELL
        "q" -> T3Icons.QUESTION
        "mic" -> StatIcons.MIC
        "side" -> T3Icons.SIDE
        "smile" -> StatIcons.MOOD
        "chip" -> T3Icons.PINNED_CHIP
        "brain" -> T3Icons.STAR
        "slid" -> FolderIcons.SLIDERS
        else -> StatIcons.GEAR
    }
}

internal object T3SettingsPage {

    fun page(context: Context, id: String): T3Page? = if (T3Settings.ready(context)) T3SettingsLists.kept(context)?.pages?.page(id) else null

    fun title(context: Context, path: String): String {
        val setting = T3SettingsLists.settingOf(path)?.let { id ->
            page(context, T3SettingsLists.groupOf(path))?.lines?.firstOrNull { (it.control as? T3LineControl.Setting)?.id == id }?.name
                ?: T3SettingsLists.kept(context)?.let { all -> all.get(id)?.let { T3ServerSettingsRules.rowLabel(it, all.machines) } }
        }
        return setting ?: page(context, T3SettingsLists.groupOf(path))?.title ?: context.getString(R.string.t3_settings_title)
    }

    fun icon(context: Context, path: String): String = T3SettingsLists.icon(page(context, T3SettingsLists.groupOf(path))?.icon.orEmpty())

    fun siblings(context: Context, path: String): List<String> {
        if (T3SettingsLists.settingOf(path) != null || !T3Settings.ready(context)) return listOf(path)
        val pages = T3SettingsLists.kept(context)?.pages ?: return listOf(path)
        val parent = pages.page(T3SettingsLists.groupOf(path))?.parent ?: return listOf(path)
        val inside = pages.children(parent).filter { it != T3SettingsLists.AVATAR }.map { T3SettingsLists.groupPath(it) }
        return inside.takeIf { T3SettingsLists.groupPath(T3SettingsLists.groupOf(path)) in it } ?: listOf(path)
    }

    fun parentRoute(from: Fragment, path: String): NavRoute? {
        val context = from.context ?: return null
        val id = T3SettingsLists.groupOf(path)
        if (T3SettingsLists.settingOf(path) != null) return T3SettingsLists.route(from, id)
        val parent = page(context, id)?.parent
        return when {
            parent != null -> T3SettingsLists.route(from, parent)
            id == T3PageRules.MAIN -> ProjectFolders.route(context, ProjectRegistry.T3)
            else -> T3SettingsLists.route(from, T3PageRules.MAIN)
        }
    }

    private val pulling = AtomicBoolean(false)
    private val pulledAt = HashMap<String, Long>()
    private val CHATTY = setOf("assist", T3SettingsLists.AVATAR)

    private fun usesInbox(context: Context, id: String) = page(context, id)?.lines?.any { line ->
        when (val c = line.control) {
            is T3LineControl.Project -> true
            is T3LineControl.Action -> c.action == "projectIcons"
            else -> T3PageRules.mainId(c)?.let { T3LockLines.handles(it) } == true
        }
    } != false

    private fun pull(page: SettingsFragment, id: String) {
        val app = page.requireContext().applicationContext
        if (System.currentTimeMillis() - (pulledAt[id] ?: 0L) < 10_000 || !pulling.compareAndSet(false, true)) return
        val inbox = usesInbox(app, id)
        thread(name = "t3-settings-pull") {
            var restyled = false
            try {
                if (id in CHATTY) {
                    val style = T3AssistantStore.style(app)
                    T3AssistantStore.refresh(app)
                    restyled = T3AssistantStore.style(app) != style
                }
                if (inbox) {
                    runCatching { T3LockSync.pull(app) }
                    T3OptionStyleMigration.run(app)
                }
                T3Settings.refresh(app)
            } finally {
                pulling.set(false)
            }
            page.view?.post {
                pulledAt[id] = System.currentTimeMillis()
                if (page.isAdded) { if (restyled && id == T3SettingsLists.AVATAR) page.render() else renderChanged(page) }
            }
        }
    }

    private class Drawn(val print: () -> Map<String, Any?>, var last: Map<String, Any?>)

    private val drawn = WeakHashMap<SettingsFragment, Drawn>()

    private fun remember(page: SettingsFragment, print: () -> Map<String, Any?>) {
        drawn[page] = Drawn(print, print())
    }

    private fun renderChanged(page: SettingsFragment) {
        val d = drawn[page]
        if (d == null || d.print() != d.last) page.render()
    }

    private fun settle(page: SettingsFragment, key: String?) {
        val d = drawn[page] ?: return page.render()
        val now = d.print()
        if (key == null || now - key == d.last - key) d.last = now else page.render()
    }

    private fun shownRows(context: Context, id: String): Map<String, Any?> {
        val settings = T3SettingsLists.kept(context) ?: return emptyMap()
        val pages = settings.pages ?: return emptyMap()
        val tpage = pages.page(id) ?: return emptyMap()
        val values = values(context, settings, pages)
        return T3PageRules.rows(tpage, values).withIndex().associate { (i, row) ->
            if (row !is T3PageLine) "#$i" to row
            else row.key to listOf(i, row, actionValue(context, row), projectIcon(context, row.control))
        }
    }

    fun rows(page: SettingsFragment, id: String): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        if (!T3Store(context).signedIn) return single(page, "t3.pages.signIn", context.getString(R.string.t3_sign_in), Control.Opens) { page.t3SignIn { page.render() } }
        if (!indexingSettings) {
            if (!T3Settings.ready(context) && !page.restoringScroll) {
                T3Settings.warm(context) { if (page.isAdded) page.render() }
                return SettingsBaseFragment.Rows()
            }
            pull(page, id)
            remember(page) { shownRows(context.applicationContext, id) }
        }
        val settings = T3SettingsLists.kept(context)
            ?: return single(page, "t3.pages.offline", context.getString(R.string.t3_offline)) + account(page, id)
        val pages = settings.pages ?: return single(page, "t3.pages.update", context.getString(R.string.t3_update_mod)) + account(page, id)
        val tpage = pages.page(id)?.let { QuickSheetSettings.withOverlay(context, it) } ?: return SettingsBaseFragment.Rows()
        val own = if (indexingSettings) draw(page, settings, pages, tpage, tpage.rows)
            else draw(page, settings, pages, tpage, T3PageRules.rows(tpage, values(context, settings, pages)))
        return if (id == T3SettingsLists.AVATAR) AvatarSettings.top(page) + own + AvatarSettings.classic(page) else own
    }

    private fun account(page: SettingsFragment, id: String): SettingsBaseFragment.Rows {
        if (id != T3PageRules.MAIN) return SettingsBaseFragment.Rows()
        val context = page.requireContext()
        val host = T3Store(context).server?.substringAfter("://")?.substringBefore('/')
        return SettingsBaseFragment.Rows(page.rowText("t3.pages.signOut", context.getString(R.string.t3_sign_out), host, control = Control.Opens) { signOut(page) })
    }

    private fun single(page: SettingsFragment, key: String, title: String, control: Control = Control.Value, onTap: (() -> Unit)? = null) =
        SettingsBaseFragment.Rows(page.rowText(key, title, null, control = control, onTap = onTap))

    private var inboxParsed: Pair<String?, T3InboxSettings?>? = null

    private fun inboxKept(context: Context): T3InboxSettings? {
        val json = T3Store(context).inboxSettingsJson
        inboxParsed?.let { (j, s) -> if (j == json) return s }
        return T3InboxSettings.parse(json).also { inboxParsed = json to it }
    }

    private fun values(context: Context, settings: T3ServerSettings, pages: T3Pages) = T3PageValues(
        T3LockLines.over(settings, T3Lock.settings(context)), T3Settings.own(pages.own),
        phone = { id -> phoneValue(context, if (id == "home.part.face.size" && HomeLooks.classic(context)) "home.drawingSize" else id) },
        rules = { key -> inboxKept(context)?.projectRule(key)?.wire },
        projectOrder = { T3ProjectOrder.apply(T3OrderList.kept(context), T3Drafts.projectOrder(context)).map { T3ProjectOrder.key(it) } },
    )

    private fun projectIcon(context: Context, control: T3LineControl): T3Icon? {
        val line = control as? T3LineControl.Project ?: return null
        val inbox = inboxKept(context) ?: return null
        return inbox.projects.firstOrNull { it.key == line.project }?.let { inbox.iconOf(it) }
            ?: inbox.icons.firstOrNull { it.id == line.icon }
    }

    fun phoneValue(context: Context, id: String): T3PhoneValue? {
        val def = AssistantSettings.def(id) ?: return null
        val value = runCatching { def.get(context) }.getOrNull()
        val choices = runCatching { def.choices(context) }.getOrDefault(emptyList()).map { c -> (c.value as Any?) to (c.text ?: AssistantSettings.label(context, c.label)) }
        val zero = app.olauncher.t3.T3PhoneKey.entries.firstOrNull { "t3p.${it.id}" == id }
            ?.takeIf { (value as? Number)?.toInt() == 0 }?.let { T3PhoneSettingRows.text(context, it, 0) }
        return T3PhoneValue(value, choices, zero)
    }

    private fun draw(page: SettingsFragment, settings: T3ServerSettings, pages: T3Pages, tpage: T3Page, rows: List<T3PageRow>): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        val ordered = tpage.ordered
        val items = ArrayList<SettingItem?>()
        val made = ArrayList<Pair<T3PageLine, LineView>>()
        rows.forEach { row ->
            when (row) {
                is T3PageHeading -> items += T3PageRows.heading(page, row.heading)
                is T3PageLine -> {
                    if (indexingSettings) {
                        val words = T3PageRules.words(pages, row) { AssistantSettings.def(it)?.let { d -> AssistantSettings.label(context, d.label) } ?: settings.get(it)?.label }
                        items += SettingRow(row.key, row.name, (listOf(row.desc) + words).joinToString(" "), row.value)
                        return@forEach
                    }
                    val control = local(context, row.control)
                    val off = (control as? T3LineControl.Phone)?.let { AssistantSettings.def(it.id)?.unavailable?.invoke(context) } != null
                    val icon = projectIcon(context, control)
                    val menu = (control as? T3LineControl.Page)?.takeIf { tpage.id == T3PageRules.MAIN }?.let { pages.page(it.page) }
                    val value = missingAccess(context, control) ?: row.value ?: actionValue(context, row)
                    val opens = (control is T3LineControl.Page || control is T3LineControl.Action) && value == null && row.on == null
                    var line: LineView? = null
                    val look = LineLook(
                        row.name, row.desc, value, row.on, opens, row.dim || off,
                        ordered != null && T3PageRules.itemOf(row.control) != null,
                        icon?.grid ?: menu?.let { T3SettingsLists.icon(it.icon) }, icon?.color,
                    )
                    val view = T3PageRows.line(page, look) { tap(page, tpage.id, row.key) { line?.toggle() } }
                    line = view
                    made += row to view
                    items += SettingView(view.view, row.key)
                }
            }
        }
        return SettingsBaseFragment.Rows(items) { views ->
            if (ordered == null || indexingSettings) return@Rows
            val movable = made.filter { T3PageRules.itemOf(it.first.control) != null }
            val first = movable.firstOrNull() ?: return@Rows
            val list = page.run { views.listHolding(first.first.key) } ?: return@Rows
            val now = movable.map { T3PageRules.itemOf(it.first.control)!! }
            val hold = HoldList<String>(onReorder = { keys -> if (keys != now) reorder(page, ordered, keys) })
            hold.attach(list, page.scrollView())
            movable.forEach { (line, view) ->
                hold.item(view.view, T3PageRules.itemOf(line.control)!!, line.name, selectable = false, onTap = { tap(page, tpage.id, line.key, view.toggle) })
            }
        }
    }

    private fun local(context: Context, control: T3LineControl): T3LineControl =
        if (control is T3LineControl.Phone && control.id == "home.part.face.size" && HomeLooks.classic(context)) control.copy(id = "home.drawingSize")
        else control

    private fun missingAccess(context: Context, control: T3LineControl): String? = context.getString(R.string.scene_needs_calendar).takeIf {
        control is T3LineControl.Phone && control.id == "home.sceneAppointment" && Prefs(context).sceneAppointment && !AssistantSettings.hasCalendarPermission(context)
    }

    private fun actionValue(context: Context, line: T3PageLine): String? {
        val action = (line.control as? T3LineControl.Action)?.action ?: return null
        return when (action) {
            "connectPhone", "phoneAlertKey", "connectRaycast" -> context.getString(R.string.t3_on_computer)
            "phoneStatus" -> T3FolderHints.offline(context) ?: context.getString(if (app.olauncher.t3.T3Fcm.available(context)) R.string.t3_online else R.string.t3_push_is_off)
            "signOut" -> T3Store(context).server?.substringAfter("://")?.substringBefore('/')
            "learnButton" -> app.olauncher.t3.T3QuickStore.keyCode(context).takeIf { it != 0 }?.let { context.getString(R.string.t3s_key_code, it) }
                ?: context.getString(R.string.t3s_key_off)
            "chatLook" -> T3AssistantStore.style(context)?.name
            QuickSheetSettings.HOLD_HOME -> context.getString(if (QuickSheetSettings.holdsHome(context)) R.string.t3s_on else R.string.t3s_off)
            else -> null
        }
    }

    private fun reorder(page: SettingsFragment, id: String, keys: List<String>) {
        val context = page.requireContext()
        if (id == "projectOrder") {
            T3OrderSync.dragged(context, T3OrderList.kept(context), keys)
            page.view?.post { if (page.isAdded) page.render() }
        } else change(page, T3SettingEdit.Order(id, keys, addMissing = true))
    }

    private fun tap(page: SettingsFragment, id: String, key: String, flip: () -> Boolean?) {
        val context = page.requireContext()
        val all = T3SettingsLists.kept(context) ?: return
        val pages = all.pages ?: return
        val tpage = pages.page(id)?.let { QuickSheetSettings.withOverlay(context, it) } ?: return
        val values = values(context, all, pages)
        val settings = values.settings
        val line = T3PageRules.rows(tpage, values).filterIsInstance<T3PageLine>().firstOrNull { it.key == key } ?: return
        when (val c = local(context, line.control)) {
            is T3LineControl.Page -> Nav.open(page, T3SettingsLists.route(page, c.page))
            is T3LineControl.Setting -> settings.get(c.id)?.let { s -> tapSetting(page, line, s, c.show, flip) }
            is T3LineControl.Member -> if (settings.get(c.id) != null) {
                val on = flip() ?: (line.on != true)
                change(page, T3SettingEdit.Toggle(c.id, c.item, on), redraw = false, key = line.key)
            }
            is T3LineControl.Choice -> {
                val now = T3PageRules.choiceOf(c, settings)
                choices(page, line.name, line.desc, c.options.map { it.value }, c.options, now) { value ->
                    changeAll(page, T3PageRules.itemEdits(c, value))
                }
            }
            is T3LineControl.Joined -> fields(page, line, joinedFields(settings, c))
            is T3LineControl.Ticks -> fields(page, line, c.parts.mapNotNull { p -> settings.get(p.id)?.let { Field(p.id, p.name, p.desc, it, p.show, it.value) } })
            is T3LineControl.Own -> own(page, line, c, values, flip)
            is T3LineControl.Phone -> phone(page, line, c, flip)
            is T3LineControl.Project -> if (c.what == "alerts") alerts(page, line, c)
            is T3LineControl.Action -> action(page, line, c.action)
        }
    }

    private fun tapSetting(page: SettingsFragment, line: T3PageLine, s: T3ServerSetting, show: T3LineShow, flip: () -> Boolean?) {
        when {
            !T3ServerSettingsRules.editable(s) -> Unit
            s.type.kind == "switch" -> {
                val on = flip() ?: (s.value != true)
                change(page, T3SettingEdit.Put(s.id, on), redraw = false, key = line.key)
            }
            T3ServerSettingsRules.draggable(s) || s.type.kind == "levels" ->
                Nav.open(page, Routes.itemSettings(page, SettingsFragment.PROJECTS, "${T3SettingsLists.PATH}/${line.key.substringBefore('/')}/${s.id}"))
            else -> editValue(page, line.name, line.desc, s, show, s.value) { value, label -> change(page, T3SettingEdit.Put(s.id, value, label)) }
        }
    }

    private class Field(val id: String, val name: String, val desc: String?, val setting: T3ServerSetting, val show: T3LineShow, val value: Any?,
                        val enabledBy: String? = null, val enabled: Boolean = true)

    private fun joinedFields(settings: T3ServerSettings, c: T3LineControl.Joined): List<Field> {
        val on = c.on?.let { settings.get(it) }?.let { Field(it.id, it.label, null, it, T3LineShow(), it.value) }
        return listOfNotNull(on) + c.parts.mapNotNull { p -> settings.get(p.id)?.let { Field(p.id, p.name, p.desc, it, p.show, it.value, c.on) } }
    }

    private fun fields(page: SettingsFragment, line: T3PageLine, fields: List<Field>) {
        if (fields.isEmpty()) return
        val context = page.requireContext()
        val draft = fields.associate { it.id to it.value }.toMutableMap()
        val labels = HashMap<String, String>()
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun fill() {
            box.removeAllViews()
            fields.forEach { f ->
                val value = draft[f.id]
                val dim = !f.enabled || (f.enabledBy != null && draft[f.enabledBy] != true)
                val words = when {
                    !f.enabled -> context.getString(R.string.t3_offline)
                    value is Boolean -> null
                    else -> T3PageRules.short(f.setting, f.show, value, labels[f.id] ?: f.setting.valueLabel)
                }
                val row = T3PageRows.line(page, LineLook(f.name, f.desc.orEmpty(), words, if (f.enabled) value as? Boolean else null, dim = dim)) {
                    if (!dim) {
                        if (value is Boolean) {
                            draft[f.id] = !value
                            fill()
                        } else editValue(page, f.name, f.desc.orEmpty(), f.setting, f.show, value) { picked, label ->
                            draft[f.id] = picked
                            if (label != null) labels[f.id] = label
                            fill()
                        }
                    }
                }
                box.addView(row.view)
            }
        }
        fill()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(line.name).setMessage(line.desc).setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.okay) { _, _ ->
                changeAll(page, fields.filter { it.enabled && draft[it.id] != it.value }.map { T3SettingEdit.Put(it.id, draft[it.id], labels[it.id]) })
            }.show()
    }

    private fun own(page: SettingsFragment, line: T3PageLine, c: T3LineControl.Own, values: T3PageValues, flip: () -> Boolean?) {
        val computers = T3PageRules.computers(c, values.own)
        val setting = values.settings.get(c.id) ?: return
        val context = page.requireContext()
        val only = computers.singleOrNull()
        if (only != null) {
            if (!only.online) return context.showToast(context.getString(R.string.t3_machine_offline, only.name))
            val now = only.values[c.id]
            val id = "${c.id}@${only.environmentId}"
            if (now is Boolean) {
                val on = flip() ?: !now
                change(page, T3SettingEdit.Put(id, on), redraw = false, key = line.key)
            } else editValue(page, line.name, line.desc, setting, c.show, now) { value, label -> change(page, T3SettingEdit.Put(id, value, label)) }
            return
        }
        fields(page, line, computers.map { m ->
            Field("${c.id}@${m.environmentId}", m.name, null, setting, c.show, m.values[c.id], enabled = m.online && m.values.containsKey(c.id))
        })
    }

    private fun words(context: Context, text: String, desc: String): CharSequence {
        if (desc.isEmpty()) return text
        val all = SpannableString("$text\n$desc")
        all.setSpan(RelativeSizeSpan(0.8f), text.length + 1, all.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        all.setSpan(ForegroundColorSpan(ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryColor), 150)), text.length + 1, all.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return all
    }

    private fun choices(page: SettingsFragment, title: String, about: String, values: List<String>, options: List<T3LineOption>, current: String?,
                        onPick: (String) -> Unit) {
        val context = page.requireContext()
        if (values.isEmpty()) return
        val names = values.map { v ->
            val o = options.firstOrNull { it.value == v }
            words(context, o?.label ?: v, o?.desc.orEmpty())
        }.toTypedArray()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title).setMessage(about.takeIf { it.isNotEmpty() })
            .setSingleChoiceItems(names, values.indexOf(current)) { d, i ->
                d.dismiss()
                if (values[i] != current) onPick(values[i])
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun editValue(page: SettingsFragment, title: String, about: String, s: T3ServerSetting, show: T3LineShow, value: Any?,
                          onPick: (Any?, String?) -> Unit) {
        val context = page.requireContext()
        when (s.type.kind) {
            "choice", "machine", "project" -> {
                val served = T3ServerSettingsRules.optionsOf(s, T3SettingsLists.kept(context)?.machines.orEmpty(), projects(context))
                    .map { T3LineOption(it.value, it.label.ifBlank { context.getString(R.string.t3_setting_automatic) }, "") }
                val options = show.options.ifEmpty { served }
                choices(page, title, about, options.map { it.value }, options, value?.toString()) { picked ->
                    onPick(picked, options.firstOrNull { it.value == picked }?.label)
                }
            }
            "model" -> pickModel(page, title, s.id, value as? String) { picked, name -> onPick(picked, name) }
            "time" -> {
                val now = value?.toString().orEmpty().split(":")
                Sheet.pickTime(context, title, (now.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (now.getOrNull(1)?.toIntOrNull() ?: 0)) { m ->
                    onPick("%02d:%02d".format(m / 60, m % 60), null)
                }
            }
            "list", "machines", "models" -> ticks(page, title, about, s, show, value) { onPick(it, null) }
            "texts" -> if (show.options.isNotEmpty() || s.type.options.isNotEmpty()) ticks(page, title, about, s, show, value) { onPick(it, null) }
                else typed(page, title, about, s, show, typedNow(s, value)) { text, again -> save(context, s, text, again, onPick) }
            else -> typed(page, title, about, s, show, typedNow(s, value)) { text, again -> save(context, s, text, again, onPick) }
        }
    }

    private fun ticks(page: SettingsFragment, title: String, about: String, s: T3ServerSetting, show: T3LineShow, value: Any?, onPick: (List<String>) -> Unit) {
        val context = page.requireContext()
        val options = show.options.ifEmpty { s.type.options.map { T3LineOption(it.value, it.label, "") } }
            .ifEmpty { T3ServerSettingsRules.optionsOf(s, T3SettingsLists.kept(context)?.machines.orEmpty()).map { T3LineOption(it.value, it.label, "") } }
        if (options.isEmpty()) return
        var now = T3ServerSettingsRules.texts(value)
        val checked = options.map { it.value in now }.toBooleanArray()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title).setMessage(about.takeIf { it.isNotEmpty() })
            .setMultiChoiceItems(options.map { words(context, it.label, it.desc) }.toTypedArray(), checked) { _, i, on ->
                now = T3ServerSettingsRules.toggled(options.map { T3SettingOption(it.value, it.label) }, now, options[i].value, on)
            }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.okay) { _, _ -> onPick(now) }
            .show()
    }

    private fun projects(context: Context): List<T3SettingOption> =
        runCatching { T3OrderList.kept(context).map { T3SettingOption(T3ProjectOrder.key(it), it.title) } }.getOrDefault(emptyList())

    private fun alerts(page: SettingsFragment, line: T3PageLine, c: T3LineControl.Project) {
        val context = page.requireContext()
        val settings = T3InboxSettings.parse(T3Store(context).inboxSettingsJson)
        val now = settings?.projectRule(c.project)?.wire
        val names = c.options.map { words(context, it.label, it.desc) }.toTypedArray()
        val sheet = Sheet(context).setMascot(Mascot.SETTINGS).setTitle(line.name).setMessage(line.desc)
            .setSingleChoiceItems(names, c.options.indexOfFirst { it.value == now }) { d, i ->
                d.dismiss()
                if (c.options[i].value != now) patch(page, T3InboxPatch.project(c.project, T3ProjectRule.of(c.options[i].value)))
            }
            .setNegativeButton(R.string.cancel, null)
        if (settings != null && settings.icons.isNotEmpty() && settings.projects.any { it.key == c.project })
            sheet.setNeutralButton(R.string.home_icon) { _, _ -> icon(page, settings, c.project, line.name) }
        sheet.show()
    }

    private fun icon(page: SettingsFragment, settings: T3InboxSettings, key: String, title: String) {
        val project = settings.projects.firstOrNull { it.key == key } ?: return
        pickIcon(page.requireContext(), title, settings.icons, settings.iconOf(project)?.id) { id -> patch(page, T3InboxPatch.projectIcon(key, id)) }
    }

    private fun patch(page: SettingsFragment, patch: JSONObject) {
        val app = page.requireContext().applicationContext
        val store = T3Store(app)
        val before = store.inboxSettingsJson
        val applied = before?.let { kept -> runCatching { T3InboxPatch.applied(JSONObject(kept), patch).toString() }.getOrNull() }
        applied?.let { store.inboxSettingsJson = it }
        page.render()
        thread(name = "t3-inbox-settings-patch") {
            val failure = try {
                val api = T3Api.from(app)
                if (api == null) app.getString(R.string.t3_cant_reach) else {
                    store.inboxSettingsJson = api.patchInboxSettings(patch)
                    null
                }
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                e.message?.takeIf { e.status != 0 } ?: app.getString(R.string.t3_cant_reach)
            }
            if (failure == null) runCatching { T3Sync.refresh(app, force = true) }
            else if (applied != null && store.inboxSettingsJson == applied) store.inboxSettingsJson = before
            page.activity?.runOnUiThread {
                if (failure != null) app.showToast(failure)
                if (page.isAdded && page.view != null) page.render()
            }
        }
    }

    private fun pickIcon(context: Context, title: String, set: List<T3Icon>, selected: String?, onPick: (String) -> Unit) {
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var sheet: Sheet? = null
        set.chunked(4).forEach { row ->
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { icon ->
                val cell = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(2.dpToPx(), 8.dpToPx(), 2.dpToPx(), 8.dpToPx())
                    if (icon.id == selected) background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = Style.radiusSmall
                        setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 120))
                    }
                    addView(ImageView(context).apply { setImageDrawable(StatIcons.drawable(icon.grid, icon.color, 30.dpToPx())) },
                        LinearLayout.LayoutParams(30.dpToPx(), 30.dpToPx()))
                    addView(TextView(context, null, 0, R.style.TextSmall).apply {
                        text = icon.name
                        textSize = Style.TEXT_SMALL
                        setTextColor(ink)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER
                        setPadding(0, 4.dpToPx(), 0, 0)
                    })
                    setOnClickListener {
                        sheet?.dismiss()
                        if (icon.id != selected) onPick(icon.id)
                    }
                }
                line.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            repeat(4 - row.size) { line.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
            grid.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        sheet = Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title).setView(grid).setNegativeButton(R.string.cancel, null).show()
    }

    private fun phone(page: SettingsFragment, line: T3PageLine, c: T3LineControl.Phone, flip: () -> Boolean?) {
        val context = page.requireContext()
        val def = AssistantSettings.def(c.id) ?: return
        if (T3PageRules.phoneDim(c.id) { phoneValue(context, it) }) return
        def.unavailable(context)?.let { return context.showToast(it) }
        val now = runCatching { def.get(context) }.getOrNull()
        if (def.id in app.olauncher.helper.AssistantLockdown.SETTINGS && now == true && app.olauncher.assistant.AssistantSync.held(context))
            return context.showToast(LockdownGate.heldMessage(context))
        when (def.type) {
            SettingType.BOOL -> if (now != null && def.guard(context, now, now != true) == app.olauncher.assistant.AssistantRules.Guard.LOOSENS) {
                LockdownGate(page) { page.render() }.loosen { if (apply(page, def, now != true)) page.render() }
            } else if (apply(page, def, now != true)) {
                flip()
                if (def.restyles || def.id.startsWith("pa.pill")) page.render()
            }
            SettingType.CHOICE, SettingType.TIME -> {
                val own = def.choices(context).map { T3LineOption(it.value, it.text ?: AssistantSettings.label(context, it.label), "") }
                val options = own.map { o -> c.show.options.firstOrNull { it.value == o.value } ?: o }
                choices(page, line.name, line.desc, options.map { it.value }, options, now?.toString()) { if (apply(page, def, it)) page.render() }
            }
            SettingType.INT -> number(page, line, def, c.show, (now as? Number)?.toInt() ?: 0)
            SettingType.COLOR -> colour(page, line, def, now as? String)
            SettingType.LIST -> if (def.id == QuickSheetSettings.PRIVATE_APPS) QuickSheetSettings.pickPrivateApps(page, line.name)
        }
    }

    private fun apply(page: SettingsFragment, def: SettingDef, raw: Any): Boolean {
        val context = page.requireContext()
        val value = runCatching { AssistantSettings.convert(context, def, raw) }.getOrElse { return false }
        def.refuses(context, value)?.let {
            context.showToast(it)
            return false
        }
        def.permission(context, value)?.let {
            when (it) {
                "location" -> page.requestSkyLocation()
                "calendar" -> page.requestSceneCalendar()
                else -> context.showToast(app.olauncher.assistant.AssistantRules.Messages.permission(it))
            }
            return false
        }
        def.set(context, value)
        if (def.restyles) app.olauncher.assistant.AssistantSync.restyle()
        return true
    }

    private fun number(page: SettingsFragment, line: T3PageLine, def: SettingDef, show: T3LineShow, now: Int) {
        val context = page.requireContext()
        val key = app.olauncher.t3.T3PhoneKey.entries.firstOrNull { "t3p.${it.id}" == def.id }
        if (key != null) {
            val values = (key.choices + now).distinct().sorted()
            choices(page, line.name, line.desc, values.map { it.toString() }, values.map { T3LineOption(it.toString(), T3PhoneSettingRows.text(context, key, it), "") },
                now.toString()) { if (apply(page, def, it.toInt())) page.render() }
            return
        }
        val box = EditText(context).apply {
            setText(now.toString())
            setSingleLine()
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            setSelection(text.length)
        }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(line.name).setMessage(line.desc).setView(withUnit(page, box, show.unit.orEmpty())).showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.okay) { _, _ ->
                val n = box.text.toString().trim().toIntOrNull()
                if (n == null) context.showToast(context.getString(R.string.t3_setting_number_only))
                else if (apply(page, def, n.coerceIn(def.min ?: n, def.max ?: n))) page.render()
            }.show()
    }

    private fun colour(page: SettingsFragment, line: T3PageLine, def: SettingDef, now: String?) {
        val context = page.requireContext()
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var sheet: Sheet? = null
        val current = HomeColors.value(now ?: HomeColors.AUTO)?.let { ColorUtils.setAlphaComponent(it, 255) }
        fun pick(hex: String) {
            sheet?.dismiss()
            if (hex != HomeColors.AUTO && !HomeColors.readable(hex, HomeLooks.page(context))) context.showToast(app.olauncher.assistant.HomeLookOps.faint(context))
            else if (apply(page, def, hex)) page.render()
        }
        app.olauncher.helper.SettingValues.COLOURS.chunked(4).forEach { row ->
            box.addView(LinearLayout(context).apply {
                row.forEach { c ->
                    addView(ColourDot(context, c, c == current, context.getColorFromAttr(R.attr.primaryColor)).apply {
                        contentDescription = context.getString(R.string.lists_colour_n, app.olauncher.helper.SettingValues.COLOURS.indexOf(c) + 1)
                        setOnClickListener { pick(AppLooks.hex(c)) }
                    }, LinearLayout.LayoutParams(0, 56.dpToPx(), 1f))
                }
            })
        }
        sheet = Sheet(context).setMascot(Mascot.SETTINGS).setTitle(line.name).setMessage(line.desc).setView(box)
            .setNeutralButton(R.string.home_auto) { _, _ -> pick(HomeColors.AUTO) }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun action(page: SettingsFragment, line: T3PageLine, action: String) {
        val context = page.requireContext()
        when (action) {
            "learnButton" -> T3SideKey.learn(page)
            "chatLook" -> chatLook(page, line)
            "resetAvatar" -> Sheet(context).setMascot(Mascot.WARNING).setTitle(line.name).setMessage(line.desc)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.okay) { _, _ -> resetAvatar(page) }.show()
            "signOut" -> signOut(page)
            "projectIcons" -> projectIcons(page, line)
            QuickSheetSettings.HOLD_HOME -> QuickSheetSettings.chooseAssistant(page)
            "memories", "changes", "jobs" -> AssistantListPages.open(page, action)
            "waitingJobs" -> waitingJobs(page, line)
            "testAlert" -> testAlert(page)
            else -> Unit
        }
    }

    private fun resetAvatar(page: SettingsFragment) {
        val context = page.requireContext()
        HomeLooks.save(context, app.olauncher.helper.HomeLook.reset(HomeLooks.look(context), app.olauncher.helper.HomeLook.Part.FACE))
        app.olauncher.helper.Arrangement.setDrawingAt(context, null)
        page.render()
    }

    private fun signOut(page: SettingsFragment) {
        val context = page.requireContext()
        Sheet(context).setMascot(Mascot.WARNING).setTitle(R.string.t3_sign_out)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.t3_sign_out) { _, _ ->
                val app = context.applicationContext
                thread(name = "t3-sign-out") {
                    runCatching { T3Api.from(app)?.signOut() }
                    T3Store(app).signOut()
                    page.view?.post { if (page.isAdded) page.render() }
                }
            }.show()
    }

    private fun projectIcons(page: SettingsFragment, line: T3PageLine) {
        val context = page.requireContext()
        val settings = T3InboxSettings.parse(T3Store(context).inboxSettingsJson)
        if (settings == null || settings.projects.isEmpty() || settings.icons.isEmpty()) return context.showToast(context.getString(R.string.t3_offline))
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(line.name)
            .setItems(settings.projects.map { it.title }.toTypedArray()) { d, i ->
                d.dismiss()
                icon(page, settings, settings.projects[i].key, settings.projects[i].title)
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun chatLook(page: SettingsFragment, line: T3PageLine) {
        val context = page.requireContext()
        val style = T3AssistantStore.style(context) ?: return context.showToast(context.getString(R.string.t3_offline))
        choices(page, line.name, line.desc, style.saved, style.saved.map { T3LineOption(it, it, "") }, style.name) { name ->
            val app = context.applicationContext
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
    }

    private fun <T> asked(page: SettingsFragment, call: (T3Api) -> T, done: (T) -> Unit) {
        val app = page.requireContext().applicationContext
        thread(name = "t3-settings-ask") {
            var failure: String? = null
            val answer = try {
                T3Api.from(app)?.let(call)
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                failure = e.message?.takeIf { e.status != 0 } ?: app.getString(R.string.t3_cant_reach)
                null
            }
            page.activity?.runOnUiThread {
                failure?.let { app.showToast(it) }
                if (answer != null && page.isAdded && page.view != null) done(answer)
            }
        }
    }

    private fun waitingJobs(page: SettingsFragment, line: T3PageLine) =
        asked(page, { it.waitingJobsJson() }) { jobsSheet(page, line, it) }

    private fun jobsSheet(page: SettingsFragment, line: T3PageLine, body: String) {
        val context = page.requireContext()
        val array = runCatching { JSONObject(body).getJSONArray("jobs") }.getOrNull() ?: return
        val jobs = (0 until array.length()).map { array.getJSONObject(it) }
        if (jobs.isEmpty()) return context.showToast(context.getString(R.string.none))
        val names = jobs.map { job ->
            val about = listOfNotNull(job.optString("project"), job.optString("machine"),
                context.getString(R.string.t3_failed).takeIf { job.optString("state") == "failed" }, job.optString("error"))
            words(context, job.optString("title"), about.filter { it.isNotBlank() }.joinToString(" · "))
        }.toTypedArray()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(line.name)
            .setItems(names) { d, i ->
                d.dismiss()
                Sheet(context).setMascot(Mascot.WARNING).setTitle(jobs[i].optString("title"))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.remove) { _, _ -> asked(page, { it.removeWaitingJob(jobs[i].optString("id")) }) { page.render() } }
                    .show()
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun testAlert(page: SettingsFragment) = asked(page, { it.testAlert() }) { body ->
        val failed = runCatching { JSONObject(body).optInt("failed") }.getOrDefault(0)
        page.requireContext().showToast(page.getString(if (failed > 0) R.string.t3_failed else R.string.t3_sent))
    }

    fun subRows(page: SettingsFragment, path: String): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        val settings = T3SettingsLists.kept(context) ?: return SettingsBaseFragment.Rows()
        val s = T3SettingsLists.settingOf(path)?.let { settings.get(it) } ?: return SettingsBaseFragment.Rows()
        val app = context.applicationContext
        remember(page) { mapOf(s.id to T3SettingsLists.kept(app)?.get(s.id)) }
        return if (s.type.kind == "levels") levelRows(page, s) else orderedRows(page, settings, s)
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
            }) { i -> change(page, T3SettingEdit.Level(s.id, o.value, s.type.levels[i].value), redraw = false, key = s.id) }.also { shown[o.value]?.text = words(o.value) }, "t3.set.${s.id}.${o.value}")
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
        if (!full && (models || left.isNotEmpty())) items.add(0, page.rowText("t3.set.${s.id}.add", context.getString(R.string.add), null, control = Control.Opens) {
            val chosen = { value: String, _: String -> change(page, T3SettingEdit.Add(s.id, value)) }
            if (models) pickModel(page, context.getString(R.string.add), s.id, null, chosen)
            else choices(page, context.getString(R.string.add), "", left.map { it.value }, left.map { T3LineOption(it.value, it.label, "") }, null) { chosen(it, it) }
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

    private fun change(page: SettingsFragment, edit: T3SettingEdit, redraw: Boolean = true, key: String? = null) =
        changeAll(page, listOf(edit), redraw, key)

    private fun changeAll(page: SettingsFragment, edits: List<T3SettingEdit>, redraw: Boolean = true, key: String? = null) {
        val context = page.requireContext().applicationContext
        val (locks, rest) = edits.partition { it is T3SettingEdit.Put && T3LockLines.handles(it.id) }
        locks.filterIsInstance<T3SettingEdit.Put>().forEach {
            T3LockSync.change(context, T3LockLines.with(T3Lock.settings(context), it.id, it.value))
        }
        if (rest.isNotEmpty()) T3Settings.edit(context, rest) { failure ->
            if (failure != null) context.showToast(failure.message?.takeIf { failure.status != 0 && it.isNotBlank() } ?: context.getString(R.string.t3_cant_reach))
            if (page.isAdded && page.view != null) {
                if (failure != null) page.render() else renderChanged(page)
            }
        }
        if (edits.isEmpty()) return
        if (redraw) page.view?.post { if (page.isAdded) page.render() }
        else settle(page, key)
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

    private fun typedNow(s: T3ServerSetting, value: Any?): String = when (s.type.kind) {
        "number" -> if (s.type.none != null && (value == null || value == 0)) "" else value?.toString().orEmpty()
        "numbers" -> T3ServerSettingsRules.numbers(value).joinToString(", ") { it.toString() }
        "texts" -> T3ServerSettingsRules.texts(value).joinToString("\n")
        else -> value as? String ?: ""
    }

    private fun save(context: Context, s: T3ServerSetting, text: String, again: () -> Unit, onPick: (Any?, String?) -> Unit) {
        fun refuse(words: Int) {
            context.showToast(context.getString(words))
            again()
        }
        when (s.type.kind) {
            "number" -> {
                val n = text.trim().toIntOrNull()
                if (text.isBlank() && s.type.none != null) onPick(null, null) else if (n != null) onPick(n, null) else refuse(R.string.t3_setting_number_only)
            }
            "numbers" -> T3ServerSettingsRules.parseNumbers(text, s.type.min)?.let { onPick(it, null) } ?: refuse(R.string.t3_setting_numbers_only)
            "text" -> onPick(text.trim(), null)
            else -> onPick(text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }, null)
        }
    }

    private fun withUnit(page: SettingsFragment, box: EditText, unit: String): View {
        if (unit.isEmpty()) return box
        val context = page.requireContext()
        val word = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(box.context.getColorFromAttr(R.attr.primaryColor))
        }
        fun fill() { word.text = T3PageRules.unitWord(box.text.toString(), unit) }
        fill()
        box.doAfterTextChanged { fill() }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(word, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginStart = 12.dpToPx()
                topMargin = 4.dpToPx()
            })
        }
    }

    private enum class Entry { NUMBER, TEXT, LONG }

    private const val LONG_TEXT = 120

    private fun typed(page: SettingsFragment, label: String, about: String, s: T3ServerSetting, show: T3LineShow, now: String,
                      onText: (String, () -> Unit) -> Unit) {
        val context = page.requireContext()
        val entry = when (s.type.kind) {
            "number" -> Entry.NUMBER
            "texts" -> Entry.LONG
            "numbers" -> Entry.TEXT
            else -> if ((s.type.max ?: 0) > LONG_TEXT) Entry.LONG else Entry.TEXT
        }
        val box = EditText(context).apply {
            setText(now)
            s.type.none?.let { hint = it }
            when (entry) {
                Entry.NUMBER -> { setSingleLine(); inputType = InputType.TYPE_CLASS_NUMBER }
                Entry.TEXT -> { setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT }
                Entry.LONG -> {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    minLines = 3
                    maxLines = 8
                    gravity = Gravity.TOP
                }
            }
            setSelection(text.length)
        }
        val unit = if (s.type.kind == "number" || s.type.kind == "numbers") show.unit ?: s.type.unit.orEmpty() else ""
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label).setMessage(about.takeIf { it.isNotEmpty() }).setView(withUnit(page, box, unit)).showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.okay) { _, _ ->
                val text = box.text.toString()
                onText(text) { page.view?.post { if (page.isAdded) typed(page, label, about, s, show, text, onText) } }
            }
            .show()
    }
}
