package app.olauncher.assistant

import android.content.Context
import android.os.Process
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.HomeColors
import app.olauncher.helper.HomeLook
import app.olauncher.helper.HomeLook.Part
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.IconRequests
import app.olauncher.helper.IconRules
import app.olauncher.ui.AppIcons
import app.olauncher.ui.HomeSettingsPage
import org.json.JSONArray
import org.json.JSONObject

internal object LookArgs {

    class Bad(message: String) : Exception(message)

    private val APP_KEYS = mapOf("icons" to HomeLook.ICONS, "iconSize" to HomeLook.ICON_SIZE, "iconColors" to HomeLook.ICON_COLORS,
        "iconColor" to HomeLook.ICON_COLOR, "textSize" to HomeLook.TEXT_SIZE, "textColor" to HomeLook.TEXT_COLOR, "rowTap" to HomeLook.ROW_TAP)

    fun changes(args: JSONObject): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        args.optJSONArray("order")?.let { a -> out += HomeLook.ORDER to (0 until a.length()).joinToString(",") { a.optString(it) } }
        args.optJSONObject("parts")?.let { parts ->
            parts.keys().asSequence().sorted().forEach { id ->
                val part = Part.of(id) ?: throw Bad("$id isn't a part of Home.")
                val o = parts.optJSONObject(id) ?: throw Bad("$id needs a place, size or colour.")
                o.keys().asSequence().sorted().forEach { p ->
                    if (p !in HomeLook.PROPERTIES) throw Bad("$p isn't something a part has: place, size or colour.")
                    out += HomeLook.key(part, p) to o.opt(p).toString()
                }
            }
        }
        args.optJSONObject("apps")?.let { apps ->
            apps.keys().asSequence().sorted().forEach { k -> out += (APP_KEYS[k] ?: throw Bad("$k isn't something the app list has.")) to apps.opt(k).toString() }
        }
        return out
    }

    fun words(key: String): String = if (key == HomeLook.ROW_TAP) "tap beside a name" else
        key.replace('.', ' ').replace(Regex("[A-Z]")) { " " + it.value.lowercase() }.replace("color", "colour")

    fun apply(look: HomeLook.Look, changes: List<Pair<String, String>>, page: Int, faint: String): HomeLook.Look =
        changes.fold(look) { now, (key, value) ->
            val next = HomeLook.set(now, key, value) ?: throw Bad("$value doesn't fit ${words(key)}.")
            val isColor = key == HomeLook.ICON_COLOR || key == HomeLook.TEXT_COLOR || key.endsWith("." + HomeLook.COLOR)
            if (isColor && !HomeColors.readable(HomeLook.get(next, key)!!, page)) throw Bad(faint)
            next
        }
}

internal object HomeLookOps : OpArea {

    fun faint(context: Context) = context.getString(
        if (HomeLooks.page(context) == android.graphics.Color.BLACK) R.string.home_color_faint_dark else R.string.home_color_faint_light)

    private inline fun <T> read(block: () -> T): T = try {
        block()
    } catch (e: LookArgs.Bad) {
        AssistantRules.invalid(e.message ?: "")
    }

    private fun values(look: HomeLook.Look, layout: HomeLook.Layout): JSONObject = JSONObject().put("layout", layout.id).apply {
        HomeLook.changed(look).forEach { put(it, HomeLook.get(look, it)) }
    }

    private fun now(context: Context) = values(HomeLooks.look(context), HomeLooks.layout(context))

    private fun set(c: Ctx): Applied {
        val layout = c.optStr("layout")?.let { HomeLook.Layout.of(it) ?: AssistantRules.invalid("$it isn't a layout: Face on the right, Face in the middle or Classic.") }
            ?: HomeLooks.layout(c.context)
        val changes = read { LookArgs.changes(c.args) }
        if (changes.isEmpty() && !c.has("layout")) AssistantRules.invalid("Nothing to change.")
        if (layout == HomeLook.Layout.CLASSIC && changes.isNotEmpty()) AssistantRules.invalid(c.context.getString(R.string.home_classic_refusal))
        val next = if (changes.isEmpty()) null else read {
            LookArgs.apply(HomeLooks.lookOf(c.context, layout), changes, HomeLooks.page(c.context), faint(c.context))
        }
        val before = now(c.context)
        val (_, t) = Snap.run(c, listOf(HomeLooks.PREFS), AssistantRules.Guard.NONE) {
            HomeLooks.setLayout(c.context, layout)
            next?.let { HomeLooks.save(c.context, it) }
        }
        return Applied(before, now(c.context), t)
    }

