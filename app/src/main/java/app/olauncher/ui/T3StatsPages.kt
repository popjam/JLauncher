package app.olauncher.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.olauncher.BuildConfig
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Lists
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Computer
import app.olauncher.t3.T3ComputerState
import app.olauncher.t3.T3Computers
import app.olauncher.t3.T3Failover
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3HeatLevel
import app.olauncher.t3.T3History
import app.olauncher.t3.T3PhoneSettings
import app.olauncher.t3.T3Reach
import app.olauncher.t3.T3Requests
import app.olauncher.t3.T3Restart
import app.olauncher.t3.T3StatAmount
import app.olauncher.t3.T3StatBattery
import app.olauncher.t3.T3StatHeat
import app.olauncher.t3.T3Stats
import app.olauncher.t3.T3StatsMachine
import app.olauncher.t3.T3Store
import java.util.concurrent.ConcurrentHashMap

internal object T3ComputerStore {
    private const val KEY = "computers"
    const val LIST_FRESH_MS = 55_000L

    private val reach = T3Reach()
    @Volatile private var parsed: Pair<String?, List<T3Computer>>? = null
    @Volatile private var allReadAt: Long? = null
    private val measured = ConcurrentHashMap<String, T3StatsMachine>()

    fun measured(id: String): T3StatsMachine? = measured[id]

    fun kept(context: Context): List<T3Computer> {
        val raw = T3Store.stats(context).getString(KEY, null)
        parsed?.let { if (it.first == raw) return it.second }
        return T3Computers.decode(raw).also { parsed = raw to it }
    }

    fun fresh(): Boolean = allReadAt?.let { SystemClock.elapsedRealtime() - it < LIST_FRESH_MS } == true

    fun takeAll(context: Context, machines: List<T3StatsMachine>) {
        reach.answered()
        if (machines.isEmpty()) return
        allReadAt = SystemClock.elapsedRealtime()
        machines.forEach { measured[it.environmentId] = it }
        save(context) { T3Computers.of(machines) }
    }

    fun takeOne(context: Context, machine: T3StatsMachine) {
        reach.answered()
        measured[machine.environmentId] = machine
        save(context) { T3Computers.update(it, machine.computer) }
    }

    fun failed(context: Context, failure: T3Failure) {
        if (!T3Failover.unreachable(failure) || T3Restart.holds(context) || !canTell(context)) return reach.answered()
        if (reach.failed(SystemClock.elapsedRealtime())) {
            allReadAt = null
            save(context) { T3Computers.withoutServer(it) }
        }
    }

    private fun canTell(context: Context): Boolean {
        val network = context.getSystemService(ConnectivityManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val all = network.allNetworks.mapNotNull { network.getNetworkCapabilities(it) }
        val internet = all.any {
            !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        return T3Computers.canTell(T3Requests.needsVpn(T3Store(context).server, BuildConfig.DEBUG), internet,
            all.any { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) })
    }

    @Synchronized
    private fun save(context: Context, change: (List<T3Computer>) -> List<T3Computer>) {
        val before = kept(context)
        val after = change(before)
        if (after == before) return
        val raw = T3Computers.encode(after)
        T3Store.stats(context).edit().remove("peak").putString(KEY, raw).apply()
        parsed = raw to after
        ProjectFolders.redoRows(context, ProjectRegistry.T3)
        T3StatsLists.redo(context)
        DataLists.changed(DataLists.FOLDER)
    }
}

internal object T3StatsLists {
    const val COMPUTER = "t3.stats.computer"
    const val PATH = "t3/stats"
    private const val ORDER = "t3.stats"
    private const val COMPUTERS_ORDER = "t3.stats.computers"
    private const val LIST_SECONDS = 60
    private const val FIRST_MAX_AGE_SECONDS = 300L
    private const val OLD_MS = 10_000L

