package app.olauncher.ui

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.widget.TextView
import androidx.appcompat.widget.SearchView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.Recycler
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.data.AppModel
import app.olauncher.data.Constants
import app.olauncher.data.Prefs
import app.olauncher.databinding.FragmentAppDrawerBinding
import app.olauncher.helper.AppLocks
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.IconRequests
import app.olauncher.helper.Lists
import app.olauncher.helper.PendingDelete
import app.olauncher.helper.deletePinnedShortcut
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.isEinkDisplay
import app.olauncher.helper.isPrivateSpaceProfile
import app.olauncher.helper.isSystemApp
import app.olauncher.helper.openAppInfo
import app.olauncher.helper.openSearch
import app.olauncher.helper.openUrl
import app.olauncher.helper.showKeyboard
import app.olauncher.helper.showToast
import app.olauncher.helper.uninstall
import app.olauncher.helper.Websites

class AppDrawerFragment : Fragment() {

    private lateinit var prefs: Prefs
    private lateinit var adapter: AppDrawerAdapter
    private lateinit var linearLayoutManager: LinearLayoutManager

    private var flag = Constants.FLAG_LAUNCH_APP
    private var canRename = false
    private var currentAppList: List<AppModel>? = null
    private var currentPrivateSpaceApps: List<AppModel>? = null
    private var currentPrivateSpaceLocked: Boolean = true
    private var currentPrivateSpaceAvailable: Boolean = false

    private val viewModel: MainViewModel by activityViewModels()
    private var _binding: FragmentAppDrawerBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentAppDrawerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = Prefs(requireContext())
        arguments?.let {
            flag = it.getInt(Constants.Key.FLAG, Constants.FLAG_LAUNCH_APP)
            canRename = it.getBoolean(Constants.Key.RENAME, false)
        }

