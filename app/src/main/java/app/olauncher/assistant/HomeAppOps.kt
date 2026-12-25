package app.olauncher.assistant

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import app.olauncher.R
import app.olauncher.assistant.AssistantRules.Guard
import app.olauncher.data.Prefs
import app.olauncher.helper.AppGroups
import app.olauncher.helper.Arrangement
import app.olauncher.helper.DefensiveStore
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.Limits
import app.olauncher.helper.Lockdown
import app.olauncher.helper.Places
import app.olauncher.helper.RowNames
import app.olauncher.helper.isPrivateSpaceProfile
import app.olauncher.t3.AvatarLines
import app.olauncher.t3.AvatarMixStore
import app.olauncher.t3.OffPhoneStore
import app.olauncher.ui.AvatarNow
import app.olauncher.ui.HomeDrawing
import org.json.JSONArray
import org.json.JSONObject

internal fun hashed(o: JSONObject): JSONObject = o.put("hash", AssistantRules.hashOf(o))

internal object AppList {

    class App(val pkg: String, val label: String, val user: UserHandle, val activity: String, val was: String = label) {
        val main get() = user == Process.myUserHandle()
    }

    fun all(context: Context): List<App> {
        val prefs = Prefs(context)
        val um = context.getSystemService(Context.USER_SERVICE) as UserManager
        val la = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val seen = mutableSetOf<String>()
        val out = mutableListOf<App>()
        for (profile in um.userProfiles) {
            if (isPrivateSpaceProfile(context, profile)) continue
            for (a in runCatching { la.getActivityList(null, profile) }.getOrDefault(emptyList())) {
                val pkg = a.applicationInfo.packageName
                if (pkg == context.packageName || !seen.add("$pkg|$profile")) continue
                out += App(pkg, prefs.getAppRenameLabel(pkg).ifBlank { a.label.toString() }, profile, a.componentName.className, a.label.toString())
            }
        }
        return out.sortedBy { it.label.lowercase() }
    }

    fun user(context: Context, user: String?): UserHandle {
        if (user.isNullOrEmpty()) return Process.myUserHandle()
        val um = context.getSystemService(Context.USER_SERVICE) as UserManager
        return um.userProfiles.firstOrNull { it.toString() == user } ?: AssistantRules.missing("That app's profile isn't on the phone.")
    }

    fun find(context: Context, pkg: String, user: String?): App {
        val profile = user(context, user)
        val la = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val a = runCatching { la.getActivityList(pkg, profile) }.getOrNull()?.firstOrNull()
            ?: AssistantRules.missing("That app isn't installed.")
        return App(pkg, Prefs(context).getAppRenameLabel(pkg).ifBlank { a.label.toString() }, profile, a.componentName.className, a.label.toString())
    }

    fun label(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    fun hidden(prefs: Prefs, pkg: String, user: UserHandle) = prefs.hiddenApps.let { "$pkg|$user" in it || pkg in it }

    fun obj(prefs: Prefs, app: App): JSONObject = JSONObject()
        .put("id", app.pkg)
        .put("package", app.pkg)
        .put("label", app.label)
        .apply {
            if (!app.main) put("user", app.user.toString())
            if (app.was != app.label) put("was", app.was)
        }
        .put("hidden", hidden(prefs, app.pkg, app.user))
}

internal object HomeOps : OpArea {

    private val CHANGING = { _: Ctx -> Guard.CHANGING_APPS }

    private fun page(c: Ctx, name: String = "page"): Int {
        val p = c.int(name)
        if (p < 1 || p > c.prefs.homePages) AssistantRules.invalid("Home has ${c.prefs.homePages} page(s); $name must be 1 to ${c.prefs.homePages}.")
        return p - 1
    }

    private fun slot(c: Ctx, name: String = "slot"): Int {
        val n = c.prefs.homeAppsNum.coerceIn(1, 8)
        val s = c.int(name)
        if (s < 1 || s > n) AssistantRules.invalid("Home shows $n app(s) a page; $name must be 1 to $n.")
        return s
    }

