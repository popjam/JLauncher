package app.olauncher.t3

import app.olauncher.assistant.AssistantSettings
import org.json.JSONArray
import org.json.JSONObject

data class T3LineOption(val value: String, val label: String, val desc: String)

data class T3LineShow(val options: List<T3LineOption> = emptyList(), val unit: String? = null, val count: String? = null, val none: String? = null) {
    fun label(value: Any?): String? = options.firstOrNull { it.value == value?.toString() }?.label
}

data class T3LinePart(val id: String, val name: String, val desc: String?, val show: T3LineShow)

sealed class T3LineControl {
    data class Page(val page: String, val alerts: String?) : T3LineControl()
    data class Setting(val id: String, val show: T3LineShow) : T3LineControl()
    data class Joined(val on: String?, val off: String?, val parts: List<T3LinePart>, val text: String) : T3LineControl()
    data class Ticks(val count: String, val parts: List<T3LinePart>) : T3LineControl()
    data class Member(val id: String, val item: String) : T3LineControl()
    data class Choice(val id: String, val item: String, val options: List<T3LineOption>, val heading: Boolean) : T3LineControl()
    data class Phone(val id: String, val switch: Boolean, val show: T3LineShow) : T3LineControl()
    data class Own(val id: String, val platform: String?, val show: T3LineShow) : T3LineControl()
    data class Project(val what: String, val project: String, val options: List<T3LineOption>, val icon: String? = null) : T3LineControl()
    data class Action(val action: String) : T3LineControl()
}

sealed class T3PageRow

data class T3PageHeading(val heading: String) : T3PageRow()

data class T3PageLine(
    val key: String,
    val name: String,
    val desc: String,
    val control: T3LineControl,
    val value: String? = null,
    val on: Boolean? = null,
    val dim: Boolean = false,
) : T3PageRow()

data class T3Page(val id: String, val title: String, val icon: String, val parent: String?, val each: String?, val ordered: String?, val rows: List<T3PageRow>) {
    val lines get() = rows.filterIsInstance<T3PageLine>()
}

data class T3OwnComputer(val environmentId: String, val name: String, val platform: String?, val online: Boolean, val values: Map<String, Any?>)

data class T3Pages(val pages: List<T3Page>, val own: List<T3OwnComputer>, val ownTypes: Map<String, T3ServerSetting> = emptyMap()) {
    fun page(id: String) = pages.firstOrNull { it.id == id }

    fun children(id: String): List<String> = page(id)?.lines?.mapNotNull { (it.control as? T3LineControl.Page)?.page }.orEmpty()

    fun path(id: String): List<String> {
        val page = page(id) ?: return emptyList()
        val parent = page.parent ?: return listOf(page.title)
        return path(parent) + page.title
    }
}

class T3PageValues(
    val settings: T3ServerSettings,
    val own: List<T3OwnComputer> = emptyList(),
    val phone: (String) -> T3PhoneValue? = { null },
    val rules: (String) -> String? = { null },
    val projectOrder: () -> List<String> = { emptyList() },
)

data class T3PhoneValue(val value: Any?, val choices: List<Pair<Any?, String>> = emptyList(), val none: String? = null)

object T3PageRules {

    const val MAIN = "main"

    private val ACTIONS = setOf(
        "learnButton", "chatLook", "memories", "changes", "jobs", "resetAvatar", "waitingJobs", "phoneStatus", "connectPhone", "phoneAlertKey",
        "testAlert", "connectRaycast", "signOut", "projectIcons", "holdHome",
    )
    private val FILLED = setOf("machines", "projects", "options")

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    private fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    private fun options(o: JSONObject) = o.optJSONArray("options").objects().map { T3LineOption(it.optString("value"), it.optString("label"), it.optString("desc")) }

    private fun show(o: JSONObject) = T3LineShow(options(o), if (o.has("unit")) o.optString("unit") else null, o.str("count"), o.str("none"))

    private fun parts(o: JSONObject) = o.optJSONArray("parts").objects().mapNotNull {
        T3LinePart(it.str("id") ?: return@mapNotNull null, it.optString("name"), it.str("desc"), show(it))
    }

