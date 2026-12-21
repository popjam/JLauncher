package app.olauncher.helper

import app.olauncher.ui.Style
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import app.olauncher.helper.PlaceMath.Place
import app.olauncher.helper.PlaceMath.Reading
import app.olauncher.helper.PlaceMath.Spot
import app.olauncher.helper.PlaceMath.Stay
import app.olauncher.helper.PlaceMath.Visit
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Your places, in one list: each found by its Wi-Fi (being on one of its networks, through [Social]) or
 * by where it is (a rough location from Wi-Fi and phone masts, never GPS, about every [CHECK_MS], and the
 * networks nearby). Readings at one spot make a stay; inside a place's range it counts as there from
 * when the stay began. Stays of [PlaceMath.MIN_VISIT_MS] or more are kept as visits, and somewhere
 * with an hour or more of them is suggested as a place. Everything is kept on the phone (and in backups).
 */
object Places {



    /** Somewhere worth making a place: how many visits, on how many days, how long in all, and the last one's end */
    class Suggestion(val lat: Double, val lon: Double, val nets: Set<String>, val visits: Int, val days: Int, val ms: Long, val last: Long)

    fun enabled(context: Context) = prefs(context).getBoolean(ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(ENABLED, on).apply()
        schedule(context)
        if (!on) synchronized(LOCK) { prefs(context).edit().remove(STAY).apply() }
    }

    // --- The list ---

    /** Every place, homes and work included; made from the old homes, work and named places the first time */
    fun all(context: Context): List<Place> = synchronized(LOCK) {
        val json = prefs(context).getString(ALL, null) ?: return migrate(context)
        if (json === parsedJson) return parsedPlaces
        return PlaceMath.fromJson(json).also {
            parsedJson = json
            parsedPlaces = it
        }
    }

    private var parsedJson: String? = null
    private var parsedPlaces: List<Place> = emptyList()

    fun place(context: Context, id: Int) = all(context).firstOrNull { it.id == id }

    fun homes(context: Context) = all(context).filter { it.isHome }

    fun works(context: Context) = all(context).filter { it.isWork }

    private fun save(context: Context, places: List<Place>) {
        prefs(context).edit().putString(ALL, PlaceMath.toJson(places)).apply()
    }

    /** After restoring a backup from before the one list: made again from the restored homes, work and named places */
    fun redoMigration(context: Context) = synchronized(LOCK) {
        prefs(context).edit().remove(ALL).apply()
        parsedJson = null
        parsedPlaces = emptyList()
        all(context)
        Unit
    }