    private fun reset(c: Ctx): Applied {
        if (HomeLooks.classic(c.context)) AssistantRules.invalid(c.context.getString(R.string.home_classic_refusal))
        val part = c.optStr("part")?.let { Part.of(it) ?: AssistantRules.invalid("$it isn't a part of Home.") }
        val before = now(c.context)
        val (_, t) = Snap.run(c, listOf(HomeLooks.PREFS), AssistantRules.Guard.NONE) {
            HomeLooks.save(c.context, HomeLook.reset(HomeLooks.look(c.context), part))
        }
        return Applied(before, now(c.context), t)
    }

    private fun iconJson(context: Context, pkg: String, user: String?, label: String): JSONObject {
        val own = HomeLooks.apps(context)[HomeLooks.appKey(pkg, user.orEmpty())]
        return JSONObject().put("package", pkg).put("label", label).apply {
            if (!user.isNullOrEmpty() && user != Process.myUserHandle().toString()) put("user", user)
            put("icon", if (own?.grid != null) "drawn" else own?.icon ?: AppIcons.builtIn(pkg, label)?.name ?: "letter")
            own?.grid?.let { put("grid", it) }
            put("color", own?.color ?: HomeColors.AUTO)
            put("count", own?.count ?: true)
            if (own != null) put("changed", true)
        }
    }

    fun iconState(context: Context): JSONObject {
        val looks = HomeLooks.apps(context)
        val out = JSONArray()
        AppList.all(context).forEach { app ->
            val user = if (app.main) "" else app.user.toString()
            val key = HomeLooks.appKey(app.pkg, user)
            val own = looks[key]
            val ask = IconRequests.of(context, key)
            val kind = when {
                own?.grid != null -> "drawn"
                AppIcons.named(own?.icon) != null -> "picked"
                AppIcons.builtIn(app.pkg, app.label) != null -> "own"
                else -> "letter"
            }
            if (kind == "own" && ask == null) return@forEach
            out.put(JSONObject().put("package", app.pkg).put("label", app.label).put("icon", kind).apply {
                if (user.isNotEmpty()) put("user", user)
                own?.grid?.let { put("grid", it) }
                if (kind == "picked") put("picked", own?.icon)
                val drawings = HomeLooks.drawings(context, key).size
                if (drawings > 0) put("drawings", drawings)
                ask?.let {
                    put("request", IconRules.state(it, System.currentTimeMillis()).name.lowercase()).put("askedAt", it.at)
                    it.error?.let { e -> put("error", e) }
                }
            })
        }
        return JSONObject().put("apps", out).put("machine", IconRequests.machine(context) ?: "")
    }

