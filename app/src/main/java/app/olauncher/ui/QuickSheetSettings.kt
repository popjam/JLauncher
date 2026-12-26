package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.QuickKey
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Inbox
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3OrderSync
import app.olauncher.t3.T3ProjectOrder
import app.olauncher.t3.T3ChatPill
import app.olauncher.t3.T3PillStyle
import app.olauncher.t3.T3QuickRules
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.T3SideButton
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Pa
import app.olauncher.ui.t3ui.ActionPills

internal object QuickSheetSettings {

    const val PATH = "t3/assistant"

    fun title(context: Context) = context.getString(R.string.t3_quick_sheet)

    val icon get() = T3Pa.GRID

    fun rows(page: SettingsFragment): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        val code = T3QuickStore.keyCode(context)
        val opens = T3QuickStore.sideButton(context)
        val pills = T3QuickStore.pills(context)
        val off = T3QuickStore.pillsOff(context)
        val each = T3ChatPill.entries.map { p ->
            page.switch("t3s.pill.${p.id}", context.getString(ActionPills.label(p)), pillInfo(p), p.id !in off, level = 1, enabled = pills) { on ->
                T3QuickStore.setPill(context, p, on)
                page.render()
            }
        }
        return SettingsBaseFragment.Rows(
            page.segment("t3s.sideButton", context.getString(R.string.t3s_side_button_opens), R.string.info_t3s_side_button_opens,
                T3SideButton.entries.map { context.getString(label(it)) }, opens.ordinal) {
                T3QuickStore.setSideButton(context, T3SideButton.entries[it])
                page.render()
            },
            page.segment("t3s.after", context.getString(R.string.t3s_after_sending), R.string.info_t3s_after_sending,
                listOf(context.getString(R.string.t3s_close), context.getString(R.string.t3s_stay_open)), if (T3QuickStore.stayOpen(context)) 1 else 0) {
                T3QuickStore.setStayOpen(context, it == 1)
                page.render()
            },
            page.switch("t3s.recordOnOpen", context.getString(R.string.t3s_record_on_open), R.string.info_t3s_record_on_open, T3QuickStore.recordOnOpen(context)) { on ->
                T3QuickStore.setRecordOnOpen(context, on)
                page.render()
            },
            page.switch("t3s.iconsOpen", context.getString(R.string.t3s_icons_open), R.string.info_t3s_icons_open, T3QuickStore.iconsOpen(context),
                enabled = opens == T3SideButton.CHAT && T3QuickRules.pills(pills, off, overApp = false).isEmpty()) { on ->
                T3QuickStore.setIconsOpen(context, on)
                page.render()
            },
            page.switch("t3s.iconNames", context.getString(R.string.t3s_icon_names), R.string.info_t3s_icon_names, T3QuickStore.iconNames(context)) { on ->
                T3QuickStore.setIconNames(context, on)
                page.render()
            },
            page.switch("t3s.pills", context.getString(R.string.t3s_pills), R.string.info_t3s_pills, pills) { on ->
                T3QuickStore.setPills(context, on)
                page.render()
            },
            page.segment("t3s.pillStyle", context.getString(R.string.t3s_pill_style), R.string.info_t3s_pill_style,
                T3PillStyle.entries.map { context.getString(styleLabel(it)) }, T3QuickStore.pillStyle(context).ordinal, level = 1, enabled = pills) {
                T3QuickStore.setPillStyle(context, T3PillStyle.entries[it])
                page.render()
            },
            *each.toTypedArray(),
            page.switch("t3s.lockdown", context.getString(R.string.t3s_open_in_lockdown), R.string.info_t3s_open_in_lockdown, T3QuickStore.openInLockdown(context)) { on ->
                T3QuickStore.setOpenInLockdown(context, on)
                page.render()
            },
            page.row("t3s.key", context.getString(R.string.t3s_side_key), R.string.info_t3s_side_key,
                value = if (code != 0) context.getString(R.string.t3s_key_code, code) else context.getString(R.string.t3s_key_off), control = Control.Opens) {
                sideKey(page)
            },
        )
    }

    fun label(b: T3SideButton): Int = when (b) {
        T3SideButton.CHAT -> R.string.t3s_opens_chat
        T3SideButton.CARD -> R.string.t3s_opens_card
        T3SideButton.VOICE -> R.string.t3s_opens_voice
    }

    fun styleLabel(s: T3PillStyle): Int = when (s) {
        T3PillStyle.COLOUR -> R.string.t3s_pill_colour
        T3PillStyle.OUTLINE -> R.string.t3s_pill_outline
    }

    private fun pillInfo(p: T3ChatPill): Int = if (p == T3ChatPill.SCREEN) R.string.info_t3s_pill_screen else R.string.info_t3s_pill

    private fun sideKey(page: SettingsFragment) {
        val context = page.requireContext()
        if (T3QuickStore.keyCode(context) != 0) {
            T3QuickStore.setKeyCode(context, 0)
            MyAccessibilityService.service?.let { QuickKey.apply(it) }
            return page.render()
        }
        val service = MyAccessibilityService.service ?: return context.showToast(context.getString(R.string.t3s_accessibility_off))
        T3QuickStore.startLearning()
        QuickKey.apply(service)
        context.showToast(context.getString(R.string.t3s_key_press))
        // Learning stops after a while, or when the page goes, so it never takes a key pressed later
        val stop = Runnable {
            if (!T3QuickStore.learning) return@Runnable
            T3QuickStore.stopLearning()
            MyAccessibilityService.service?.let { QuickKey.apply(it) }
        }
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ stop.run(); MyAccessibilityService.service?.let { QuickKey.apply(it) } }, T3QuickStore.LEARN_MS)
        page.viewLifecycleOwner.lifecycle.addObserver(object : androidx.lifecycle.LifecycleEventObserver {
            override fun onStateChanged(source: androidx.lifecycle.LifecycleOwner, event: androidx.lifecycle.Lifecycle.Event) {
                if (event != androidx.lifecycle.Lifecycle.Event.ON_STOP && event != androidx.lifecycle.Lifecycle.Event.ON_DESTROY) return
                source.lifecycle.removeObserver(this)
                stop.run()
            }
        })
        // Drawn again once it's learned
        page.view?.postDelayed({ if (page.isAdded) page.render() }, 6000)
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
}