    /** The list from the homes and work Social kept (with where they were learned to be) and the named places */
    private fun migrate(context: Context): List<Place> {
        val social = context.getSharedPreferences(Social.PREFS, Context.MODE_PRIVATE)
        fun old(prefix: String) = social.getString(prefix + "Ssid", null)?.let { PlaceMath.OldHome(it, social.getString(prefix + "Name", null) ?: it) }
        val homes = (0 until 2).map { old("home$it") }
        val work = old("work")
        val learned = (0..PlaceMath.WORK_ID).mapNotNull { slot ->
            prefs(context).getString(LEARNED + slot, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?.let { slot to Spot(it.getDouble("lat"), it.getDouble("lon"), nets(it)) }
        }.toMap()
        val named = prefs(context).getString(NAMED, null)?.let { runCatching { JSONArray(it) }.getOrNull() }?.let { array ->
            List(array.length()) { array.getJSONObject(it) }.mapNotNull { o ->
                runCatching { PlaceMath.OldNamed(o.getInt("id"), o.getString("name"), o.getDouble("lat"), o.getDouble("lon"), nets(o), o.getInt("color")) }.getOrNull()
            }
        }.orEmpty()
        val places = PlaceMath.migrate(homes, work, learned, named, HOME_COLORS, WORK_COLOR)
        save(context, places)
        return places
    }

    /**
     * Adds a place, with a colour no other place has. Visits already kept inside it, and the stay going
     * on now, count as there from now on.
     */
    fun create(context: Context, name: String, lat: Double?, lon: Double?, range: Double = PlaceMath.DEFAULT_RANGE_M,
               ssids: Set<String> = emptySet(), nets: Set<String> = emptySet(), tag: PlaceMath.Tag? = null, icon: String = defaultIcon(tag)): Place = synchronized(LOCK) {
        val places = all(context)
        val place = Place(PlaceMath.nextId(places, formerHomes(context).keys), name, icon, PlaceMath.newColor(COLORS, places.map { it.color }, null), lat, lon,
            range.coerceIn(PlaceMath.MIN_RANGE_M, PlaceMath.MAX_RANGE_M), ssids, nets, tag)
        save(context, places + place)
        if (tag == PlaceMath.Tag.WORK) Social.workSet(context)
        paintHistory(context, place)
        Social.check(context)
        place
    }

    private fun defaultIcon(tag: PlaceMath.Tag?) = when (tag) {
        PlaceMath.Tag.HOME -> "home"
        PlaceMath.Tag.WORK -> "work"
        null -> "place"
    }

    /** Saves changes to a place; a bigger range or new networks take in the visits now inside it too */
    fun update(context: Context, place: Place) = synchronized(LOCK) {
        val old = place(context, place.id)
        // A home no more: its time so far stays time at home
        if (old?.isHome == true && !place.isHome) addFormerHome(context, place.id)
        save(context, all(context).map { if (it.id == place.id) place else it })
        if (place.isWork && old?.isWork != true) Social.workSet(context)
        if (old == null || old.lat != place.lat || old.lon != place.lon || old.range != place.range || old.nets != place.nets) paintHistory(context, place)
        if (old?.ssids != place.ssids) Social.check(context)
    }

    /** A new colour for a place, one no other place has */
    fun shuffleColor(context: Context, id: Int) = synchronized(LOCK) {
        val places = all(context)
        val place = places.firstOrNull { it.id == id } ?: return
        save(context, places.map { if (it.id == id) it.copy(color = PlaceMath.newColor(COLORS, places.filter { p -> p.id != id }.map { p -> p.color }, place.color)) else it })
    }

    /**
     * Removes a place: its time goes back to being out (a home's time so far stays time at home), and
     * where it was isn't suggested again
     */
    fun remove(context: Context, id: Int) = synchronized(LOCK) {
        val place = place(context, id) ?: return
        if (place.isHome) {
            val now = System.currentTimeMillis()
            addFormerHome(context, id, now)
            Social.paint(context, now, Long.MAX_VALUE, id, Social.OUT)
        } else Social.paint(context, 0L, Long.MAX_VALUE, id, Social.OUT)
        save(context, all(context).filter { it.id != id })
        val lat = place.lat
        val lon = place.lon
        if (lat != null && lon != null) dismiss(context, Suggestion(lat, lon, place.nets, 0, 0, 0L, 0L))
        setNights(context, nights(context).filterValues { it != id })
    }

    fun putBack(context: Context, place: Place) = synchronized(LOCK) {
        val places = all(context)
        save(context, if (places.any { it.id == place.id }) places.map { if (it.id == place.id) place else it } else places + place)
        paintHistory(context, place)
        Social.check(context)
    }

    /** Places that were homes, by id, with when they stopped being one: days before that count their time as at home */
    fun formerHomes(context: Context): Map<Int, Long> {
        val json = prefs(context).getString(FORMER_HOMES, null) ?: return emptyMap()
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return emptyMap()
        return o.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { it to o.optLong(k) } }.toMap()
    }

    fun setFormerHome(context: Context, id: Int, at: Long?) = synchronized(LOCK) {
        val former = formerHomes(context).toMutableMap()
        if (at == null) former.remove(id) else former[id] = at
        val o = JSONObject()
        former.forEach { (k, v) -> o.put(k.toString(), v) }
        prefs(context).edit().putString(FORMER_HOMES, o.toString()).apply()
    }

    private fun addFormerHome(context: Context, id: Int, at: Long = System.currentTimeMillis()) {
        val former = formerHomes(context).toMutableMap()
        former[id] = maxOf(former[id] ?: 0L, at)
        val o = JSONObject()
        former.forEach { (k, v) -> o.put(k.toString(), v) }
        prefs(context).edit().putString(FORMER_HOMES, o.toString()).apply()
    }

