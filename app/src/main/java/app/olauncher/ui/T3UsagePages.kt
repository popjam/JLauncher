package app.olauncher.ui

import android.content.Context
import android.content.DialogInterface
import android.os.Handler
import android.os.Looper
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.showToast
import app.olauncher.t3.T3AgeUnit
import app.olauncher.t3.T3ResetChoice
import app.olauncher.t3.T3ResetResult
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Usage
import app.olauncher.t3.T3UsageData
import app.olauncher.t3.T3UsageFailure
import app.olauncher.t3.T3UsageProvider
import app.olauncher.t3.T3UsageRules
import app.olauncher.t3.T3UsageStatus
import kotlin.concurrent.thread

internal object T3UsageIcons {
    private fun icon(vararg rows: String) = rows.joinToString("\n")

    val USAGE = icon(
        "...........",
        "...XXXXX...",
        ".XX..X..XX.",
        ".X...X...X.",
        "X....X....X",
        "X....XXXXXX",
        "X....XXXXXX",
        "X...XXXXXXX",
        ".X.XXXXXXX.",
        ".XXXXXXXXX.",
        "...XXXXX...",
    )

    val CLAUDE = icon(
        ".....X.....",
        ".X...X...X.",
        "..X..X..X..",
        "...X.X.X...",
        "....XXX....",
        "XXXXXXXXXXX",
        "....XXX....",
        "...X.X.X...",
        "..X..X..X..",
        ".X...X...X.",
        ".....X.....",
    )

    val CHATGPT = icon(
        "....XXX....",
        "..XX...XX..",
        ".X..XXX..X.",
        ".X.X...X.X.",
        "X.X.....X.X",
        "X.X.....X.X",
        "X.X.....X.X",
        ".X.X...X.X.",
        ".X..XXX..X.",
        "..XX...XX..",
        "....XXX....",
    )

    val GEMINI = icon(
        ".....X.....",
        ".....X.....",
        "....XXX....",
        "....XXX....",
        "..XXXXXXX..",
        "XXXXXXXXXXX",
        "..XXXXXXX..",
        "....XXX....",
        "....XXX....",
        ".....X.....",
        ".....X.....",
    )

    val DOT = icon(
        "...........",
        "...........",
        "...........",
        "...........",
        "....XXX....",
        "....XXX....",
        "....XXX....",
        "...........",
        "...........",
        "...........",
        "...........",
    )
}

internal object T3UsageLists {
    const val USAGE = "t3.usage"
    const val PROVIDER = "t3.usage.provider"
    const val PATH = "t3/usage"

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var resetting = false

    fun sources(): Map<String, DataLists.Source> = mapOf(USAGE to usageSource(), PROVIDER to providerSource())

    fun name(context: Context, id: String): String = context.getString(when (id) {
        T3UsageRules.CHATGPT -> R.string.t3_usage_chatgpt
        T3UsageRules.GEMINI -> R.string.t3_usage_gemini
        else -> R.string.t3_usage_claude
    })

    fun icon(id: String): String = when (id) {
        T3UsageRules.CHATGPT -> T3UsageIcons.CHATGPT
        T3UsageRules.GEMINI -> T3UsageIcons.GEMINI
        else -> T3UsageIcons.CLAUDE
    }

    fun route(context: Context, id: String): NavRoute = DataLists.route(context, PROVIDER, id)

    private fun settings(f: Fragment): NavRoute = Routes.itemSettings(f, SettingsFragment.PROJECTS, ProjectRegistry.T3)

    private fun changed() {
        DataLists.invalidate(DataLists.FOLDER, PATH)
        DataLists.invalidate(USAGE, "")
        T3UsageRules.PROVIDERS.forEach { DataLists.invalidate(PROVIDER, it) }
        DataLists.changed()
    }

    private fun refresh(context: Context, force: Boolean) {
        if (!T3Store(context).signedIn) return
        T3Usage.refresh(context, force, ::changed)
    }

    private fun shown(f: Fragment) {
        val context = f.context ?: return
        refresh(context, force = false)
        (f as? DataListPageFragment)?.reload()
    }