    private fun control(o: JSONObject): T3LineControl? {
        val id = o.str("id")
        return when (o.str("kind")) {
            "page" -> T3LineControl.Page(o.str("page") ?: return null, o.str("alerts"))
            "setting" -> T3LineControl.Setting(id ?: return null, show(o))
            "joined" -> T3LineControl.Joined(o.str("on"), o.str("off"), parts(o), o.optString("text"))
            "ticks" -> T3LineControl.Ticks(o.optString("count"), parts(o))
            "member" -> T3LineControl.Member(id ?: return null, o.str("item") ?: return null)
            "level", "heading" -> T3LineControl.Choice(id ?: return null, o.str("item") ?: return null, options(o), o.str("kind") == "heading")
            "phone" -> T3LineControl.Phone(id ?: return null, o.optBoolean("switch"), show(o))
            "own" -> T3LineControl.Own(id ?: return null, o.str("platform"), show(o))
            "project" -> T3LineControl.Project(o.optString("what"), o.str("project") ?: return null, options(o), o.str("icon"))
            "action" -> T3LineControl.Action(o.str("action") ?: return null)
            else -> null
        }
    }

    private fun row(o: JSONObject): T3PageRow? {
        if (o.has("heading")) return T3PageHeading(o.optString("heading"))
        val control = o.optJSONObject("control")?.let { control(it) } ?: return null
        return T3PageLine(
            o.str("key") ?: return null, o.optString("name"), o.optString("desc"), control,
            o.str("value"), if (o.has("on")) o.optBoolean("on") else null, o.optBoolean("dim"),
        )
    }

    fun parse(root: JSONObject): T3Pages? {
        val pages = root.optJSONArray("pages") ?: return null
        val own = root.optJSONArray("own").objects().mapNotNull { m ->
            val values = m.optJSONObject("values")
            T3OwnComputer(
                m.str("environmentId") ?: return@mapNotNull null, m.optString("name"), m.str("platform"), m.optBoolean("online"),
                values?.keys()?.asSequence()?.associateWith { key -> plain(values.opt(key)) }.orEmpty(),
            )
        }
        val read = pages.objects().mapNotNull { p ->
            T3Page(
                p.str("id") ?: return@mapNotNull null, p.optString("title"), p.optString("icon"), p.str("parent"), p.str("each"), p.str("ordered"),
                p.optJSONArray("rows").objects().mapNotNull { row(it) },
            )
        }
        return T3Pages(known(read), own, ownTypes(root.optJSONObject("ownTypes")))
    }

    private fun usable(control: T3LineControl, open: Set<String>) = when (control) {
        is T3LineControl.Page -> control.page in open
        is T3LineControl.Action -> control.action in ACTIONS
        is T3LineControl.Phone -> AssistantSettings.def(control.id) != null
        is T3LineControl.Project -> control.what == "alerts" || control.what == "order"
        else -> true
    }

    fun known(pages: List<T3Page>): List<T3Page> {
        val replaced = pages.filter { it.each == "changes" }.map { it.id }.toSet()
        var all = pages.filter { it.id !in replaced }.map { page ->
            page.copy(rows = page.rows.map { row ->
                if (row is T3PageLine && (row.control as? T3LineControl.Page)?.page in replaced) row.copy(control = T3LineControl.Action("changes")) else row
            })
        }
        while (true) {
            val open = all.filter { it.lines.isNotEmpty() || it.each in FILLED || it.id == "avatar" }.map { it.id }.toSet()
            val next = all.map { page ->
                val rows = page.rows.filter { it !is T3PageLine || usable(it.control, open) }
                page.copy(rows = rows.filterIndexed { i, row -> row !is T3PageHeading || rows.getOrNull(i + 1) is T3PageLine })
            }
            if (next == all) return all
            all = next
        }
    }