    /** Visits kept inside [place], and the stay going on now, marked as there where they were out */
    private fun paintHistory(context: Context, place: Place) {
        if (!place.hasLocation && place.nets.isEmpty()) return
        storedVisits(context).filter { PlaceMath.inside(place, it) }.forEach { Social.paint(context, it.start, it.end, Social.OUT, place.id) }
        stay(context)?.takeIf { PlaceMath.inside(place, it) }?.let { Social.paint(context, it.start, Long.MAX_VALUE, Social.OUT, place.id) }
    }

    /** Where [place] is: its own location, or where it was learned to be from its Wi-Fi */
    fun whereIs(context: Context, place: Place): Pair<Double, Double>? {
        val lat = place.lat
        val lon = place.lon
        if (lat != null && lon != null) return lat to lon
        return learnedSpot(context, place.id)?.let { it.lat to it.lon }
    }

    // --- Readings ---

    /**
     * A new [location] (null when only the networks are known): noted, and the stay it's part of carried
     * on or ended. While Social has you at a place by its Wi-Fi it's only used to learn where that is.
     */
    fun record(context: Context, location: Location?) = synchronized(LOCK) {
        Routes.record(context, location)
        if (!enabled(context) || !Social.hasLocation(context)) return
        val now = System.currentTimeMillis()
        val prefs = prefs(context)
        // Other apps' fixes come in often: a reading every few minutes is plenty
        if (now - prefs.getLong(LAST_READING, 0L) < MIN_GAP_MS) return
        count(context, CHECKS)
        val nets = nearbyNets(context)
        val fix = location?.takeIf { now - it.time < STALE_FIX_MS }
        val reading = Reading(now, fix?.latitude ?: 0.0, fix?.longitude ?: 0.0, fix?.accuracy ?: Float.MAX_VALUE, nets)
        if (!PlaceMath.usable(reading)) return
        prefs.edit().putLong(LAST_READING, now).apply()
        val places = all(context)
        val stay = stay(context)
        // On a place's Wi-Fi: learn where it is, so it's never suggested
        val onWifi = PlaceMath.placeOnWifi(places, Social.currentSsid(context))
        if (onWifi != null && Social.currentPlace(context) == onWifi.id) {
            if (fix != null && fix.accuracy <= LEARN_ACCURACY_M) learn(context, onWifi.id, reading)
            // A stay at this same place carries on through its Wi-Fi; one elsewhere has ended
            if (stay != null && PlaceMath.placeAt(places, stay)?.id != onWifi.id) close(context, stay, now)
            prefs.edit().remove(STAY).apply()
            return
        }
        // Only the networks known: enough to carry a stay on, not to start one
        if (fix == null) {
            if (stay != null && (stay.nets intersect nets).size >= PlaceMath.SHARED_NETS)
                saveStay(context, Stay(stay.start, now, stay.lat, stay.lon, stay.weight, stay.nets))
            return
        }
        val (next, visit) = PlaceMath.step(stay, reading)
        if (visit != null && stay != null) {
            addVisit(context, visit)
            close(context, stay, stay.last + (now - stay.last) / 2)
        } else if (stay != null && next.start != stay.start) close(context, stay, now)
        saveStay(context, next)
        // At a place: Social shows it from when the stay began
        PlaceMath.placeAt(places, next)?.let { place -> Social.paint(context, next.start, Long.MAX_VALUE, Social.OUT, place.id) }
        Unit
    }

    /** A stay that's ended: if it was at a place, Social has you back out from [leftAt] (unless its Wi-Fi says otherwise) */
    private fun close(context: Context, stay: Stay, leftAt: Long) {
        val place = PlaceMath.placeAt(all(context), stay) ?: return
        if (Social.currentSsid(context)?.let { it in place.ssids } == true) return
        Social.paint(context, leftAt, Long.MAX_VALUE, place.id, Social.OUT)
    }