    private val main = Handler(Looper.getMainLooper())
    private val measuredAt = ConcurrentHashMap<String, Long>()

    fun sources(): Map<String, DataLists.Source> = mapOf(T3Lists.STATS to listSource(), COMPUTER to computerSource(), T3HistoryPage.SOURCE to T3HistoryPage.source())

    fun title(context: Context): String = context.getString(if (Lists.on(context)) R.string.lists_computers else R.string.t3_stats)

    fun word(context: Context, state: T3ComputerState?): String? = state?.let {
        context.getString(when (it) {
            T3ComputerState.ASLEEP -> R.string.t3_state_asleep
            T3ComputerState.RESTING -> R.string.t3_state_resting
            T3ComputerState.WORKING -> R.string.t3_state_working
            T3ComputerState.BUSY -> R.string.t3_state_busy
            T3ComputerState.DRAINED -> R.string.t3_state_drained
            T3ComputerState.OVERLOADED -> R.string.t3_state_overloaded
            T3ComputerState.FULL -> R.string.t3_state_full
            T3ComputerState.OVERHEATING -> R.string.t3_state_overheating
            T3ComputerState.DISCONNECTED -> R.string.t3_state_disconnected
        })
    }

    fun hint(context: Context): String? =
        if (T3Store(context).signedIn) word(context, T3Computers.worst(T3ComputerStore.kept(context))?.state) else null

    fun hintTarget(context: Context): HintTarget? =
        T3Computers.worst(T3ComputerStore.kept(context))?.let { HintTarget(PATH, route = route(context, it.id)) }

    private fun route(context: Context, id: String): NavRoute = DataLists.route(context, COMPUTER, id)

    private fun computers(context: Context): List<T3Computer> {
        val byId = T3ComputerStore.kept(context).associateBy { it.id }
        return Arrangement.order(context, COMPUTERS_ORDER, byId.keys.toList()).mapNotNull { byId[it] }
    }

    fun redo(context: Context) = DataLists.redo(DataLists.FOLDER, PATH) { listRows(context) }

    fun seed(context: Context) {
        if (DataLists.cached(DataLists.FOLDER, PATH) == null && T3ComputerStore.kept(context).isNotEmpty())
            DataLists.redo(DataLists.FOLDER, PATH, create = true) { listRows(context) }
    }

    private fun offline(context: Context) =
        listOf(if (app.olauncher.helper.Lists.on(context)) ListRows.offline(context, null) else DataRow("offline", context.getString(R.string.t3_offline), section = true, wrap = true))

    private fun listRows(context: Context): List<DataRow> = computers(context).map { c ->
        DataRow(c.id, c.name, StatIcons.SCREEN, ProjectRegistry.T3_AMBER, word(context, c.state).orEmpty(), open = route(context, c.id))
    }.ifEmpty { offline(context) }