    fun slotObj(prefs: Prefs, page: Int, slot: Int): JSONObject {
        val v = prefs.homeSlot(page, slot)
        val o = JSONObject().put("id", "p${page + 1}s$slot").put("page", page + 1).put("slot", slot)
        val name = v["APP_NAME"] as? String
        if (name.isNullOrEmpty()) return o.put("empty", true)
        o.put("name", name).put("package", v["APP_PACKAGE"] as? String ?: "")
        val user = v["APP_USER"] as? String
        if (!user.isNullOrEmpty() && user != Process.myUserHandle().toString()) o.put("user", user)
        if (v["IS_SHORTCUT"] == true) o.put("shortcut", true)
        return o
    }

    fun state(context: Context): JSONObject {
        val prefs = Prefs(context)
        val pages = JSONArray()
        for (p in 0 until prefs.homePages) {
            val apps = JSONArray()
            for (s in 1..prefs.homeAppsNum.coerceIn(1, 8)) apps.put(hashed(slotObj(prefs, p, s)))
            pages.put(JSONObject().put("page", p + 1).put("apps", apps))
        }
        return JSONObject().put("appsOnHome", prefs.homeAppsNum).put("pageCount", prefs.homePages).put("pages", pages)
            .put("drawing", drawingPlace(context)).put("bubble", bubble(context)).put("mix", mix(context)).put("look", HomeLookOps.state(context))
    }

    private fun drawingPlace(context: Context): JSONObject = Arrangement.drawingAt(context)
        ?.let { JSONObject().put("x", it.first.toDouble()).put("y", it.second.toDouble()) } ?: JSONObject().put("default", true)

    private fun bubble(context: Context): JSONObject {
        val clock = AvatarLines.clock(context)
        val off = OffPhoneStore.settings(context)
        val lockdown = JSONObject().put("earns", off.earn).put("minutes", off.earnMinutes).put("on", Lockdown.isOn(context, Prefs(context)))
        if (off.earn && Lockdown.isOn(context, Prefs(context))) lockdown.put("left", OffPhoneStore.left(context)).put("nextAt", OffPhoneStore.next(context))
        return JSONObject().put("ready", AvatarLines.waiting(context)).put("spokeAt", clock.spokeAt).put("asked", clock.asked).put("lockdown", lockdown)
            .put("rest", JSONObject().put("on", off.rest).put("minutes", off.restMinutes))
    }

    private fun mix(context: Context): JSONObject {
        AvatarNow.onHome(context)
        val all = AvatarMixStore.mixes(context)
        return JSONObject().apply {
            all.on?.let { put("on", it.text).put("until", it.until) }
            all.shown?.takeIf { it.avatar == AvatarNow.name(context) }?.let { put("last", it.text) }
        }
    }

    private fun turn(c: Ctx): Applied {
        val before = mix(c.context)
        if (c.bool("on")) {
            if (!HomeDrawing.available(c.context) || !c.prefs.assistantDrawing) AssistantRules.invalid("The avatar isn't shown on Home.")
            if (!AvatarMixStore.turn(c.context)) AssistantRules.missing("This avatar hasn't shown a picture mix yet.")
        } else AvatarMixStore.off(c.context)
        return Applied(before, mix(c.context), null)
    }

    private fun speak(c: Ctx): Applied {
        if (!HomeDrawing.available(c.context) || !c.prefs.assistantDrawing) AssistantRules.invalid("The avatar isn't shown on Home.")
        if (!AvatarLines.settings(c.context).wanted) AssistantRules.invalid("The speech bubble is off in the avatar's settings.")
        if (OffPhoneStore.limited(c.context) && OffPhoneStore.left(c.context) == 0) AssistantRules.invalid("No lines are left in this lockdown.")
        val before = bubble(c.context)
        AvatarLines.askToSpeak(c.context)
        return Applied(before, bubble(c.context), null)
    }

    private fun placeDrawing(c: Ctx): Applied {
        if (!HomeLooks.classic(c.context)) AssistantRules.invalid(c.context.getString(R.string.home_only_classic))
        val x = c.optDouble("x")
        val y = c.optDouble("y")
        if ((x == null) != (y == null)) AssistantRules.invalid("Give x and y together, or neither.")
        if (x != null && y != null && (x !in 0.0..1.0 || y !in 0.0..1.0)) AssistantRules.invalid("x and y go from 0 to 1.")
        val before = drawingPlace(c.context)
        val (_, t) = Snap.run(c, listOf(Arrangement.PREFS), Guard.NONE) {
            Arrangement.setDrawingAt(c.context, if (x != null && y != null) x.toFloat() to y.toFloat() else null)
        }
        return Applied(before, drawingPlace(c.context), t)
    }