    /** The strongest nearby networks from the phone's latest scan, as short codes; a new scan when that's old */
    @SuppressLint("MissingPermission")
    private fun nearbyNets(context: Context): Set<String> {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return emptySet()
        val results = runCatching { wifi.scanResults }.getOrNull().orEmpty()
        val nowMicros = SystemClock.elapsedRealtime() * 1000
        val fresh = results.filter { nowMicros - it.timestamp < SCAN_FRESH_MS * 1000 }
        if (fresh.isEmpty() && System.currentTimeMillis() - prefs(context).getLong(LAST_SCAN, 0L) >= SCAN_FRESH_MS) {
            // Android allows one every half hour in the background anyway
            @Suppress("DEPRECATION")
            if (runCatching { wifi.startScan() }.getOrDefault(false)) {
                prefs(context).edit().putLong(LAST_SCAN, System.currentTimeMillis()).apply()
                count(context, SCANS)
                Workload.add(context, Workload.PLACES, scans = 1)
            }
        }
        return fresh.sortedByDescending { it.level }.take(NETS_KEPT).mapNotNull { r -> r.BSSID?.let(::code) }.toSet()
    }

    /** Wi-Fi names around now (from the phone's latest scan) and the one connected to, strongest first */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun seenSsids(context: Context): List<String> {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val scanned = runCatching { wifi?.scanResults }.getOrNull().orEmpty().sortedByDescending { it.level }
            .mapNotNull { it.SSID?.takeIf { s -> s.isNotBlank() } }
        return (listOfNotNull(Social.currentSsid(context)) + scanned).distinct()
    }

    /** A network's id as a short code, so the list doesn't hold the real ones */
    private fun code(bssid: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(("jl:" + bssid.lowercase()).toByteArray())
        return digest.take(5).joinToString("") { "%02x".format(it) }
    }

    // --- Today's checks, for Settings ---

    private fun count(context: Context, key: String) {
        val prefs = prefs(context)
        val today = LocalDate.now().toString()
        val edit = prefs.edit()
        if (prefs.getString(COUNT_DAY, null) != today) edit.putString(COUNT_DAY, today).putInt(CHECKS, 0).putInt(SCANS, 0)
        edit.putInt(key, (if (prefs.getString(COUNT_DAY, null) == today) prefs.getInt(key, 0) else 0) + 1).apply()
    }

    /** Location checks and Wi-Fi scans today */
    fun todayCounts(context: Context): Pair<Int, Int> {
        val prefs = prefs(context)
        if (prefs.getString(COUNT_DAY, null) != LocalDate.now().toString()) return 0 to 0
        return prefs.getInt(CHECKS, 0) to prefs.getInt(SCANS, 0)
    }

    fun lastReading(context: Context) = prefs(context).getLong(LAST_READING, 0L)

    // --- Stays and visits ---

    private fun stay(context: Context): Stay? = prefs(context).getString(STAY, null)?.let { json ->
        runCatching {
            val o = JSONObject(json)
            Stay(o.getLong("start"), o.getLong("last"), o.getDouble("lat"), o.getDouble("lon"), o.getDouble("weight"), nets(o))
        }.getOrNull()
    }

    private fun saveStay(context: Context, stay: Stay) = prefs(context).edit().putString(STAY, JSONObject()
        .put("start", stay.start).put("last", stay.last).put("lat", stay.lat).put("lon", stay.lon).put("weight", stay.weight)
        .put("nets", JSONArray(stay.nets.toList())).toString()).apply()

    private fun nets(o: JSONObject): Set<String> = o.optJSONArray("nets")?.let { a -> List(a.length()) { a.getString(it) }.toSet() } ?: emptySet()

    /** Every visit kept, oldest first, with the one going on now if it's long enough */
    fun visits(context: Context): List<Visit> {
        val kept = storedVisits(context)
        val now = stay(context)?.takeIf { it.ms >= PlaceMath.MIN_VISIT_MS }?.let { Visit(it.start, it.last, it.lat, it.lon, it.nets) }
        return if (now == null) kept else kept + now
    }

    private fun storedVisits(context: Context): List<Visit> {
        val json = prefs(context).getString(VISITS, null) ?: return emptyList()
        if (json === parsedVisitsJson) return parsedVisits
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return List(array.length()) { array.getJSONObject(it) }.mapNotNull { o ->
            runCatching { Visit(o.getLong("s"), o.getLong("e"), o.getDouble("a"), o.getDouble("o"), nets(o)) }.getOrNull()
        }.also {
            parsedVisitsJson = json
            parsedVisits = it
        }
    }

    private var parsedVisitsJson: String? = null
    private var parsedVisits: List<Visit> = emptyList()