    private fun listSource() = DataLists.Source(
        title = { context, _ -> title(context) },
        icon = { _, _ -> T3Icons.GAUGE },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, ProjectRegistry.T3) } },
        actions = { context, _ -> t3SignInAction(context) },
        searchable = { false },
        loadsWhenShown = { true },
        preloads = false,
        kept = { context, _ -> if (T3ComputerStore.kept(context).isEmpty()) null else listRows(context) },
        live = DataLists.Live({ c -> T3PhoneSettings.statsSeconds(c).let { if (it == 0) 0 else maxOf(it, LIST_SECONDS) } }, failed = { false }),
        reorder = { context, _, keys -> Arrangement.saveDragged(context, COMPUTERS_ORDER, keys) },
        load = { context, _ -> loadList(context) },
    )

    private fun loadList(context: Context): List<DataRow> {
        val api = T3Api.from(context) ?: return offline(context)
        if (!T3ComputerStore.fresh()) {
            try {
                T3ComputerStore.takeAll(context, T3Stats.parse(api.statsJson(maxAgeSeconds = LIST_SECONDS.toLong())))
            } catch (e: T3Failure) {
                if (e.unauthorized) {
                    T3Store(context).signOut()
                    return offline(context)
                }
                T3ComputerStore.failed(context, e)
            }
        }
        return listRows(context)
    }

    private fun computerSource() = DataLists.Source(
        title = { context, id -> T3ComputerStore.kept(context).firstOrNull { it.id == id }?.name ?: title(context) },
        icon = { _, _ -> StatIcons.SCREEN },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        siblings = { context, _ -> computers(context).map { it.id } },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, PATH) } },
        settings = { f, _ -> Routes.itemSettings(f, SettingsFragment.PROJECTS, ProjectRegistry.T3) },
        actions = { context, _ ->
            t3SignInAction(context).ifEmpty {
                listOf(ListAction(context.getString(R.string.project_refresh), StatIcons.LOOP, status = ::refreshStatus) { f ->
                    (f as? DataListPageFragment)?.reload()
                })
            }
        },
        searchable = { false },
        loadsWhenShown = { true },
        live = DataLists.Live({ T3PhoneSettings.statsSeconds(it) }, failed = { rows -> rows.singleOrNull()?.let { it.key == "offline" || it.key == "loadFailed" } == true }),
        reorder = { context, _, keys -> Arrangement.saveDragged(context, ORDER, keys.filter { !it.startsWith("app:") && !it.startsWith("off:") }) },
        kept = { context, id ->
            T3ComputerStore.measured(id)?.let { m -> m.stats?.let { statRows(context, id, it) } ?: away(context, id, m.computer.state) }
        },
        load = ::computerRows,
    )

    private fun refreshStatus(page: DataListPageFragment): Pair<String, String?> {
        val context = page.requireContext()
        if (page.loading) return context.getString(R.string.project_refreshing) to null
        val at = measuredAt[page.key] ?: return context.getString(R.string.project_refresh) to null
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(),
            if (android.text.format.DateFormat.is24HourFormat(context)) "Hms" else "hmsa")
        val time = android.text.format.DateFormat.format(pattern, at).toString()
        return context.getString(R.string.project_refresh) to context.getString(R.string.project_updated_at, time)
    }

    private fun computerRows(context: Context, id: String): List<DataRow> {
        val api = T3Api.from(context) ?: return offline(context)
        val first = DataLists.cached(COMPUTER, id) == null
        val machine = try {
            T3Stats.parse(api.statsJson(id, if (first) FIRST_MAX_AGE_SECONDS else null)).firstOrNull { it.environmentId == id }
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Store(context).signOut() else T3ComputerStore.failed(context, e)
            val kept = T3ComputerStore.kept(context).firstOrNull { it.id == id }
            return if (kept?.local == true && kept.state == T3ComputerState.DISCONNECTED) away(context, id, kept.state) else offline(context)
        } ?: return offline(context)
        T3ComputerStore.takeOne(context, machine)
        val stats = machine.stats
        if (stats == null) {
            measuredAt.remove(id)
            return away(context, id, machine.computer.state)
        }
        measuredAt[id] = System.currentTimeMillis() - machine.ageMs
        if (first && machine.ageMs > OLD_MS) main.postDelayed({
            DataLists.invalidate(COMPUTER, id)
            DataLists.changed(COMPUTER)
        }, 300)
        return statRows(context, id, stats)
    }

    private fun away(context: Context, id: String, state: T3ComputerState?) =
        listOf(DataRow("off:$id", word(context, state) ?: context.getString(R.string.t3_offline), StatIcons.SLEEP, ProjectRegistry.T3_AMBER))

    private fun statRows(context: Context, id: String, stats: app.olauncher.t3.T3MachineStats): List<DataRow> {
        val amber = ProjectRegistry.T3_AMBER
        fun gb(bytes: Double) = if (T3Stats.underGb(bytes)) context.getString(R.string.t3_stats_mb, T3Stats.mb(bytes))
            else context.getString(R.string.t3_stats_gb, T3Stats.gb(bytes))
        fun ofTotal(a: T3StatAmount) = context.getString(R.string.t3_stats_of_gb, T3Stats.gb(a.used), T3Stats.wholeGb(a.total))
        val meters = listOfNotNull(
            stats.cpuPercent?.let { DataRow("cpu:$id", context.getString(R.string.t3_stats_processor), T3Icons.GAUGE, amber,
                context.getString(R.string.t3_stats_percent, it), open = history(context, id, T3History.CPU)) },
            stats.memory?.let { DataRow("mem:$id", context.getString(R.string.t3_stats_memory), T3Icons.CHIP, amber, ofTotal(it), open = history(context, id, T3History.MEMORY)) },
            stats.wsl?.let { DataRow("wsl:$id", context.getString(R.string.t3_stats_wsl), StatIcons.CODE, amber, ofTotal(it)) },
            stats.heat?.let { heat ->
                val red = Lists.on(context) && (heat.level == T3HeatLevel.HOT || heat.level == T3HeatLevel.CRITICAL)
                DataRow("heat:$id", context.getString(R.string.t3_stats_heat), T3Icons.THERMOMETER, amber, heatHint(context, heat),
                    open = history(context, id, T3History.HEAT), valueColor = if (red) Style.Palette.RED else null)
            },
            stats.battery?.let { DataRow("bat:$id", context.getString(R.string.t3_stats_battery), StatIcons.BATTERY, amber, batteryHint(context, it),
                open = history(context, id, T3History.BATTERY)) },
            history(context, id, T3History.AGENTS)?.let { DataRow("agents:$id", context.getString(R.string.lists_agents), StatIcons.BOLT, amber, open = it) },
        ) + stats.disks.map { d ->
            val letter = T3Stats.driveLetter(d.name)
            val name = if (letter != null) context.getString(R.string.t3_stats_drive, letter) else d.name.ifBlank { context.getString(R.string.t3_stats_disk) }
            DataRow("disk:$id:${d.name}", name, T3Icons.DISK, amber, if (T3Stats.overTb(d.free)) context.getString(R.string.t3_stats_tb_free, T3Stats.tb(d.free))
                else context.getString(R.string.t3_stats_gb_free, T3Stats.gb(d.free)), open = history(context, id, T3History.DISK))
        }
        val byKey = meters.associateBy { it.key }
        return Arrangement.order(context, ORDER, meters.map { it.key }).mapNotNull { byKey[it] } + stats.programs.mapIndexed { i, p ->
            DataRow("app:$id:$i", p.name, StatIcons.SCREEN, amber, gb(p.bytes), fixed = true)
        }
    }

    private fun history(context: Context, id: String, measure: String): NavRoute? =
        if (Lists.on(context)) T3HistoryPage.route(context, id, measure) else null

    private fun heatHint(context: Context, heat: T3StatHeat): String {
        val word = context.getString(when (heat.level) {
            T3HeatLevel.NORMAL -> R.string.t3_stats_heat_normal
            T3HeatLevel.WARM -> R.string.t3_stats_heat_warm
            T3HeatLevel.HOT -> R.string.t3_stats_heat_hot
            T3HeatLevel.CRITICAL -> R.string.t3_stats_heat_critical
        })
        val celsius = heat.celsius ?: return word
        return if (heat.level == T3HeatLevel.NORMAL) context.getString(R.string.t3_stats_celsius, celsius)
            else context.getString(R.string.t3_stats_celsius_level, celsius, word)
    }

    private fun batteryHint(context: Context, battery: T3StatBattery): String = context.getString(when {
        battery.onBattery -> R.string.t3_stats_battery_draining
        battery.charging -> R.string.t3_stats_battery_charging
        else -> R.string.t3_stats_percent
    }, battery.percent)
}
