package app.olauncher.assistant

import android.content.Context
import app.olauncher.assistant.AssistantRules.Guard
import app.olauncher.data.Prefs
import app.olauncher.helper.ItemIcons
import app.olauncher.helper.MoneyAlerts.Direction
import app.olauncher.helper.MoneyMoves
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.Spending
import app.olauncher.helper.Subscriptions
import app.olauncher.ui.SuggestedPlaces
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal object PlaceOps : OpArea {

    private const val KIND = "place"
    private const val UNDISMISS = "undismiss"
    private const val HISTORY = "history"

    fun state(context: Context): JSONObject {
        val prefs = Prefs(context)
        val places = JSONArray(Places.all(context).map { hashed(PlaceState.obj(context, prefs, it)) })
        val suggestions = suggestions(context)
        val from = LocalDate.now().minusDays(60)
        val nights = JSONObject().apply { Places.nights(context).filterKeys { it >= from }.toSortedMap().forEach { (d, id) -> put(d.toString(), id) } }
        return JSONObject().put("places", places).put("suggestions", suggestions).put("nights", nights)
    }

    @Volatile private var suggestionsAt = 0L
    @Volatile private var suggestionsKept: JSONArray? = null

    private fun suggestions(context: Context): JSONArray {
        val now = System.currentTimeMillis()
        suggestionsKept?.let { if (AssistantRules.due(suggestionsAt, now, AssistantRules.PLACES_EVERY_MS, false).not()) return JSONArray(it.toString()) }
        val out = JSONArray(runCatching { Places.suggestions(context) }.getOrDefault(emptyList()).map {
            JSONObject().put("lat", it.lat).put("lon", it.lon).put("visits", it.visits).put("days", it.days)
        })
        suggestionsKept = out
        suggestionsAt = now
        return JSONArray(out.toString())
    }

    private fun forgetSuggestions() {
        suggestionsKept = null
    }

    private fun placeJson(p: PlaceMath.Place): JSONObject = JSONArray(PlaceMath.toJson(listOf(p))).getJSONObject(0)

    private fun fromJson(o: JSONObject): PlaceMath.Place = PlaceMath.fromJson(JSONArray().put(o).toString()).single()

    private fun place(c: Ctx): PlaceMath.Place = Places.place(c.context, c.int("place")) ?: AssistantRules.missing("That place isn't on the phone.")

    private fun current(c: Ctx): Any? = Places.place(c.context, c.int("place"))?.let { PlaceState.obj(c.context, c.prefs, it) }

    fun edited(p: PlaceMath.Place, changes: JSONObject): PlaceMath.Place {
        var out = p
        changes.keys().forEach { k ->
            fun num() = changes.optDouble(k).takeIf { !it.isNaN() } ?: AssistantRules.invalid("$k must be a number")
            out = when (k) {
                "name" -> out.copy(name = changes.text(k).trim().ifEmpty { AssistantRules.invalid("name is empty") })
                "icon" -> out.copy(icon = changes.text(k).trim().ifEmpty { AssistantRules.invalid("icon is empty") })
                "colour", "color" -> out.copy(color = changes.optInt(k))
                "range" -> out.copy(range = num().coerceIn(PlaceMath.MIN_RANGE_M, PlaceMath.MAX_RANGE_M))
                "lat" -> out.copy(lat = if (changes.isNull(k)) null else num().also { if (it < -90 || it > 90) AssistantRules.invalid("Latitude must be between -90 and 90.") })
                "lon" -> out.copy(lon = if (changes.isNull(k)) null else num().also { if (it < -180 || it > 180) AssistantRules.invalid("Longitude must be between -180 and 180.") })
                "wifi", "ssids" -> out.copy(ssids = changes.textList(k).toSet())
                "tag" -> out.copy(tag = when (changes.text(k).lowercase()) {
                    "home" -> PlaceMath.Tag.HOME
                    "work" -> PlaceMath.Tag.WORK
                    "", "none", "null" -> null
                    else -> AssistantRules.invalid("tag must be home, work or none")
                })
                else -> AssistantRules.invalid("A place has no $k to change (name, icon, colour, range, lat, lon, wifi, tag).")
            }
        }
        if ((out.lat == null) != (out.lon == null)) AssistantRules.invalid("Give latitude and longitude together.")
        return out
    }

    private fun tomb(c: Ctx, id: Int, b: PlaceMath.Place?, a: PlaceMath.Place?, extra: JSONObject.() -> Unit = {}) = Tombstones.put(c.context, KIND,
        JSONObject().put("id", id).put("b", b?.let(::placeJson) ?: JSONObject.NULL).put("a", a?.let(::placeJson) ?: JSONObject.NULL).apply(extra))

    private fun moved(a: PlaceMath.Place, b: PlaceMath.Place) = a.lat != b.lat || a.lon != b.lon || a.range != b.range || a.ssids != b.ssids

    private fun moved(data: JSONObject): Boolean {
        val b = data.optJSONObject("b")?.let(::fromJson) ?: return false
        val a = data.optJSONObject("a")?.let(::fromJson) ?: return false
        return moved(a, b)
    }

    private fun editGuard(c: Ctx): Guard {
        if (c.int("place") !in c.prefs.lockdownPlaces) return Guard.NONE
        val old = Places.place(c.context, c.int("place")) ?: return Guard.NONE
        return if (moved(old, edited(old, c.obj("changes")))) Guard.LOOSENS else Guard.NONE
    }

    private fun row(p: PlaceMath.Place) = RowRef(ListOps.PLACES, p.id.toString(), p.name)

    private fun made(a: Applied) = (a.after as? JSONObject)?.let { listOf(RowRef(ListOps.PLACES, it.getInt("id").toString(), it.getString("name"))) }.orEmpty()

    private fun suggested(c: Ctx) = listOf(RowRef(RowLockOps.SUGGESTED,
        SuggestedPlaces.keyOf(Places.Suggestion(c.double("lat"), c.double("lon"), emptySet(), 0, 0, 0L, 0L)), "That suggested place"))

    override val ops = listOf(
        Op("places.add", locks = Locks.undo { _, a -> made(a) }) { c ->
            val lat = c.optDouble("lat")
            val lon = c.optDouble("lon")
            if ((lat == null) != (lon == null)) AssistantRules.invalid("Give latitude and longitude together.")
            val name = c.str("name").trim()
            val wifi = c.optList("wifi").orEmpty().toSet()
            val p = Places.create(c.context, name, lat, lon, c.optDouble("range") ?: PlaceMath.DEFAULT_RANGE_M, ssids = wifi)
            forgetSuggestions()
            Applied(null, PlaceState.obj(c.context, c.prefs, p), tomb(c, p.id, null, p))
        },
        Op("places.edit", ::editGuard, current = ::current, locks = Locks.both { c -> if (c.obj("changes").let { it.has("name") || it.has("icon") }) listOf(row(place(c))) else emptyList() }) { c ->
            val old = place(c)
            val new = edited(old, c.obj("changes"))
            if (new == old) return@Op Applied(PlaceState.obj(c.context, c.prefs, old), PlaceState.obj(c.context, c.prefs, new))
            Places.update(c.context, new)
            Applied(PlaceState.obj(c.context, c.prefs, old), PlaceState.obj(c.context, c.prefs, new), tomb(c, old.id, old, new))
        },
        Op("places.delete", { c -> if (c.int("place") in c.prefs.lockdownPlaces) Guard.LOOSENS else Guard.NONE }, ::current, locks = Locks.now { c -> listOf(row(place(c))) }) { c ->
            val old = place(c)
            val nights = JSONObject().apply { Places.nights(c.context).filterValues { it == old.id }.forEach { (d, id) -> put(d.toString(), id) } }
            val before = PlaceState.obj(c.context, c.prefs, old)
            val at = System.currentTimeMillis()
            val spans = JSONArray(Social.spans(c.context, old.id).map { (start, end) -> JSONArray().put(start).put(minOf(end, at)) })
            val former = Places.formerHomes(c.context)[old.id]
            Places.remove(c.context, old.id)
            forgetSuggestions()
            Applied(before, null, tomb(c, old.id, old, null) {
                put("nights", nights)
                put("spans", spans)
                put("formerHome", former ?: JSONObject.NULL)
            })
        },
        Op("places.night.set", locks = Locks.none("records where a night was spent")) { c ->
            val date = runCatching { LocalDate.parse(c.str("date")) }.getOrNull() ?: AssistantRules.invalid("date must be YYYY-MM-DD")
            val id = c.optInt("place")
            if (id != null && id != Places.NOWHERE && Places.place(c.context, id) == null) AssistantRules.missing("That place isn't on the phone.")
            val before = Places.nights(c.context)[date]
            val (_, t) = Snap.run(c, listOf(Places.PREFS), Guard.NONE) { Places.setNight(c.context, date, id) }
            Applied(before, Places.nights(c.context)[date], t)
        },
        Op("places.suggestion.dismiss", locks = Locks.both(::suggested)) { c ->
            val lat = c.double("lat")
            val lon = c.double("lon")
            Places.dismiss(c.context, Places.Suggestion(lat, lon, emptySet(), 0, 0, 0L, 0L))
            forgetSuggestions()
            Applied(null, jsonOf("lat" to lat, "lon" to lon), Tombstones.put(c.context, UNDISMISS, jsonOf("lat" to lat, "lon" to lon)))
        },
        Op("places.history.delete", locks = Locks.none("no row of its own")) { c ->
            val old = Places.history(c.context)
            Places.deleteHistory(c.context)
            forgetSuggestions()
            Applied(null, null, Tombstones.put(c.context, HISTORY, old))
        },
    )

    override val restorers = listOf(
        Restorer(KIND, { c, data -> if (data.optInt("id") in c.prefs.lockdownPlaces && (data.isNull("b") || moved(data))) Guard.LOOSENS else Guard.NONE }) { c, data ->
            forgetSuggestions()
            val id = data.getInt("id")
            val a = data.optJSONObject("a")?.let(::fromJson)
            val b = data.optJSONObject("b")?.let(::fromJson)
            if (Places.place(c.context, id) != a) AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)
            when {
                b == null -> Places.remove(c.context, id)
                a == null -> {
                    Places.putBack(c.context, b)
                    data.optJSONObject("nights")?.let { n -> n.keys().forEach { d -> Places.setNight(c.context, LocalDate.parse(d), n.getInt(d)) } }
                    data.optJSONArray("spans")?.let { a ->
                        for (i in 0 until a.length()) a.optJSONArray(i)?.let { span -> Social.paint(c.context, span.getLong(0), span.getLong(1), Social.OUT, id) }
                    }
                    if (data.has("spans")) Places.setFormerHome(c.context, id, if (data.isNull("formerHome")) null else data.optLong("formerHome"))
                    val lat = b.lat
                    val lon = b.lon
                    if (lat != null && lon != null) Places.undismiss(c.context, lat, lon)
                }
                else -> Places.update(c.context, b)
            }
            b?.let { PlaceState.obj(c.context, c.prefs, it) }
        },
        Restorer(UNDISMISS) { c, data -> Places.undismiss(c.context, data.getDouble("lat"), data.getDouble("lon")).also { forgetSuggestions() } },
        Restorer(HISTORY) { c, data -> Places.putHistoryBack(c.context, data).also { forgetSuggestions() } },
        Snap.restorer,
    )
}

