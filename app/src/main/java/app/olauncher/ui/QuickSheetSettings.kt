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
import app.olauncher.t3.T3QuickReplies
import app.olauncher.t3.T3QuickSeveral
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Pa

/**
 * Settings › Projects › T3 › Personal Assistant: the quick sheet's own page (held from the sheet's face; holding this page's
 * header opens the sheet). Not a folder of T3: a settings path of its own ([PATH]) that [ProjectSettingsPage] knows.
 */
internal object QuickSheetSettings {

    const val PATH = "t3/assistant"

    fun title(context: Context) = context.getString(R.string.t3s_settings)

    /** The face, as an 11x11 icon */
    val icon get() = T3Pa.GRID

    fun rows(page: SettingsFragment): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        val replies = T3QuickReplies.entries
        val repliesWords = listOf(R.string.t3s_replies_all, R.string.t3s_replies_sent_here, R.string.t3s_replies_pa_sent_here).map { context.getString(it) }
        val several = T3QuickSeveral.entries
        val severalWords = listOf(R.string.t3s_newest_only, R.string.t3s_newest_first, R.string.t3s_oldest_first).map { context.getString(it) }
        val code = T3QuickStore.keyCode(context)
        return SettingsBaseFragment.Rows(
            page.segment("t3s.after", context.getString(R.string.t3s_after_sending), R.string.info_t3s_after_sending,
                listOf(context.getString(R.string.t3s_close), context.getString(R.string.t3s_stay_open)), if (T3QuickStore.stayOpen(context)) 1 else 0) {
                T3QuickStore.setStayOpen(context, it == 1)
                page.render()
            },
            page.row("t3s.replies", context.getString(R.string.t3s_replies), R.string.info_t3s_replies,
                value = repliesWords[replies.indexOf(T3QuickStore.replies(context))], control = Control.Opens) {
                pick(page, R.string.t3s_replies, repliesWords, replies.indexOf(T3QuickStore.replies(context))) { T3QuickStore.setReplies(context, replies[it]) }
            },
            page.row("t3s.several", context.getString(R.string.t3s_several), R.string.info_t3s_several,
                value = severalWords[several.indexOf(T3QuickStore.several(context))], control = Control.Opens) {
                pick(page, R.string.t3s_several, severalWords, several.indexOf(T3QuickStore.several(context))) { T3QuickStore.setSeveral(context, several[it]) }
            },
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

    private fun pick(page: SettingsFragment, title: Int, words: List<String>, now: Int, onPick: (Int) -> Unit) {
        Sheet(page.requireContext()).setMascot(Mascot.SETTINGS).setTitle(title)
            .setSingleChoiceItems(words.toTypedArray(), now) { d, i ->
                d.dismiss()
                onPick(i)
                page.render()
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    /** Off when set; else the next key pressed is learned (needs the accessibility service) */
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
                projects == null -> listOf(DataRow("offline", context.getString(R.string.t3_offline), section = true))
                projects.isEmpty() -> listOf(DataRow("none", context.getString(R.string.t3_no_projects), section = true))
                else -> T3ProjectOrder.apply(projects, T3Drafts.projectOrder(context)).map { p ->
                    val shared = T3Inbox.resolve(icons, p.iconId, p.title)
                    val own = ProjectRegistry.upgraded(p.title)
                    DataRow(T3ProjectOrder.key(p), p.title, shared?.grid ?: own?.icon ?: StatIcons.FOLDER, shared?.color ?: own?.color ?: ProjectRegistry.T3_AMBER)
                }
            }
        },
    )

    /** The projects as last read */
    fun kept(context: Context) = T3Store(context).projectsJson?.let { runCatching { T3Models.projects(it) }.getOrNull() }.orEmpty()
}