    private fun ownTypes(types: JSONObject?): Map<String, T3ServerSetting> = types?.keys()?.asSequence()?.mapNotNull { id ->
        val type = types.optJSONObject(id) ?: return@mapNotNull null
        id to T3ServerSetting(id, "", "", null, null, false, T3ServerSettingsRules.type(type), null, "", null, null, null)
    }?.toMap().orEmpty()

    private fun plain(v: Any?): Any? = when (v) {
        JSONObject.NULL -> null
        is JSONArray -> (0 until v.length()).map { v.get(it) }
        else -> v
    }

    fun clock(time: String): String {
        val parts = time.split(":").map { it.toIntOrNull() ?: 0 }
        val hour = parts.getOrElse(0) { 0 }
        val minute = parts.getOrElse(1) { 0 }
        val minutes = if (minute == 0) "" else ":${minute.toString().padStart(2, '0')}"
        return "${if (hour % 12 == 0) 12 else hour % 12}$minutes ${if (hour < 12) "am" else "pm"}"
    }

    private fun text(n: Number): String = if (n.toDouble() == n.toLong().toDouble()) n.toLong().toString() else n.toString()

    fun amount(number: Number, unit: String, hoursFrom: Int = 120): String {
        val value = number.toDouble()
        val shown = text(number)
        if (unit == "min" && value >= hoursFrom && value % 60 == 0.0) return "${(value / 60).toLong()} h"
        if (unit == "days" && value > 0 && value % 365 == 0.0) return if (value == 365.0) "1 year" else "${(value / 365).toLong()} years"
        if (unit == "" || unit == "%") return "$shown$unit"
        return "$shown ${unitWord(shown, unit)}"
    }

    fun unitWord(number: String, unit: String): String = when {
        number.isBlank() -> ""
        unit == "days" && number.trim() == "1" -> "day"
        unit == "characters" -> "letters"
        else -> unit
    }

    private fun counted(count: Int, many: String): String = when (count) {
        0 -> "None"
        1 -> "1 ${many.removeSuffix("s")}"
        else -> "$count $many"
    }

    fun short(setting: T3ServerSetting, show: T3LineShow = T3LineShow(), value: Any? = setting.value, valueLabel: String = setting.valueLabel): String {
        val type = setting.type
        return when (type.kind) {
            "time" -> clock(value?.toString().orEmpty())
            "number" -> {
                val n = value as? Number
                if (n == null || (n.toDouble() == 0.0 && type.none != null)) show.none ?: type.none.orEmpty()
                else amount(n, show.unit ?: type.unit.orEmpty())
            }
            "numbers" -> T3ServerSettingsRules.numbers(value).takeIf { it.isNotEmpty() }?.joinToString(", ") { amount(it, type.unit.orEmpty(), 60) } ?: "None"
            "choice" -> show.label(value) ?: valueLabel
            "list", "texts" -> {
                val items = T3ServerSettingsRules.texts(value)
                when {
                    show.count != null -> counted(items.size, show.count)
                    items.isEmpty() -> "None"
                    items.size > 2 -> "${items.size} chosen"
                    else -> items.joinToString(", ") { show.label(it) ?: it }
                }
            }
            "machines" -> if ((value as? List<*>)?.isEmpty() == true && show.none != null) show.none else valueLabel
            "models" -> valueLabel.replace("Newest ", "")
            "text" -> {
                val written = value?.toString().orEmpty()
                val long = (type.max ?: 0) > 60
                when {
                    written.isEmpty() -> if (long) "Empty" else "Not set"
                    long -> "Written"
                    else -> written
                }
            }
            "project" -> Regex("(^|[\\s-])(\\w)").replace(valueLabel.replace(Regex("^(title|icon):"), "")) { m ->
                (if (m.groupValues[1] == "-") " " else m.groupValues[1]) + m.groupValues[2].uppercase()
            }
            else -> valueLabel
        }
    }

    fun phoneShort(setting: T3PhoneValue, show: T3LineShow): String {
        val value = setting.value
        if (value is Boolean) return if (value) "On" else "Off"
        if (value is Collection<*>) return counted(value.size, show.count ?: "apps")
        if (value is Number && value.toInt() == 0 && setting.none != null) return setting.none
        if (value is Number && show.unit != null) return amount(value, show.unit)
        if (value == "auto") return "Automatic"
        return show.label(value) ?: setting.choices.firstOrNull { it.first == value }?.second ?: value?.toString().orEmpty()
    }