internal object MoneyOps : OpArea {

    private const val PURCHASE = "purchase"
    private const val MARK = "purchaseMark"
    private const val GROUP = "groupRule"
    private const val SPENDING = "spending"
    private const val MOVE = "moneyMove"

    fun id(p: Spending.Purchase) = "${p.key}@${p.time}"

    fun obj(p: Spending.Purchase): JSONObject = JSONObject()
        .put("id", id(p))
        .put("name", "${p.merchant} ${ListMoney.text(p.cents)} ${p.date}")
        .put("shop", p.brand)
        .put("merchant", p.merchant)
        .put("category", p.category ?: JSONObject.NULL)
        .put("cents", p.cents)
        .put("date", p.date.toString())
        .put("essential", p.essential)
        .put("manual", p.manual)

    fun state(context: Context): JSONObject {
        val all = Spending.purchases(context)
        val from = LocalDate.now().minusDays(90)
        val purchases = JSONArray(all.filter { it.date >= from }.take(400).map { hashed(obj(it)) })
        val shops = JSONArray(all.groupBy { it.brand }.toSortedMap().map { (brand, list) ->
            JSONObject().put("name", brand).put("merchants", JSONArray(list.map { it.merchant }.distinct().sorted()))
        })
        val groups = JSONArray(Spending.groupRules(context).toSortedMap().map { (g, e) -> JSONObject().put("name", g).put("essential", e) })
        val subs = JSONArray(runCatching { Subscriptions.all(context) }.getOrDefault(emptyList()).map {
            JSONObject().put("merchant", it.merchant).put("period", it.period.name.lowercase()).put("cents", it.cents).put("byHand", it.byHand)
        })
        return JSONObject().put("purchases", purchases).put("shops", shops).put("groups", groups).put("subscriptions", subs)
            .put("weekLimitCents", Spending.weekLimitCents(context)).also { moves(context, from, it) }
    }

