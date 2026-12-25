package app.olauncher.ui

import android.content.Context
import android.content.pm.LauncherApps
import android.os.UserHandle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Filter
import android.widget.Filterable
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import app.olauncher.R
import app.olauncher.data.AppModel
import app.olauncher.data.Constants
import app.olauncher.databinding.AdapterAppDrawerBinding
import app.olauncher.databinding.AdapterAppDrawerMenuBinding
import app.olauncher.databinding.AdapterAppDrawerRenameBinding
import app.olauncher.databinding.AdapterPrivateSpaceHeaderBinding
import app.olauncher.data.Prefs
import app.olauncher.helper.Lists
import app.olauncher.helper.AppLocks
import app.olauncher.helper.Lockdown
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.isSystemApp
import app.olauncher.helper.showKeyboard
import java.text.Normalizer

class AppDrawerAdapter(
    private var flag: Int,
    private val appLabelGravity: Int,
    private val appClickListener: (AppModel) -> Unit,
    private val appInfoListener: (AppModel) -> Unit,
    private val appDeleteListener: (AppModel) -> Unit,
    private val appHideListener: (AppModel, Int) -> Unit,
    private val appRenameListener: (AppModel, String) -> Unit,
    private val appAddressListener: (AppModel) -> Unit = {},
    private val isWebsite: (AppModel) -> Boolean = { false },
    private val privateSpaceToggleListener: () -> Unit = {},
    private val privateSpaceSettingsListener: () -> Unit = {},
) : ListAdapter<AppModel, RecyclerView.ViewHolder>(DIFF_CALLBACK), Filterable {

    companion object {
        private var openMenu: Pair<View, () -> Unit>? = null

        fun closeOpenMenu(): Boolean {
            val (_, close) = openMenu ?: return false
            openMenu = null
            close()
            return true
        }

        fun openMenuRow(): View? = openMenu?.first

        const val VIEW_TYPE_APP = 0
        const val VIEW_TYPE_PRIVATE_HEADER = 1

        /** App rows a screen of the drawer needs, and a few for scrolling */
        private const val READY_ROWS = 16

        /**
         * Rows made ahead by [warmOne] while Home is idle (rows bind everything they show, so any drawer can
         * use them), so opening the drawer doesn't build its rows. Main thread only.
         */
        private val ready = ArrayDeque<ViewHolder>()
        private var readyOwner: java.lang.ref.WeakReference<android.content.Context>? = null
        /** The list the ready rows are made for (only for their layout params), one per activity */
        private var readyParent: RecyclerView? = null

        /** Drops rows made for another activity (a theme change recreates it) */
        private fun readyFor(context: android.content.Context): ArrayDeque<ViewHolder> {
            var owner = context
            while (owner !is android.app.Activity && owner is android.content.ContextWrapper) owner = owner.baseContext
            if (readyOwner?.get() !== owner) {
                ready.clear()
                readyParent = null
                readyOwner = java.lang.ref.WeakReference(owner)
            }
            return ready
        }

        /** Makes one more ready row; false once there are enough */
        fun warmOne(context: android.content.Context): Boolean {
            val rows = readyFor(context)
            if (rows.size >= READY_ROWS) return false
            val parent = readyParent ?: RecyclerView(context).apply { layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context) }
                .also { readyParent = it }
            rows += ViewHolder(AdapterAppDrawerBinding.inflate(LayoutInflater.from(context), parent, false))
            return true
        }

        private val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val SEPARATORS = Regex("[-_+,. ]")

        private fun takeReady(context: android.content.Context): ViewHolder? = readyFor(context).removeFirstOrNull()

        val DIFF_CALLBACK = object : DiffUtil.ItemCallback<AppModel>() {
            override fun areItemsTheSame(oldItem: AppModel, newItem: AppModel): Boolean = when {
                oldItem is AppModel.App && newItem is AppModel.App ->
                    oldItem.appPackage == newItem.appPackage && oldItem.user == newItem.user

                oldItem is AppModel.PinnedShortcut && newItem is AppModel.PinnedShortcut ->
                    oldItem.shortcutId == newItem.shortcutId && oldItem.user == newItem.user

                oldItem is AppModel.PrivateSpaceHeader && newItem is AppModel.PrivateSpaceHeader -> true

                else -> false
            }

            override fun areContentsTheSame(oldItem: AppModel, newItem: AppModel): Boolean =
                oldItem == newItem
        }
    }

    private var autoLaunch = true
    private var isBangSearch = false
    private val appFilter = createAppFilter()
    private val myUserHandle = android.os.Process.myUserHandle()

    var longPressEnabled: Boolean = true
    var changesLocked: Boolean = false
    var appLockListener: (AppModel) -> Long? = { null }
    var iconListener: (AppModel.App) -> Unit = {}
    var iconNote: (AppModel.App) -> String? = { null }
    var look: AppLooks.ListLook? = null
        private set
    private var looked = 0

    fun setLook(context: Context, pixel: Boolean) {
        look = if (pixel) AppLooks.ListLook(context) else null
        looked++
    }

    fun redraw(list: RecyclerView) {
        if (look != null) setLook(list.context, true)
        for (i in 0 until list.childCount) (list.getChildViewHolder(list.getChildAt(i)) as? ViewHolder)?.let(::redraw)
    }

    private fun redraw(holder: ViewHolder) {
        holder.looked = looked
        holder.dress(look, iconNote) { redraw(holder) }
    }

    override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) {
        if (holder is ViewHolder && holder.looked != looked) redraw(holder)
    }

    /** Off: a single match waits for a tap or Enter */
    var openSingleMatch: Boolean = true
    var appsList: MutableList<AppModel> = mutableListOf()
    var appFilteredList: MutableList<AppModel> = mutableListOf()

    override fun getItemViewType(position: Int): Int {
        return when (appFilteredList.getOrNull(position)) {
            is AppModel.PrivateSpaceHeader -> VIEW_TYPE_PRIVATE_HEADER
            else -> VIEW_TYPE_APP
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            VIEW_TYPE_PRIVATE_HEADER -> PrivateSpaceHeaderViewHolder(
                AdapterPrivateSpaceHeaderBinding.inflate(
                    LayoutInflater.from(parent.context),
                    parent,
                    false
                )
            )

            else -> takeReady(parent.context) ?: ViewHolder(
                AdapterAppDrawerBinding.inflate(
                    LayoutInflater.from(parent.context),
                    parent,
                    false
                )
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        try {
            if (appFilteredList.isEmpty() || position == RecyclerView.NO_POSITION) return
            val appModel = appFilteredList[holder.bindingAdapterPosition]
            when (holder) {
                is PrivateSpaceHeaderViewHolder -> {
                    holder.bind(
                        appLabelGravity,
                        look,
                        privateSpaceToggleListener,
                        privateSpaceSettingsListener,
                    )
                }

                is ViewHolder -> {
                    holder.bind(
                        flag,
                        appLabelGravity,
                        myUserHandle,
                        appModel,
                        longPressEnabled,
                        appClickListener,
                        appDeleteListener,
                        appInfoListener,
                        appHideListener,
                        appRenameListener,
                        appAddressListener,
                        isWebsite(appModel),
                        changesLocked,
                        appLockListener,
                        iconListener,
                    )
                    redraw(holder)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun getFilter(): Filter = this.appFilter

    private fun createAppFilter(): Filter {
        return object : Filter() {
            override fun performFiltering(charSearch: CharSequence?): FilterResults {
                isBangSearch = charSearch?.startsWith("!") ?: false
                autoLaunch = charSearch?.startsWith(" ")?.not() ?: true

                val appFilteredList = (if (charSearch.isNullOrBlank()) appsList
                else appsList.filter { app ->
                    app !is AppModel.PrivateSpaceHeader && appLabelMatches(app.appLabel, charSearch)
                } as MutableList<AppModel>)

                val filterResults = FilterResults()
                filterResults.values = appFilteredList
                return filterResults
            }

            @Suppress("UNCHECKED_CAST")
            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                results?.values?.let {
                    val items = it as MutableList<AppModel>
                    appFilteredList = items
                    submitList(appFilteredList) {
                        autoLaunch()
                    }
                }
            }
        }
    }

    private fun autoLaunch() {
        try {
            if (itemCount == 1
                && autoLaunch
                && openSingleMatch
                && isBangSearch.not()
                && flag == Constants.FLAG_LAUNCH_APP
                && appFilteredList.isNotEmpty()
                && appFilteredList[0] !is AppModel.PrivateSpaceHeader
            ) appClickListener(appFilteredList[0])
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** Labels without accents and separators, made once per label (filtering runs off the main thread) */
    private val plainLabels = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun appLabelMatches(appLabel: String, charSearch: CharSequence): Boolean {
        return appLabel.contains(charSearch.trim(), true) ||
            plainLabels.getOrPut(appLabel) {
                Normalizer.normalize(appLabel, Normalizer.Form.NFD).replace(DIACRITICS, "").replace(SEPARATORS, "")
            }.contains(charSearch, true)
    }

    fun setAppList(appsList: MutableList<AppModel>) {
        // Add empty app for bottom padding in recyclerview and assign to list
        appsList.add(
            AppModel.App(
                appLabel = "",
                key = null,
                appPackage = "",
                activityClassName = "",
                isNew = false,
                user = android.os.Process.myUserHandle()
            )
        )
        this.appsList = appsList
        this.appFilteredList = appsList
        submitList(appsList)
    }

    fun launchFirstInList() {
        val first = appFilteredList.firstOrNull { it !is AppModel.PrivateSpaceHeader }
        if (first != null) appClickListener(first)
    }

    class PrivateSpaceHeaderViewHolder(private val binding: AdapterPrivateSpaceHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(
            appLabelGravity: Int,
            look: AppLooks.ListLook?,
            toggleListener: () -> Unit,
            settingsListener: () -> Unit,
        ) = with(binding) {
            privateSpaceTitle.gravity = appLabelGravity
            privateSpaceTitle.side = appLabelGravity
            privateSpaceTitle.row = look?.row(root.context, "", "", true, privateSpaceTitle.text.toString(), locked = true, note = null) {}
            privateSpaceTitle.setOnClickListener { toggleListener() }
            privateSpaceTitle.setOnLongClickListener {
                settingsListener()
                true
            }
        }
    }

    class ViewHolder(private val binding: AdapterAppDrawerBinding) :
        RecyclerView.ViewHolder(binding.root) {

        /** The row's menu and rename box, made the first time they're needed */
        private var menu: AdapterAppDrawerMenuBinding? = null
        private var rename: AdapterAppDrawerRenameBinding? = null

        /** What the row shows now, which its menu and rename box act on */
        private var flag = Constants.FLAG_LAUNCH_APP
        private var appModel: AppModel? = null
        private var website = false
        private var appDeleteListener: (AppModel) -> Unit = {}
        private var appInfoListener: (AppModel) -> Unit = {}
        private var appHideListener: (AppModel, Int) -> Unit = { _, _ -> }
        private var appRenameListener: (AppModel, String) -> Unit = { _, _ -> }
        private var appAddressListener: (AppModel) -> Unit = {}
        private var changesLocked = false
        private var appLockListener: (AppModel) -> Long? = { null }
        private var iconListener: (AppModel.App) -> Unit = {}
        var looked = -1

        fun bind(
            flag: Int,
            appLabelGravity: Int,
            myUserHandle: UserHandle,
            appModel: AppModel,
            longPressEnabled: Boolean,
            clickListener: (AppModel) -> Unit,
            appDeleteListener: (AppModel) -> Unit,
            appInfoListener: (AppModel) -> Unit,
            appHideListener: (AppModel, Int) -> Unit,
            appRenameListener: (AppModel, String) -> Unit,
            appAddressListener: (AppModel) -> Unit,
            website: Boolean,
            changesLocked: Boolean,
            appLockListener: (AppModel) -> Long?,
            iconListener: (AppModel.App) -> Unit,
        ) = with(binding) {
            this@ViewHolder.iconListener = iconListener
            this@ViewHolder.changesLocked = changesLocked
            this@ViewHolder.appLockListener = appLockListener
            this@ViewHolder.flag = flag
            this@ViewHolder.appModel = appModel
            this@ViewHolder.website = website
            this@ViewHolder.appDeleteListener = appDeleteListener
            this@ViewHolder.appInfoListener = appInfoListener
            this@ViewHolder.appHideListener = appHideListener
            this@ViewHolder.appRenameListener = appRenameListener
            this@ViewHolder.appAddressListener = appAddressListener
            if (openMenu?.first === root) openMenu = null
            menu?.root?.visibility = View.GONE
            rename?.root?.visibility = View.GONE
            appTitle.visibility = View.VISIBLE

            appTitle.gravity = appLabelGravity
            appTitle.side = appLabelGravity
            otherProfileIndicator.isVisible = appModel.user != myUserHandle

            appTitle.setOnClickListener { clickListener(appModel) }

            appTitle.setOnLongClickListener {
                // JLauncher's own entry (Personal Assistant) can't be hidden, renamed or uninstalled from here
                if (longPressEnabled && appModel.appPackage.isNotEmpty() && appModel.appPackage != root.context.packageName) showMenu(appModel)
                true
            }
        }

        fun dress(look: AppLooks.ListLook?, iconNote: (AppModel.App) -> String?, onColor: () -> Unit) {
            val appModel = appModel ?: return
            val context = binding.root.context
            val title = binding.appTitle
            val name = if (appModel.isNew) appModel.appLabel + " ✦" else appModel.appLabel
            val app = (appModel as? AppModel.App)?.takeIf { it.appPackage.isNotEmpty() }
            val locked = app != null && Lockdown.blockFor(context, app.appPackage, opening = false)?.gentle == false
            title.alpha = if (locked) 0.4f else 1f
            title.row = look?.row(context, appModel.appPackage, appModel.user.toString(), appModel is AppModel.PinnedShortcut, appModel.appLabel, locked,
                app?.takeIf { !locked }?.let(iconNote)) { if (this.appModel === appModel) onColor() }
            val until = if (look != null && locked) AppLocks.shownUntil(context, appModel.appPackage, Prefs(context)) else null
            title.text = if (until == null) name else HomeAppView.lockedName(name, until)
        }

        private fun showMenu(appModel: AppModel) {
            val menu = menu()
            with(menu) {
                appDelete.alpha = when (
                    appModel is AppModel.PinnedShortcut || !root.context.isSystemApp(appModel.appPackage, appModel.user)
                ) {
                    true -> 1.0f
                    false -> 0.5f
                }
                appHide.text = if (flag == Constants.FLAG_HIDDEN_APPS)
                    root.context.getString(R.string.adapter_show)
                else
                    root.context.getString(R.string.adapter_hide)
                appHide.alpha = when (appModel is AppModel.PinnedShortcut) {
                    true -> 0.5f
                    false -> 1.0f
                }
                // Only allow renaming non hidden apps
                appRename.isVisible = flag != Constants.FLAG_HIDDEN_APPS
                // A website added in JLauncher has its address (Link) where an app has its info; shortcuts are deleted, not uninstalled
                appInfo.setText(if (website) R.string.website_link else R.string.info)
                appDelete.setText(if (appModel is AppModel.PinnedShortcut) R.string.action_delete else R.string.delete)
                appInfo.setCompoundDrawablesRelativeWithIntrinsicBounds(0, if (website) R.drawable.ic_link else R.drawable.ic_info, 0, 0)
                appLock.isVisible = appModel is AppModel.App && app.olauncher.helper.AppLocks.canLock(root.context, appModel.appPackage)
                if (appLock.isVisible) HomeFragment.showLockLeft(appLock, root.context, appModel.appPackage, app.olauncher.data.Prefs(root.context))
                appIcon.isVisible = binding.appTitle.row != null && appModel is AppModel.App
                val lists = app.olauncher.helper.Lists.on(root.context)
                val shortcut = appModel is AppModel.PinnedShortcut
                appHide.isVisible = !lists || !shortcut
                appDelete.isVisible = !lists || shortcut || !root.context.isSystemApp(appModel.appPackage, appModel.user)
                AppMenu.warn(appDelete)
                fade(this, appModel)
            }
            closeOpenMenu()
            binding.appTitle.visibility = View.INVISIBLE
            menu.root.visibility = View.VISIBLE
            HomeFragment.fitLabels(menu.root as ViewGroup)
            openMenu = binding.root to {
                if (menu.root.visibility == View.VISIBLE) {
                    menu.root.visibility = View.GONE
                    binding.appTitle.visibility = View.VISIBLE
                }
            }
        }

        /** The menu, its buttons acting on whatever the row shows when they're tapped */
        private fun menu(): AdapterAppDrawerMenuBinding = menu ?: AdapterAppDrawerMenuBinding.bind(binding.appHideStub.inflate()).also { m ->
            menu = m
            m.appLock.setOnClickListener {
                val appModel = appModel ?: return@setOnClickListener
                if (appLockListener(appModel) == null) return@setOnClickListener
                HomeFragment.showLockLeft(m.appLock, it.context, appModel.appPackage, app.olauncher.data.Prefs(it.context))
                fade(m, appModel)
                HomeFragment.fitLabels(m.root as ViewGroup)
                (bindingAdapter as? AppDrawerAdapter)?.redraw(this)
            }
            m.appIcon.setOnClickListener {
                val appModel = appModel as? AppModel.App ?: return@setOnClickListener
                closeOpenMenu()
                iconListener(appModel)
            }
            m.appRename.setOnClickListener {
                if (refused(it)) return@setOnClickListener
                val appModel = appModel ?: return@setOnClickListener
                if (appModel.appPackage.isNotEmpty()) {
                    val r = rename()
                    r.etAppRename.hint = getAppName(r.etAppRename.context, appModel.appPackage, appModel.user)
                    r.etAppRename.setText(appModel.appLabel)
                    r.etAppRename.setSelectAllOnFocus(true)
                    app.olauncher.ui.KeptText.bind(r.etAppRename, "rename|${appModel.appPackage}|${appModel.user}", appModel.appLabel)
                    r.root.visibility = View.VISIBLE
                    m.root.visibility = View.GONE
                    r.etAppRename.showKeyboard()
                    r.etAppRename.imeOptions = EditorInfo.IME_ACTION_DONE
                }
            }
            m.appInfo.setOnClickListener {
                if (refused(it)) return@setOnClickListener
                val appModel = appModel ?: return@setOnClickListener
                if (website) {
                    m.root.visibility = View.GONE
                    binding.appTitle.visibility = View.VISIBLE
                    appAddressListener(appModel)
                } else appInfoListener(appModel)
            }
            m.appDelete.setOnClickListener { if (!refused(it)) appModel?.let(appDeleteListener) }
            m.appMenuClose.visibility = View.GONE
            val appButtons = mapOf<View, String>(m.appLock to "lock", m.appRename to "rename", m.appHide to "hide", m.appIcon to "icon", m.appInfo to "info", m.appDelete to "uninstall")
            (m.root as? android.widget.LinearLayout)?.let { row ->
                HoldRow.ordered(row, app.olauncher.helper.HoldRowOrder.APPS) { appButtons[it] }
                HoldRow.rearrangeable(row, app.olauncher.helper.HoldRowOrder.APPS) { appButtons[it] }
            }
            m.appHide.setOnClickListener { if (!refused(it)) appModel?.let { appHideListener(it, bindingAdapterPosition) } }
        }

        private fun appLocked(context: android.content.Context, appModel: AppModel?): String? =
            if (appModel is AppModel.App) HomeFragment.appLockRefusal(context, appModel.appPackage, app.olauncher.data.Prefs(context)) else null

        private fun fade(m: AdapterAppDrawerMenuBinding, appModel: AppModel) {
            if (changesLocked || appLocked(m.root.context, appModel) != null) listOf(m.appDelete, m.appRename, m.appHide, m.appInfo).forEach { it.alpha = 0.4f }
            else listOf(m.appRename, m.appInfo).forEach { it.alpha = 1f }
        }

        private fun refused(view: View): Boolean = changesLocked || appLocked(view.context, appModel) != null

        /** The rename box, its listeners added once */
        private fun rename(): AdapterAppDrawerRenameBinding = rename ?: AdapterAppDrawerRenameBinding.bind(binding.renameStub.inflate()).also { r ->
            rename = r
            val et = r.etAppRename
            et.onFocusChangeListener = View.OnFocusChangeListener { _, hasFocus ->
                binding.appTitle.visibility = if (hasFocus) View.INVISIBLE else View.VISIBLE
            }
            et.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val appModel = appModel ?: return
                    et.hint = getAppName(et.context, appModel.appPackage, appModel.user)
                }

                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    et.hint = ""
                }
            })
            et.setOnEditorActionListener { _, actionCode, _ ->
                val appModel = appModel
                if (actionCode == EditorInfo.IME_ACTION_DONE && appModel != null) {
                    val renameLabel = et.text.toString().trim()
                    if (Lists.on(et.context)) r.tvSaveRename.performClick()
                    else if (renameLabel.isNotBlank() && appModel.appPackage.isNotBlank()) {
                        appRenameListener(appModel, renameLabel)
                        r.root.visibility = View.GONE
                    }
                }
                false
            }
            r.tvSaveRename.setOnClickListener {
                val appModel = appModel ?: return@setOnClickListener
                et.hideKeyboard()
                val renameLabel = et.text.toString().trim()
                if (renameLabel.isNotBlank() && appModel.appPackage.isNotBlank()) {
                    appRenameListener(appModel, renameLabel)
                    r.root.visibility = View.GONE
                } else {
                    appRenameListener(appModel, getAppName(et.context, appModel.appPackage, appModel.user))
                    r.root.visibility = View.GONE
                }
            }
            r.appRenameClose.setOnClickListener {
                r.root.visibility = View.GONE
                binding.appTitle.visibility = View.VISIBLE
            }
        }

        private fun getAppName(context: Context, appPackage: String, user: UserHandle): String {
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            return try {
                val activityList = launcherApps.getActivityList(appPackage, user)
                if (activityList.isNotEmpty()) {
                    activityList.first().label.toString()
                } else {
                    val packageManager = context.packageManager
                    packageManager.getApplicationLabel(
                        packageManager.getApplicationInfo(appPackage, 0)
                    ).toString()
                }
            } catch (_: Exception) {
                "" // As a fallback, display an empty string.
            }
        }
    }
}