    private fun applied(c: Ctx, page: Int, slots: List<Int>, block: () -> Unit): Applied {
        val before = JSONArray(slots.map { slotObj(c.prefs, page, it) })
        val (_, t) = Snap.run(c, listOf(Prefs.FILE_NAME), Guard.CHANGING_APPS, block)
        return Applied(before, JSONArray(slots.map { slotObj(c.prefs, page, it) }), t)
    }

    override val ops = listOf(
        Op("home.drawing.mix", current = { c -> mix(c.context) }, locks = Locks.none(HOME_ROWS), apply = ::turn),
        Op("home.drawing.speak", current = { c -> bubble(c.context) }, locks = Locks.none(HOME_ROWS), apply = ::speak),
        Op("home.drawing.place", current = { c -> drawingPlace(c.context) }, locks = Locks.none(HOME_ROWS), apply = ::placeDrawing),
        Op("home.slot.set", CHANGING, current = { c -> slotObj(c.prefs, page(c), slot(c)) }, locks = Locks.none(HOME_ROWS)) { c ->
            val page = page(c)
            val slot = slot(c)
            val app = AppList.find(c.context, c.str("package"), c.optStr("user"))
            val label = c.optStr("label")?.trim()?.ifEmpty { null } ?: app.label
            applied(c, page, listOf(slot)) {
                c.prefs.setHomeSlot(page, slot, mapOf(
                    "APP_NAME" to label, "APP_PACKAGE" to app.pkg, "APP_ACTIVITY_CLASS_NAME" to app.activity,
                    "APP_USER" to app.user.toString(), "IS_SHORTCUT" to false, "SHORTCUT_ID" to "",
                ))
            }
        },
        Op("home.slot.rename", CHANGING, current = { c -> slotObj(c.prefs, page(c), slot(c)) }, locks = Locks.none(HOME_ROWS)) { c ->
            val page = page(c)
            val slot = slot(c)
            val label = c.str("label").trim().ifEmpty { AssistantRules.invalid("label is empty") }
            if (c.prefs.isHomeSlotEmpty(page, slot)) AssistantRules.missing("That Home slot is empty.")
            applied(c, page, listOf(slot)) { c.prefs.setHomeSlot(page, slot, c.prefs.homeSlot(page, slot) + ("APP_NAME" to label)) }
        },
        Op("home.slot.remove", CHANGING, current = { c -> slotObj(c.prefs, page(c), slot(c)) }, locks = Locks.none(HOME_ROWS)) { c ->
            val page = page(c)
            val slot = slot(c)
            if (c.prefs.isHomeSlotEmpty(page, slot)) AssistantRules.missing("That Home slot is already empty.")
            applied(c, page, (1..c.prefs.homeAppsNum.coerceIn(1, 8)).toList()) { c.prefs.removeHomeSlot(page, slot) }
        },
        Op("home.slot.move", CHANGING, current = { c -> slotObj(c.prefs, page(c), slot(c)) }, locks = Locks.none(HOME_ROWS)) { c ->
            val page = page(c)
            val slot = slot(c)
            val toPage = page(c, "toPage")
            val toSlot = slot(c, "toSlot")
            if (c.prefs.isHomeSlotEmpty(page, slot)) AssistantRules.missing("That Home slot is empty.")
            val n = c.prefs.homeAppsNum.coerceIn(1, 8)
            if (toPage == page) {
                if (toSlot == slot) AssistantRules.invalid("The app is already there.")
                val order = HomeSlots.moved(n, slot, toSlot)
                applied(c, page, (1..n).toList()) { c.prefs.reorderHomeSlots(page, order) }
            } else {
                if (!c.prefs.isHomeSlotEmpty(toPage, toSlot)) AssistantRules.invalid("Slot $toSlot on page ${toPage + 1} isn't empty: move or remove its app first.")
                val values = c.prefs.homeSlot(page, slot)
                val before = JSONArray(listOf(slotObj(c.prefs, page, slot), slotObj(c.prefs, toPage, toSlot)))
                val (_, t) = Snap.run(c, listOf(Prefs.FILE_NAME), Guard.CHANGING_APPS) {
                    c.prefs.setHomeSlot(toPage, toSlot, values)
                    c.prefs.removeHomeSlot(page, slot)
                }
                Applied(before, JSONArray(listOf(slotObj(c.prefs, page, slot), slotObj(c.prefs, toPage, toSlot))), t)
            }
        },
    )