    fun alertsShort(phone: Any?, computer: Any?): String = when {
        phone == "never" && computer == "never" -> "Off"
        phone == "never" -> "Computer only"
        computer == "never" -> "Phone only"
        phone == "always" && computer == "always" -> "Phone and computer"
        phone == "always" -> "Phone, sometimes PC"
        computer == "always" -> "PC, sometimes phone"
        else -> "Sometimes"
    }

    fun levelOf(value: Any?, item: String): String? =
        T3ServerSettingsRules.texts(value).map { it.split('=') }.firstOrNull { it[0] == item }?.getOrNull(1)

    private fun has(settings: T3ServerSettings, id: String, item: String) = item in T3ServerSettingsRules.texts(settings.get(id)?.value)

    const val HEADINGS = "threadList.headings"
    const val FOLDED = "threadList.folded"

    fun headingState(settings: T3ServerSettings, item: String): String = when {
        !has(settings, HEADINGS, item) -> "hidden"
        has(settings, FOLDED, item) -> "closed"
        else -> "open"
    }

    fun choiceOf(control: T3LineControl.Choice, settings: T3ServerSettings): String? {
        if (control.heading) return headingState(settings, control.item)
        val setting = settings.get(control.id) ?: return null
        return levelOf(setting.value, control.item) ?: setting.type.usual
    }

    fun itemEdits(control: T3LineControl.Choice, value: String): List<T3SettingEdit> = when {
        !control.heading -> listOf(T3SettingEdit.Level(control.id, control.item, value))
        value == "hidden" -> listOf(T3SettingEdit.Toggle(HEADINGS, control.item, false))
        else -> listOf(T3SettingEdit.Toggle(HEADINGS, control.item, true), T3SettingEdit.Toggle(FOLDED, control.item, value == "closed"))
    }

    fun computers(control: T3LineControl.Own, own: List<T3OwnComputer>) =
        own.filter { control.platform == null || it.platform == control.platform }

    fun ownText(control: T3LineControl.Own, value: Any?, settings: T3ServerSettings): String {
        if (value is Boolean) return if (value) "On" else "Off"
        val setting = settings.get(control.id) ?: return value?.toString().orEmpty()
        return short(setting, control.show, value, value?.toString().orEmpty())
    }

    private fun ownShort(control: T3LineControl.Own, values: T3PageValues): String {
        val known = computers(control, values.own).filter { it.values.containsKey(control.id) }
            .map { it.name to ownText(control, it.values[control.id], values.settings) }
        val first = known.firstOrNull() ?: return ""
        if (known.all { it.second == first.second }) return first.second
        return known.joinToString(", ") { (name, text) -> "$name ${if (text == "On" || text == "Off") text.lowercase() else text}" }
    }

    fun mainId(control: T3LineControl): String? = when (control) {
        is T3LineControl.Joined -> control.on ?: control.parts.firstOrNull()?.id
        is T3LineControl.Setting -> control.id
        is T3LineControl.Member -> control.id
        is T3LineControl.Choice -> control.id
        is T3LineControl.Own -> control.id
        else -> null
    }

    private fun allDay(settings: T3ServerSettings, from: String, until: String) =
        settings.get(from)?.type?.kind == "time" && settings.get(from)?.value == settings.get(until)?.value

    private fun joinedText(control: T3LineControl.Joined, settings: T3ServerSettings): String {
        fun short(part: T3LinePart) = settings.get(part.id)?.let { short(it, part.show) }.orEmpty()
        if (control.on != null && settings.get(control.on)?.value != true) return control.off ?: "Off"
        val text = Regex("\\{([^}]+)\\}").replace(control.text) { m -> control.parts.firstOrNull { it.id == m.groupValues[1] }?.let { short(it) }.orEmpty() }
        val first = control.parts.getOrNull(0)
        val second = control.parts.getOrNull(1)
        if (first != null && second != null && allDay(settings, first.id, second.id)) return if (control.on == "quiet.enabled") "Off" else "All day"
        if (control.parts.size == 2 && short(control.parts[0]) == "Standard" && text.startsWith("Standard ×"))
            return if (short(control.parts[1]) == "Standard") "Standard" else text
        return text
    }