    private fun usageSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3_usage) },
        icon = { _, _ -> T3UsageIcons.USAGE },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, ProjectRegistry.T3) } },
        settings = { f, _ -> settings(f) },
        actions = { context, _ -> t3SignInAction(context) },
        searchable = { false },
        shown = { f, _ -> shown(f) },
        load = { context, _ -> usageRows(context) },
    )

    private fun providerSource() = DataLists.Source(
        title = { context, key -> name(context, key) },
        icon = { _, key -> icon(key) },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        siblings = { _, _ -> T3UsageRules.PROVIDERS },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, PATH) } },
        settings = { f, _ -> settings(f) },
        actions = { context, _ -> t3SignInAction(context) },
        searchable = { false },
        shown = { f, _ -> shown(f) },
        load = { context, key -> providerRows(context, key) },
    )

    private fun reason(context: Context, status: T3UsageStatus): String? = when (status) {
        T3UsageStatus.OK -> null
        T3UsageStatus.SIGNED_OUT -> context.getString(R.string.t3_usage_signed_out)
        T3UsageStatus.NEEDS_ACCESS -> context.getString(R.string.t3_usage_access_off)
        T3UsageStatus.ZERO_CAP -> context.getString(R.string.t3_usage_zero_cap)
        T3UsageStatus.UNSUPPORTED -> context.getString(R.string.t3_usage_unavailable)
        T3UsageStatus.PROBE_FAILED -> context.getString(R.string.t3_usage_couldnt_check)
        T3UsageStatus.COLD -> context.getString(R.string.t3_usage_not_checked)
    }

    private fun offlineWords(context: Context) =
        context.getString(if (app.olauncher.helper.Reach.phoneOff(context)) R.string.t3_phone_offline else R.string.t3_usage_pc_offline)

    private fun failureText(context: Context, failure: T3UsageFailure?): String? = when (failure) {
        T3UsageFailure.OFFLINE -> offlineWords(context)
        T3UsageFailure.FAILED -> context.getString(R.string.t3_usage_couldnt_check)
        null -> null
    }

    fun age(context: Context, checkedAt: Long?, now: Long): String? {
        val at = checkedAt ?: return null
        val (unit, n) = T3UsageRules.age(at, now)
        return when (unit) {
            T3AgeUnit.NOW -> context.getString(R.string.t3_usage_just_now)
            T3AgeUnit.MINUTES -> context.getString(R.string.t3_usage_minutes_ago, n)
            T3AgeUnit.HOURS -> context.getString(R.string.t3_usage_hours_ago, n)
            T3AgeUnit.DAYS -> context.getString(R.string.t3_usage_days_ago, n)
        }
    }

    private fun providerHint(context: Context, p: T3UsageProvider?, now: Long): Pair<String?, Boolean> {
        if (p == null) return (failureText(context, T3Usage.failure()) ?: context.getString(R.string.t3_usage_not_checked)) to true
        T3UsageRules.lowest(p, now)?.let { return T3UsageRules.percent(it) to false }
        return (reason(context, p.status) ?: failureText(context, T3Usage.failure(p.id)) ?: context.getString(R.string.t3_usage_unavailable)) to true
    }

    private fun checkedRow(context: Context, provider: String?, checkedAt: Long?, now: Long): DataRow {
        val value = if (T3Usage.checking(provider)) context.getString(R.string.t3_usage_checking) else age(context, checkedAt, now)
        return DataRow("checked", context.getString(if (app.olauncher.helper.Lists.on(context)) R.string.gp_updated else R.string.t3_usage_checked), T3UsageIcons.DOT, null, value, dim = true,
            onTap = { f -> f.context?.let { refresh(it, force = true) } })
    }

    private fun notSignedIn(context: Context) =
        listOf(DataRow("signedOut", context.getString(R.string.t3_usage_not_signed_in), T3UsageIcons.DOT, null, dim = true))

    private fun usageRows(context: Context): List<DataRow> {
        if (!T3Store(context).signedIn) return notSignedIn(context)
        val now = System.currentTimeMillis()
        val data = T3Usage.kept(context)
        val amber = ProjectRegistry.T3_AMBER
        val rows = T3UsageRules.PROVIDERS.map { id ->
            val (hint, dim) = providerHint(context, data?.provider(id), now)
            DataRow(id, name(context, id), icon(id), amber, hint, dimHint = dim, open = route(context, id))
        }
        val offline = if (data != null && T3Usage.failure() == T3UsageFailure.OFFLINE)
            listOf(DataRow("offline", offlineWords(context), StatIcons.SLEEP, null, dim = true)) else emptyList()
        val checkedAt = data?.providers?.mapNotNull { it.checkedAt }?.maxOrNull()
        return rows + offline + checkedRow(context, null, checkedAt, now)
    }

    private fun providerRows(context: Context, id: String): List<DataRow> {
        if (!T3Store(context).signedIn) return notSignedIn(context)
        val now = System.currentTimeMillis()
        val data = T3Usage.kept(context)
        val p = data?.provider(id)
        val amber = ProjectRegistry.T3_AMBER
        val limits = p?.let {
            T3UsageRules.limits(it, context.getString(R.string.t3_usage_session), context.getString(R.string.t3_usage_weekly))
        }.orEmpty().map { limit ->
            val icon = if (limit.window.kind == T3UsageRules.SESSION) FolderIcons.CLOCK else FolderIcons.CALENDAR
            DataRow("w:${limit.window.id}", limit.label, icon, amber, T3UsageRules.value(limit.window, now))
        }
        val resets = p?.let { T3UsageRules.resetChoices(it) }.orEmpty().map { choice ->
            DataRow(choice.key, choice.label ?: context.getString(R.string.t3_usage_resets), StatIcons.LOOP, amber, choice.count.toString(),
                onTap = { f -> askReset(f, id, choice) })
        }
        val failure = T3Usage.failure(id)
        val reasons = listOfNotNull(
            p?.let { reason(context, it.status) },
            if (p == null && failure == null) context.getString(R.string.t3_usage_not_checked) else null,
            failureText(context, failure),
        ).distinct().map { text ->
            DataRow("reason:$text", text, if (failure == T3UsageFailure.OFFLINE && text == failureText(context, failure)) StatIcons.SLEEP else T3UsageIcons.DOT,
                null, dim = true)
        }
        return limits + resets + reasons + checkedRow(context, id, p?.checkedAt, now)
    }

    private fun askReset(f: Fragment, provider: String, choice: T3ResetChoice) {
        val context = f.context ?: return
        if (resetting) return
        val app = context.applicationContext
        val sheet = Sheet(context)
            .setMascot(Mascot.WARNING)
            .setTitle(R.string.t3_usage_reset_title)
            .setMessage(choice.description)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.t3_usage_reset_use, null)
            .show()
        val use = sheet.getButton(DialogInterface.BUTTON_POSITIVE) ?: return
        use.setOnClickListener {
            if (resetting) return@setOnClickListener
            resetting = true
            use.isEnabled = false
            use.alpha = 0.4f
            thread(name = "t3-usage-reset") {
                val result = T3Usage.reset(app, provider, choice.creditId)
                main.post {
                    resetting = false
                    runCatching { sheet.dismiss() }
                    toast(app, result)?.let { app.showToast(it) }
                    changed()
                    refresh(app, force = true)
                }
            }
        }
    }

    private fun toast(context: Context, result: T3ResetResult): String? = when (result) {
        is T3ResetResult.Failed -> context.getString(R.string.t3_usage_reset_failed)
        is T3ResetResult.Done -> when {
            result.outcome == "reset" && result.warning -> context.getString(R.string.t3_usage_reset_unconfirmed)
            result.outcome == "reset" -> null
            result.outcome == "nothingToReset" -> context.getString(R.string.t3_usage_nothing_to_reset)
            result.outcome == "noCredit" || result.outcome == "alreadyRedeemed" -> context.getString(R.string.t3_usage_no_resets)
            else -> context.getString(R.string.t3_usage_reset_failed)
        }
    }

    fun hint(context: Context): String? {
        if (!T3Store(context).signedIn) return null
        val data: T3UsageData = T3Usage.kept(context) ?: return null
        val now = System.currentTimeMillis()
        T3UsageRules.rowHint(data, now)?.let { return T3UsageRules.percent(it) }
        val p = data.provider(data.main)
        if (p != null && T3UsageRules.shown(p).isNotEmpty()) return null
        return p?.let { reason(context, it.status) }
    }

    fun hintTarget(context: Context): HintTarget? {
        val data = T3Usage.kept(context) ?: return null
        return HintTarget(PATH, route = route(context, data.main))
    }
}