    private fun appLook(c: Ctx): Applied {
        val app = AppList.find(c.context, c.str("package"), c.optStr("user"))
        val key = HomeLooks.appKey(app.pkg, app.user.toString())
        val saved = HomeLooks.apps(c.context)[key] ?: HomeLook.AppIcon()
        val icon = c.optStr("icon")?.let { AppIcons.named(it)?.name ?: AssistantRules.invalid("There's no icon called $it.") }
        val grid = c.optStr("grid")
        if (icon != null && grid != null) AssistantRules.invalid("Give an icon name or a drawing, not both.")
        val drawn = grid?.let { HomeLook.cleanGrid(it) ?: AssistantRules.invalid("A drawing is 11 lines of 11 characters: X for a dot, . for none.") }
        val color = c.optStr("color")?.let { HomeColors.clean(it) ?: AssistantRules.invalid("$it isn't a colour: a name, #RRGGBB or auto.") }
        if (color != null && !HomeColors.readable(color, HomeLooks.page(c.context))) AssistantRules.invalid(faint(c.context))
        val count = c.optBool("count")
        val back = c.optBool("back") == true
        if (back && (icon != null || drawn != null || color != null)) AssistantRules.invalid("Going back takes nothing else.")
        val next = when {
            back -> IconRules.back(saved, HomeLooks.drawings(c.context, key)) ?: AssistantRules.missing("There's no earlier icon for ${app.label}.")
            icon == null && drawn == null && color == null && count == null -> HomeLook.AppIcon()
            else -> saved.copy(
                icon = if (drawn != null) null else icon ?: saved.icon,
                grid = if (icon != null) null else drawn ?: saved.grid,
                color = if (color == null) saved.color.takeIf { drawn == null && (icon == null || saved.grid == null) } else color.takeIf { it != HomeColors.AUTO },
                count = count ?: saved.count,
            )
        }
        val before = iconJson(c.context, app.pkg, app.user.toString(), app.label)
        val (_, t) = Snap.run(c, listOf(HomeLooks.PREFS), AssistantRules.Guard.NONE) {
            if (drawn != null) HomeLooks.remember(c.context, key, IconRules.Drawing(drawn, next.color))
            HomeLooks.setApp(c.context, key, next)
        }
        if (drawn != null) IconRequests.cancel(c.context, key)
        return Applied(before, iconJson(c.context, app.pkg, app.user.toString(), app.label), t)
    }

    fun state(context: Context): JSONObject {
        val look = HomeLooks.look(context)
        val layout = HomeLooks.layout(context)
        val changed = HomeLook.changed(look)
        val start = HomeLook.start(look.layout)
        val prefs = Prefs(context)
        val parts = JSONArray(look.order.map { part ->
            val p = look.part(part)
            JSONObject().put("part", part.id).put("label", context.getString(HomeSettingsPage.name(part))).put("shows", HomeSettingsPage.shows(context, part))
                .put("place", p.zone.id).put("size", p.size).put("color", HomeColors.nameOf(p.color)).put("changed", p != start.part(part))
        })
        val icons = JSONArray()
        val seen = mutableSetOf<String>()
        for (page in 0 until prefs.homePages) for (slot in 1..prefs.homeAppsNum.coerceIn(1, 8)) {
            val v = prefs.homeSlot(page, slot)
            val pkg = v["APP_PACKAGE"] as? String ?: ""
            val user = v["APP_USER"] as? String
            if (pkg.isEmpty() || v["IS_SHORTCUT"] == true || !seen.add(HomeLooks.appKey(pkg, user.orEmpty()))) continue
            icons.put(iconJson(context, pkg, user, v["APP_NAME"] as? String ?: pkg))
        }
        HomeLooks.apps(context).keys.filter { seen.add(it) }.sorted().forEach { key ->
            val pkg = key.substringBefore('|')
            icons.put(iconJson(context, pkg, key.substringAfter('|', ""), AppList.label(context, pkg)))
        }
        return JSONObject().put("layout", layout.id).put("changed", JSONArray(changed)).put("battery", look.battery)
            .put("counts", HomeLooks.counts(context) && app.olauncher.helper.Spending.isEnabled(context)).put("widgetDetails", HomeLooks.details(context)).put("parts", parts)
            .put("apps", JSONObject().put("icons", look.apps.icons).put("iconSize", look.apps.iconSize).put("iconColors", look.apps.iconColors)
                .put("iconColor", HomeColors.nameOf(look.apps.iconColor)).put("textSize", look.apps.textSize)
                .put("textColor", HomeColors.nameOf(look.apps.textColor)).put("rowTap", look.apps.rowTap))
            .put("appIcons", icons).put("iconNames", JSONArray(AppIcons.ALL.map { it.name })).put("colorNames", JSONArray(HomeColors.NAMES.keys))
    }

    override val ops = listOf(Op("home.look.set", locks = Locks.none(HOME_ROWS), apply = ::set), Op("home.look.reset", locks = Locks.none(HOME_ROWS), apply = ::reset), Op("home.app.look", locks = Locks.none("a locked app's Icon button works on the phone too"), apply = ::appLook))
}
