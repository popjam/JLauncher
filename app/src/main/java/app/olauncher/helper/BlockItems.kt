package app.olauncher.helper

import org.json.JSONObject

/**
 * What lockdown blocks: one list of apps and websites, each with a switch for every device (phone, Mac,
 * TV), so an item can be blocked on some devices and not others. Each device blocks the items switched
 * on for it that it can (the TV has apps only). The list is shared with the Mac and either side can
 * change it; the TV (through the PC) only reads what the phone works out for it.
 *
 * An app is known by its name, so the same app on both (Discord on the phone and on the Mac) is one
 * item with the phone's package and the Mac's bundle id. Each switch keeps the time it was last changed,
 * and when two copies of the list meet, each switch takes the later change. Items are never deleted;
 * one off everywhere doesn't show.
 */
object BlockItems {

    enum class Kind { APP, SITE }

    data class Item(
        val kind: Kind,
        /** The site's host, or the app's name */
        val name: String,
        /** The app's package on the phone, if it's there */
        val pkg: String? = null,
        /** The app's bundle id on the Mac, if it's there */
        val bundle: String? = null,
        val phone: Boolean = false,
        val phoneAt: Long = 0,
        val mac: Boolean = false,
        val macAt: Long = 0,
        /** The app's name on the TV, if it's there */
        val tvName: String? = null,
        val tv: Boolean = false,
        val tvAt: Long = 0,
        /** Hardcore on each device: still blocked there during a break. Changes with its device's switch, sharing its time. */
        val phoneHard: Boolean = false,
        val macHard: Boolean = false,
        val tvHard: Boolean = false,
    ) {
        val id get() = idFor(kind, name)
        val shown get() = blocked(this)

        /** Whether it's blocked on [device], and hardcore there */
        fun on(device: Lockdown.Device) = when (device) {
            Lockdown.Device.PHONE -> phone
            Lockdown.Device.MAC -> mac
            Lockdown.Device.TV -> tv
        }

        fun hard(device: Lockdown.Device) = on(device) && when (device) {
            Lockdown.Device.PHONE -> phoneHard
            Lockdown.Device.MAC -> macHard
            Lockdown.Device.TV -> tvHard
        }

        /** Whether it can be blocked on the phone, the Mac: sites anywhere, apps where they are */
        val onPhone get() = kind == Kind.SITE || pkg != null
        val onMac get() = kind == Kind.SITE || bundle != null
        val onTv get() = kind == Kind.APP && tvName != null

        fun json(): JSONObject = JSONObject().put("k", if (kind == Kind.APP) "app" else "site").put("n", name)
            .put("p", pkg ?: "").put("m", bundle ?: "").put("ph", phone).put("tph", phoneAt).put("mc", mac).put("tmc", macAt)
            .put("t", tvName ?: "").put("tv", tv).put("ttv", tvAt)
            .put("hph", phoneHard).put("hmc", macHard).put("htv", tvHard)
    }

    fun fromJson(o: JSONObject): Item? {
        val name = o.optString("n").ifEmpty { return null }
        return Item(
            kind = if (o.optString("k") == "app") Kind.APP else Kind.SITE,
            name = name,
            pkg = o.optString("p").ifEmpty { null },
            bundle = o.optString("m").ifEmpty { null },
            phone = o.optBoolean("ph"), phoneAt = o.optLong("tph"),
            mac = o.optBoolean("mc"), macAt = o.optLong("tmc"),
            tvName = o.optString("t").ifEmpty { null }, tv = o.optBoolean("tv"), tvAt = o.optLong("ttv"),
            phoneHard = o.optBoolean("hph"), macHard = o.optBoolean("hmc"), tvHard = o.optBoolean("htv"),
        )
    }

    private val bracketed = Regex("""\([^)]*\)""")
    private val channel = Regex("""\s+(beta|alpha|preview|nightly|canary|insiders)$""", RegexOption.IGNORE_CASE)

    fun key(name: String): String {
        val plain = name.replace(bracketed, " ").trim().replace(channel, "")
        val k = plain.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { name.lowercase().filter { it.isLetterOrDigit() } }
        return SAME_NAME[k] ?: k
    }

    private val SAME_NAME = mapOf("t3mod" to "t3code")