    private fun addVisit(context: Context, visit: Visit) {
        val cutoff = System.currentTimeMillis() - KEEP_DAYS * 24 * 3_600_000L
        saveVisits(context, (storedVisits(context) + visit).filter { it.end >= cutoff })
    }

    private fun saveVisits(context: Context, visits: List<Visit>) {
        val array = JSONArray()
        visits.forEach { v ->
            // To about a metre
            array.put(JSONObject().put("s", v.start).put("e", v.end).put("a", round(v.lat)).put("o", round(v.lon)).put("nets", JSONArray(v.nets.toList())))
        }
        prefs(context).edit().putString(VISITS, array.toString()).apply()
    }

    private fun round(v: Double) = Math.round(v * 100_000) / 100_000.0

    /** Forgets every visit and the stay going on; places and the time already counted at them stay */
    fun deleteHistory(context: Context) = synchronized(LOCK) {
        prefs(context).edit().remove(VISITS).remove(STAY).remove(DISMISSED).apply()
    }

    // --- Where Wi-Fi places are, learned ---

    private fun learn(context: Context, id: Int, reading: Reading) {
        val prefs = prefs(context)
        val key = LEARNED + id
        val old = prefs.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val n = old?.optInt("n") ?: 0
        val lat = if (old == null) reading.lat else (old.getDouble("lat") * n + reading.lat) / (n + 1)
        val lon = if (old == null) reading.lon else (old.getDouble("lon") * n + reading.lon) / (n + 1)
        val nets = ((old?.let(::nets) ?: emptySet()) + reading.nets).take(PlaceMath.MAX_NETS * 2)
        prefs.edit().putString(key, JSONObject().put("lat", lat).put("lon", lon).put("n", minOf(n + 1, 50)).put("nets", JSONArray(nets)).toString()).apply()
    }

    private fun learnedSpot(context: Context, id: Int): Spot? = prefs(context).getString(LEARNED + id, null)
        ?.let { runCatching { JSONObject(it) }.getOrNull() }?.let { Spot(it.getDouble("lat"), it.getDouble("lon"), nets(it)) }

    /** Where Wi-Fi places are, as far as learned */
    private fun learned(context: Context): List<Spot> = all(context).mapNotNull { learnedSpot(context, it.id) }

    // --- Suggestions ---

    fun suggestions(context: Context): List<Suggestion> {
        val zone = ZoneId.systemDefault()
        return PlaceMath.suggestions(visits(context), learned(context), dismissed(context), System.currentTimeMillis(), all(context)).map { g ->
            Suggestion(g.lat, g.lon, g.nets, g.visits.size, g.days(zone).size, g.ms, g.last)
        }
    }

    fun dismiss(context: Context, suggestion: Suggestion) = synchronized(LOCK) {
        val array = prefs(context).getString(DISMISSED, null)?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()
        array.put(JSONObject().put("lat", suggestion.lat).put("lon", suggestion.lon).put("nets", JSONArray(suggestion.nets.toList())))
        prefs(context).edit().putString(DISMISSED, array.toString()).apply()
    }

    fun undismiss(context: Context, lat: Double, lon: Double) = synchronized(LOCK) {
        val array = prefs(context).getString(DISMISSED, null)?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return
        val at = (array.length() - 1 downTo 0).firstOrNull { val o = array.optJSONObject(it); o != null && o.optDouble("lat") == lat && o.optDouble("lon") == lon } ?: return
        array.remove(at)
        prefs(context).edit().putString(DISMISSED, array.toString()).apply()
    }

    fun history(context: Context): JSONObject = prefs(context).let { p ->
        JSONObject().put("visits", p.getString(VISITS, null) ?: JSONObject.NULL).put("stay", p.getString(STAY, null) ?: JSONObject.NULL)
            .put("dismissed", p.getString(DISMISSED, null) ?: JSONObject.NULL)
    }