    fun moveObj(m: MoneyMoves.Move): JSONObject = JSONObject()
        .put("id", m.id)
        .put("name", listOfNotNull(m.who ?: m.kind, ListMoney.text(m.cents), m.direction.id, m.date).joinToString(" "))
        .put("direction", m.direction.id)
        .put("kind", m.kind ?: JSONObject.NULL)
        .put("who", m.who ?: JSONObject.NULL)
        .put("cents", m.cents)
        .put("date", m.date.toString())
        .put("time", m.time)
        .put("manual", m.manual)
        .put("corrected", m.edited)
        .apply { if (m.direction == Direction.UNKNOWN) put("text", m.text) }

    private fun moves(context: Context, from: LocalDate, out: JSONObject) {
        val (unknown, known) = MoneyMoves.all(context).filter { it.date >= from }.partition { it.direction == Direction.UNKNOWN }
        out.put("moves", JSONArray(known.take(MAX_MOVES).map { hashed(moveObj(it)) }))
        out.put("unrecognised", JSONArray(unknown.map { hashed(moveObj(it)) }))
    }

    private fun move(c: Ctx) = MoneyMoves.find(c.context, c.str("move")) ?: AssistantRules.missing("That isn't on the phone any more.")

    private fun currentMove(c: Ctx): Any? = MoneyMoves.find(c.context, c.str("move"))?.let(::moveObj)