    val MAC_PAIRS = mapOf("com.t3tools.t3code" to "com.t3tools.t3mod")

    /**
     * The item's key in the shared database, which can't have . $ # [ ] / in it: "s_reddit,com" or
     * "a_discord".
     */
    fun idFor(kind: Kind, name: String): String = when (kind) {
        Kind.SITE -> "s_" + name.lowercase().map { c -> if (c in ".$#[]/%") ',' else c }.joinToString("")
        Kind.APP -> "a_" + key(name).ifEmpty { "x" + name.hashCode().toUInt().toString(16) }
    }

    /** Two copies of one item together: each switch from the later change, and whatever's known of the app on each device */
    fun merge(a: Item, b: Item): Item {
        val phone = if (b.phoneAt > a.phoneAt) b else a
        val mac = if (b.macAt > a.macAt) b else a
        val tv = if (b.tvAt > a.tvAt) b else a
        return a.copy(
            tvName = a.tvName ?: b.tvName,
            tv = tv.tv, tvAt = tv.tvAt, tvHard = tv.tvHard,
            name = mergedName(a, b),
            pkg = a.pkg ?: b.pkg,
            bundle = a.bundle ?: b.bundle,
            phone = phone.phone, phoneAt = phone.phoneAt, phoneHard = phone.phoneHard,
            mac = mac.mac, macAt = mac.macAt, macHard = mac.macHard,
        )
    }

    /**
     * The name two copies of one app go by, the same whichever comes first so the devices agree: the
     * phone's, as it's the one shown there; else the longer; else the first alphabetically.
     */
    private fun mergedName(a: Item, b: Item): String = when {
        a.kind != Kind.APP || a.name == b.name -> a.name
        (a.pkg != null) != (b.pkg != null) -> if (a.pkg != null) a.name else b.name
        a.name.length != b.name.length -> if (a.name.length > b.name.length) a.name else b.name
        else -> minOf(a.name, b.name)
    }

    /** Two copies of the list together */
    fun mergeAll(a: Map<String, Item>, b: Map<String, Item>): Map<String, Item> =
        (a.keys + b.keys).associateWith { id ->
            val x = a[id]
            val y = b[id]
            if (x != null && y != null) merge(x, y) else (x ?: y)!!
        }

    fun withFields(items: Map<String, Item>, key: String, fields: JSONObject): Map<String, Item> {
        val o = items[key]?.json() ?: JSONObject()
        fields.keys().forEach { o.put(it, fields.get(it)) }
        val item = fromJson(o) ?: return items
        return items + (key to item)
    }

    fun encode(items: Map<String, Item>): String = JSONObject().apply { items.forEach { (id, item) -> put(id, item.json()) } }.toString()

    /**
     * A list from its JSON. Copies of one app kept under different keys (from before [key] knew they're the same) become one.
     * The last list read is kept, by the string it came from, as it's read on every app opened and every page drawn.
     */
    fun decode(text: String?): Map<String, Item> = if (text == null) emptyMap() else view(text).items

    /** A list read from [text], with what the phone reads of it worked out once (see [decode]) */
    class View(val items: Map<String, Item>) {
        val matched: Map<String, Item> by lazy { matched(items) }
        val phoneApps: Set<String> by lazy { phoneApps(matched) }
        val phoneHardApps: Set<String> by lazy { phoneHardApps(matched) }
        val phoneSites: Set<String> by lazy { phoneSites(matched) }
    }

    private class Cached(val text: String, val view: View)

    @Volatile private var cached: Cached? = null

    /** [text] read, from the last read when it's the very same string */
    fun view(text: String): View {
        cached?.let { if (it.text === text) return it.view }
        return View(decodeFresh(text)).also { cached = Cached(text, it) }
    }

    /** A list from its JSON, read afresh (one pass: each item's key is worked out once) */
    internal fun decodeFresh(text: String): Map<String, Item> = runCatching {
        val o = JSONObject(text)
        val out = LinkedHashMap<String, Item>()
        o.keys().asSequence().sorted().forEach { key ->
            val item = o.optJSONObject(key)?.let(::fromJson) ?: return@forEach
            val id = item.id
            out[id] = out[id]?.let { merge(it, item) } ?: item
        }
        out as Map<String, Item>
    }.getOrDefault(emptyMap())