    fun shown(line: T3PageLine, values: T3PageValues): T3PageLine {
        val settings = values.settings
        var value = line.value
        var on = line.on
        fun words(text: String?) {
            value = text
            on = null
        }
        fun flag(state: Boolean) {
            on = state
            value = null
        }
        when (val c = line.control) {
            is T3LineControl.Page -> if (c.alerts != null) words(alertsShort(settings.get("rules.${c.alerts}.phone")?.value, settings.get("rules.${c.alerts}.desktop")?.value))
            is T3LineControl.Setting -> settings.get(c.id)?.let { s ->
                val state = s.value
                if (state is Boolean) flag(state) else words(short(s, c.show))
            }
            is T3LineControl.Joined -> words(joinedText(c, settings))
            is T3LineControl.Ticks -> words(counted(c.parts.count { settings.get(it.id)?.value == true }, c.count))
            is T3LineControl.Member -> if (settings.get(c.id) != null) flag(has(settings, c.id, c.item))
            is T3LineControl.Choice -> words(choiceOf(c, settings)?.let { now -> c.options.firstOrNull { it.value == now }?.label }.orEmpty())
            is T3LineControl.Own -> {
                val computers = computers(c, values.own)
                val first = computers.firstNotNullOfOrNull { it.values[c.id] }
                when {
                    computers.size == 1 && !computers.first().online -> words("Offline")
                    computers.size == 1 && first is Boolean -> flag(first)
                    else -> words(ownShort(c, values))
                }
            }
            is T3LineControl.Phone -> values.phone(c.id)?.let { p ->
                val state = p.value
                if (state is Boolean) flag(state) else words(phoneShort(p, c.show))
            }
            is T3LineControl.Project -> if (c.what == "alerts") values.rules(c.project)?.let { rule -> words(c.options.firstOrNull { it.value == rule }?.label.orEmpty()) }
            is T3LineControl.Action -> Unit
        }
        val dim = mainId(line.control)?.let { id -> settings.get(id)?.let { !T3ServerSettingsRules.applies(it, settings) } } ?: line.dim
        return line.copy(value = value, on = on, dim = dim || line.control is T3LineControl.Phone && phoneDim(line.control.id, values.phone))
    }

    fun phoneDim(id: String, phone: (String) -> T3PhoneValue?): Boolean = when {
        id.startsWith("home.scene") && id != "home.scene" -> phone("home.scene")?.value == false
        id.startsWith("pa.replyBubble") && id != "pa.replyBubble" -> phone("pa.replyBubble")?.value == "off"
        id == "pa.pillStyle" || id.startsWith("pa.pill.") -> phone("pa.pills")?.value == false
        id == "pa.iconsOpen" -> {
            val off = T3ChatPill.entries.filter { phone("pa.pill.${it.id}")?.value == false }.map { it.id }.toSet()
            phone("pa.sideButton")?.value.let { it != null && it != T3SideButton.CHAT.wire && it != T3SideButton.GLASS.wire } ||
                T3QuickRules.pills(phone("pa.pills")?.value == true, off, overApp = false).isNotEmpty()
        }
        id == "pa.glassLook" -> phone("pa.sideButton")?.value.let { it != null && it != T3SideButton.GLASS.wire }
        else -> false
    }

    fun withPhone(page: T3Page, lines: List<T3PageLine>): T3Page {
        val have = page.lines.mapNotNull { (it.control as? T3LineControl.Phone)?.id }.toSet()
        val missing = lines.filter { (it.control as? T3LineControl.Phone)?.id !in have }
        if (missing.isEmpty()) return page
        val at = page.rows.indexOfFirst { it is T3PageLine && (it.control as? T3LineControl.Phone)?.id == "pa.recordOnOpen" } + 1
        return page.copy(rows = page.rows.take(at) + missing + page.rows.drop(at))
    }