    fun direction(text: String): Direction = Direction.of(text)?.takeIf { it == Direction.IN || it == Direction.SENT || it == Direction.OWN }
        ?: AssistantRules.invalid("direction must be in, sent or own")

    private fun moveTomb(c: Ctx, id: String, before: MoneyMoves.Move?) = Tombstones.put(c.context, MOVE, JSONObject().put("id", id)
        .put("b", before?.json() ?: JSONObject.NULL).put("a", MoneyMoves.stored(c.context, id)?.json() ?: JSONObject.NULL))

    private fun positive(cents: Long) = cents.also { if (it <= 0) AssistantRules.invalid("The amount must be more than zero.") }

    private fun editMove(c: Ctx): Applied {
        val old = move(c)
        val changes = c.obj("changes")
        changes.keys().forEach { if (it !in MOVE_FIELDS) AssistantRules.invalid("There's no $it to change (${MOVE_FIELDS.joinToString()}).") }
        fun text(name: String) = if (changes.has(name)) changes.text(name) else null
        val new = MoneyMoves.edit(c.context, old.id, text("direction")?.let(::direction),
            if (changes.has("cents")) positive(changes.optLong("cents")) else null, text("who"), text("kind")) ?: AssistantRules.missing("That isn't on the phone any more.")
        return Applied(moveObj(old), hashed(moveObj(new)), moveTomb(c, old.id, old))
    }

    private fun purchase(c: Ctx): Spending.Purchase {
        val id = c.str("purchase")
        return Spending.purchases(c.context).firstOrNull { id(it) == id } ?: AssistantRules.missing("That purchase isn't on the phone (purchases are kept for a while only).")
    }

    private fun current(c: Ctx): Any? = Spending.purchases(c.context).firstOrNull { id(it) == c.str("purchase") }?.let(::obj)

    private fun raw(p: Spending.Purchase): JSONObject = JSONObject().put("time", p.time).put("cents", p.cents).put("source", p.source)
        .put("text", p.text).put("key", p.key).put("mark", p.mark ?: JSONObject.NULL).put("category", p.manualCategory ?: JSONObject.NULL)

    private fun fromRaw(o: JSONObject) = Spending.Purchase(o.getLong("time"), o.getLong("cents"), o.getString("source"), o.optString("text"), o.getString("key"),
        if (o.isNull("mark")) null else o.getBoolean("mark"), null, if (o.isNull("category")) null else o.optString("category"))