        initViews()
        initSearch()
        initAdapter()
        initObservers()
        initClickListeners()
    }

    private fun initViews() {
        if (flag == Constants.FLAG_HIDDEN_APPS)
            binding.search.queryHint = getString(R.string.hidden_apps)
        else if (flag in Constants.FLAG_SET_HOME_APP_1..Constants.FLAG_SET_CALENDAR_APP)
            binding.search.queryHint = getString(R.string.pick_an_app)
        try {
            val searchTextView = binding.search.findViewById<TextView>(R.id.search_src_text)
            if (searchTextView != null) searchTextView.gravity = prefs.appLabelAlignment
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun initSearch() {
        binding.search.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                if (query?.startsWith("!") == true)
                    requireContext().openUrl(Constants.URL_DUCK_SEARCH + query.replace(" ", "%20"))
                else if (adapter.itemCount == 0)
                    requireContext().openSearch(query?.trim())
                else
                    adapter.launchFirstInList()
                return true
            }

            override fun onQueryTextChange(newText: String): Boolean {
                try {
                    adapter.filter.filter(newText)
                    binding.appRename.visibility =
                        if (canRename && newText.isNotBlank()) View.VISIBLE else View.GONE
                    binding.addWebsite.visibility =
                        if (canAddWebsite() && Websites.addressFrom(newText) != null) View.VISIBLE else View.GONE
                    return true
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                return false
            }
        })
    }

    private fun initAdapter() {
        adapter = AppDrawerAdapter(
            flag,
            prefs.appLabelAlignment,
            appClickListener = { appModel ->
                viewModel.selectedApp(appModel, flag)
                if (flag == Constants.FLAG_LAUNCH_APP || flag == Constants.FLAG_HIDDEN_APPS)
                    findNavController().popBackStack(R.id.mainFragment, false)
                else
                    findNavController().popBackStack()
            },
            appInfoListener = {
                openAppInfo(
                    requireContext(),
                    it.user,
                    it.appPackage
                )
                findNavController().popBackStack(R.id.mainFragment, false)
            },
            appDeleteListener = { appModel ->
                when (appModel) {
                    is AppModel.PrivateSpaceHeader -> {}
                    is AppModel.PinnedShortcut ->
                        if (Lists.on(requireContext())) deleteLater(appModel)
                        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                            requireContext().deletePinnedShortcut(
                                packageName = appModel.appPackage,
                                shortcutIdToDelete = appModel.shortcutId,
                                user = appModel.user,
                            )
                        }

                    is AppModel.App -> {
                        if (isPrivateSpaceProfile(requireContext(), appModel.user)) {
                            openAppInfo(requireContext(), appModel.user, appModel.appPackage)
                        } else if (requireContext().isSystemApp(appModel.appPackage, appModel.user)) {
                            requireContext().showToast(getString(R.string.system_app_cannot_delete))
                            openAppInfo(requireContext(), appModel.user, appModel.appPackage)
                        } else {
                            requireContext().uninstall(appModel.appPackage)
                        }
                    }
                }
                viewModel.getAppList()
            },
            appHideListener = { appModel, position ->
                if (appModel is AppModel.PinnedShortcut) {
                    requireContext().showToast(getString(R.string.cant_hide_shortcut))
                    return@AppDrawerAdapter
                }
                adapter.appFilteredList.removeAt(position)
                adapter.notifyItemRemoved(position)
                adapter.appsList.remove(appModel)

                val newSet = mutableSetOf<String>()
                newSet.addAll(prefs.hiddenApps)
                if (flag == Constants.FLAG_HIDDEN_APPS) {
                    newSet.remove(appModel.appPackage) // for backward compatibility
                    newSet.remove(appModel.appPackage + "|" + appModel.user.toString())
                } else
                    newSet.add(appModel.appPackage + "|" + appModel.user.toString())

                prefs.hiddenApps = newSet
                if (flag != Constants.FLAG_HIDDEN_APPS) {
                    val key = appModel.appPackage + "|" + appModel.user.toString()
                    undoHide(1, { prefs.hiddenApps = prefs.hiddenApps.toMutableSet().apply { remove(key) } }) {
                        viewModel.getAppList()
                        viewModel.getHiddenApps()
                    }
                }
                if (newSet.isEmpty())
                    findNavController().popBackStack()
                if (prefs.firstHide) {
                    binding.search.hideKeyboard()
                    prefs.firstHide = false
                    viewModel.showDialog.postValue(Constants.Dialog.HIDDEN)
                    Nav.open(this@AppDrawerFragment, R.id.settingsFragment)
                }
                viewModel.getAppList()
                viewModel.getHiddenApps()
            },
            appRenameListener = { appModel, renameLabel ->
                val identifier = when (appModel) {
                    is AppModel.PinnedShortcut -> appModel.shortcutId
                    is AppModel.App -> appModel.appPackage
                    else -> return@AppDrawerAdapter
                }
                prefs.setAppRenameLabel(identifier, renameLabel)
                viewModel.getAppList()
            },
            appAddressListener = { appModel ->
                val shortcut = appModel as? AppModel.PinnedShortcut ?: return@AppDrawerAdapter
                val context = requireContext()
                askWebsiteAddress(context, Websites.addressOf(context, shortcut.shortcutId).orEmpty()) { address ->
                    if (!Websites.setAddress(context, shortcut.shortcutId, address))
                        context.showToast(getString(R.string.website_failed))
                }
            },
            isWebsite = { Websites.isWebsite(requireContext(), it) },
            privateSpaceToggleListener = {
                viewModel.togglePrivateSpaceLock()
            },
            privateSpaceSettingsListener = {
                viewModel.openPrivateSpaceSettings()
                findNavController().popBackStack(R.id.mainFragment, false)
            }
        )

        linearLayoutManager = object : LinearLayoutManager(requireContext()) {
            override fun scrollVerticallyBy(
                dx: Int,
                recycler: Recycler,
                state: RecyclerView.State,
            ): Int {
                val scrollRange = super.scrollVerticallyBy(dx, recycler, state)
                val overScroll = dx - scrollRange
                if (overScroll < -10 && binding.recyclerView.scrollState == RecyclerView.SCROLL_STATE_DRAGGING)
                    checkMessageAndExit()
                return scrollRange
            }
        }

        binding.recyclerView.layoutManager = linearLayoutManager
        adapter.setLook(requireContext(), prefs.appListPixel)
        adapter.iconNote = { IconRequests.note(requireContext(), HomeLooks.appKey(it.appPackage, it.user.toString())) }
        adapter.iconListener = { app ->
            binding.search.hideKeyboard()
            HomeSheets.appIcon(requireContext(), app.appPackage, app.user.toString(), app.appLabel) { redraw() }
        }
        adapter.changesLocked = app.olauncher.helper.Lockdown.isLocked(requireContext(), app.olauncher.helper.Lockdown.Lock.APP_CHANGES, prefs)
        adapter.appLockListener = { appModel -> HomeFragment.lockApp(requireContext(), appModel.appPackage, prefs).also { scheduleLockTick() } }
        adapter.openSingleMatch = prefs.openSingleMatch
        binding.recyclerView.adapter = adapter
        binding.root.setOnTouchListener { _, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) AppDrawerAdapter.closeOpenMenu()
            false
        }
        binding.recyclerView.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: android.view.MotionEvent): Boolean {
                if (e.actionMasked != android.view.MotionEvent.ACTION_DOWN) return false
                val open = AppDrawerAdapter.openMenuRow() ?: return false
                if (rv.findChildViewUnder(e.x, e.y) === open) return false
                AppDrawerAdapter.closeOpenMenu()
                return true
            }
        })
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (AppDrawerAdapter.closeOpenMenu()) return
                isEnabled = false
                requireActivity().onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        })
        binding.recyclerView.addOnScrollListener(getRecyclerViewOnScrollListener())
        binding.recyclerView.itemAnimator = null
        if (requireContext().isEinkDisplay().not())
            binding.recyclerView.layoutAnimation =
                AnimationUtils.loadLayoutAnimation(requireContext(), R.anim.layout_anim_from_bottom)
    }

    private fun initObservers() {
        viewModel.firstOpen.observe(viewLifecycleOwner) {
        }
        if (flag == Constants.FLAG_HIDDEN_APPS) {
            viewModel.hiddenApps.observe(viewLifecycleOwner) {
                it?.let {
                    adapter.setAppList(it.toMutableList())
                }
            }
        } else {
            viewModel.appList.observe(viewLifecycleOwner) {
                currentAppList = it
                updateCombinedAppList()
                if (flag == Constants.FLAG_LAUNCH_APP && it != null) IconRequests.drawNew(requireContext(), it)
            }
            if (flag == Constants.FLAG_LAUNCH_APP) {
                viewModel.privateSpaceAvailable.observe(viewLifecycleOwner) {
                    currentPrivateSpaceAvailable = it
                    updateCombinedAppList()
                }
                viewModel.privateSpaceLocked.observe(viewLifecycleOwner) {
                    currentPrivateSpaceLocked = it
                    updateCombinedAppList()
                }
                viewModel.privateSpaceApps.observe(viewLifecycleOwner) {
                    currentPrivateSpaceApps = it
                    updateCombinedAppList()
                }
            }
        }
    }

    private fun deleteLater(shortcut: AppModel.PinnedShortcut) {
        val app = requireContext().applicationContext
        PendingDelete.start(shortcut.shortcutId, UNDO_MS + 500L) {
            app.deletePinnedShortcut(shortcut.appPackage, shortcut.shortcutId, shortcut.user)
        }
        updateCombinedAppList()
        undoBar(getString(R.string.same_deleted, shortcut.appLabel)) {
            PendingDelete.cancel(shortcut.shortcutId)
            if (_binding != null) updateCombinedAppList()
        }
    }

    /** The list last handed to the adapter, so the same list from another observer isn't submitted again */
    private var submittedList: List<AppModel>? = null

    private fun updateCombinedAppList() {
        val apps = currentAppList ?: return
        val combined = apps.filterNot { it is AppModel.PinnedShortcut && PendingDelete.has(it.shortcutId) }.toMutableList()

        if (flag == Constants.FLAG_LAUNCH_APP && currentPrivateSpaceAvailable) {
            combined.add(AppModel.PrivateSpaceHeader(isLocked = currentPrivateSpaceLocked))
            if (!currentPrivateSpaceLocked) {
                currentPrivateSpaceApps?.let { combined.addAll(it) }
            }
        }

        if (combined == submittedList) return
        submittedList = combined.toList()
        adapter.setAppList(combined)
        // The whole list is already shown; only a typed search needs filtering
        val query = binding.search.query
        if (!query.isNullOrBlank()) adapter.filter.filter(query)
    }

    /** Websites can be added when opening apps or picking one for a home slot, lockdown or not (the browser still blocks sites) */
    private fun canAddWebsite() =
        flag == Constants.FLAG_LAUNCH_APP || flag in Constants.FLAG_SET_HOME_APP_1..Constants.FLAG_SET_HOME_APP_8

    private fun initClickListeners() {
        binding.addWebsite.setOnClickListener {
            val address = Websites.addressFrom(binding.search.query.toString()) ?: return@setOnClickListener
            val context = requireContext()
            binding.search.hideKeyboard()
            askNewWebsite(context, address) { typed, name ->
                val website = Websites.add(context, typed, name)
                    ?: return@askNewWebsite context.showToast(getString(R.string.website_failed))
                viewModel.getAppList()
                if (flag == Constants.FLAG_LAUNCH_APP) {
                    context.showToast(getString(R.string.website_added))
                    if (_binding != null) binding.search.setQuery("", false)
                } else {
                    viewModel.selectedApp(website, flag)
                    if (_binding != null) findNavController().popBackStack()
                }
            }
        }
        binding.appRename.setOnClickListener {
            val name = binding.search.query.toString().trim()
            if (name.isEmpty()) {
                requireContext().showToast(getString(R.string.type_a_new_app_name_first))
                binding.search.showKeyboard()
                return@setOnClickListener
            }

            when (flag) {
                Constants.FLAG_SET_HOME_APP_1 -> prefs.appName1 = name
                Constants.FLAG_SET_HOME_APP_2 -> prefs.appName2 = name
                Constants.FLAG_SET_HOME_APP_3 -> prefs.appName3 = name
                Constants.FLAG_SET_HOME_APP_4 -> prefs.appName4 = name
                Constants.FLAG_SET_HOME_APP_5 -> prefs.appName5 = name
                Constants.FLAG_SET_HOME_APP_6 -> prefs.appName6 = name
                Constants.FLAG_SET_HOME_APP_7 -> prefs.appName7 = name
                Constants.FLAG_SET_HOME_APP_8 -> prefs.appName8 = name
            }
            findNavController().popBackStack()
        }
    }

    private fun getRecyclerViewOnScrollListener(): RecyclerView.OnScrollListener {
        return object : RecyclerView.OnScrollListener() {

            var onTop = false

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                super.onScrollStateChanged(recyclerView, newState)
                when (newState) {

                    RecyclerView.SCROLL_STATE_DRAGGING -> {
                        onTop = !recyclerView.canScrollVertically(-1)
                        if (onTop)
                            binding.search.hideKeyboard()
                    }

                    RecyclerView.SCROLL_STATE_IDLE -> {
                        if (!recyclerView.canScrollVertically(1))
                            binding.search.hideKeyboard()
                        else if (!recyclerView.canScrollVertically(-1))
                            if (!onTop && isRemoving.not())
                                binding.search.showKeyboard(prefs.autoShowKeyboard)
                    }
                }
            }
        }
    }

    /** Set once it's closing, so an overscroll doesn't close it again */
    private var leaving = false

    private fun checkMessageAndExit() {
        if (leaving) return
        leaving = true
        findNavController().popBackStack()
        if (flag == Constants.FLAG_LAUNCH_APP)
            viewModel.checkForMessages.call()
    }

    override fun onStart() {
        super.onStart()
        keyboardDue = androidx.fragment.app.OutOfSight.now
        if (!keyboardDue) binding.search.showKeyboard(prefs.autoShowKeyboard)
    }

    private var keyboardDue = false

    override fun onResume() {
        super.onResume()
        if (keyboardDue) binding.search.showKeyboard(prefs.autoShowKeyboard)
        keyboardDue = false
        if (!prefs.appListPixel) return
        IconRequests.watch(requireContext(), this) { redraw() }
        scheduleLockTick()
    }

    override fun onPause() {
        IconRequests.unwatch(this)
        handler.removeCallbacks(lockTick)
        super.onPause()
    }

    private val handler = Handler(Looper.getMainLooper())

    private val lockTick = Runnable {
        redraw()
        scheduleLockTick()
    }

    private fun redraw() {
        if (_binding != null) adapter.redraw(binding.recyclerView)
    }

    private fun scheduleLockTick() {
        handler.removeCallbacks(lockTick)
        val context = context ?: return
        if (!prefs.appListPixel) return
        AppLocks.nextChange(AppLocks.active(context, prefs), System.currentTimeMillis())?.let { handler.postDelayed(lockTick, it) }
    }

    override fun onStop() {
        binding.search.hideKeyboard()
        super.onStop()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        AppDrawerAdapter.closeOpenMenu()
        _binding = null
    }
}