/** Settings › Projects › T3 › Project order: every T3 project, hold-drag to set the one order (a data list) */
internal object T3OrderList {

    fun source() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3s_project_order) },
        icon = { _, _ -> StatIcons.FOLDER },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "t3") } },
        searchable = { false },
        reorder = { context, _, keys -> T3OrderSync.dragged(context, kept(context), keys) },
        load = { context, _ ->
            val projects = T3Lists.projects(context)?.let { T3ProjectOrder.apply(it, T3Drafts.projectOrder(context)) }
            runCatching { T3OrderSync.refresh(context) }
            val icons = T3Store(context).projectsJson?.let { runCatching { T3Inbox.icons(org.json.JSONObject(it).optJSONArray("icons")) }.getOrNull() }.orEmpty()
            when {
                projects == null -> listOf(DataRow("offline", context.getString(R.string.t3_offline), section = true, wrap = true))
                projects.isEmpty() -> listOf(DataRow("none", context.getString(R.string.t3_no_projects), section = true, wrap = true))
                else -> T3ProjectOrder.apply(projects, T3Drafts.projectOrder(context)).map { p ->
                    val shared = T3Inbox.resolve(icons, p.iconId, p.title)
                    val own = ProjectRegistry.upgraded(p.title)
                    DataRow(T3ProjectOrder.key(p), p.title, shared?.grid ?: own?.icon ?: StatIcons.FOLDER, shared?.color ?: own?.color ?: ProjectRegistry.T3_AMBER,
                        thing = RowLooks.project(p))
                }
            }
        },
    )

    /** The projects as last read */
    fun kept(context: Context) = T3Store(context).projectsJson?.let { runCatching { T3Models.projects(it) }.getOrNull() }.orEmpty()
}