    private fun shopNames(c: Ctx, shop: String): List<String> = Spending.names(c.context, shop).ifEmpty { listOf(shop) }

    private fun snap(c: Ctx, block: () -> Unit): String? = Snap.run(c, listOf(SPENDING), Guard.NONE, block).second

    private fun kind(text: String) = ItemIcons.Kind.values().firstOrNull { it.key.equals(text, true) || it.name.equals(text, true) }
        ?: AssistantRules.invalid("kind must be shop, category or project")

    private fun period(text: String) = Subscriptions.Period.values().firstOrNull { it.name.equals(text, true) }
        ?: AssistantRules.invalid("period must be weekly, fortnightly, monthly or yearly")

    fun essential(args: JSONObject): Boolean? = when (val v = args.opt("essential")) {
        null, JSONObject.NULL -> null
        is Boolean -> v
        is String -> when (v.trim().lowercase()) {
            "", "auto", "automatic", "null" -> null
            "true", "on", "yes" -> true
            "false", "off", "no" -> false
            else -> AssistantRules.invalid("essential must be true, false or automatic")
        }
        else -> AssistantRules.invalid("essential must be true, false or automatic")
    }

    private fun optEssential(c: Ctx) = essential(c.args)

    private fun shops(names: List<String>) = names.distinct().map { RowRef(ListOps.SHOPS, it, it) }

    private fun shop(c: Ctx) = purchase(c).let { if (it.manual) emptyList() else shops(listOf(it.brand)) }

    private fun iconRow(c: Ctx): List<RowRef> = c.str("name").let { name ->
        when (kind(c.str("kind"))) {
            ItemIcons.Kind.SHOP -> shops(listOf(name))
            ItemIcons.Kind.CATEGORY -> listOf(RowRef(ListOps.CATEGORIES, name, name))
            ItemIcons.Kind.PROJECT -> emptyList()
        }
    }

    override val ops = listOf(
        Op("money.icon.set", locks = Locks.both(::iconRow)) { c ->
            val kind = kind(c.str("kind"))
            val name = c.str("name")
            val before = ItemIcons.icon(c.context, kind, name)
            val (_, t) = Snap.run(c, listOf(ItemIcons.PREFS), Guard.NONE) { ItemIcons.set(c.context, kind, name, c.optStr("icon")?.ifBlank { null }) }
            Applied(before, ItemIcons.icon(c.context, kind, name), t)
        },
        Op("money.shop.merge", locks = Locks.both { c -> shops(c.list("shops") + c.str("into")) }) { c ->
            val into = c.str("into")
            val shops = c.list("shops")
            val names = (shops + into).flatMap { shopNames(c, it) }.distinct()
            val t = snap(c) { Spending.mergeShops(c.context, into, names) }
            Applied(JSONArray(shops), JSONArray(Spending.names(c.context, into)), t)
        },
        Op("money.shop.split", locks = Locks.both { c -> shops(listOf(c.str("shop"))) }) { c ->
            val shop = c.str("shop")
            val names = shopNames(c, shop)
            val t = snap(c) { Spending.splitShops(c.context, names) }
            Applied(JSONArray(names), null, t)
        },
        Op("money.purchase.add", locks = Locks.none(NO_PAGE)) { c ->
            val cents = c.long("cents")
            if (cents == 0L) AssistantRules.invalid("The amount can't be zero.")
            val p = Spending.addManual(c.context, cents, c.str("title").trim(), c.optStr("category"), c.optLong("time") ?: System.currentTimeMillis())
            Applied(null, obj(p), Tombstones.put(c.context, PURCHASE, JSONObject().put("b", JSONObject.NULL).put("a", raw(p)).put("id", id(p))))
        },
        Op("money.move.add", locks = Locks.none(NO_PAGE)) { c ->
            val m = MoneyMoves.add(c.context, direction(c.str("direction")), positive(c.long("cents")), c.optStr("who"), c.optStr("kind"), c.optLong("time") ?: System.currentTimeMillis())
            Applied(null, hashed(moveObj(m)), moveTomb(c, m.id, null))
        },
        Op("money.move.edit", current = ::currentMove, locks = Locks.none(NO_PAGE), apply = ::editMove),
        Op("money.move.delete", current = ::currentMove, locks = Locks.none(NO_PAGE)) { c ->
            val m = move(c)
            MoneyMoves.delete(c.context, m.id)
            Applied(moveObj(m), null, moveTomb(c, m.id, m))
        },
        Op("money.purchase.delete", current = ::current, locks = Locks.now(::shop)) { c ->
            val p = purchase(c)
            Spending.delete(c.context, p)
            Applied(obj(p), null, Tombstones.put(c.context, PURCHASE, JSONObject().put("b", raw(p)).put("a", JSONObject.NULL).put("id", id(p))))
        },
        Op("money.purchase.essential", current = ::current, locks = Locks.both(::shop)) { c ->
            val p = purchase(c)
            val e = optEssential(c)
            Spending.setEssential(c.context, p, e)
            Applied(p.mark, e, Tombstones.put(c.context, MARK, JSONObject().put("id", id(p)).put("b", p.mark ?: JSONObject.NULL).put("a", e ?: JSONObject.NULL)))
        },
        Op("money.group.essential", locks = Locks.none("a rule for a whole group, no row of its own")) { c ->
            val g = c.str("group")
            val before = Spending.groupRules(c.context)[g]
            val e = optEssential(c)
            Spending.setGroupEssential(c.context, g, e)
            Applied(before, e, Tombstones.put(c.context, GROUP, JSONObject().put("group", g).put("b", before ?: JSONObject.NULL).put("a", e ?: JSONObject.NULL)))
        },
        Op("money.subscription.set", locks = Locks.none(NO_PAGE)) { c ->
            val m = c.str("merchant")
            val cents = c.long("cents")
            if (cents <= 0) AssistantRules.invalid("The amount must be more than zero.")
            val p = period(c.str("period"))
            Applied(null, jsonOf("merchant" to m, "cents" to cents, "period" to p.name.lowercase()), snap(c) { Subscriptions.mark(c.context, m, cents, p) })
        },
        Op("money.subscription.remove", locks = Locks.none(NO_PAGE)) { c ->
            val m = c.str("merchant")
            Applied(m, null, snap(c) { Subscriptions.remove(c.context, m) })
        },
    )