    fun putHistoryBack(context: Context, old: JSONObject) = synchronized(LOCK) {
        val p = prefs(context)
        fun joined(key: String): String? {
            val before = old.optString(key).takeIf { !old.isNull(key) }?.let { runCatching { JSONArray(it) }.getOrNull() }
            val now = p.getString(key, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
            if (before == null) return now?.toString()
            now?.let { for (i in 0 until it.length()) before.put(it.get(i)) }
            return before.toString()
        }
        val e = p.edit()
        joined(VISITS)?.let { e.putString(VISITS, it) }
        joined(DISMISSED)?.let { e.putString(DISMISSED, it) }
        if (p.getString(STAY, null) == null && !old.isNull("stay")) e.putString(STAY, old.optString("stay"))
        e.apply()
    }

    private fun dismissed(context: Context): List<Spot> {
        val array = prefs(context).getString(DISMISSED, null)?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return List(array.length()) { array.getJSONObject(it) }.map { Spot(it.getDouble("lat"), it.getDouble("lon"), nets(it)) }
    }

    /** A street name near [lat], [lon] from the phone's address lookup, remembered; null where there isn't one */
    fun nearName(context: Context, lat: Double, lon: Double): String? {
        val key = LABEL + "%.4f,%.4f".format(java.util.Locale.ROOT, lat, lon)
        prefs(context).getString(key, null)?.let { return it.ifEmpty { null } }
        if (!android.location.Geocoder.isPresent()) return null
        @Suppress("DEPRECATION")
        val address = runCatching { android.location.Geocoder(context).getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull()
        val name = address?.let { it.thoroughfare ?: it.featureName ?: it.subLocality ?: it.locality }.orEmpty()
        prefs(context).edit().putString(key, name).apply()
        return name.ifEmpty { null }
    }

    /** [nearName] when it's already known, without asking the address lookup */
    fun knownNearName(context: Context, lat: Double, lon: Double): String? =
        prefs(context).getString(LABEL + "%.4f,%.4f".format(java.util.Locale.ROOT, lat, lon), null)?.ifEmpty { null }

    // --- Nights set by hand: where you stayed, by date ---

    /** Each date's place set by hand ([NOWHERE] for none) */
    fun nights(context: Context): Map<LocalDate, Int> {
        val o = prefs(context).getString(NIGHTS, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        return o.keys().asSequence().mapNotNull { k -> runCatching { LocalDate.parse(k) to o.getInt(k) }.getOrNull() }.toMap()
    }

    /** Sets where the night of [date] was spent ([NOWHERE] for none), or back to what was tracked with null */
    fun setNight(context: Context, date: LocalDate, id: Int?) = synchronized(LOCK) {
        setNights(context, nights(context).toMutableMap().apply { if (id == null) remove(date) else put(date, id) })
    }

    private fun setNights(context: Context, nights: Map<LocalDate, Int>) {
        val o = JSONObject()
        nights.forEach { (date, id) -> o.put(date.toString(), id) }
        prefs(context).edit().putString(NIGHTS, o.toString()).apply()
    }

    // --- The check every quarter hour, when the listener isn't giving readings ---

    fun schedule(context: Context) {
        val work = WorkManager.getInstance(context)
        if (!enabled(context)) return run { work.cancelUniqueWork(WORK_NAME) }
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<PlacesWorker>(15, TimeUnit.MINUTES).build())
    }

    /** A rough location now: the newest one the phone has, or a new one (Android 11 on) when that's old */
    @SuppressLint("MissingPermission")
    fun locate(context: Context): Location? {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val known = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (known != null && System.currentTimeMillis() - known.time < CHECK_MS) return known
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return known
        val provider = provider(manager) ?: return known
        val latch = CountDownLatch(1)
        var found: Location? = null
        Workload.add(context, Workload.PLACES, locations = 1)
        runCatching {
            manager.getCurrentLocation(provider, null, context.mainExecutor) {
                found = it
                latch.countDown()
            }
        }.onFailure { return known }
        latch.await(30, TimeUnit.SECONDS)
        return found ?: known
    }

    /** The newest location the phone already has, without asking for one: where a new place's map starts */
    @SuppressLint("MissingPermission")
    fun lastKnown(context: Context): Pair<Double, Double>? {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        return listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }?.let { it.latitude to it.longitude }
    }

    /** Wi-Fi and phone masts; GPS only where there's nothing else (the emulator) */
    internal fun provider(manager: LocationManager) = when {
        runCatching { manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) -> LocationManager.NETWORK_PROVIDER
        manager.allProviders.contains(LocationManager.NETWORK_PROVIDER) -> null
        runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) -> LocationManager.GPS_PROVIDER
        else -> null
    }