    override val restorers = listOf(Snap.restorer)
}

internal const val HOME_ROWS = "Home has its own rules, lockdown's Changing apps"
private const val LOCKDOWN_RULES = "follows lockdown's rules"

internal object HomeSlots {
    fun moved(count: Int, from: Int, to: Int): List<Int> {
        val order = (1..count).toMutableList()
        order.remove(from)
        order.add(to - 1, from)
        return order
    }
}

internal object AppOps : OpArea {

    fun state(context: Context): JSONObject {
        val prefs = Prefs(context)
        val apps = JSONArray()
        AppList.all(context).forEach { apps.put(hashed(AppList.obj(prefs, it))) }
        val manual = AppGroups.manual(context)
        val groups = JSONArray()
        manual.entries.groupBy({ it.value }, { it.key }).toSortedMap().forEach { (shown, keys) ->
            groups.put(JSONObject().put("name", shown).put("combined", JSONArray(keys.sorted())))
        }
        return JSONObject().put("apps", apps).put("groups", groups).put("icons", HomeLookOps.iconState(context))
    }

    private fun current(c: Ctx): JSONObject = AppList.obj(c.prefs, AppList.find(c.context, c.str("package"), c.optStr("user")))

    private fun hide(c: Ctx, hide: Boolean): Applied {
        val app = AppList.find(c.context, c.str("package"), c.optStr("user"))
        val before = AppList.obj(c.prefs, app)
        val key = "${app.pkg}|${app.user}"
        val (_, t) = Snap.run(c, listOf(Prefs.FILE_NAME), if (hide) Guard.HIDDEN_APPS else Guard.CHANGING_APPS) {
            val set = c.prefs.hiddenApps.toMutableSet()
            if (hide) set.add(key) else { set.remove(key); set.remove(app.pkg) }
            c.prefs.hiddenApps = set
        }
        return Applied(before, AppList.obj(c.prefs, app), t)
    }

    private fun rename(c: Ctx): Applied {
        val app = AppList.find(c.context, c.str("package"), null)
        val name = RowNames.clean(c.optStr("name").orEmpty()).takeIf { it != app.was }.orEmpty()
        val (_, t) = Snap.run(c, listOf(Prefs.FILE_NAME), Guard.CHANGING_APPS) { c.prefs.setAppRenameLabel(app.pkg, name) }
        RowNames.changed()
        return Applied(app.label, name.ifEmpty { app.was }, t)
    }

    private fun app(name: String) = name.trim().let { listOf(RowRef(RowLockOps.APPS, it, it)) }

    private val GROUPS_FILE = "app_groups"

    private fun groups(context: Context) = JSONObject(AppGroups.manual(context))

    override val ops = listOf(
        Op("apps.hide", { Guard.CHANGING_APPS }, ::current, locks = Locks.now { c -> app(c.str("package")) }) { c -> hide(c, true) },
        Op("apps.unhide", { Guard.HIDDEN_APPS }, ::current, locks = Locks.undo { c, _ -> app(c.str("package")) }) { c -> hide(c, false) },
        Op("apps.rename", { Guard.CHANGING_APPS }, { c -> AppList.obj(c.prefs, AppList.find(c.context, c.str("package"), null)) }, locks = Locks.both { c -> app(c.str("package")) }, apply = ::rename),
        Op("apps.combine", locks = Locks.both { c -> (c.list("names") + c.str("shown")).flatMap(::app) }) { c ->
            val shown = c.str("shown").trim()
            val names = c.list("names").map { it.trim() }.filter { it.isNotEmpty() }
            if (names.isEmpty()) AssistantRules.invalid("names is empty")
            val before = groups(c.context)
            val (_, t) = Snap.run(c, listOf(GROUPS_FILE), Guard.NONE) {
                AppGroups.setManual(c.context, AppGroups.combine(AppGroups.manual(c.context), names, shown))
            }
            Applied(before, groups(c.context), t)
        },
        Op("apps.split", locks = Locks.both { c -> app(c.str("shown")) }) { c ->
            val shown = c.str("shown").trim()
            val manual = AppGroups.manual(c.context)
            if (!AppGroups.isCombined(manual, shown)) AssistantRules.missing("$shown isn't a combined app.")
            val before = groups(c.context)
            val (_, t) = Snap.run(c, listOf(GROUPS_FILE), Guard.NONE) { AppGroups.setManual(c.context, AppGroups.split(manual, shown)) }
            Applied(before, groups(c.context), t)
        },
    )