    private fun conflict(): Nothing = AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)

    private fun optBool(o: JSONObject, k: String) = if (o.isNull(k)) null else o.optBoolean(k)

    override val restorers = listOf(
        Restorer(PURCHASE) { c, data ->
            val id = data.getString("id")
            val now = Spending.purchases(c.context).firstOrNull { id(it) == id }
            if (data.isNull("b")) {
                now ?: conflict()
                Spending.delete(c.context, now)
                null
            } else {
                if (now != null) conflict()
                val p = fromRaw(data.getJSONObject("b"))
                Spending.restore(c.context, p)
                obj(p)
            }
        },
        Restorer(MOVE) { c, data ->
            val id = data.getString("id")
            val after = data.optJSONObject("a")?.let(MoneyMoves::fromJson)
            if (MoneyMoves.stored(c.context, id) != after) conflict()
            val before = data.optJSONObject("b")?.let(MoneyMoves::fromJson)
            MoneyMoves.put(c.context, id, before)
            before?.let { hashed(moveObj(it)) }
        },
        Restorer(MARK) { c, data ->
            val p = Spending.purchases(c.context).firstOrNull { id(it) == data.getString("id") } ?: conflict()
            if (p.mark != optBool(data, "a")) conflict()
            Spending.setEssential(c.context, p, optBool(data, "b"))
            optBool(data, "b")
        },
        Restorer(GROUP) { c, data ->
            val g = data.getString("group")
            if (Spending.groupRules(c.context)[g] != optBool(data, "a")) conflict()
            Spending.setGroupEssential(c.context, g, optBool(data, "b"))
            optBool(data, "b")
        },
        Snap.restorer,
    )
}

private const val MAX_MOVES = 300
private const val NO_PAGE = "has no page that can be locked"
private val MOVE_FIELDS = listOf("direction", "cents", "who", "kind")

internal object ListMoney {
    fun text(cents: Long): String = (if (cents < 0) "-" else "") + "$" + (Math.abs(cents) / 100) + "." + "%02d".format(Math.abs(cents) % 100)
}