    fun <T> inOrder(items: List<T>, order: List<String>, key: (T) -> String?): List<T> {
        if (order.isEmpty()) return items
        val at = order.withIndex().associate { it.value to it.index }
        val movable = items.filter { key(it) in at }.sortedBy { at.getValue(key(it)!!) }.iterator()
        return items.map { if (key(it) in at) movable.next() else it }
    }

    fun itemOf(control: T3LineControl): String? = when (control) {
        is T3LineControl.Member -> control.item
        is T3LineControl.Choice -> control.item
        is T3LineControl.Project -> control.project
        else -> null
    }

    fun rows(page: T3Page, values: T3PageValues): List<T3PageRow> {
        val rows = page.rows.map { if (it is T3PageLine) shown(it, values) else it }
        val ordered = page.ordered ?: return rows
        val order = if (ordered == "projectOrder") values.projectOrder() else T3ServerSettingsRules.texts(values.settings.get(ordered)?.value)
        return inOrder(rows, order) { (it as? T3PageLine)?.let { line -> itemOf(line.control) } }
    }

    fun words(page: T3Pages, line: T3PageLine, label: (String) -> String?): List<String> {
        val ids = when (val c = line.control) {
            is T3LineControl.Joined -> listOfNotNull(c.on) + c.parts.map { it.id }
            is T3LineControl.Ticks -> c.parts.map { it.id }
            is T3LineControl.Phone -> listOf(c.id)
            is T3LineControl.Own -> listOf(c.id)
            is T3LineControl.Setting -> listOf(c.id)
            else -> emptyList()
        }
        return ids.mapNotNull { label(it) }.filter { !it.equals(line.name, ignoreCase = true) }.distinct()
    }
}

object T3LockLines {

    private const val PREFIX = "t3Lock."
    private val IDS = listOf("quickSheet", "paReplies", "browser", "raycast", "notifications", "byType.finished", "byType.questions", "byType.approvals")
        .map { PREFIX + it }

    fun handles(id: String) = id in IDS

    fun value(lock: T3Lock.Settings, id: String): Any? = when (id.removePrefix(PREFIX)) {
        "quickSheet" -> lock.quickSheet
        "paReplies" -> lock.paReplies
        "browser" -> lock.browser
        "raycast" -> lock.raycast
        "notifications" -> lock.notifications.wire
        "byType.finished" -> lock.finished.wire
        "byType.questions" -> lock.questions.wire
        "byType.approvals" -> lock.approvals.wire
        else -> null
    }

    fun with(lock: T3Lock.Settings, id: String, value: Any?): T3Lock.Settings {
        val on = value as? Boolean
        val word = value as? String
        return when (id.removePrefix(PREFIX)) {
            "quickSheet" -> lock.copy(quickSheet = on ?: lock.quickSheet)
            "paReplies" -> lock.copy(paReplies = on ?: lock.paReplies)
            "browser" -> lock.copy(browser = on ?: lock.browser)
            "raycast" -> lock.copy(raycast = on ?: lock.raycast)
            "notifications" -> lock.copy(notifications = T3Lock.Notify.entries.firstOrNull { it.wire == word } ?: lock.notifications)
            "byType.finished" -> lock.copy(finished = T3Lock.KindRule.of(word, lock.finished))
            "byType.questions" -> lock.copy(questions = T3Lock.KindRule.of(word, lock.questions))
            "byType.approvals" -> lock.copy(approvals = T3Lock.KindRule.of(word, lock.approvals))
            else -> lock
        }
    }

    fun over(all: T3ServerSettings, lock: T3Lock.Settings): T3ServerSettings = all.copy(settings = all.settings.map { s ->
        val now = value(lock, s.id) ?: return@map s
        s.copy(value = now, valueLabel = s.type.options.firstOrNull { it.value == now }?.label ?: s.valueLabel)
    })
}