    /** Only the items kept under their own key: what the database really has at each item's key */
    fun decodeExact(text: String?): Map<String, Item> = runCatching {
        val o = JSONObject(text ?: return emptyMap())
        o.keys().asSequence().mapNotNull { id -> o.optJSONObject(id)?.let(::fromJson)?.takeIf { it.id == id }?.let { id to it } }.toMap()
    }.getOrDefault(emptyMap())

    /** The keys that aren't their item's key any more, to delete once the item is saved under its own */
    fun staleKeys(text: String?): Set<String> = runCatching {
        val o = JSONObject(text ?: return emptySet())
        o.keys().asSequence().filter { id -> o.optJSONObject(id)?.let(::fromJson)?.let { it.id != id } ?: false }.toSet()
    }.getOrDefault(emptySet())

    /**
     * [items] with [name] switched [on] for the phone and/or Mac at [now]; an app can be given its
     * package or bundle id at the same time.
     */
    fun set(items: Map<String, Item>, kind: Kind, name: String, phone: Boolean?, mac: Boolean?, now: Long,
            pkg: String? = null, bundle: String? = null, tv: Boolean? = null, tvName: String? = null): Map<String, Item> {
        val id = idFor(kind, name)
        val old = items[id] ?: Item(kind, name)
        var item = old.copy(pkg = old.pkg ?: pkg, bundle = old.bundle ?: bundle, tvName = old.tvName ?: tvName)
        // Switching a device off takes hardcore with it
        if (phone != null && phone != old.phone) item = item.copy(phone = phone, phoneAt = now, phoneHard = phone && old.phoneHard)
        if (mac != null && mac != old.mac) item = item.copy(mac = mac, macAt = now, macHard = mac && old.macHard)
        if (tv != null && tv != old.tv) item = item.copy(tv = tv, tvAt = now, tvHard = tv && old.tvHard)
        return items + (id to item)
    }

    /**
     * [items] with [name] set on [device] to [state]: off, blocked, or hardcore (blocked even on breaks),
     * at [now]. An app can be given its package, bundle id or TV name at the same time.
     */
    fun setState(items: Map<String, Item>, kind: Kind, name: String, device: Lockdown.Device, state: State, now: Long,
                 pkg: String? = null, bundle: String? = null, tvName: String? = null): Map<String, Item> {
        val id = idFor(kind, name)
        val old = items[id] ?: Item(kind, name)
        if (state(old, device) == state) return items + (id to old.copy(pkg = old.pkg ?: pkg, bundle = old.bundle ?: bundle, tvName = old.tvName ?: tvName))
        return items + (id to stamped(old.copy(pkg = old.pkg ?: pkg, bundle = old.bundle ?: bundle, tvName = old.tvName ?: tvName), device, state, now))
    }

    fun stamped(item: Item, device: Lockdown.Device, state: State, now: Long): Item {
        val on = state != State.OFF
        val hard = state == State.HARD
        return when (device) {
            Lockdown.Device.PHONE -> item.copy(phone = on, phoneHard = hard, phoneAt = now)
            Lockdown.Device.MAC -> item.copy(mac = on, macHard = hard, macAt = now)
            Lockdown.Device.TV -> item.copy(tv = on, tvHard = hard, tvAt = now)
        }
    }

    /** How an item is blocked on a device */
    enum class State { OFF, ON, HARD }

    fun state(item: Item?, device: Lockdown.Device): State = when {
        item == null || !item.on(device) -> State.OFF
        item.hard(device) -> State.HARD
        else -> State.ON
    }

    /** Whether going from [old] to [new] loosens lockdown: anything less strict (hardcore to blocked, blocked to off) */
    fun loosens(old: State, new: State) = new.ordinal < old.ordinal

    /** The phone's apps and sites blocked even on breaks; the TV's apps by their names there */
    fun phoneHardApps(items: Map<String, Item>) = items.values.filter { it.kind == Kind.APP && it.hard(Lockdown.Device.PHONE) && it.pkg != null }.mapNotNull { it.pkg }.toSet()
    fun phoneHardSites(items: Map<String, Item>) = items.values.filter { it.kind == Kind.SITE && it.hard(Lockdown.Device.PHONE) }.map { it.name }.toSet()
    fun tvHardApps(items: Map<String, Item>) = items.values.filter { it.kind == Kind.APP && it.hard(Lockdown.Device.TV) && it.tvName != null }.mapNotNull { it.tvName }.toSet()

