package app.olauncher.ui

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.graphics.Rect
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.bundleOf
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import android.view.HapticFeedbackConstants
import androidx.core.view.setPadding
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.data.AppModel
import app.olauncher.data.Constants
import app.olauncher.data.MoodStore
import app.olauncher.data.Prefs
import app.olauncher.databinding.FragmentHomeBinding
import app.olauncher.helper.Arrangement
import app.olauncher.helper.HomeLook
import app.olauncher.helper.HomeLook.Part
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.Lockdown
import app.olauncher.helper.MoodPrompt
import app.olauncher.helper.Skies
import app.olauncher.scene.SceneTarget
import app.olauncher.helper.Spending
import app.olauncher.helper.SwipeTargets
import app.olauncher.helper.isAccessServiceEnabled
import app.olauncher.helper.isSystemApp
import app.olauncher.helper.uninstall
import app.olauncher.helper.Weather
import app.olauncher.helper.appUsagePermissionGranted
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.expandNotificationDrawer
import app.olauncher.helper.getChangedAppTheme
import app.olauncher.helper.getUserHandleFromString
import app.olauncher.helper.isPackageInstalled
import app.olauncher.helper.isPackageStillInstalled
import app.olauncher.helper.openAlarmApp
import app.olauncher.helper.openCalendar
import app.olauncher.helper.openCameraApp
import app.olauncher.helper.openDialerApp
import app.olauncher.helper.openSearch
import app.olauncher.helper.setPlainWallpaperByTheme
import app.olauncher.helper.showToast
import app.olauncher.listener.OnSwipeTouchListener
import app.olauncher.listener.ViewSwipeTouchListener
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

class HomeFragment : Fragment(), View.OnClickListener, View.OnLongClickListener {

    private lateinit var prefs: Prefs
    private lateinit var viewModel: MainViewModel
    private lateinit var deviceManager: DevicePolicyManager

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = Prefs(requireContext())
        viewModel = activity?.run {
            ViewModelProvider(this)[MainViewModel::class.java]
        } ?: throw Exception("Invalid Activity")

        deviceManager = context?.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