    internal fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** A night set as spent at none of the places */
    const val NOWHERE = -1

    private val LOCK = Any()
    const val PREFS = "places"
    internal const val ENABLED = "enabled"
    internal const val ALL = "all"
    private const val FORMER_HOMES = "former_homes"
    private const val STAY = "stay"
    private const val VISITS = "visits"
    private const val NAMED = "named"
    private const val DISMISSED = "dismissed"
    private const val LEARNED = "learned"
    private const val NIGHTS = "nights"
    private const val LABEL = "label_"
    private const val LAST_READING = "lastReading"
    private const val LAST_SCAN = "lastScan"
    private const val COUNT_DAY = "countDay"
    private const val CHECKS = "checks"
    private const val SCANS = "scans"
    private const val WORK_NAME = "places"
    const val CHECK_MS = 15 * 60_000L
    private const val MIN_GAP_MS = 5 * 60_000L
    private const val STALE_FIX_MS = 30 * 60_000L
    private const val SCAN_FRESH_MS = 30 * 60_000L
    private const val NETS_KEPT = 5
    private const val LEARN_ACCURACY_M = 200f
    private const val KEEP_DAYS = 400L
    private val HOME_COLORS = listOf(Style.Palette.GREEN, Style.Palette.ORANGE)
    private val WORK_COLOR = Style.Palette.INDIGO

    /** New places' colours, picked at random from those no other place has */
    val COLORS = listOf(Style.Palette.TEAL, Style.Palette.PINK, Style.Palette.PURPLE, Style.Palette.YELLOW, Style.Palette.RED, Style.Palette.LIME,
        Style.Palette.BROWN, Style.Palette.GREY, Style.Palette.GREEN, Style.Palette.ORANGE, Style.Palette.INDIGO, Style.Palette.CYAN, Style.Palette.CORAL,
        Style.Palette.MAGENTA, Style.Palette.BLUE, Style.Palette.LAVENDER, Style.Palette.GOLD, Style.Palette.MINT)
}

/** The quarter-hourly check, for when the notification listener isn't running to get readings */
class PlacesWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        runCatching {
            Workload.track(applicationContext, Workload.PLACES) {
                if (Places.enabled(applicationContext) && !Tracking.listenerRunning(applicationContext) &&
                    System.currentTimeMillis() - Places.lastReading(applicationContext) >= Places.CHECK_MS - 60_000L) {
                    Places.record(applicationContext, Places.locate(applicationContext))
                }
            }
        }
        return Result.success()
    }
}

/** Asks for a rough location every [Places.CHECK_MS] while the notification listener runs, and takes any other app's for free */
class PlaceWatcher(private val context: Context) {

    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    /** Readings are handled here, off the main thread */
    private val thread = android.os.HandlerThread("places").apply { start() }

    /** Its own checks, which cost a location each */
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            Workload.add(context, Workload.PLACES, locations = 1)
            runCatching { Workload.track(context, Workload.PLACES) { Places.record(context, location) } }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    /** Locations other apps asked for, free but for the work of noting them */
    private val passive = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            runCatching { Workload.track(context, Workload.PLACES) { Places.record(context, location) } }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val switched = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Places.ENABLED) {
            stopUpdates()
            startUpdates()
        }
    }

    fun start() {
        runCatching { Places.prefs(context).registerOnSharedPreferenceChangeListener(switched) }
        startUpdates()
    }

    @SuppressLint("MissingPermission")
    private fun startUpdates() {
        runCatching {
            if (!Places.enabled(context) || !Social.hasLocation(context)) return
            val manager = manager ?: return
            Places.provider(manager)?.let { manager.requestLocationUpdates(it, Places.CHECK_MS, 0f, listener, thread.looper) }
            manager.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 5 * 60_000L, 0f, passive, thread.looper)
        }
    }

    private fun stopUpdates() {
        runCatching { manager?.removeUpdates(listener) }
        runCatching { manager?.removeUpdates(passive) }
    }

    fun stop() {
        runCatching { Places.prefs(context).unregisterOnSharedPreferenceChangeListener(switched) }
        stopUpdates()
        thread.quitSafely()
    }
}