    /** The phone's blocked apps and sites */
    fun phoneApps(items: Map<String, Item>) = items.values.filter { it.kind == Kind.APP && it.phone && it.pkg != null }.mapNotNull { it.pkg }.toSet()
    fun phoneSites(items: Map<String, Item>) = items.values.filter { it.kind == Kind.SITE && it.phone }.map { it.name }.toSet()
    fun macApps(items: Map<String, Item>) = items.values.filter { it.kind == Kind.APP && it.mac && it.bundle != null }.mapNotNull { it.bundle }.toSet()
    fun macSites(items: Map<String, Item>) = items.values.filter { it.kind == Kind.SITE && it.mac }.map { it.name }.toSet()
    /** The TV's blocked apps, by their names there */
    fun tvApps(items: Map<String, Item>) = items.values.filter { it.kind == Kind.APP && it.tv && it.tvName != null }.mapNotNull { it.tvName }.toSet()

    /**
     * [items] with [name] blocked or not ([on]) on every device at [now], each blocking it where it
     * can. An app can be given its package, bundle id or TV name at the same time.
     */
    fun block(items: Map<String, Item>, kind: Kind, name: String, on: Boolean, now: Long,
              pkg: String? = null, bundle: String? = null, tvName: String? = null): Map<String, Item> =
        set(items, kind, name, phone = on, mac = on, now = now, pkg = pkg, bundle = bundle, tv = on, tvName = tvName)

    /** Whether [item] is blocked on any device */
    fun blocked(item: Item): Boolean = item.phone || item.mac || item.tv

    /** What each device blocks: each item's own switch for it, where the device can block it */
    fun matched(items: Map<String, Item>): Map<String, Item> = items.mapValues { (_, it) ->
        it.copy(phone = it.phone && it.onPhone, mac = it.mac && it.onMac, tv = it.tv && it.onTv,
            phoneHard = it.phoneHard && it.phone && it.onPhone, macHard = it.macHard && it.mac && it.onMac, tvHard = it.tvHard && it.tv && it.onTv)
    }

    /**
     * A list from before each device had its own switch, as it blocked then: an item blocked as its
     * latest change left it was blocked on every device, so every switch is set that way at [now]
     * (switches already right keep their time).
     */
    fun perDevice(items: Map<String, Item>, now: Long): Map<String, Item> = items.mapValues { (_, it) ->
        val latest = maxOf(it.phoneAt, it.macAt, it.tvAt)
        val on = (it.phone && it.phoneAt == latest) || (it.mac && it.macAt == latest) || (it.tv && it.tvAt == latest)
        it.copy(
            phone = on, phoneAt = if (it.phone != on) now else it.phoneAt,
            mac = on, macAt = if (it.mac != on) now else it.macAt,
            tv = on, tvAt = if (it.tv != on) now else it.tvAt,
        )
    }

    fun known(items: Map<String, Item>, macApps: Map<String, String>, tvApps: Collection<String>): Map<String, Item> {
        val bundles = macApps.entries.associate { (bundle, name) -> key(name) to bundle }
        val tv = tvApps.associateBy { key(it) }
        return items.mapValues { (_, it) ->
            if (it.kind != Kind.APP) it
            else it.copy(bundle = it.bundle ?: bundles[key(it.name)] ?: it.pkg?.takeIf { pkg -> pkg in macApps } ?: it.pkg?.let { pkg -> MAC_PAIRS[pkg] },
                tvName = it.tvName ?: tv[key(it.name)] ?: Limits.tvName(it.pkg)?.let { n -> tv[key(n)] })
        }
    }

    /** [known], then [matched]: what each device blocks */
    fun effective(items: Map<String, Item>, macApps: Map<String, String>, tvApps: Collection<String>): Map<String, Item> =
        matched(known(items, macApps, tvApps))

    /** The items whose copy in [remote] isn't the same as in [local], to send */
    fun changed(local: Map<String, Item>, remote: Map<String, Item>): Map<String, Item> =
        local.filter { (id, item) -> remote[id] != item }
}