        underRow = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        binding.mainLayout.addView(underRow, binding.mainLayout.indexOfChild(binding.moneyWidget),
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        // The money widget lives in the rows by the clock from the start, never moved out of the
        // animating main layout once it shows (see detach)
        detach(binding.moneyWidget)
        underRow.addView(binding.moneyWidget)
        lockdownWidget = lockdownWidgetView()
        underRow.addView(lockdownWidget)
        appsPadding = binding.homeAppsLayout.paddingTop to binding.homeAppsLayout.paddingBottom
        clockMarginTop = (binding.dateTimeLayout.layoutParams as FrameLayout.LayoutParams).topMargin
        initObservers()
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, endMovingOnBack)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, closeRowOnBack)
        setHomeAlignment(prefs.homeAlignment)
        drawing = HomeDrawing(this, binding.mainLayout, binding.mainLayout.indexOfChild(underRow), binding.dateTimeLayout,
            listOf(binding.clock, binding.date), binding.homeAppsLayout, appViews, { bubble }) { listOf(binding.screenTimeLayout, underRow) }
        bubble = HomeBubble(this, binding.mainLayout, bubbleHost)
        appsSides = binding.homeAppsLayout.paddingLeft
        appPadding = binding.homeApp1.paddingTop
        dotsMargin = (binding.pageIndicator.layoutParams as FrameLayout.LayoutParams).bottomMargin
        applyLayout()
        initSwipeTouchListener()
        initClickListeners()
    }

    /** Keeps the battery in the date line current while home shows */
    private val batteryChanged = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: android.content.Intent) {
            // The sticky broadcast lands just after onResume, which has drawn the same line: skip it when
            // the level hasn't changed
            if (_binding != null) populateDateTime(intent)
            app.olauncher.helper.Battery.recordLater(context, intent)
        }
    }

    override fun onResume() {
        super.onResume()
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(requireContext(), batteryChanged,
                android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        populateHomeScreen(false)
        listenForCounts()
        app.olauncher.helper.IconRequests.watch(requireContext(), this) { if (_binding != null && top != null) populateHomeApps() }
        verifyHomeAppsLater()
        viewModel.isOlauncherDefault()
        app.olauncher.helper.AppLook.statusBar(requireActivity().window, prefs.showStatusBar)
        showMoodPromptIfDue()
        WhatsNewSheet.showIfUpdated(requireContext())
        BackupNotice.showIfStopped(this)
        AlmanacSheet.showIfDue(this, app.olauncher.t3.AlmanacStore.HOME)
        DefensivePrompt.showIfDue(this) { if (_binding != null) populateHomeScreen(false) }
        app.olauncher.t3.T3AppUpdate.onChange = { if (_binding != null) showAppUpdate() }
        showAppUpdate()
        app.olauncher.t3.T3AppUpdate.check(requireContext())
        app.olauncher.t3.T3AutoInstall.schedule(requireContext())
        T3RowNumbers.home(requireContext())
        // The check done on the Mac: the prompt here goes
        app.olauncher.helper.StatsSync.onTaken = { if (_binding != null && isResumed) showMoodPromptIfDue() }
        scheduleMidnightRefresh()
        warmLists()
        if (top == null) drawing?.resume() else top?.resume()
        bubble?.resume()
        if (viewModel.moveHomeWidgets && top != null) viewModel.moveHomeWidgets = false
        if (viewModel.moveHomeWidgets) {
            viewModel.moveHomeWidgets = false
            // Once the widgets have been laid out
            handler.postDelayed({ if (_binding != null) startMovingWidgets() }, 400)
        }
    }

    private fun warmLists() {
        android.os.Looper.myQueue().addIdleHandler {
            val context = context ?: return@addIdleHandler false
            if (!isResumed) return@addIdleHandler false
            ReadAhead.home(context)
            false
        }
        // The drawer's rows, one each time the main thread is idle, so Home never waits on them
        android.os.Looper.myQueue().addIdleHandler {
            val activity = activity ?: return@addIdleHandler false
            isResumed && AppDrawerAdapter.warmOne(activity)
        }
    }

    override fun onPause() {
        app.olauncher.t3.T3AppUpdate.onChange = null
        bubble?.pause()
        drawing?.pause()
        top?.pause()
        app.olauncher.helper.NotificationCounts.listen(null)
        app.olauncher.helper.IconRequests.unwatch(this)
        stopMovingWidgets()
        runCatching { requireContext().unregisterReceiver(batteryChanged) }
        handler.removeCallbacks(midnightRefresh)
        handler.removeCallbacks(moodPromptCheck)
        handler.removeCallbacks(lockdownTick)
        handler.removeCallbacks(appLockTick)
        app.olauncher.helper.StatsSync.onTaken = null
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        closeAppRowHook = { closeAppRow() || RowRename.close() }
        homePressedHook = {
            if (top == null) drawing?.arrive() else top?.arrive()
            bubble?.homePressed()
        }
    }

    override fun onStop() {
        closeAppRow()
        closeAppRowHook = null
        homePressedHook = null
        super.onStop()
    }

    private val handler = Handler(Looper.getMainLooper())

    /** The date and today's screen time only refresh on resume, so roll them over if home is open at midnight. */
    private val midnightRefresh = Runnable {
        if (_binding == null) return@Runnable
        populateDateTime()
        // Hides a prompt left open from yesterday
        showMoodPromptIfDue()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && requireContext().appUsagePermissionGranted())
            viewModel.getTodaysScreenTime(force = true)
        viewModel.getWeather(force = true)
        scheduleMidnightRefresh()
    }

    private fun scheduleMidnightRefresh() {
        handler.removeCallbacks(midnightRefresh)
        val nextMidnight = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // A second late, so "today" has definitely changed
        handler.postDelayed(midnightRefresh, nextMidnight - System.currentTimeMillis() + 1000)
    }

    override fun onClick(view: View) {
        when (view.id) {
            R.id.lock -> {}
            R.id.recents -> {}
            R.id.clock -> openClockApp()
            R.id.date -> openCalendarApp()
            R.id.nextAlarm -> openNextAlarm()
            R.id.setDefaultLauncher -> {
                if (LockdownGate.stopIfLocked(requireContext(), Lockdown.Lock.LAUNCHER)) return
                viewModel.resetLauncherLiveData.call()
            }
            R.id.tvScreenTime -> openScreenTimeDigitalWellbeing()
            R.id.moodAvatar -> openMoodTracker()
            R.id.weatherIcon, R.id.tvWeather -> openWeather()
            R.id.moneyWidget -> openMoney()

            else -> {
                try { // Launch app
                    val appLocation = view.tag.toString().toInt()
                    homeAppClicked(appLocation)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    private fun openClockApp() {
        if (AlarmPages.openClock(this)) return
        if (prefs.clockAppPackage.isBlank())
            openAlarmApp(requireContext())
        else
            launchApp(
                "Clock",
                prefs.clockAppPackage,
                prefs.clockAppClassName,
                prefs.clockAppUser
            )
    }

    private fun openNextAlarm() {
        AlarmPages.homeLine(requireContext())?.let { (alarm, time) -> Nav.open(this, AlarmPages.route(alarm.id, time)) }
    }

    private fun openCalendarApp() {
        if (prefs.calendarAppPackage.isBlank())
            openCalendar(requireContext())
        else
            launchApp(
                "Calendar",
                prefs.calendarAppPackage,
                prefs.calendarAppClassName,
                prefs.calendarAppUser
            )
    }

    override fun onLongClick(view: View): Boolean {
        if (view.id in HOME_APP_IDS) return true.also { showHomeAppRow(view) }
        if (app.olauncher.helper.Lists.on(requireContext())) partOf(view)?.let { return true.also { _ -> openPartSettings(it) } }
        when (view.id) {
            R.id.moodAvatar -> runCatching {
                if (RowGate.refuses(requireContext(), R.id.statFragment, bundleOf(StatFragment.STAT_ID to MoodStore.MOOD))) return true
                findNavController().navigate(R.id.action_mainFragment_to_statFragment, bundleOf(StatFragment.STAT_ID to MoodStore.MOOD))
            }
            // Picking one replaces the old; backing out keeps it
            R.id.clock -> showAppList(Constants.FLAG_SET_CLOCK_APP)

            R.id.date -> showAppList(Constants.FLAG_SET_CALENDAR_APP)

            R.id.tvScreenTime -> {
                showAppList(Constants.FLAG_SET_SCREEN_TIME_APP)
            }

            R.id.setDefaultLauncher -> {
                prefs.hideSetDefaultLauncher = true
                binding.setDefaultLauncher.visibility = View.GONE
                if (viewModel.isOlauncherDefault.value != true) {
                    requireContext().showToast(R.string.set_as_default_launcher)
                    findNavController().navigate(R.id.action_mainFragment_to_settingsFragment)
                }
            }
        }
        return true
    }

    private fun partOf(view: View): Part? = when (view.id) {
        R.id.clock -> Part.CLOCK
        R.id.date -> Part.DATE
        R.id.moodAvatar, R.id.tvScreenTime -> Part.SCREEN_TIME
        R.id.weatherIcon, R.id.tvWeather -> Part.WEATHER
        R.id.moneyWidget -> Part.MONEY
        else -> null
    }

    private fun openPartSettings(part: Part) {
        if (part == Part.FACE) AvatarSettings.route(this).let { Nav.open(this, it) }
        else if (HomeLooks.classic(requireContext())) Nav.open(this, Routes.settings(this, SettingsFragment.HOME))
        else Nav.open(this, Routes.itemSettings(this, SettingsFragment.HOME, HomeSettingsPage.PART + part.id))
    }

    private var appRow: View? = null
    private var appRowBackdrop: View? = null
    private var appRowHeld: View? = null
    private var lockedInRow = false

    private val closeRowOnBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            closeAppRow()
        }
    }

    fun closeAppRow(): Boolean {
        val row = appRow ?: return false
        (row.parent as? ViewGroup)?.removeView(row)
        appRowBackdrop?.let { (it.parent as? ViewGroup)?.removeView(it) }
        appRowHeld?.visibility = View.VISIBLE
        appRow = null
        appRowBackdrop = null
        appRowHeld = null
        closeRowOnBack.isEnabled = false
        if (_binding != null) showAppUpdate()
        if (lockedInRow) {
            lockedInRow = false
            if (_binding != null) populateHomeApps()
        }
        return true
    }

    private fun showHomeAppRow(view: View) {
        val context = requireContext()
        val slot = view.tag.toString().toIntOrNull() ?: return
        val flag = Constants.FLAG_SET_HOME_APP_1 + slot - 1
        val page = prefs.homePage
        val values = prefs.homeSlot(page, slot)
        val name = values["APP_NAME"] as? String
        if (name.isNullOrEmpty()) return showAppList(flag, false, true)
        val pkg = values["APP_PACKAGE"] as? String ?: ""
        val user = getUserHandleFromString(context, values["APP_USER"] as? String ?: "")
        val isApp = values["IS_SHORTCUT"] != true && pkg.isNotEmpty()
        closeAppRow()
        val restricted = Lockdown.isLocked(context, Lockdown.Lock.APP_CHANGES, prefs)
        val main = binding.mainLayout
        val menu = app.olauncher.databinding.HomeAppMenuBinding.inflate(layoutInflater, main, false)
        val guardedButtons = mutableListOf<TextView>()
        fun fade() = guardedButtons.forEach { it.alpha = if (restricted || appLockRefusal(context, if (isApp) pkg else "", prefs) != null) 0.4f else 1f }
        fun button(button: TextView, shown: Boolean, guarded: Boolean, run: () -> Unit) {
            button.isVisible = shown
            if (guarded) guardedButtons += button
            button.setOnClickListener {
                if (guarded && (restricted || appLockRefusal(context, if (isApp) pkg else "", prefs) != null)) return@setOnClickListener
                closeAppRow()
                run()
            }
        }
        menu.homeAppLock.isVisible = isApp && app.olauncher.helper.AppLocks.canLock(context, pkg)
        showLockLeft(menu.homeAppLock, context, pkg, prefs)
        menu.homeAppLock.setOnClickListener {
            if (lockApp(context, pkg, prefs) == null) return@setOnClickListener
            lockedInRow = true
            showLockLeft(menu.homeAppLock, context, pkg, prefs)
            fade()
            if (menu.root.parent === main) fitLabels(menu.root)
        }
        button(menu.homeAppReplace, true, true) { showAppList(flag, true, true) }
        button(menu.homeAppRename, true, true) {
            if (app.olauncher.helper.Lists.on(context)) renameInRow(view, page, slot, name, if (isApp) pkg else "", user) else renameHomeApp(slot, name)
        }
        button(menu.homeAppRemove, true, true) {
            prefs.removeHomeSlot(page, slot)
            hideHomeApps()
            populateHomeApps()
        }
        button(menu.homeAppIcon, isApp && top != null, false) {
            HomeSheets.appIcon(context, pkg, values["APP_USER"] as? String ?: "", name) { if (_binding != null) populateHomeApps() }
        }
        button(menu.homeAppInfo, isApp, true) { app.olauncher.helper.openAppInfo(context, user, pkg) }
        button(menu.homeAppUninstall, isApp && !context.isSystemApp(pkg, user), true) {
            if (user != android.os.Process.myUserHandle()) app.olauncher.helper.openAppInfo(context, user, pkg)
            else context.uninstall(pkg)
        }
        fade()
        AppMenu.warn(menu.homeAppUninstall)
        val appButtons = mapOf<View, String>(menu.homeAppLock to "lock", menu.homeAppReplace to "replace", menu.homeAppRename to "rename",
            menu.homeAppRemove to "remove", menu.homeAppIcon to "icon", menu.homeAppInfo to "info", menu.homeAppUninstall to "uninstall")
        HoldRow.ordered(menu.root, app.olauncher.helper.HoldRowOrder.APPS) { appButtons[it] }
        HoldRow.rearrangeable(menu.root, app.olauncher.helper.HoldRowOrder.APPS) { appButtons[it] }
        val backdrop = View(context).apply {
            isClickable = true
            setOnClickListener { closeAppRow() }
        }
        main.addView(backdrop, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val row = scrolling(menu.root, main.width)
        row.measure(View.MeasureSpec.makeMeasureSpec(main.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val at = IntArray(2).also { view.getLocationInWindow(it) }
        val mainAt = IntArray(2).also { main.getLocationInWindow(it) }
        val top = (at[1] - mainAt[1] + view.height / 2 - row.measuredHeight / 2).coerceIn(0, (main.height - row.measuredHeight).coerceAtLeast(0))
        main.addView(row, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = top })
        if (row === menu.root) fitLabels(row)
        view.visibility = View.INVISIBLE
        appRow = row
        appRowBackdrop = backdrop
        appRowHeld = view
        closeRowOnBack.isEnabled = true
        showAppUpdate()
    }

    private fun scrolling(cells: LinearLayout, width: Int): ViewGroup {
        val shown = cells.children.filter { it.isVisible }.toList()
        if (top == null || HoldRow.fits(shown.size, width)) return cells
        val each = HoldRow.scrollCell(width)
        cells.children.forEach { it.layoutParams = LinearLayout.LayoutParams(each, LinearLayout.LayoutParams.WRAP_CONTENT) }
        cells.setPadding(0, 0, 0, 0)
        return android.widget.HorizontalScrollView(cells.context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(0, 6.dpToPx(), 0, 6.dpToPx())
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            isFocusable = true
            addView(cells, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun renameInRow(view: View, page: Int, slot: Int, name: String, pkg: String, user: android.os.UserHandle) {
        val context = requireContext()
        val own = if (pkg.isEmpty()) "" else AppNames.own(context, pkg, user)
        RowRename.show(view, name, own, "home|$page|$slot|$pkg") { typed ->
            val text = typed.ifEmpty { own }
            if (text.isEmpty() || text == name || _binding == null || prefs.homeSlot(page, slot)["APP_NAME"] != name) return@show
            prefs.setHomeSlot(page, slot, prefs.homeSlot(page, slot) + ("APP_NAME" to text))
            populateHomeApps()
        }
    }

    private fun renameHomeApp(slot: Int, name: String) {
        val context = requireContext()
        val input = android.widget.EditText(context).apply {
            setText(name)
            setSelectAllOnFocus(true)
            isSingleLine = true
        }
        Sheet(context)
            .setTitle(R.string.rename)
            .setView(input)
            .showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.okay) { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) return@setPositiveButton
                when (slot) {
                    1 -> prefs.appName1 = text
                    2 -> prefs.appName2 = text
                    3 -> prefs.appName3 = text
                    4 -> prefs.appName4 = text
                    5 -> prefs.appName5 = text
                    6 -> prefs.appName6 = text
                    7 -> prefs.appName7 = text
                    8 -> prefs.appName8 = text
                }
                populateHomeApps()
            }
            .show()
        input.requestFocus()
    }

    private fun showAppUpdate() {
        val state = app.olauncher.t3.T3AppUpdate.state
        val line = binding.appUpdate
        line.setText(when (state) {
            app.olauncher.t3.T3AppUpdate.State.DOWNLOADING -> R.string.t3_update_downloading
            app.olauncher.t3.T3AppUpdate.State.INSTALLING -> R.string.t3_update_installing
            else -> R.string.t3_update_ready
        })
        line.isVisible = state != app.olauncher.t3.T3AppUpdate.State.NONE && appRow == null &&
            !binding.setDefaultLauncher.isVisible && !binding.firstRunTips.isVisible
        top?.relayout()
    }

    private fun initObservers() {
        if (prefs.firstSettingsOpen) {
            binding.firstRunTips.visibility = View.VISIBLE
            binding.setDefaultLauncher.visibility = View.GONE
        } else binding.firstRunTips.visibility = View.GONE

        viewModel.refreshHome.observe(viewLifecycleOwner) {
            populateHomeScreen(it)
            if (it) verifyHomeAppsLater(force = true)
        }
        viewModel.isOlauncherDefault.observe(viewLifecycleOwner, Observer {
            if (binding.firstRunTips.isVisible) return@Observer
            binding.setDefaultLauncher.isVisible = it.not()
                    && prefs.hideSetDefaultLauncher.not()
                    && !Lockdown.isLocked(requireContext(), Lockdown.Lock.LAUNCHER, prefs)
            showAppUpdate()
        })
        viewModel.homeAppAlignment.observe(viewLifecycleOwner) {
            setHomeAlignment(it)
        }
        viewModel.toggleDateTime.observe(viewLifecycleOwner) {
            populateDateTime()
        }
        viewModel.screenTimeValue.observe(viewLifecycleOwner) {
            it?.let { binding.tvScreenTime.text = it }
            top?.refresh()
        }
        viewModel.screenTimeMillis.observe(viewLifecycleOwner) {
            it ?: return@observe
            showScreenFace(it)
            binding.moodAvatar.visibility = View.VISIBLE
            top?.refresh()
            if (top == null) drawing?.show()
        }
        viewModel.weather.observe(viewLifecycleOwner) {
            val today = it?.today
            binding.weatherColumn.isVisible = today != null && prefs.weatherOn
            top?.refresh()
            today ?: return@observe
            // Today's conditions, coloured by the temperature now
            val now = it.upcomingHours(1).firstOrNull()
            binding.weatherIcon.code = today.code
            binding.weatherIcon.tint = Weather.tempColor(now?.temp ?: today.max, it.fahrenheit)
            binding.weatherIcon.contentDescription = Weather.conditionName(requireContext(), today.code)
            binding.tvWeather.text = Weather.homeText(now?.uv ?: today.uv)
        }
        binding.mainLayout.viewTreeObserver.addOnGlobalLayoutListener {
            if (top != null) return@addOnGlobalLayoutListener
            alignScreenTimeWithDateTime()
            drawing?.place()
        }
        viewModel.showRecentApps.observe(viewLifecycleOwner) {
            binding.recents.performClick()
        }
    }

    private fun initSwipeTouchListener() {
        val context = requireContext()
        binding.mainLayout.setOnTouchListener(getSwipeGestureListener(context))
        // Holding an app and letting go picks another; holding and dragging moves it
        appViews.forEach { app ->
            app.setOnTouchListener(HoldToDrag(getViewSwipeTouchListener(context, app), onHold = { onLongClick(it) }) { view, x, y -> startAppDrag(view, x, y) })
        }
    }

    private fun initClickListeners() {
        binding.lock.setOnClickListener(this)
        binding.recents.setOnClickListener(this)
        binding.clock.setOnClickListener(this)
        binding.date.setOnClickListener(this)
        binding.nextAlarm.setOnClickListener(this)
        binding.clock.setOnLongClickListener(this)
        binding.date.setOnLongClickListener(this)
        binding.setDefaultLauncher.setOnClickListener(this)
        binding.appUpdate.setOnClickListener { app.olauncher.t3.T3AppUpdate.install(requireContext()) }
        binding.setDefaultLauncher.setOnLongClickListener(this)
        binding.tvScreenTime.setOnClickListener(this)
        binding.tvScreenTime.setOnLongClickListener(this)
        binding.moodAvatar.setOnClickListener(this)
        binding.moodAvatar.setOnLongClickListener(this)
        binding.moneyWidget.setOnClickListener(this)
        binding.weatherIcon.setOnClickListener(this)
        binding.tvWeather.setOnClickListener(this)
        if (app.olauncher.helper.Lists.on(requireContext()))
            listOf(binding.moneyWidget, binding.weatherIcon, binding.tvWeather).forEach { it.setOnLongClickListener(this) }
        // Holding and dragging moves them; holding and letting go does what holding always did
        listOf(binding.clock, binding.date).forEach { it.setOnTouchListener(HoldToDrag { _, x, y -> startClockDrag(x, y) }) }
        listOf(binding.weatherIcon to Arrangement.WEATHER, binding.tvWeather to Arrangement.WEATHER,
            binding.moodAvatar to Arrangement.SCREEN_TIME, binding.tvScreenTime to Arrangement.SCREEN_TIME,
            binding.moneyWidget to Arrangement.MONEY).forEach { (view, key) ->
            view.setOnTouchListener(HoldToDrag { _, x, y -> startWidgetDrag(key, x, y) })
        }
    }

    // --- Moving things on the home screen ---

    private val appViews
        get() = listOf(binding.homeApp1, binding.homeApp2, binding.homeApp3, binding.homeApp4,
            binding.homeApp5, binding.homeApp6, binding.homeApp7, binding.homeApp8)

    /** The row under the one beside the clock (above it when the clock is at the bottom) */
    private lateinit var underRow: LinearLayout

    private var drawing: HomeDrawing? = null
    private var top: HomeTop? = null
    private var appsSides = 0
    private var appPadding = 0
    private var dotsMargin = 0

    /** Where the under row was when a widget drag started, kept until it ends */
    private var heldUnderTop: Int? = null

    /** The apps' padding at the top and bottom, and the clock's margin, as laid out with the clock at the top */
    private var appsPadding = 0 to 0
    private var clockMarginTop = 0

    private fun pieceOf(key: String): View = when (key) {
        Arrangement.WEATHER -> binding.weatherColumn
        Arrangement.SCREEN_TIME -> binding.screenTimeColumn
        Arrangement.LOCKDOWN -> lockdownWidget
        else -> binding.moneyWidget
    }

    private fun keyOf(piece: View) = when (piece) {
        binding.weatherColumn -> Arrangement.WEATHER
        binding.screenTimeColumn -> Arrangement.SCREEN_TIME
        lockdownWidget -> Arrangement.LOCKDOWN
        else -> Arrangement.MONEY
    }

    // --- Lockdown's widget: a lock that adds time to a timed lockdown ---

    private lateinit var lockdownWidget: LinearLayout
    private lateinit var lockdownWidgetIcon: View
    private lateinit var lockdownWidgetText: TextView
    private lateinit var lockdownWidgetPool: TextView
    /** Whether the last look found a break running, so the home apps show locked or not as soon as that changes */
    private var lockdownWidgetOnBreak: Boolean? = null

    private fun lockdownWidgetView(): LinearLayout {
        val context = requireContext()
        lockdownWidgetIcon = View(context).apply {
            background = StatIcons.drawable(StatIcons.LOCK, LOCKDOWN_BLUE, 24.dpToPx())
        }
        lockdownWidgetText = androidx.appcompat.widget.AppCompatTextView(context, null, 0).apply {
            setTextAppearance(R.style.TextSmall)
            gravity = Gravity.CENTER
            isSingleLine = true
            // The size of the money's days, beside it
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.date_size) * 0.88f)
            setPadding(10.dpToPx(), 5.dpToPx(), 10.dpToPx(), 10.dpToPx())
        }
        // The break time saved up, under the time, the same size
        lockdownWidgetPool = androidx.appcompat.widget.AppCompatTextView(context, null, 0).apply {
            setTextAppearance(R.style.TextSmall)
            gravity = Gravity.CENTER
            isSingleLine = true
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.date_size) * 0.88f)
            setPadding(10.dpToPx(), 0, 10.dpToPx(), 10.dpToPx())
            visibility = View.GONE
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            // The lock fills its square edge to edge, so it's drawn smaller than the other icons to look their size
            // Level with the money figure beside it, which is about this tall and 4dp down, so their texts line up too
            addView(lockdownWidgetIcon, LinearLayout.LayoutParams(24.dpToPx(), 24.dpToPx()).apply { topMargin = 4.dpToPx() })
            // Its own width, not the column's: a column sized to its children leaves out ones that fill it, so the time was cut to the lock's width
            addView(lockdownWidgetText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(lockdownWidgetPool, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            setOnClickListener { addLockdownTime() }
            // Held and let go: between a break and lockdown; held on: the Lockdown page; held and dragged: moved
            setOnTouchListener(HoldToDrag(onHold = { onLockdownWidgetHold() }, onLongHold = { openLockdown() }) { _, x, y ->
                startWidgetDrag(Arrangement.LOCKDOWN, x, y)
            })
        }
    }

    /**
     * Held: on a break, the break ends and lockdown blocks again; locked with breaks on, a break; with
     * lockdown off or no breaks, there's nothing to switch, so the Lockdown page
     */
    private fun onLockdownWidgetHold() {
        val context = requireContext()
        val on = Lockdown.isOn(context, prefs)
        when {
            on && Lockdown.onBreak(prefs) -> {
                buzz(context)
                lockdownGate.endBreak()
                populateLockdownWidget()
            }
            on && Lockdown.breaks(prefs).on -> {
                buzz(context)
                lockdownGate.takeBreak { populateLockdownWidget() }
            }
            else -> openLockdown()
        }
    }

    private fun openLockdown() {
        runCatching { findNavController().navigate(R.id.settingsFragment, androidx.core.os.bundleOf(SettingsFragment.PAGE to SettingsFragment.LOCKDOWN)) }
    }

    /** Asks for and starts breaks from the home screen */
    private val lockdownGate by lazy { LockdownGate(this) { populateLockdownWidget() } }

    /**
     * The widget's own way of writing a duration: only the biggest unit, so the column stays centred
     * ("23h", "12m"); minutes are rounded up, never under 1m
     */
    private fun widgetDuration(ms: Long): String {
        val minutes = ((ms + 59_999) / 60_000).coerceAtLeast(1)
        return if (minutes >= 60) getString(R.string.hours_short, (minutes / 60).toInt())
            else getString(R.string.minutes_short, minutes.toInt())
    }

    /** Off: a faded lock and what a tap adds. On: how long until it opens. On a break: the lock open, counting down the break. */
    private fun populateLockdownWidget() {
        val context = requireContext()
        lockdownWidget.isVisible = prefs.lockdownHomeWidget
        if (!prefs.lockdownHomeWidget) return top?.refresh() ?: Unit
        val on = Lockdown.isOn(context, prefs)
        val pool = Lockdown.updatePool(context, prefs)
        val onBreak = on && Lockdown.onBreak(prefs)
        if (lockdownWidgetOnBreak != null && lockdownWidgetOnBreak != onBreak) populateHomeApps()
        lockdownWidgetOnBreak = onBreak
        lockdownWidgetIcon.background = if (onBreak) StatIcons.drawable(StatIcons.UNLOCK, Style.Palette.GREEN, 24.dpToPx())
            else StatIcons.drawable(StatIcons.LOCK, LOCKDOWN_BLUE, 24.dpToPx())
        lockdownWidgetText.text = when {
            onBreak -> LockdownGate.clockText(Lockdown.breakUntil(prefs) - System.currentTimeMillis())
            !on -> "+" + widgetDuration(prefs.lockdownWidgetMinutes * 60_000L)
            else -> Lockdown.activeUntil(context, prefs)?.let { widgetDuration(it - System.currentTimeMillis()) }
                ?: getString(R.string.on)
        }
        // The pool, whenever breaks are on; during a break the time above is the break's
        val showPool = Lockdown.breaks(prefs).on && !onBreak
        lockdownWidgetPool.isVisible = showPool
        lockdownWidgetPool.text = "(" + LockdownGate.poolText(pool.banked) + ")"
        lockdownWidgetText.updatePadding(bottom = if (showPool) 0 else 10.dpToPx())
        lockdownWidget.alpha = if (on) 1f else 0.45f
        lockdownWidget.contentDescription = getString(R.string.lockdown) + ", " +
            (if (onBreak) getString(R.string.lockdown_on_break) + " " else "") + lockdownWidgetText.text +
            (if (showPool) ", " + getString(R.string.lockdown_pooled, LockdownGate.poolText(pool.banked)) else "")
        top?.refresh()
        // A break counts down by the second
        handler.removeCallbacks(lockdownTick)
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) handler.postDelayed(lockdownTick, if (onBreak) 1_000 else 30_000)
    }

    /** A tap: the set amount more of timed lockdown, on the devices Start uses */
    private fun addLockdownTime() {
        val context = requireContext()
        Lockdown.addTime(context, prefs.lockdownWidgetMinutes * 60_000L, prefs)
        buzz(context)
        Lockdown.timedEnd(context, prefs)?.let { context.showToast(getString(R.string.lockdown_locked_until, LockdownGate.time(context, it))) }
        app.olauncher.helper.LockdownSystem.syncLater(context)
        populateLockdownWidget()
    }

    private fun buzz(context: Context) = buzzOnce(context)

    /** Keeps the widget's time left current while home shows */
    private val lockdownTick = object : Runnable {
        override fun run() {
            if (_binding == null) return
            // It schedules the next tick itself
            populateLockdownWidget()
        }
    }

    /**
     * Takes [view] off its parent with the parent's layout animation off. A view taken off an animating
     * layout and put in another is detached again by the old one when its fade-out ends, which crashes.
     */
    private fun detach(view: View) {
        val parent = view.parent as? ViewGroup ?: return
        val transition = parent.layoutTransition
        parent.layoutTransition = null
        parent.removeView(view)
        parent.layoutTransition = transition
    }

    /** Puts the weather, screen time and money in their rows, in their order */
    private fun arrangeWidgets() {
        val context = requireContext()
        val order = Arrangement.order(context, Arrangement.HOME, Arrangement.HOME_ITEMS)
        val under = Arrangement.underClock(context)
        listOf(binding.screenTimeLayout to order.filter { it !in under }, underRow to order.filter { it in under }).forEach { (row, keys) ->
            keys.forEachIndexed { i, key ->
                val piece = pieceOf(key)
                if (piece.parent == row && row.indexOfChild(piece) == i) return@forEachIndexed
                detach(piece)
                row.addView(piece, minOf(i, row.childCount), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        }
    }

    /** The clock at the top or the bottom, the apps keeping clear of it */
    private fun placeClock() {
        val bottom = Arrangement.clockAtBottom(requireContext())
        val params = binding.dateTimeLayout.layoutParams as FrameLayout.LayoutParams
        val gravity = if (bottom) Gravity.BOTTOM else Gravity.TOP
        if (params.gravity != gravity) {
            params.gravity = gravity
            params.topMargin = if (bottom) 0 else clockMarginTop
            params.bottomMargin = if (bottom) 64.dpToPx() else 0
            binding.dateTimeLayout.layoutParams = params
        }
        val (top, end) = appsPadding
        val apps = binding.homeAppsLayout
        if (bottom) apps.setPadding(apps.paddingLeft, end, apps.paddingRight, top + 64.dpToPx())
        else apps.setPadding(apps.paddingLeft, top, apps.paddingRight, end)
    }

    private fun hideZone(label: Int = R.string.hide) = DragSession.Zone(HIDE, getString(label), Gravity.TOP or Gravity.CENTER_HORIZONTAL)

    private fun hid(undo: (Context) -> Unit) = hiddenBar(undo) { if (_binding != null) shownAgain() }

    private fun shownAgain() {
        viewModel.toggleDateTime()
        viewModel.getWeather()
        placeClock()
        populateHomeScreen(false)
    }

    /** Glides the widgets aside while one is dragged */
    private var widgetReflow: Reflow? = null

    /**
     * An app, moved among the others, off the home screen, or to another page: held at the left or
     * right edge for a moment, the page turns and it can be let go among that page's apps.
     */
    private fun startAppDrag(view: View, x: Float, y: Float): DragSession? {
        closeAppRow()
        val layout = binding.homeAppsLayout
        val slot = view.tag.toString().toIntOrNull() ?: return null
        val list = ListDrag(layout, null) { it in appViews }
        list.start(view)
        val from = prefs.homePage
        val pages = prefs.homePages
        var shownPage = from
        // On another page: the slot of that page each of the other app views shows, and the one this app fills
        val showing = HashMap<View, Int>()
        var free = 0
        var lastY = y
        var side = 0
        lateinit var session: DragSession

        fun freeOn(page: Int) = HomeDrag.freeSlot({ !prefs.isHomeSlotEmpty(page, it) }, prefs.homeAppsNum.coerceIn(1, 8))

        /** The app views in [order], moved without ever taking the dragged one off the layout (that would end its touch) */
        fun arrange(order: List<View>) {
            order.filter { it != view }.forEach { layout.removeView(it) }
            order.forEachIndexed { i, child -> if (child != view) layout.addView(child, i.coerceAtMost(layout.childCount)) }
        }

        fun showPage(page: Int) {
            shownPage = page
            prefs.homePage = page
            populatePageIndicator()
            showing.clear()
            arrange(appViews)
            hideHomeApps()
            if (page == from) {
                populateHomeApps()
            } else {
                val shown = prefs.homeAppsNum.coerceIn(1, 8)
                free = freeOn(page) ?: return
                val slots = (1..shown).filter { it != free }
                appViews.filter { it != view }.zip(slots).forEach { (app, s) ->
                    val values = prefs.homeSlot(page, s)
                    app.isVisible = true
                    setHomeAppText(app as TextView, values["APP_NAME"] as? String ?: "", values["APP_PACKAGE"] as? String ?: "",
                        values["APP_USER"] as? String ?: "", values["IS_SHORTCUT"] as? Boolean ?: false, values["SHORTCUT_ID"] as? String)
                    showing[app] = s
                }
                view.isVisible = true
            }
            // Still the faint one that shows where it lands
            view.alpha = 0.25f
            list.move(lastY)
        }

        val turn = object : Runnable {
            override fun run() {
                if (_binding == null || side == 0) return
                val page = HomeDrag.pageAfter(shownPage, side, pages)
                if (page != from && freeOn(page) == null) {
                    requireContext().showToast(getString(R.string.page_full, page + 1))
                    return
                }
                layout.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val w = layout.width * 0.3f
                val towards = side
                layout.animate().cancel()
                layout.animate().translationX(-towards * w).alpha(0f).setDuration(PAGE_OUT_MS)
                    .setInterpolator(android.view.animation.AccelerateInterpolator()).withEndAction {
                        if (_binding == null) return@withEndAction
                        showPage(page)
                        layout.translationX = towards * w
                        layout.animate().translationX(0f).alpha(1f).setDuration(PAGE_IN_MS)
                            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                    }.start()
                // Once each time it reaches the edge: held there, it stays on this page (onMove turns again after it leaves and comes back)
            }
        }

        /** The views back in their places, showing the current page's apps */
        fun reset() {
            layout.removeCallbacks(turn)
            layout.animate().cancel()
            layout.translationX = 0f
            layout.alpha = 1f
            layout.post {
                if (_binding == null) return@post
                appViews.forEachIndexed { i, app ->
                    if (layout.getChildAt(i) != app) {
                        layout.removeView(app)
                        layout.addView(app, i)
                    }
                }
                hideHomeApps()
                populateHomeApps()
            }
        }

        val main = binding.mainLayout
        session = DragSession(view, x, y, zones = listOf(hideZone(R.string.remove_from_home)),
            onMove = { mx, my ->
                lastY = my
                list.move(my)
                val at = IntArray(2).also { main.getLocationOnScreen(it) }
                val now = if (pages > 1) HomeDrag.edgeSide(mx - at[0], main.width.toFloat(), EDGE_DP.dpToPx().toFloat()) else 0
                if (now != side) {
                    side = now
                    layout.removeCallbacks(turn)
                    if (now != 0) layout.postDelayed(turn, EDGE_HOLD_MS)
                }
            },
            onEnd = {
                list.stop()
                layout.removeCallbacks(turn)
            },
            onCancel = { reset() },
            landing = {
                // No page turn during the glide to where it lands
                layout.removeCallbacks(turn)
                side = 0
                if (session.hovering == HIDE || !view.isAttachedToWindow) null
                else IntArray(2).also { view.getLocationOnScreen(it) }.let { android.graphics.PointF(it[0] - view.translationX, it[1] - view.translationY) }
            }) { key ->
            if (_binding == null) return@DragSession
            val shown = layout.children.filter { it in appViews && it.isVisible }.toList()
            when {
                key == HIDE && Lockdown.isLocked(requireContext(), Lockdown.Lock.APP_CHANGES, prefs) ->
                    LockdownGate.locked(requireContext(), LockdownGate.lockedMessage(requireContext()))
                key == HIDE -> appLockRefusal(requireContext(), prefs.homeSlot(from, slot)["APP_PACKAGE"] as? String ?: "", prefs)
                    ?.let { LockdownGate.locked(requireContext(), it) } ?: prefs.removeHomeSlot(from, slot)
                shownPage == from -> {
                    val order = shown.mapNotNull { it.tag.toString().toIntOrNull() }
                    HomeDrag.orderAfterDrop(order)?.let { prefs.reorderHomeSlots(from, it) }
                }
                // Into the free slot, then that page's slots in the order they showed
                prefs.moveHomeSlotToPage(from, slot, shownPage) ->
                    HomeDrag.orderAfterDrop(shown.map { if (it == view) free else showing[it] ?: free })?.let { prefs.reorderHomeSlots(shownPage, it) }
                else -> requireContext().showToast(getString(R.string.page_full, shownPage + 1))
            }
            reset()
        }
        return session
    }

    /** The clock, to the top or the bottom, or hidden */
    private fun startClockDrag(x: Float, y: Float): DragSession {
        val clock = binding.dateTimeLayout
        val main = IntArray(2).also { binding.mainLayout.getLocationOnScreen(it) }
        val here = IntArray(2).also { clock.getLocationOnScreen(it) }
        val width = clock.width.toFloat()
        val height = clock.height.toFloat()
        val left = here[0].toFloat()
        val top = main[1] + clockMarginTop.toFloat()
        val bottom = main[1] + binding.mainLayout.height - 64.dpToPx() - height
        return DragSession(clock, x, y, zones = listOf(hideZone()),
            slots = listOf(DragSession.Slot(TOP, android.graphics.RectF(left, top, left + width, top + height)),
                DragSession.Slot(BOTTOM, android.graphics.RectF(left, bottom, left + width, bottom + height)))) { key ->
            val context = requireContext()
            when (key) {
                HIDE -> {
                    val before = prefs.dateTimeVisibility
                    prefs.dateTimeVisibility = Constants.DateTime.OFF
                    viewModel.toggleDateTime()
                    hid { prefs.dateTimeVisibility = before }
                }
                TOP, BOTTOM -> Arrangement.setClockAtBottom(context, key == BOTTOM)
            }
            placeClock()
            populateScreenTime()
        }
    }

    /**
     * The weather, screen time, money or lockdown, along its row, into the other row, or hidden. While
     * it's carried, a gap its size opens where it would land and the others glide aside to make it.
     */
    private fun startWidgetDrag(key: String, x: Float, y: Float): DragSession? {
        val piece = pieceOf(key)
        if (!piece.isVisible || piece.width == 0) return null
        val rows = listOf(binding.screenTimeLayout, underRow)
        val home = rows.indexOfFirst { piece.parent == it }
        if (home < 0) return null
        fun shownIn(row: LinearLayout, gap: View?) = row.children.filter { it != piece && it != gap && it.isVisible && it.width > 0 }.toList()
        // Where each row was when the drag started, so where it lands doesn't shift as the others move
        val pieceAt = IntArray(2).also { piece.getLocationOnScreen(it) }
        val w = piece.width
        val h = piece.height
        val clockBottom = Arrangement.clockAtBottom(requireContext())
        val bands = rows.mapIndexed { r, row ->
            val others = shownIn(row, null)
            if (others.isEmpty()) {
                // Where it would sit alone in the row
                val first = rows[0]
                val firstAt = IntArray(2).also { first.getLocationOnScreen(it) }
                val top = when {
                    r == 0 -> firstAt[1].toFloat()
                    clockBottom -> firstAt[1] - h.toFloat()
                    else -> firstAt[1] + maxOf(first.height, h).toFloat()
                }
                val left = if (first.width > 0) firstAt[0] + first.width - w.toFloat() else pieceAt[0].toFloat()
                HomeDrag.Row(top, top + h, left, left + w, emptyList())
            } else {
                val rowAt = IntArray(2).also { row.getLocationOnScreen(it) }
                HomeDrag.Row(rowAt[1].toFloat(), rowAt[1].toFloat() + row.height, rowAt[0].toFloat(), rowAt[0].toFloat() + row.width,
                    others.map { rowAt[0] + (it.left + it.right) / 2f })
            }
        }
        val start = home to shownIn(rows[home], null).count { rows[home].indexOfChild(it) < rows[home].indexOfChild(piece) }

        // The gap: an empty view the piece's size, where it would land
        val gap = View(requireContext())
        val gapParams = LinearLayout.LayoutParams(piece.layoutParams as LinearLayout.LayoutParams).apply { width = w; height = h }
        var gapAt: Pair<Int, Int>? = null
        fun moveGap(to: Pair<Int, Int>?) {
            if (to == gapAt) return
            detach(gap)
            gapAt = to
            if (to == null) return
            val row = rows[to.first]
            val before = shownIn(row, gap).getOrNull(to.second)
            row.addView(gap, if (before == null) row.childCount else row.indexOfChild(before), gapParams)
        }

        // Both rows keep their height while it's carried, so a row it leaves empty doesn't close up under the finger
        val heldHeights = rows.map { it.minimumHeight }
        rows.forEach { it.minimumHeight = it.height }
        heldUnderTop = (underRow.layoutParams as FrameLayout.LayoutParams).topMargin

        // The piece itself stays in its row, out of sight, so its touches keep coming
        widgetReflow?.end()
        val reflow = Reflow(binding.mainLayout) { rows.flatMap { it.children.toList() }.filter { it != gap } }
        widgetReflow = reflow
        moveGap(start)
        piece.isVisible = false
        reflow.start()

        lateinit var session: DragSession
        fun clear() {
            detach(gap)
            gapAt = null
            rows.forEachIndexed { i, row -> row.minimumHeight = heldHeights[i] }
            heldUnderTop = null
            piece.isVisible = true
            reflow.stop()
        }
        session = DragSession(piece, x, y, zones = listOf(hideZone()),
            onMove = { mx, my ->
                moveGap(if (session.hovering == HIDE) null else HomeDrag.target(bands, mx, my, WIDGET_REACH_DP.dpToPx().toFloat()) ?: start)
            },
            onCancel = { clear() },
            landing = {
                if (session.hovering == HIDE || gapAt == null || !gap.isAttachedToWindow) null
                else IntArray(2).also { gap.getLocationOnScreen(it) }.let { android.graphics.PointF(it[0].toFloat(), it[1].toFloat()) }
            }) { drop ->
            val landed = gapAt
            clear()
            if (_binding == null) return@DragSession
            val context = requireContext()
            when {
                drop == HIDE -> {
                    when (key) {
                        Arrangement.WEATHER -> {
                            prefs.weatherOn = false
                            viewModel.getWeather()
                        }
                        Arrangement.SCREEN_TIME -> hideScreenTime()
                        Arrangement.LOCKDOWN -> prefs.lockdownHomeWidget = false
                        else -> Spending.setShowOnHome(context, false)
                    }
                    if (key != Arrangement.SCREEN_TIME) hid { app ->
                        when (key) {
                            Arrangement.WEATHER -> prefs.weatherOn = true
                            Arrangement.LOCKDOWN -> prefs.lockdownHomeWidget = true
                            else -> Spending.setShowOnHome(app, true)
                        }
                    }
                }
                landed != null && landed != start -> {
                    val (r, k) = landed
                    // Every piece in each row, shown or not, in its order, and this one put at the k-th shown place
                    val keys = rows.map { row -> row.children.filter { it != piece }.toList() }
                    val target = keys[r]
                    val shown = target.filter { it.isVisible && it.width > 0 }
                    val before = shown.getOrNull(k)
                    val inRow = target.toMutableList().apply { add(if (before == null) size else indexOf(before), piece) }
                    val all = rows.indices.map { if (it == r) inRow else keys[it] }
                    Arrangement.save(context, Arrangement.HOME, all.flatten().map(::keyOf), Arrangement.hidden(context, Arrangement.HOME))
                    Arrangement.setUnderClock(context, all[1].map(::keyOf).toSet())
                }
            }
            populateScreenTime()
            populateMoney()
            populateLockdownWidget()
        }
        return session
    }

    private fun setHomeAlignment(horizontalGravity: Int = prefs.homeAlignment) {
        val verticalGravity = if (prefs.homeBottomAlignment) Gravity.BOTTOM else Gravity.CENTER_VERTICAL
        binding.homeAppsLayout.gravity = horizontalGravity or verticalGravity
        binding.dateTimeLayout.gravity = horizontalGravity
        appViews.forEach { it.side = horizontalGravity }
        binding.homeApp1.gravity = horizontalGravity
        binding.homeApp2.gravity = horizontalGravity
        binding.homeApp3.gravity = horizontalGravity
        binding.homeApp4.gravity = horizontalGravity
        binding.homeApp5.gravity = horizontalGravity
        binding.homeApp6.gravity = horizontalGravity
        binding.homeApp7.gravity = horizontalGravity
        binding.homeApp8.gravity = horizontalGravity
    }

    /** The battery level the date line last showed, so a battery broadcast with the same level draws nothing */
    private var shownBattery = -1
    private var shownDateLine: String? = null
    private var shownNext: String? = null

    /** [batteryIntent]: an ACTION_BATTERY_CHANGED broadcast, read for the level instead of asking BatteryManager */
    private fun populateDateTime(batteryIntent: android.content.Intent? = null) {
        val battery = if (prefs.showStatusBar) -1 else batteryIntent?.let {
            val level = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) null else level * 100 / scale
        } ?: (requireContext().getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val dateFormat = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
        var dateText = dateFormat.format(Date())
        val next = AlarmPages.homeLine(requireContext())?.second
        if (batteryIntent != null && battery == shownBattery && dateText == shownDateLine && next == shownNext) return
        shownNext = next
        shownBattery = battery
        shownDateLine = dateText
        top?.let { return it.refresh() }

        binding.dateTimeLayout.isVisible = prefs.dateTimeVisibility != Constants.DateTime.OFF
        binding.clock.isVisible = Constants.DateTime.isTimeVisible(prefs.dateTimeVisibility)
        binding.date.isVisible = Constants.DateTime.isDateVisible(prefs.dateTimeVisibility)

        if (battery > 0)
            dateText = getString(R.string.day_battery, dateText, battery)
        binding.date.text = dateText.replace(".,", ",")
        binding.nextAlarm.isVisible = next != null && binding.date.isVisible
        if (next != null) {
            binding.nextAlarm.text = next
            binding.nextAlarm.contentDescription = getString(R.string.alarm_next, next)
            val size = binding.nextAlarm.textSize.toInt()
            binding.nextAlarm.setCompoundDrawablesRelative(StatIcons.drawable(RowIcons.BELL, Style.Palette.AMBER, size, false).apply { setBounds(0, 0, size, size) }, null, null, null)
            binding.nextAlarm.setTextColor(Style.Palette.AMBER)
        }
    }

    /** Beside the clock: today's weather, then the mood avatar and screen time. */
    private fun populateScreenTime() {
        val context = requireContext()
        val showScreenTime = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && context.appUsagePermissionGranted() &&
            app.olauncher.helper.Arrangement.SCREEN_TIME !in app.olauncher.helper.Arrangement.hidden(context, app.olauncher.helper.Arrangement.HOME)
        val showWeather = Weather.isEnabled(context)
        if (top != null) {
            viewModel.getWeather()
            if (showScreenTime || AvatarNow.needsScreenTime(context) || prefs.homeScene && prefs.sceneScreen && context.appUsagePermissionGranted()) viewModel.getTodaysScreenTime()
            top?.refresh()
            return
        }
        arrangeWidgets()
        placeClock()
        val moneyBeside = (Arrangement.MONEY !in Arrangement.underClock(context) && Spending.showOnHome(context)) ||
            (Arrangement.LOCKDOWN !in Arrangement.underClock(context) && prefs.lockdownHomeWidget)
        binding.screenTimeColumn.isVisible = showScreenTime
        showScreenFace(viewModel.screenTimeMillis.value)
        binding.moodAvatar.visibility = when {
            showScreenTime && viewModel.screenTimeMillis.value != null -> View.VISIBLE
            showScreenTime && showWeather -> View.INVISIBLE
            else -> View.GONE
        }
        viewModel.getWeather()
        if (!showScreenTime && !showWeather && !moneyBeside) {
            binding.screenTimeLayout.visibility = View.GONE
            if (AvatarNow.needsScreenTime(context)) viewModel.getTodaysScreenTime()
            return
        }

        if (showScreenTime || AvatarNow.needsScreenTime(context)) viewModel.getTodaysScreenTime()
        binding.screenTimeLayout.visibility = View.VISIBLE

        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val horizontalMargin = if (isLandscape) 64.dpToPx() else 10.dpToPx()
        val marginTop = if (isLandscape) {
            if (prefs.dateTimeVisibility == Constants.DateTime.DATE_ONLY) 36.dpToPx() else 56.dpToPx()
        } else {
            if (prefs.dateTimeVisibility == Constants.DateTime.DATE_ONLY) 45.dpToPx() else 72.dpToPx()
        }
        // Once laid out, alignScreenTimeWithDateTime owns the top margin; resetting it here makes the
        // column jump down and back on every refresh
        val alignedTop = (binding.screenTimeLayout.layoutParams as FrameLayout.LayoutParams).topMargin
            .takeIf { binding.dateTimeLayout.isVisible && binding.dateTimeLayout.height > 0 }
        val movedTo = widgetsAt(binding.screenTimeLayout)
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            if (movedTo != null) {
                gravity = Gravity.TOP or Gravity.LEFT
                leftMargin = movedTo.first
                topMargin = movedTo.second
            } else {
                topMargin = alignedTop ?: marginTop
                marginStart = horizontalMargin
                marginEnd = horizontalMargin
                gravity = if (prefs.homeAlignment == Gravity.END) Gravity.START else Gravity.END
            }
        }
        binding.screenTimeLayout.layoutParams = params
        binding.tvScreenTime.setPadding(10.dpToPx(), 4.dpToPx(), 10.dpToPx(), 10.dpToPx())
    }

    private fun populateMoney() {
        val context = requireContext()
        if (Spending.isLoaded()) {
            takeMoney(Spending.thisWeek(context))
            return
        }
        val appContext = context.applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val week = withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { Spending.thisWeek(appContext) }.getOrNull()
            }
            if (_binding != null) takeMoney(week)
        }
    }

    private var moneyWeek: Pair<Long, Long>? = null

    private fun takeMoney(week: Pair<Long, Long>?) {
        moneyWeek = week
        showMoney(week?.takeIf { Spending.showOnHome(requireContext()) })
    }

    private fun showMoney(week: Pair<Long, Long>?) {
        val context = requireContext()
        binding.moneyWidget.isVisible = week != null
        moneyShown = week != null
        week ?: return top?.refresh() ?: Unit
        val (allowance, left) = week
        binding.moneyLeft.text = PixelMoneyView.figure(left)
        binding.moneyLeft.color = PixelMoneyView.colorFor(context, left, allowance)
        val today = LocalDate.now()
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, today.with(java.time.temporal.TemporalAdjusters.next(app.olauncher.helper.Week.first))).toInt()
        binding.tvMoneyDays.text = getString(R.string.days_short, days)
        binding.tvMoneyDays.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.date_size) * 0.88f)
        binding.moneyWidget.contentDescription = getString(R.string.money_left_description, PixelMoneyView.figure(left), resources.getQuantityString(R.plurals.days_left, days, days))
        top?.refresh()
    }

    /**
     * Puts the row under the one beside the clock (over it when the clock is at the bottom), its outer
     * piece centred on the outer piece above; it may sit beside the apps.
     */
    private fun placeMoneyWidget() {
        val binding = _binding ?: return
        val row = underRow
        if (row.width == 0) return
        val layout = binding.screenTimeLayout
        val endSide = prefs.homeAlignment != Gravity.END
        fun outer(r: LinearLayout) = (0 until r.childCount).map { r.getChildAt(it) }.filter { it.isVisible }.let { if (endSide) it.lastOrNull() else it.firstOrNull() }
        val above = outer(layout).takeIf { layout.isVisible && layout.height > 0 }
        val mine = outer(row) ?: return
        val clockBottom = Arrangement.clockAtBottom(requireContext())
        val movedTo = if (above == null) widgetsAt(row) else null
        val top: Int
        val centre: Int
        if (above != null) {
            // Moved somewhere, it goes under the row rather than off the top of the screen
            val over = clockBottom && (Arrangement.widgetsAt(requireContext()) == null || layout.top - row.height >= 0)
            top = if (over) layout.top - row.height else layout.top + layout.height
            centre = layout.left + above.left + above.width / 2
        } else if (movedTo != null) {
            top = movedTo.second
            centre = movedTo.first + mine.left + mine.width / 2
        } else {
            val margin = 10.dpToPx() + mine.width / 2
            top = if (clockBottom) binding.mainLayout.height - 64.dpToPx() - row.height else 72.dpToPx()
            centre = if (endSide) binding.mainLayout.width - margin else margin
        }
        if (above != null) centreUnder(row, layout, endSide)
        val params = row.layoutParams as FrameLayout.LayoutParams
        // While a widget is carried the row stays at its height, even with the row above emptied
        val rowTop = heldUnderTop ?: top
        // Wide figures ("$246") centred under the narrower face would touch or pass the screen edge on small
        // screens, so the row keeps a margin from both edges
        val edge = 8.dpToPx()
        val rightmost = maxOf(0, binding.mainLayout.width - row.width - edge)
        val left = (centre - mine.left - mine.width / 2).coerceIn(minOf(edge, rightmost), rightmost)
        // The left margin would otherwise shrink the width the row is measured in, squeezing its texts onto several lines
        if (params.topMargin != rowTop.coerceAtLeast(0) || params.leftMargin != left || params.rightMargin != -left) {
            params.topMargin = rowTop.coerceAtLeast(0)
            params.leftMargin = left
            params.rightMargin = -left
            row.layoutParams = params
        }
    }

    /**
     * Spaces the pieces in [row] so each sits centred under the piece above it in [above], counting
     * from the outer side; the outer one is placed with the row itself.
     */
    private fun centreUnder(row: LinearLayout, above: LinearLayout, endSide: Boolean) {
        fun pieces(r: LinearLayout) = (0 until r.childCount).map { r.getChildAt(it) }.filter { it.isVisible }.let { if (endSide) it.reversed() else it }
        val mine = pieces(row)
        val theirs = pieces(above)
        mine.forEachIndexed { i, piece ->
            val params = piece.layoutParams as LinearLayout.LayoutParams
            // The outer piece, and any with nothing above, sit next to their neighbour
            if (i == 0 || i >= theirs.size) {
                if (params.marginStart != 0 || params.marginEnd != 0) {
                    params.marginStart = 0
                    params.marginEnd = 0
                    piece.layoutParams = params
                }
                return@forEachIndexed
            }
            // The gap to its outer neighbour that puts the two as far apart as the two above them. Worked
            // out from widths alone, never from where things are now, as the row moves when this changes.
            val outer = mine[i - 1]
            val apart = kotlin.math.abs((theirs[i - 1].left + theirs[i - 1].width / 2) - (theirs[i].left + theirs[i].width / 2))
            // Wide texts can need less than no gap: their 10dp of empty padding each side may overlap
            val gap = (apart - piece.width / 2 - outer.width / 2).coerceAtLeast(-18.dpToPx())
            if (endSide && params.marginEnd == gap && params.marginStart == 0) return@forEachIndexed
            if (!endSide && params.marginStart == gap && params.marginEnd == 0) return@forEachIndexed
            if (endSide) { params.marginEnd = gap; params.marginStart = 0 } else { params.marginStart = gap; params.marginEnd = 0 }
            piece.layoutParams = params
        }
    }

    private fun openMoney() {
        val id = Spending.moneyStat(MoodStore(requireContext()).load())?.id
        try {
            if (id == null) Nav.open(this, Routes.list(this, ListPages.STATS))
            else if (!RowGate.refuses(requireContext(), R.id.statFragment, bundleOf(StatFragment.STAT_ID to id)))
                findNavController().navigate(R.id.action_mainFragment_to_statFragment, bundleOf(StatFragment.STAT_ID to id))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** Keeps the avatar + screen time column vertically centred on the time and date. */
    private fun alignScreenTimeWithDateTime() {
        placeMoneyWidget()
        val binding = _binding ?: return
        val dateTime = binding.dateTimeLayout
        val screenTime = binding.screenTimeLayout
        if (widgetMover != null) placeWidgetOutline()
        // Moved somewhere: kept there, within the screen as its size changes
        widgetsAt(screenTime)?.let { (left, top) ->
            val params = screenTime.layoutParams as FrameLayout.LayoutParams
            if (params.leftMargin != left || params.topMargin != top || params.gravity != (Gravity.TOP or Gravity.LEFT))
                // New ones: a start margin left from sitting by the clock would win over the left one
                screenTime.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.LEFT).apply { leftMargin = left; topMargin = top }
            return
        }
        if (!screenTime.isVisible || !dateTime.isVisible || dateTime.height == 0) return
        val top = (dateTime.top + (dateTime.height - screenTime.height) / 2).coerceAtLeast(0)
        val params = screenTime.layoutParams as FrameLayout.LayoutParams
        if (params.topMargin != top) {
            params.topMargin = top
            screenTime.layoutParams = params
        }
    }

    // --- Moving the widgets anywhere (Settings › Home screen › Move widgets) ---

    /**
     * Where [view] (the row beside the clock, or the one under it when that's all that shows) goes
     * once the widgets have been moved, in pixels, kept on screen; null while they sit by the clock.
     */
    private fun widgetsAt(view: View): Pair<Int, Int>? {
        val (x, y) = Arrangement.widgetsAt(requireContext()) ?: return null
        val main = _binding?.mainLayout ?: return null
        if (main.width == 0) return null
        return (x * main.width).toInt().coerceIn(0, maxOf(0, main.width - view.width)) to
            (y * main.height).toInt().coerceIn(0, maxOf(0, main.height - view.height))
    }

    /** The widgets showing: the row beside the clock, then the one under it */
    private fun widgetRows() = listOf(binding.screenTimeLayout, underRow).filter { it.isVisible && it.width > 0 && it.height > 0 }

    /** Both rows together, where they're laid out (without any dragging) */
    private fun widgetBounds(): android.graphics.Rect? {
        val rows = widgetRows().ifEmpty { return null }
        return android.graphics.Rect(rows[0].left, rows[0].top, rows[0].right, rows[0].bottom).apply {
            rows.drop(1).forEach { union(it.left, it.top, it.right, it.bottom) }
        }
    }

    /** Covers home while the widgets are being moved: their outline, and Reset and Done */
    private var widgetMover: FrameLayout? = null
    private var widgetOutline: View? = null
    private var widgetsDx = 0f
    private var widgetsDy = 0f
    private val endMovingOnBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = stopMovingWidgets()
    }

    /** Lets the widgets be dragged anywhere on home, until Done (or back, or leaving home) keeps them there */
    private fun startMovingWidgets() {
        val binding = _binding ?: return
        if (widgetMover != null || !isResumed) return
        val context = requireContext()
        if (widgetBounds() == null) {
            context.showToast(getString(R.string.move_widgets_none))
            return
        }
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val back = context.getColorFromAttr(R.attr.primaryShadeDarkColor)
        val mover = FrameLayout(context).apply {
            isClickable = true
            translationZ = 24.dpToPx().toFloat()
        }
        val outline = View(context).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 18))
                setStroke(2.dpToPx(), androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 200), 6.dpToPx().toFloat(), 4.dpToPx().toFloat())
            }
        }
        mover.addView(outline, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        fun button(label: Int, side: Int, onTap: () -> Unit) = TextView(context, null, 0, R.style.TextSmall).apply {
            setText(label)
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            gravity = Gravity.CENTER
            setPadding(28.dpToPx(), 12.dpToPx(), 28.dpToPx(), 12.dpToPx())
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                setColor(androidx.core.graphics.ColorUtils.blendARGB(back, ink, 0.08f))
                setStroke(1.dpToPx(), androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 80))
            }
            setOnClickListener { onTap() }
            mover.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or side).apply {
                setMargins(24.dpToPx(), 0, 24.dpToPx(), 56.dpToPx())
            })
        }
        button(R.string.reset, Gravity.START) { resetWidgetsPosition() }
        button(R.string.done, Gravity.END) { stopMovingWidgets() }
        // Dragging anywhere moves them, kept on screen
        var lastX = 0f
        var lastY = 0f
        mover.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.rawX
                    lastY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    val bounds = widgetBounds()
                    if (bounds != null) {
                        val main = binding.mainLayout
                        widgetsDx = (widgetsDx + event.rawX - lastX).coerceIn(-bounds.left.toFloat(), (main.width - bounds.right).toFloat())
                        widgetsDy = (widgetsDy + event.rawY - lastY).coerceIn(-bounds.top.toFloat(), (main.height - bounds.bottom).toFloat())
                        showWidgetsDragged()
                    }
                    lastX = event.rawX
                    lastY = event.rawY
                }
            }
            true
        }
        widgetMover = mover
        widgetOutline = outline
        widgetsDx = 0f
        widgetsDy = 0f
        binding.mainLayout.addView(mover, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        endMovingOnBack.isEnabled = true
        placeWidgetOutline()
    }

    /** The outline around the widgets, a little out from them, where they've been dragged to */
    private fun placeWidgetOutline() {
        val outline = widgetOutline ?: return
        val bounds = widgetBounds() ?: return
        val pad = 8.dpToPx()
        val params = outline.layoutParams as FrameLayout.LayoutParams
        if (params.width != bounds.width() + 2 * pad || params.height != bounds.height() + 2 * pad) {
            params.width = bounds.width() + 2 * pad
            params.height = bounds.height() + 2 * pad
            outline.layoutParams = params
        }
        showWidgetsDragged()
    }

    private fun showWidgetsDragged() {
        val bounds = widgetBounds() ?: return
        val pad = 8.dpToPx()
        widgetOutline?.translationX = bounds.left - pad + widgetsDx
        widgetOutline?.translationY = bounds.top - pad + widgetsDy
        widgetRows().forEach {
            it.translationX = widgetsDx
            it.translationY = widgetsDy
        }
    }

    /** Back by the clock, still moving */
    private fun resetWidgetsPosition() {
        Arrangement.setWidgetsAt(requireContext(), null)
        clearWidgetsDrag()
        populateScreenTime()
    }

    /** Keeps them where they've been dragged to, and stops moving them */
    private fun stopMovingWidgets() {
        val binding = _binding ?: return
        val mover = widgetMover ?: return
        if (widgetsDx != 0f || widgetsDy != 0f) {
            val main = binding.mainLayout
            val anchor = widgetRows().firstOrNull()
            if (anchor != null && main.width > 0 && main.height > 0)
                Arrangement.setWidgetsAt(requireContext(), (anchor.left + widgetsDx) / main.width to (anchor.top + widgetsDy) / main.height)
        }
        clearWidgetsDrag()
        widgetMover = null
        widgetOutline = null
        endMovingOnBack.isEnabled = false
        binding.mainLayout.removeView(mover)
        populateScreenTime()
    }

    private fun clearWidgetsDrag() {
        widgetsDx = 0f
        widgetsDy = 0f
        listOf(binding.screenTimeLayout, underRow).forEach {
            it.translationX = 0f
            it.translationY = 0f
        }
    }

    private fun openWeather() {
        if (RowGate.refuses(requireContext(), R.id.weatherFragment, null)) return
        try {
            findNavController().navigate(R.id.action_mainFragment_to_weatherFragment)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun openMoodTracker() {
        try {
            Nav.open(this, Routes.list(this, ListPages.STATS))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private val moodPromptCheck = Runnable {
        if (_binding != null) showMoodPromptIfDue()
    }

    /** The check-in sheet showing, and the day it asks about */
    private var moodPrompt: Sheet? = null
    private var moodPromptDate: LocalDate? = null

    /**
     * The daily mood prompt only appears on the home screen. Dismissing it snoozes it for half an
     * hour, until the mood and daily stats are in or the day ends; a timer brings it back while home
     * stays open. A missed day can be asked about the next morning (see [MoodStore.nextPrompt]).
     */
    private fun showMoodPromptIfDue() {
        handler.removeCallbacks(moodPromptCheck)
        val moodStore = MoodStore(requireContext())
        // The first time, the stats are read off the main thread, then this runs again
        if (!moodStore.isLoaded()) {
            viewLifecycleOwner.lifecycleScope.launch {
                withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { moodStore.load() } }
                if (_binding != null && isResumed && moodStore.isLoaded()) showMoodPromptIfDue()
            }
            return
        }
        val now = LocalDateTime.now()
        val next = moodStore.nextPrompt(now)
        if (next == null || next.at > now) {
            // E.g. today's mood was set from the mood tracker instead
            closeMoodPrompt()
            // Midnight is covered by midnightRefresh
            if (next != null) handler.postDelayed(moodPromptCheck, Duration.between(now, next.at).toMillis() + 1000)
            return
        }
        // Already showing: rebinding would wipe anything typed before leaving and coming back
        if (moodPrompt?.isShowing == true && moodPromptDate == next.date) return
        closeMoodPrompt()
        val data = moodStore.load()
        val date = next.date
        moodPromptDate = date
        lateinit var sheet: Sheet
        sheet = MoodPrompt.show(requireContext(), data, data.days[date.toString()], yesterday = date < now.toLocalDate(), date = date,
            onVoice = { addText -> recordVoiceNote(date, onText = { text -> if (sheet.isShowing) addText(text) }) },
            onSnooze = {
                moodStore.answerPrompt(date, null)
                moodPrompt = null
                if (_binding != null) showMoodPromptIfDue()
            }) { faces, note ->
            moodStore.answerPrompt(date, faces, note)
            moodPrompt = null
            if (_binding != null) showMoodPromptIfDue()
        }
        moodPrompt = sheet
    }

    /** Takes the check-in away without snoozing it (what was typed is kept for next time) */
    private fun closeMoodPrompt() {
        moodPrompt?.dismiss()
        moodPrompt = null
        moodPromptDate = null
    }

    private var moneyShown = false

    private fun applyLayout() {
        val classic = HomeLooks.classic(requireContext())
        if (classic == (top == null)) return
        val apps = binding.homeAppsLayout
        listOf(binding.dateTimeLayout, binding.screenTimeLayout, underRow).forEach { it.isVisible = false }
        if (classic) {
            top?.remove()
            top = null
            apps.setPadding(appsSides, appsPadding.first, appsSides, appsPadding.second)
            appViews.forEach { app ->
                app.row = null
                app.lock = null
                app.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            (binding.pageIndicator.layoutParams as FrameLayout.LayoutParams).let {
                it.bottomMargin = dotsMargin
                binding.pageIndicator.layoutParams = it
            }
            (binding.appUpdate.layoutParams as FrameLayout.LayoutParams).let {
                it.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                it.setMargins(20.dpToPx(), 0, 20.dpToPx(), 56.dpToPx())
                it.marginStart = 20.dpToPx()
                it.marginEnd = 20.dpToPx()
                binding.appUpdate.layoutParams = it
            }
            underRow.isVisible = true
            if (isResumed) drawing?.resume()
        } else {
            stopMovingWidgets()
            drawing?.pause()
            drawing?.hide()
            appViews.forEach { it.setCompoundDrawablesRelative(null, null, null, null) }
            top = HomeTop(binding.mainLayout, apps, appViews, binding.pageIndicator,
                listOf(binding.setDefaultLauncher, binding.firstRunTips), binding.appUpdate, topHost, sceneHost)
            if (isResumed) top?.resume()
        }
    }

    private fun showScreenFace(millis: Long?) {
        val levels = Faces.levels(requireContext())
        binding.moodAvatar.mood = millis?.let { MoodStore.moodForTotalUsage(it) } ?: MoodStore.NEUTRAL
        binding.moodAvatar.wear(levels)
        val size = Faces.spot(levels != null, 32)
        val beside = if (binding.screenTimeColumn.isVisible) size.height else 32.dpToPx()
        if (binding.weatherIcon.layoutParams.height != beside) binding.weatherIcon.updateLayoutParams { height = beside }
        val params = binding.moodAvatar.layoutParams
        if (params.width == size.width && params.height == size.height) return
        params.width = size.width
        params.height = size.height
        binding.moodAvatar.layoutParams = params
    }

    private var bubble: HomeBubble? = null

    fun back() {
        if (bubble?.open == true) bubble?.close() else closeAppRow()
    }

    private val bubbleHost = object : HomeBubble.Host {
        private fun inMain(view: View, box: Rect = Rect(0, 0, view.width, view.height)) = box.also { binding.mainLayout.offsetDescendantRectToMyCoords(view, it) }

        override fun face(): Rect? = if (_binding == null) null else top?.let { it.box(Part.FACE) } ?: drawing?.faceBox().takeIf { top == null }

        override fun name(): Rect? = top?.box(Part.NAME)

        override fun keep(): List<Rect> {
            val apps = appViews.filter { it.isShown }.flatMap { app -> app.inkBoxes().map { inMain(app, it) } }
            val own = top?.boxes(widgets = false) ?: listOf(binding.clock, binding.date).filter { it.isShown && it.width > 0 }.map { inMain(it) }
            return apps + own + listOf(binding.pageIndicator, binding.setDefaultLauncher, binding.firstRunTips, binding.appUpdate).filter { it.isShown && it.width > 0 }.map { inMain(it) }
        }

        override fun widgets(): List<Rect> = top?.boxes(widgets = true) ?: listOf(binding.screenTimeLayout, underRow).filter { it.isShown && it.width > 0 }.map { inMain(it) }

        override fun room(): Rect {
            val bars = androidx.core.view.ViewCompat.getRootWindowInsets(binding.mainLayout)
            val kinds = androidx.core.view.WindowInsetsCompat.Type.displayCutout() or androidx.core.view.WindowInsetsCompat.Type.navigationBars() or
                (if (prefs.showStatusBar) androidx.core.view.WindowInsetsCompat.Type.statusBars() else 0)
            val insets = bars?.getInsets(kinds)
            return Rect(0, insets?.top ?: 0, binding.mainLayout.width, binding.mainLayout.height - (insets?.bottom ?: 0))
        }

        override fun press() = (if (top == null) drawing?.press() else top?.press()) == true

        override fun release() {
            if (top == null) drawing?.release() else top?.release()
        }

        override fun busy() = appRow != null || endMovingOnBack.isEnabled || !isResumed

        override fun scene() = top?.sceneShown == true

        override fun openSettings() = HomeDrawing.openSettings(this@HomeFragment)

        override fun redraw() {
            if (_binding != null) top?.refresh() ?: drawing?.show()
        }
    }

    private val sceneHost = object : HomeScene.Host {
        override fun battery() = shownBattery

        override fun skyNow(): app.olauncher.helper.Sky? {
            val context = context ?: return null
            if (!Weather.sceneOn(context)) return null
            return Skies.now(viewModel.weather.value, System.currentTimeMillis(), java.time.LocalDateTime.now(), Weather.skyLimits(context))
        }

        override fun sun(): Pair<java.time.LocalTime, java.time.LocalTime>? {
            val today = viewModel.weather.value?.today ?: return null
            return (today.sunrise ?: return null) to (today.sunset ?: return null)
        }

        override fun moneyShare(): Float? = moneyWeek?.let { (allowance, left) -> if (allowance > 0) (left.toFloat() / allowance).coerceIn(0f, 1f) else null }

        override fun screenMillis(): Long? = viewModel.screenTimeMillis.value

        override fun locked(): Boolean = context?.let { Lockdown.isOn(it, prefs) && !Lockdown.onBreak(prefs) } == true

        override fun sceneTapped(target: SceneTarget) = this@HomeFragment.sceneTapped(target)

        override fun sceneHeld(target: SceneTarget) = this@HomeFragment.sceneHeld(target)

        override fun faceHeld() = bubble?.hold() == true

        override fun emptyTouch(view: View) = getSwipeGestureListener(requireContext())

        override fun partTouch(view: View, tapped: () -> Unit): View.OnTouchListener = object : ViewSwipeTouchListener(requireContext(), view) {
            override fun onSwipeLeft() = openSwipeLeftApp()
            override fun onSwipeRight() = openSwipeRightApp()
            override fun onSwipeUp() {
                if (!LockdownGate.stopIfLocked(requireContext(), Lockdown.Lock.APP_LIST)) showAppList(Constants.FLAG_LAUNCH_APP)
            }
            override fun onSwipeDown() = swipeDownAction()
            override fun onClick(view: View) = tapped()
        }

        override fun spoken(target: SceneTarget): String = context?.let { SceneWords.of(it, target, this, viewModel.weather.value?.today?.code) }.orEmpty()

        override fun bubbleOpen() = bubble?.open == true

        override fun others(): List<String> = context?.let { ScenePast.all(it) }?.map { it.number.toString() }.orEmpty()

        override fun body(who: String): IntArray? = context?.let { ScenePast.of(it, who) }?.look?.let { it.pixels(it.rows) }
    }

    private fun sceneTapped(target: SceneTarget) {
        if (_binding == null) return
        when (target) {
            SceneTarget.Clock, SceneTarget.Alarm -> openClockApp()
            SceneTarget.Next -> openNextAlarm()
            SceneTarget.Date, SceneTarget.Suitcase -> openCalendarApp()
            SceneTarget.Money -> openMoney()
            SceneTarget.Screen -> openScreenTimeDigitalWellbeing()
            SceneTarget.Sky -> openWeather()
            SceneTarget.Lock -> askLockdown()
            SceneTarget.Face -> HomeDrawing.tapped(this)
            SceneTarget.Sign -> openSign()
            is SceneTarget.Visitor -> target.who.toIntOrNull()?.let { Nav.open(this, AlmanacPages.character(it)) }
            is SceneTarget.Job -> openJob(target.job)
            SceneTarget.Bed, SceneTarget.Empty -> Unit
        }
    }

    private fun askLockdown() {
        val at = top?.sceneLock() ?: return
        val on = Lockdown.isOn(requireContext(), prefs) && !Lockdown.onBreak(prefs)
        bubble?.ask(getString(if (on) R.string.scene_lock_more else R.string.scene_lock_ask, longDuration(prefs.lockdownWidgetMinutes)), at) { addLockdownTime() }
    }

    private fun longDuration(minutes: Int): String =
        if (minutes % 60 == 0) resources.getQuantityString(R.plurals.scene_hours, minutes / 60, minutes / 60)
        else resources.getQuantityString(R.plurals.scene_minutes, minutes, minutes)

    private fun openSign() {
        val context = requireContext()
        if (app.olauncher.t3.T3AssistantStore.unread(context) > 0 || app.olauncher.t3.T3AssistantStore.requests(context).isNotEmpty())
            Nav.open(this, AssistantPageFragment.route())
        else ProjectFolders.route(context, "t3/inbox")?.let { Nav.open(this, it) }
    }

    private fun openJob(job: app.olauncher.scene.SceneJob) {
        val update = GoosepipeLists.updates(requireContext()).firstOrNull { it.threadId == job.threadId && (it.environmentId == null || it.environmentId == job.environmentId) }
        if (update != null) Nav.open(this, GoosepipeUpdatePageFragment.route(update.name))
        else T3Open.thread(this, job.environmentId, job.threadId)
    }

    private fun sceneHeld(target: SceneTarget) {
        if (_binding == null) return
        when (target) {
            SceneTarget.Clock, SceneTarget.Alarm -> openPartSettings(Part.CLOCK)
            SceneTarget.Date, SceneTarget.Next -> openPartSettings(Part.DATE)
            SceneTarget.Money -> openPartSettings(Part.MONEY)
            SceneTarget.Screen -> openPartSettings(Part.SCREEN_TIME)
            SceneTarget.Sky -> openPartSettings(Part.WEATHER)
            SceneTarget.Lock -> onLockdownWidgetHold()
            SceneTarget.Empty -> Unit
            else -> HomeDrawing.openSettings(this)
        }
    }

    private val topHost = object : HomeTop.Host {
        override fun battery() = shownBattery

        override fun glass() = prefs.drawingGlass

        override fun sky(): app.olauncher.helper.Sky? {
            val context = context ?: return null
            if (!Weather.skyOn(context)) return null
            return Skies.now(viewModel.weather.value, System.currentTimeMillis(), java.time.LocalDateTime.now(), Weather.skyLimits(context))
        }

        override fun widget(part: Part): HomeTop.Shown? {
            val context = context ?: return null
            return when (part) {
                Part.SCREEN_TIME -> {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !context.appUsagePermissionGranted() ||
                        Arrangement.SCREEN_TIME in Arrangement.hidden(context, Arrangement.HOME)) return null
                    val mood = viewModel.screenTimeMillis.value?.let { MoodStore.moodForTotalUsage(it) } ?: MoodStore.NEUTRAL
                    val text = viewModel.screenTimeValue.value ?: "–"
                    HomeTop.Shown(AppIcons.MOODS[mood.coerceIn(0, 4)], PixelFaceView.moodColor(context, mood), text, null, getString(R.string.screen_time) + ", " + text)
                }
                Part.WEATHER -> {
                    if (!Weather.isEnabled(context)) return null
                    val forecast = viewModel.weather.value ?: return null
                    val today = forecast.today ?: return null
                    val now = forecast.upcomingHours(1).firstOrNull()
                    val text = Weather.homeText(now?.uv ?: today.uv)
                    HomeTop.Shown(AppIcons.weather(today.code), Weather.tempColor(now?.temp ?: today.max, forecast.fahrenheit), text, null,
                        Weather.conditionName(context, today.code) + ", " + text)
                }
                Part.LOCKDOWN -> {
                    if (!prefs.lockdownHomeWidget) return null
                    val onBreak = lockdownWidgetOnBreak == true
                    HomeTop.Shown(if (onBreak) StatIcons.UNLOCK else StatIcons.LOCK, if (onBreak) Style.Palette.GREEN else LOCKDOWN_BLUE, lockdownWidgetText.text.toString(),
                        lockdownWidgetPool.text.toString().takeIf { lockdownWidgetPool.isVisible }, lockdownWidget.contentDescription?.toString().orEmpty(), lockdownWidget.alpha)
                }
                Part.MONEY -> {
                    if (!moneyShown) return null
                    HomeTop.Shown(AppIcons.DOLLAR, binding.moneyLeft.color, binding.moneyLeft.text, binding.tvMoneyDays.text.toString(),
                        binding.moneyWidget.contentDescription?.toString().orEmpty())
                }
                else -> null
            }
        }

        override fun touch(view: HomePartView): View.OnTouchListener {
            var icon = false
            var played = false
            val swipes = object : ViewSwipeTouchListener(requireContext(), view) {
                override fun onSwipeLeft() = openSwipeLeftApp()
                override fun onSwipeRight() = openSwipeRightApp()
                override fun onSwipeUp() {
                    if (!LockdownGate.stopIfLocked(requireContext(), Lockdown.Lock.APP_LIST)) showAppList(Constants.FLAG_LAUNCH_APP)
                }
                override fun onSwipeDown() = swipeDownAction()
                override fun onClick(view: View) = partTapped((view as HomePartView).part, icon)
            }
            val hold = HoldToDrag(swipes, onHold = { if (!played) partHeld(view.part, icon) },
                onLift = { played = view.part == Part.FACE && bubble?.hold() == true },
                onLetGo = { view.release() },
                onLongHold = if (view.part == Part.LOCKDOWN) { _ -> openLockdown() } else null) { v, x, y ->
                bubble?.close()
                top?.startDrag(v as HomePartView, x, y) { hidePart(view.part) }
            }
            return View.OnTouchListener { v, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) icon = HomeTop.onIcon(view, event)
                hold.onTouch(v, event)
            }
        }
    }

    private fun partTapped(part: Part, icon: Boolean) {
        when (part) {
            Part.CLOCK -> openClockApp()
            Part.DATE -> if (icon) openNextAlarm() else openCalendarApp()
            Part.BATTERY -> openCalendarApp()
            Part.FACE -> HomeDrawing.tapped(this)
            Part.NAME -> Nav.open(this, AssistantPageFragment.route())
            Part.SCREEN_TIME -> if (icon) openMoodTracker() else openScreenTimeDigitalWellbeing()
            Part.WEATHER -> openWeather()
            Part.LOCKDOWN -> addLockdownTime()
            Part.MONEY -> openMoney()
        }
    }

    private fun partHeld(part: Part, icon: Boolean) {
        if (part != Part.LOCKDOWN && app.olauncher.helper.Lists.on(requireContext())) return openPartSettings(part)
        when (part) {
            Part.CLOCK -> onLongClick(binding.clock)
            Part.DATE, Part.BATTERY -> onLongClick(binding.date)
            Part.FACE, Part.NAME -> HomeDrawing.openSettings(this)
            Part.SCREEN_TIME -> onLongClick(if (icon) binding.moodAvatar else binding.tvScreenTime)
            Part.LOCKDOWN -> onLockdownWidgetHold()
            else -> Unit
        }
    }

    private fun hidePart(part: Part) {
        val context = requireContext()
        val dateTime = prefs.dateTimeVisibility
        val battery = HomeLooks.look(context).battery
        when (part) {
            Part.CLOCK -> prefs.dateTimeVisibility = if (Constants.DateTime.isDateVisible(prefs.dateTimeVisibility)) Constants.DateTime.DATE_ONLY else Constants.DateTime.OFF
            Part.DATE -> prefs.dateTimeVisibility = if (Constants.DateTime.isTimeVisible(prefs.dateTimeVisibility)) Constants.DateTime.TIME_ONLY else Constants.DateTime.OFF
            Part.BATTERY -> HomeLooks.set(context, HomeLook.BATTERY, HomeLook.BATTERY_OFF)
            Part.FACE -> prefs.assistantDrawing = false
            Part.NAME -> HomeLooks.setShowsName(context, false)
            Part.SCREEN_TIME -> return hideScreenTime()
            Part.WEATHER -> {
                prefs.weatherOn = false
                viewModel.getWeather()
            }
            Part.LOCKDOWN -> prefs.lockdownHomeWidget = false
            Part.MONEY -> {
                Spending.setShowOnHome(context, false)
                populateMoney()
            }
        }
        hid { app ->
            when (part) {
                Part.CLOCK, Part.DATE -> prefs.dateTimeVisibility = dateTime
                Part.BATTERY -> HomeLooks.set(app, HomeLook.BATTERY, battery)
                Part.FACE -> prefs.assistantDrawing = true
                Part.NAME -> HomeLooks.setShowsName(app, true)
                Part.WEATHER -> prefs.weatherOn = true
                Part.LOCKDOWN -> prefs.lockdownHomeWidget = true
                Part.MONEY -> Spending.setShowOnHome(app, true)
                Part.SCREEN_TIME -> Unit
            }
        }
    }

    private fun hideScreenTime() = lockdownGate.loosen {
        val context = context ?: return@loosen
        Arrangement.save(context, Arrangement.HOME, Arrangement.order(context, Arrangement.HOME, Arrangement.HOME_ITEMS),
            Arrangement.hidden(context, Arrangement.HOME) + Arrangement.SCREEN_TIME)
        hid { app -> Arrangement.setHidden(app, Arrangement.HOME, Arrangement.hidden(app, Arrangement.HOME) - Arrangement.SCREEN_TIME) }
        if (_binding != null) populateScreenTime()
    }

    private fun wantsCounts() = top != null && HomeLooks.counts(requireContext())

    private fun listenForCounts() {
        app.olauncher.helper.NotificationCounts.listen(if (wantsCounts()) ({ if (_binding != null) populateHomeApps() }) else null)
    }

    private fun populateHomeScreen(appCountUpdated: Boolean) {
        applyLayout()
        top?.held = true
        if (appCountUpdated) hideHomeApps()
        populateDateTime()
        populatePageIndicator()

        populateScreenTime()
        populateMoney()
        populateLockdownWidget()

        populateHomeApps()
        top?.held = false
        if (top == null) drawing?.show() else top?.refresh()
        top?.relayout()
        if (isResumed && app.olauncher.helper.NotificationCounts.listening != wantsCounts()) listenForCounts()
    }

    private fun populateHomeApps() {
        fillHomeApps()
        appRowHeld?.visibility = View.INVISIBLE
        scheduleAppLockTick()
    }

    private fun fillHomeApps() {
        val homeAppsNum = prefs.homeAppsNum
        if (homeAppsNum == 0) return

        binding.homeApp1.visibility = View.VISIBLE
        setHomeAppText(binding.homeApp1, prefs.appName1, prefs.appPackage1, prefs.appUser1, prefs.isShortcut1, prefs.shortcutId1)
        if (homeAppsNum == 1) return

        binding.homeApp2.visibility = View.VISIBLE
        setHomeAppText(binding.homeApp2, prefs.appName2, prefs.appPackage2, prefs.appUser2, prefs.isShortcut2, prefs.shortcutId2)
        if (homeAppsNum == 2) return

        binding.homeApp3.visibility = View.VISIBLE
        setHomeAppText(binding.homeApp3, prefs.appName3, prefs.appPackage3, prefs.appUser3, prefs.isShortcut3, prefs.shortcutId3)
        if (homeAppsNum == 3) return

        binding.homeApp4.visibility = View.VISIBLE
        setHomeAppText(binding.homeApp4, prefs.appName4, prefs.appPackage4, prefs.appUser4, prefs.isShortcut4, prefs.shortcutId4)
        if (homeAppsNum == 4) return

        binding.homeApp5.visibility = View.VISIBLE
        setHomeAppText(binding.homeApp5, prefs.appName5, prefs.appPackage5, prefs.appUser5, prefs.isShortcut5, prefs.shortcutId5)
        if (homeAppsNum == 5) return

        binding.homeApp6.visibility = View.VISIBLE
        setHomeAppText(binding.homeApp6, prefs.appName6, prefs.appPackage6, prefs.appUser6, prefs.isShortcut6, prefs.shortcutId6)
        if (homeAppsNum == 6) return

        binding.homeApp7.visibility = View.VISIBLE
        setHomeAppText(binding.homeApp7, prefs.appName7, prefs.appPackage7, prefs.appUser7, prefs.isShortcut7, prefs.shortcutId7)
        if (homeAppsNum == 7) return

        binding.homeApp8.visibility = View.VISIBLE
        setHomeAppText(binding.homeApp8, prefs.appName8, prefs.appPackage8, prefs.appUser8, prefs.isShortcut8, prefs.shortcutId8)
    }

    /**
     * Shows a home app's saved name straight away; whether it's still installed is checked off the main
     * thread ([verifyHomeAppsLater]), which clears the slot only once the app or shortcut is really gone.
     */
    private fun setHomeAppText(
        textView: TextView,
        appName: String,
        packageName: String,
        userString: String,
        isShortcut: Boolean,
        shortcutId: String?,
    ) {
        val locked = packageName.isNotEmpty() && !isShortcut && Lockdown.blockFor(requireContext(), packageName, opening = false, prefs)?.gentle == false
        val lockedUntil = if (locked) app.olauncher.helper.AppLocks.shownUntil(requireContext(), packageName, prefs) else null
        textView.alpha = if (locked) 0.4f else 1f
        if (top != null && textView is HomeAppView) {
            textView.side = prefs.homeAlignment
            val row = AppLooks.row(requireContext(), HomeLooks.look(requireContext()).apps, packageName, userString, isShortcut, appName, locked) {
                if (_binding != null) populateHomeApps()
            }
            val lockIsIcon = locked && row.icon != null
            textView.row = if (lockIsIcon) row.copy(icon = StatIcons.LOCK, iconColor = textView.ink(row)) else row
            textView.lock = if (locked && !lockIsIcon) homeLock(textView.ink(row), textView.lockSize()) else null
        } else if (locked) {
            val size = (textView.textSize * 0.8f).toInt()
            val lock = homeLock(textView.currentTextColor, size)
            if (prefs.homeAlignment == Gravity.END) textView.setCompoundDrawablesRelative(null, null, lock, null)
            else textView.setCompoundDrawablesRelative(lock, null, null, null)
            textView.compoundDrawablePadding = (size * 0.6f).toInt()
        } else textView.setCompoundDrawablesRelative(null, null, null, null)
        textView.text = when {
            packageName.isEmpty() -> ""
            lockedUntil != null -> HomeAppView.lockedName(appName, lockedUntil)
            else -> appName
        }
    }

    private val appLockTick = Runnable {
        if (_binding != null) populateHomeApps()
    }

    private fun scheduleAppLockTick() {
        handler.removeCallbacks(appLockTick)
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return
        val context = context ?: return
        val shown = (1..prefs.homeAppsNum.coerceIn(0, 8)).mapNotNull { prefs.homeSlot(prefs.homePage, it)["APP_PACKAGE"] as? String }.toSet()
        val live = app.olauncher.helper.AppLocks.active(context, prefs).filterKeys { k -> shown.any { app.olauncher.helper.Limits.sameFamily(it, k) } }
        app.olauncher.helper.AppLocks.nextChange(live, System.currentTimeMillis())?.let { handler.postDelayed(appLockTick, it) }
    }

    /** The lock by a locked home app's name, made once per colour and size */
    private var homeLockDrawable: android.graphics.drawable.Drawable? = null
    private var homeLockKey = 0L

    private fun homeLock(color: Int, size: Int): android.graphics.drawable.Drawable {
        val key = (color.toLong() shl 32) or size.toLong()
        homeLockDrawable?.takeIf { homeLockKey == key }?.let { return it.apply { setBounds(0, 0, size, size) } }
        return StatIcons.drawable(StatIcons.LOCK, color, size).apply { setBounds(0, 0, size, size) }
            .also { homeLockDrawable = it; homeLockKey = key }
    }

    /**
     * Checks off the main thread that the apps and shortcuts on the shown home page are still there, at
     * most once a minute per page unless [force]d (the app list changed); a slot is cleared only when the
     * check finds its app gone.
     */
    private fun verifyHomeAppsLater(force: Boolean = false) {
        val page = prefs.homePage
        val now = android.os.SystemClock.elapsedRealtime()
        val last = homeAppsChecked[page]
        if (!force && last != null && now - last < HOME_APPS_CHECK_MS) return
        homeAppsChecked[page] = now
        val context = requireContext().applicationContext
        val count = prefs.homeAppsNum.coerceIn(0, 8)
        val slots = (1..count).map { it to prefs.homeSlot(page, it) }
        homeAppsCheck.execute {
            val gone = slots.filter { (_, values) ->
                val packageName = values["APP_PACKAGE"] as? String ?: ""
                packageName.isNotEmpty() && runCatching {
                    !homeAppExists(context, packageName, values["APP_USER"] as? String ?: "",
                        values["IS_SHORTCUT"] as? Boolean ?: false, values["SHORTCUT_ID"] as? String)
                }.getOrDefault(false)
            }
            if (gone.isEmpty()) return@execute
            handler.post {
                // Only what's still there unchanged since the check
                val cleared = gone.count { (slot, values) -> prefs.clearHomeSlotApp(page, slot, values["APP_PACKAGE"] as String) }
                if (cleared > 0 && _binding != null && prefs.homePage == page) {
                    hideHomeApps()
                    populateHomeApps()
                }
            }
        }
    }

    private val homeAppsChecked = HashMap<Int, Long>()

    private fun homeAppExists(context: Context, packageName: String, userString: String, isShortcut: Boolean, shortcutId: String?): Boolean {
        if (isShortcut) {
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            val query = LauncherApps.ShortcutQuery().apply {
                setPackage(packageName)
                setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            }
            return try {
                launcherApps.getShortcuts(query, getUserHandleFromString(context, userString))?.any { it.id == shortcutId } == true
            } catch (e: Exception) {
                // Can't check right now (e.g. not the default launcher, or the profile is locked); keep it
                true
            }
        }
        // Apps mid-update or in a paused profile have no launchable activity for a moment but are still
        // installed, so only clear the slot once the app is really gone.
        return isPackageInstalled(context, packageName, userString) || isPackageStillInstalled(context, packageName, userString)
    }

    private fun hideHomeApps() {
        binding.homeApp1.visibility = View.GONE
        binding.homeApp2.visibility = View.GONE
        binding.homeApp3.visibility = View.GONE
        binding.homeApp4.visibility = View.GONE
        binding.homeApp5.visibility = View.GONE
        binding.homeApp6.visibility = View.GONE
        binding.homeApp7.visibility = View.GONE
        binding.homeApp8.visibility = View.GONE
    }

    private fun launchAppOrShortcut(
        appName: String,
        packageName: String,
        activityClassName: String?,
        shortcutId: String?,
        isShortcut: Boolean,
        userString: String,
        fallback: (() -> Unit)? = null,
    ) {
        if (appName.isEmpty()) {
            showLongPressToast()
            return
        }
        if (isShortcut && !shortcutId.isNullOrEmpty()) {
            launchShortcut(
                packageName = packageName,
                shortcutId = shortcutId,
                shortcutLabel = appName,
                userString = userString
            )
        } else if (packageName.isNotEmpty()) {
            launchApp(
                appName = appName,
                packageName = packageName,
                activityClassName = activityClassName,
                userString = userString
            )
        } else {
            fallback?.invoke()
        }
    }

    private fun launchShortcut(shortcutId: String, packageName: String, shortcutLabel: String, userString: String) {
        viewModel.selectedApp(
            AppModel.PinnedShortcut(
                shortcutId = shortcutId,
                appLabel = shortcutLabel,
                user = getUserHandleFromString(requireContext(), userString),
                key = null,
                appPackage = packageName,
                isNew = false,
            ),
            Constants.FLAG_LAUNCH_APP
        )
    }

    private fun launchApp(appName: String, packageName: String, activityClassName: String?, userString: String) {
        viewModel.selectedApp(
            AppModel.App(
                appLabel = appName,
                key = null,
                appPackage = packageName,
                activityClassName = activityClassName,
                isNew = false,
                user = getUserHandleFromString(requireContext(), userString)
            ),
            Constants.FLAG_LAUNCH_APP
        )
    }

    private fun homeAppClicked(location: Int) {
        launchAppOrShortcut(
            appName = prefs.getAppName(location),
            packageName = prefs.getAppPackage(location),
            activityClassName = prefs.getAppActivityClassName(location),
            shortcutId = prefs.getShortcutId(location),
            isShortcut = prefs.getIsShortcut(location),
            userString = prefs.getAppUser(location)
        )
    }

    private fun openSwipeStats(left: Boolean): Boolean {
        val route = when (SwipeTargets.get(requireContext(), left)) {
            SwipeTargets.Target.APP -> return false
            SwipeTargets.Target.PROJECTS -> Routes.list(this, ListPages.PROJECTS)
            SwipeTargets.Target.STATS -> Routes.list(this, ListPages.STATS)
            SwipeTargets.Target.STATS_HOME -> NavRoute(R.id.statsHomeFragment)
        } ?: return false
        val options = androidx.navigation.NavOptions.Builder()
            .setEnterAnim(if (left) R.anim.slide_in_right else R.anim.slide_in_left)
            .setExitAnim(R.anim.quick_fade_exit)
            .setPopEnterAnim(R.anim.quick_fade_enter)
            .setPopExitAnim(0)
            .build()
        if (RowGate.refuses(requireContext(), route.destination, route.args)) return true
        try {
            findNavController().navigate(route.destination, route.args.apply { putInt(SwipeTargets.SWIPE_BACK, if (left) 1 else -1) }, options)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return true
    }

    private fun openSwipeRightApp() {
        if (!prefs.swipeRightEnabled) return
        if (openSwipeStats(left = false)) return
        launchAppOrShortcut(
            appName = prefs.appNameSwipeRight,
            packageName = prefs.appPackageSwipeRight,
            activityClassName = prefs.appActivityClassNameRight,
            shortcutId = prefs.shortcutIdSwipeRight,
            isShortcut = prefs.isShortcutSwipeRight,
            userString = prefs.appUserSwipeRight,
            fallback = { openDialerApp(requireContext()) }
        )
    }

    private fun openSwipeLeftApp() {
        if (!prefs.swipeLeftEnabled) return
        if (openSwipeStats(left = true)) return
        launchAppOrShortcut(
            appName = prefs.appNameSwipeLeft,
            packageName = prefs.appPackageSwipeLeft,
            activityClassName = prefs.appActivityClassNameSwipeLeft,
            shortcutId = prefs.shortcutIdSwipeLeft,
            isShortcut = prefs.isShortcutSwipeLeft,
            userString = prefs.appUserSwipeLeft,
            fallback = { openCameraApp(requireContext()) }
        )
    }

    private fun showAppList(flag: Int, rename: Boolean = false, includeHiddenApps: Boolean = false) {
        viewModel.refreshAppList(includeHiddenApps)
        try {
            findNavController().navigate(
                R.id.action_mainFragment_to_appListFragment,
                bundleOf(
                    Constants.Key.FLAG to flag,
                    Constants.Key.RENAME to rename
                )
            )
        } catch (e: Exception) {
            runCatching {
                findNavController().navigate(
                    R.id.appListFragment,
                    bundleOf(
                        Constants.Key.FLAG to flag,
                        Constants.Key.RENAME to rename
                    )
                )
            }
            e.printStackTrace()
        }
    }

    private fun swipeDownAction() {
        when (prefs.swipeDownAction) {
            Constants.SwipeDownAction.SEARCH -> openSearch(requireContext())
            else -> expandNotificationDrawer(requireContext())
        }
    }

    private fun lockPhone() {
        requireActivity().runOnUiThread {
            try {
                deviceManager.lockNow()
            } catch (e: SecurityException) {
                requireContext().showToast(getString(R.string.please_turn_on_double_tap_to_unlock), Toast.LENGTH_LONG)
                findNavController().navigate(R.id.action_mainFragment_to_settingsFragment)
            } catch (e: Exception) {
                requireContext().showToast(getString(R.string.launcher_failed_to_lock_device), Toast.LENGTH_LONG)
                prefs.lockModeOn = false
            }
        }
    }

    private fun openScreenTimeDigitalWellbeing() {
        if (prefs.screenTimeAppPackage.isNotBlank()) {
            launchApp(
                "Screen Time",
                prefs.screenTimeAppPackage,
                prefs.screenTimeAppClassName,
                prefs.screenTimeAppUser
            )
            return
        }
        val intent = Intent()
        try {
            intent.setClassName(
                Constants.DIGITAL_WELLBEING_PACKAGE_NAME,
                Constants.DIGITAL_WELLBEING_ACTIVITY
            )
            startActivity(intent)
        } catch (e: Exception) {
            e.printStackTrace()
            try {
                intent.setClassName(
                    Constants.DIGITAL_WELLBEING_SAMSUNG_PACKAGE_NAME,
                    Constants.DIGITAL_WELLBEING_SAMSUNG_ACTIVITY
                )
                startActivity(intent)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun showLongPressToast() = requireContext().showToast(getString(R.string.long_press_to_select_app))

    private fun textOnClick(view: View) = onClick(view)

    private fun textOnLongClick(view: View) = onLongClick(view)

    private fun getSwipeGestureListener(context: Context): View.OnTouchListener {
        return object : OnSwipeTouchListener(context) {
            override fun onSwipeLeft() {
                super.onSwipeLeft()
                openSwipeLeftApp()
            }

            override fun onSwipeRight() {
                super.onSwipeRight()
                openSwipeRightApp()
            }

            override fun onSwipeUp() {
                super.onSwipeUp()
                if (!LockdownGate.stopIfLocked(requireContext(), Lockdown.Lock.APP_LIST)) showAppList(Constants.FLAG_LAUNCH_APP)
            }

            override fun onSwipeDown() {
                super.onSwipeDown()
                swipeDownAction()
            }

            override fun onLongClick() {
                super.onLongClick()
                try {
                    findNavController().navigate(R.id.action_mainFragment_to_settingsFragment)
                    viewModel.firstOpen(false)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            override fun onDoubleClick() {
                super.onDoubleClick()
                if (!prefs.lockModeOn) return
                // The first tap already turned the page; put it back before locking
                if (lastPageStep != 0) changePage(-lastPageStep)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    if (isAccessServiceEnabled(requireContext())) binding.lock.performClick()
                    else requireContext().showToast(getString(R.string.please_turn_on_double_tap_to_unlock))
                } else lockPhone()
            }

            // Every tap turns the page straight away, so rapid taps turn as many pages
            override fun onClick(e: MotionEvent) = changePageFromTap(e.x)

            // With double tap to lock on, the second tap locks instead
            override fun onSecondTap(e: MotionEvent) {
                if (!prefs.lockModeOn) changePageFromTap(e.x)
            }
        }
    }

    /** Last page change, so a double tap to lock can undo the page turn of its first tap. */
    private var lastPageStep = 0

    /** Tapping the left half shows the previous page and the right half the next, wrapping at the ends. */
    private fun changePageFromTap(x: Float) {
        changePage(if (x < binding.mainLayout.width / 2f) -1 else 1)
    }

    private fun changePage(step: Int) {
        val pages = prefs.homePages
        lastPageStep = 0
        if (pages < 2) return
        lastPageStep = step
        prefs.homePage = (prefs.homePage + step + pages) % pages
        // Only the home apps differ between pages, so leave the clock and screen time alone
        hideHomeApps()
        populatePageIndicator()
        populateHomeApps()
        verifyHomeAppsLater()
    }

    private fun populatePageIndicator() {
        val indicator = binding.pageIndicator
        val pages = prefs.homePages
        indicator.isVisible = pages > 1
        if (pages < 2) return
        if (indicator.childCount != pages) {
            indicator.removeAllViews()
            repeat(pages) {
                indicator.addView(View(requireContext()).apply {
                    setBackgroundResource(R.drawable.page_dot)
                    layoutParams = LinearLayout.LayoutParams(5.dpToPx(), 5.dpToPx()).apply {
                        marginStart = 3.dpToPx()
                        marginEnd = 3.dpToPx()
                    }
                })
            }
        }
        val current = prefs.homePage
        for (i in 0 until pages) indicator.getChildAt(i).alpha = if (i == current) 1f else 0.3f
    }

    private fun getViewSwipeTouchListener(context: Context, view: View): View.OnTouchListener {
        return object : ViewSwipeTouchListener(context, view) {
            override fun onSwipeLeft() {
                super.onSwipeLeft()
                openSwipeLeftApp()
            }

            override fun onSwipeRight() {
                super.onSwipeRight()
                openSwipeRightApp()
            }

            override fun onSwipeUp() {
                super.onSwipeUp()
                if (!LockdownGate.stopIfLocked(requireContext(), Lockdown.Lock.APP_LIST)) showAppList(Constants.FLAG_LAUNCH_APP)
            }

            override fun onSwipeDown() {
                super.onSwipeDown()
                swipeDownAction()
            }

            override fun onLongClick(view: View) {
                super.onLongClick(view)
                textOnLongClick(view)
            }

            override fun onClick(view: View) {
                super.onClick(view)
                textOnClick(view)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        closeMoodPrompt()
        widgetReflow?.end()
        widgetReflow = null
        widgetMover = null
        widgetOutline = null
        endMovingOnBack.isEnabled = false
        bubble = null
        drawing = null
        top?.remove()
        top = null
        _binding = null
    }

    companion object {
        const val HOME_APPS_CHECK_MS = 60_000L
        /** One thread for the home apps' installed checks, so they never pile up */
        val homeAppsCheck: java.util.concurrent.ExecutorService =
            java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "home-apps").apply { isDaemon = true } }
        /** Drop places: off the home screen, and the clock's top and bottom */
        const val HIDE = "hide"
        /** How near the side of the screen a dragged app turns the page, and how long it's held there first */
        private const val EDGE_DP = 40
        private const val EDGE_HOLD_MS = 500L
        private const val PAGE_OUT_MS = 110L
        private const val PAGE_IN_MS = 180L
        /** How far from a row of widgets a dragged one still lands in it */
        private const val WIDGET_REACH_DP = 96
        const val TOP = "top"
        const val BOTTOM = "bottom"

        var closeAppRowHook: (() -> Boolean)? = null
        var homePressedHook: (() -> Unit)? = null

        fun fitLabels(row: ViewGroup) {
            val labels = (0 until row.childCount).map { row.getChildAt(it) }.filterIsInstance<TextView>().filter { it.isVisible }
            labels.forEach { label ->
                val base = (label.getTag(R.id.homeAppLock) as? Float) ?: label.textSize.also { label.setTag(R.id.homeAppLock, it) }
                label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, base)
            }
            row.post {
                val scale = labels.filter { it.width > 0 }.minOfOrNull { label ->
                    val room = (label.width - label.paddingLeft - label.paddingRight).toFloat()
                    val need = label.paint.measureText(label.text.toString())
                    if (need <= room || need <= 0f) 1f else room / need
                } ?: 1f
                if (scale < 1f) labels.forEach { label ->
                    val base = label.getTag(R.id.homeAppLock) as Float
                    label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, base * maxOf(scale, 0.6f))
                }
            }
        }

        fun lockApp(context: Context, pkg: String, prefs: Prefs, ms: Long = prefs.lockdownWidgetMinutes * 60_000L): Long? {
            if (app.olauncher.helper.AppLocks.takenByLockdown(context, pkg, prefs)) {
                context.showToast(context.getString(R.string.app_locked_by_lockdown))
                return null
            }
            val until = app.olauncher.helper.AppLocks.add(context, pkg, ms)
            buzzOnce(context)
            app.olauncher.helper.LockdownSystem.syncLater(context)
            return until
        }

        fun appLockRefusal(context: Context, pkg: String, prefs: Prefs): String? {
            if (pkg.isEmpty()) return null
            val until = app.olauncher.helper.AppLocks.until(context, pkg, prefs) ?: return null
            if (app.olauncher.helper.AppLocks.takenByLockdown(context, pkg, prefs)) return context.getString(R.string.app_locked_by_lockdown)
            return context.getString(R.string.app_locked_for, app.olauncher.helper.AppLocks.left(until - System.currentTimeMillis()))
        }

        fun showLockLeft(button: TextView, context: Context, pkg: String, prefs: Prefs) {
            val until = app.olauncher.helper.AppLocks.shownUntil(context, pkg, prefs)
            button.text = if (until == null) context.getString(R.string.lock)
                else app.olauncher.helper.AppLocks.left(until - System.currentTimeMillis())
        }

        internal fun buzzOnce(context: Context) = runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                context.getSystemService(android.os.VibratorManager::class.java).defaultVibrator
            else @Suppress("DEPRECATION") context.getSystemService(android.os.Vibrator::class.java)
            val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_HEAVY_CLICK)
                else android.os.VibrationEffect.createOneShot(40, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
            vibrator.vibrate(effect)
        }

        val HOME_APP_IDS = setOf(R.id.homeApp1, R.id.homeApp2, R.id.homeApp3, R.id.homeApp4,
            R.id.homeApp5, R.id.homeApp6, R.id.homeApp7, R.id.homeApp8)

        /** The lockdown widget's lock, the Lockdown stat's colour */
        val LOCKDOWN_BLUE = Style.LOCKDOWN_ON_DARK
    }
}