    override val restorers = listOf(Snap.restorer)
}

internal object LimitOps : OpArea {

    private const val KIND = "limit"

    fun obj(context: Context, prefs: Prefs, pkg: String): JSONObject {
        val rule = Limits.rule(prefs, pkg)
        return JSONObject()
            .put("id", pkg)
            .put("package", pkg)
            .put("label", AppList.label(context, pkg))
            .put("minutes", JSONArray(rule.minutes))
            .put("opens", JSONArray(rule.opens))
            .put("gentle", rule.gentle)
            .put("paused", pkg in prefs.pausedApps)
            .put("useFor", pkg in prefs.useForApps)
    }

    fun state(context: Context): JSONObject {
        val prefs = Prefs(context)
        val pkgs = (Limits.rules(prefs).keys + prefs.pausedApps + prefs.useForApps).toSortedSet()
        return JSONObject().put("limits", JSONArray(pkgs.map { hashed(obj(context, prefs, it)) }))
    }

    data class Limit(val rule: Limits.Rule, val paused: Boolean, val useFor: Boolean) {
        fun json(): JSONObject = JSONObject().put("minutes", JSONArray(rule.minutes)).put("opens", JSONArray(rule.opens))
            .put("gentle", rule.gentle).put("paused", paused).put("useFor", useFor)

        companion object {
            fun of(o: JSONObject): Limit {
                fun ints(name: String) = o.optJSONArray(name)?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: List(7) { 0 }
                return Limit(Limits.Rule(ints("minutes"), ints("opens"), o.optBoolean("gentle")), o.optBoolean("paused"), o.optBoolean("useFor"))
            }
        }
    }

    fun removed(old: Limit) = old.copy(rule = Limits.Rule())

    fun loosens(old: Limit, new: Limit) = Limits.loosens(old.rule, new.rule) || (old.paused && !new.paused) || (old.useFor && !new.useFor)

    fun days(values: List<String>?, name: String): List<Int>? {
        values ?: return null
        val ints = values.map { it.trim().toIntOrNull()?.takeIf { n -> n >= 0 } ?: AssistantRules.invalid("$name must be whole numbers, 0 or more") }
        return when (ints.size) {
            1 -> List(7) { ints[0] }
            7 -> ints
            else -> AssistantRules.invalid("$name takes one number for every day, or seven from Monday")
        }
    }

    private fun limit(prefs: Prefs, pkg: String) = Limit(Limits.rule(prefs, pkg), pkg in prefs.pausedApps, pkg in prefs.useForApps)

    private fun write(prefs: Prefs, pkg: String, l: Limit) {
        Limits.setRule(prefs, pkg, l.rule)
        prefs.pausedApps = if (l.paused) prefs.pausedApps + pkg else prefs.pausedApps - pkg
        prefs.useForApps = if (l.useFor) prefs.useForApps + pkg else prefs.useForApps - pkg
    }

    private fun change(c: Ctx, wanted: (Limit) -> Limit): Applied {
        val pkg = c.str("package")
        val old = limit(c.prefs, pkg)
        val new = wanted(old)
        if (new == old) return Applied(old.json(), new.json())
        write(c.prefs, pkg, new)
        val reverse = if (loosens(new, old)) Guard.LOOSENS else Guard.NONE
        val t = Tombstones.put(c.context, KIND, JSONObject().put("guard", reverse.name).put("package", pkg).put("b", old.json()).put("a", new.json()))
        return Applied(old.json(), new.json(), t)
    }

    private fun wanted(c: Ctx, old: Limit): Limit {
        val minutes = days(c.optList("minutes"), "minutes")
        val opens = days(c.optList("opens"), "opens")
        val gentle = c.optBool("gentle")
        return old.copy(rule = Limits.Rule(minutes ?: old.rule.minutes, opens ?: old.rule.opens, gentle ?: old.rule.gentle))
    }

    private fun pauses(c: Ctx, old: Limit) = old.copy(paused = c.optBool("pause") ?: old.paused, useFor = c.optBool("useFor") ?: old.useFor)

    private fun app(c: Ctx): JSONObject = runCatching { AppList.obj(c.prefs, AppList.find(c.context, c.str("package"), c.optStr("user"))) }
        .getOrElse { JSONObject().put("package", c.str("package")) }

    override val ops = listOf(
        Op("limits.set", { c -> val old = limit(c.prefs, c.str("package")); if (loosens(old, wanted(c, old))) Guard.LOOSENS else Guard.NONE }, ::app, locks = Locks.none(LOCKDOWN_RULES)) { c ->
            change(c) { wanted(c, it) }
        },
        Op("limits.remove", { c -> val old = limit(c.prefs, c.str("package")); if (loosens(old, removed(old))) Guard.LOOSENS else Guard.NONE }, ::app, locks = Locks.none(LOCKDOWN_RULES)) { c ->
            change(c, ::removed)
        },
        Op("pauses.set", { c -> val old = limit(c.prefs, c.str("package")); if (loosens(old, pauses(c, old))) Guard.LOOSENS else Guard.NONE }, ::app, locks = Locks.none(LOCKDOWN_RULES)) { c ->
            change(c) { pauses(c, it) }
        },
    )

    override val restorers = listOf(
        Restorer(KIND, ::storedGuard) { c, data ->
            val pkg = data.optString("package")
            val now = limit(c.prefs, pkg)
            if (now != Limit.of(data.getJSONObject("a"))) AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)
            val back = Limit.of(data.getJSONObject("b"))
            write(c.prefs, pkg, back)
            back.json()
        },
    )
}

internal object LockdownPlaceOps : OpArea {

    private fun place(c: Ctx): Int {
        val id = c.int("place")
        Places.place(c.context, id) ?: AssistantRules.missing("That place isn't on the phone.")
        return id
    }

    private fun change(c: Ctx, add: Boolean): Applied {
        val id = place(c)
        val before = id in c.prefs.lockdownPlaces
        val (_, t) = Snap.run(c, listOf(Prefs.FILE_NAME), if (add) Guard.LOOSENS else Guard.NONE) {
            c.prefs.lockdownPlaces = if (add) c.prefs.lockdownPlaces + id else c.prefs.lockdownPlaces - id
        }
        return Applied(before, id in c.prefs.lockdownPlaces, t)
    }

    private fun current(c: Ctx): Any? = Places.place(c.context, c.int("place"))?.let { PlaceState.obj(c.context, c.prefs, it) }

    override val ops = listOf(
        Op("lockdown.places.add", current = ::current, locks = Locks.none(LOCKDOWN_RULES)) { c -> change(c, true) },
        Op("lockdown.places.remove", { Guard.LOOSENS }, ::current, locks = Locks.none(LOCKDOWN_RULES)) { c -> change(c, false) },
    )

    override val restorers = listOf(Snap.restorer)
}

internal object PlaceState {

    fun obj(context: Context, prefs: Prefs, p: app.olauncher.helper.PlaceMath.Place): JSONObject = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("icon", p.icon)
        .put("colour", p.color)
        .put("lat", p.lat ?: JSONObject.NULL)
        .put("lon", p.lon ?: JSONObject.NULL)
        .put("range", p.range)
        .put("wifi", JSONArray(p.ssids.sorted()))
        .put("tag", p.tag?.name?.lowercase() ?: JSONObject.NULL)
        .apply { if (p.id in prefs.lockdownPlaces) put("lockdown", true) }
}

internal object DefensiveState {
    fun state(context: Context): JSONObject = JSONObject()
        .put("on", DefensiveStore.on(context))
        .put("habits", JSONArray(DefensiveStore.habits(context).map { it.id }.sorted()))
        .put("shoppingApps", JSONArray(DefensiveStore.shopApps(context).sorted()))
        .put("suggestion", DefensiveStore.suggestion(context) ?: JSONObject.NULL)
}
