package app.olauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.findNavController
import app.olauncher.data.BackupManager
import app.olauncher.data.Constants
import app.olauncher.data.Prefs
import app.olauncher.databinding.ActivityMainBinding
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hasBeenDays
import app.olauncher.helper.hasBeenHours
import app.olauncher.helper.hasBeenMinutes
import app.olauncher.helper.isAccessServiceEnabled
import app.olauncher.helper.isDarkThemeOn
import app.olauncher.helper.isDaySince
import app.olauncher.helper.isDefaultLauncher
import app.olauncher.helper.isEinkDisplay
import app.olauncher.helper.isOlauncherDefault
import app.olauncher.helper.isTablet
import app.olauncher.helper.openUrl
import app.olauncher.helper.resetLauncherViaFakeActivity
import app.olauncher.helper.setPlainWallpaper
import app.olauncher.helper.showLauncherSelector
import app.olauncher.helper.showToast
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

private const val QUEUE_RETRY_MS = 10_000L

class MainActivity : AppCompatActivity(), app.olauncher.ui.T3PickerHost {

    /** T3's file, photo and image pickers (registered before the activity starts) */
    override val t3Pickers = app.olauncher.ui.T3Pickers(this)


    private lateinit var prefs: Prefs
    private lateinit var navController: NavController
    private var t3Grace: app.olauncher.ui.T3Grace? = null
    private lateinit var viewModel: MainViewModel
    private lateinit var binding: ActivityMainBinding
    private var timerJob: Job? = null
    private var isResumed = false
    private var leftForAnother = false
    private var closedPage = false
    private var profileReceiver: BroadcastReceiver? = null

//    override fun onBackPressed() {
//        if (navController.currentDestination?.id != R.id.mainFragment)
//            super.onBackPressed()
//    }

    override fun attachBaseContext(context: Context) {
        applyOverrideConfiguration(app.olauncher.helper.AppLook.overrides(context))
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        app.olauncher.helper.CrashLog.install(this)
        prefs = Prefs(this)
        app.olauncher.helper.Week.load(this)
        app.olauncher.helper.NewApps.migrateAllowList(this, prefs)
        if (isEinkDisplay()) prefs.appTheme = AppCompatDelegate.MODE_NIGHT_NO
        AppCompatDelegate.setDefaultNightMode(prefs.appTheme)
        super.onCreate(savedInstanceState)
        // Push registration is tried again each start until the server has the token
        kotlin.concurrent.thread(name = "t3-push-register") { app.olauncher.t3.T3Push.register(applicationContext) }
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app.olauncher.helper.AppLook.statusBar(window, prefs.showStatusBar)

        navController = this.findNavController(R.id.nav_host_fragment)
        // Pages opened a day, for JLauncher's project page (a counter, nothing more)
        navController.addOnDestinationChangedListener { _, destination, _ -> if (destination.id != R.id.mainFragment) app.olauncher.helper.OwnUse.pageOpened(this) }
        app.olauncher.ui.WhereIWasPages.watch(navController)
        app.olauncher.helper.RecentsCard.host = cardHost
        binding.root.viewTreeObserver.addOnScrollChangedListener { app.olauncher.helper.RecentsCard.touched() }
        val onPage = { navController.currentDestination?.id.let { it != null && it != R.id.mainFragment } }
        navController.addOnDestinationChangedListener { _, _, _ ->
            if (onPage()) app.olauncher.helper.RecentsCard.pageShown(this, onPage)
        }
        t3Grace = app.olauncher.ui.T3Grace.forNav(this, navController)
        app.olauncher.ui.RowGate.watch(this, navController)
        app.olauncher.ui.t3quiz.QuizReturn.watch(this, navController)
        navController.addOnDestinationChangedListener { _, _, _ -> t3Grace?.recheck() }
        navController.addOnDestinationChangedListener { _, destination, _ ->
            app.olauncher.ui.t3ui.BackToApp.onPage(this, destination.id == R.id.mainFragment, isResumed)
        }
        viewModel = ViewModelProvider(this)[MainViewModel::class.java]
        if (prefs.dailyWallpaper) viewModel.cancelWallpaperWorker()
        app.olauncher.assistant.AssistantSync.onApplied = assistantApplied
        app.olauncher.t3.T3Screen.homeInFront = homeInFront
        app.olauncher.helper.ScreenSight.launcher = inPicture
        navController.addOnDestinationChangedListener { _, destination, _ ->
            if (destination.id == R.id.mainFragment && app.olauncher.assistant.AssistantSync.restylePending)
                binding.root.post { restyleForAssistant() }
        }

        val onBackPressedCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (navController.currentDestination?.id != R.id.mainFragment) navController.popBackStack()
                else (supportFragmentManager.findFragmentById(R.id.nav_host_fragment)?.childFragmentManager
                    ?.primaryNavigationFragment as? app.olauncher.ui.HomeFragment)?.back()
            }
        }
        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)

        if (prefs.firstOpen) {
            viewModel.firstOpen(true)
            // A quick look round, once the home screen's up
            binding.root.post { if (!isFinishing) app.olauncher.ui.Tutorial.show(this) }
            prefs.firstOpen = false
            prefs.firstOpenTime = System.currentTimeMillis()
            viewModel.setDefaultClockApp()
            viewModel.resetLauncherLiveData.call()
        }

        initClickListeners()
        initObservers(viewModel)
        viewModel.getAppList()
        BackupManager.watchSettings(this)
        setupOrientation()

        window.addFlags(FLAG_LAYOUT_NO_LIMITS)
        if (savedInstanceState == null && !openLockdownIfAsked(intent) && !openT3IfAsked(intent))
            binding.root.post { if (!isFinishing) app.olauncher.ui.T3Share.handle(this, navController, intent) }
        if (app.olauncher.helper.RecentsCard.takeOpen(this, intent)) binding.root.post { if (!isFinishing) openedByCard() }
        // Updates and replies waiting for their machine go when the network comes back
        app.olauncher.t3.T3Outbox.watchNetwork(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            profileReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    viewModel.isPrivateSpaceToggling = false
                    viewModel.getPrivateSpaceAppList()
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PROFILE_AVAILABLE)
                addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
            }
            registerReceiver(profileReceiver, filter)
        }
    }

    private val inPicture: () -> Boolean? = {
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) null
        else !closedPage && !app.olauncher.ui.Sheet.anyShown() && !privateSpaceShown() && !app.olauncher.ui.PrivatePages.shown(this, navController, binding.root)
    }

    private fun privateSpaceShown() = navController.currentDestination?.id == R.id.appListFragment &&
        viewModel.privateSpaceAvailable.value == true && viewModel.privateSpaceLocked.value == false

    private val homeInFront: () -> Boolean = {
        isResumed && hasWindowFocus() && navController.currentDestination?.id == R.id.mainFragment && !app.olauncher.ui.Sheet.anyShown()
    }

    override fun onStart() {
        androidx.fragment.app.OutOfSight.over()
        super.onStart()
        app.olauncher.t3.SecretMemory.sweepLater()
        app.olauncher.helper.RecentsCard.shown(this)
        app.olauncher.alarm.AlarmPlanner.started(this)
        app.olauncher.workout.WorkoutStore.book(applicationContext)
        restartLauncherOrCheckTheme()
    }

    override fun onResume() {
        super.onResume()
        inFront = true
        app.olauncher.alarm.AlarmHold.homeShown(this)
        // Back from the system's settings, perhaps: permissions and what's tracked are asked again
        app.olauncher.helper.UsageAccess.invalidate()
        app.olauncher.helper.Tracking.invalidate()
        isResumed = true
        leftForAnother = false
        closedPage = false
        app.olauncher.ui.KeptText.back()
        app.olauncher.helper.RecentsCard.inFront(this)
        cardHost.forgetPage()
        viewModel.isPrivateSpaceToggling = false
        viewModel.isPickingFile = false
        app.olauncher.ui.finishAccessibilityAsk(this, prefs)
        // Backs up the day's usage, which doesn't trigger a backup itself
        BackupManager.syncIfStale(this)
        app.olauncher.helper.Limits.refresh(this)
        app.olauncher.helper.LockdownSystem.syncLater(this)
        // Updates and replies waiting for their machine are tried again as the app comes to the front, and every few
        // seconds while it stays there (the machine coming back sends them without leaving and coming back)
        app.olauncher.t3.T3Outbox.drainSoon(this)
        queueRetry.removeCallbacks(retryQueue)
        queueRetry.postDelayed(retryQueue, QUEUE_RETRY_MS)
        t3Grace?.start()
    }

    override fun onPause() {
        inFront = false
        app.olauncher.ui.ReadAhead.left()
        t3Grace?.stop()
        queueRetry.removeCallbacks(retryQueue)
        super.onPause()
    }

    private val queueRetry = android.os.Handler(android.os.Looper.getMainLooper())
    private val retryQueue: Runnable = object : Runnable {
        override fun run() {
            if (app.olauncher.t3.T3Outbox.hasWaiting(this@MainActivity)) app.olauncher.t3.T3Outbox.drainSoon(this@MainActivity)
            queueRetry.postDelayed(this, QUEUE_RETRY_MS)
        }
    }

    override fun onStop() {
        isResumed = false
        app.olauncher.helper.RecentsCard.left(this)
        // Leaving JLauncher ends the few minutes the lockdown password was good for
        app.olauncher.helper.Lockdown.endGrace()
        val power = getSystemService(android.os.PowerManager::class.java)
        if (power?.isInteractive != false && !isChangingConfigurations) backToHomeScreen()
        else app.olauncher.ui.KeptText.leaving(staying = true)
        super.onStop()
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> app.olauncher.ui.t3ui.AvatarMotion.touching = true
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> app.olauncher.ui.t3ui.AvatarMotion.touching = false
        }
        return super.dispatchTouchEvent(event)
    }

    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        app.olauncher.helper.RecentsCard.launching()
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        app.olauncher.helper.RecentsCard.touched()
    }

    override fun onUserLeaveHint() {
        leftForAnother = true
        val onPage = navController.currentDestination?.id != R.id.mainFragment
        when {
            app.olauncher.ui.AssistantPageFragment.takesSideButton(this) -> {}
            onPage && QuickSheetActivity.opening(this) -> app.olauncher.ui.t3ui.ComposeBar.leaveRecording()
            else -> {
                backToHomeScreen()
                closedPage = onPage
            }
        }
        super.onUserLeaveHint()
    }

    override fun onNewIntent(intent: Intent?) {
        if (!app.olauncher.helper.RecentsCard.isOpen(intent)) cardHost.forgetPage()
        app.olauncher.ui.KeptText.leaving()
        if (openLockdownIfAsked(intent) || openT3IfAsked(intent)) {
            app.olauncher.ui.t3ui.ReplyMediaViewer.dismissAll()
            return super.onNewIntent(intent)
        }
        if (app.olauncher.helper.RecentsCard.takeOpen(this, intent)) {
            openedByCard()
            return super.onNewIntent(intent)
        }
        // Shared to JLauncher from another app: into a T3 project's draft
        if (app.olauncher.ui.T3Share.isShare(intent)) {
            app.olauncher.ui.t3ui.ReplyMediaViewer.dismissAll()
            app.olauncher.ui.Sheet.dismissAll()
            app.olauncher.ui.t3ui.HoldMenu.dismissAll()
            app.olauncher.ui.T3Share.handle(this, navController, intent)
            return super.onNewIntent(intent)
        }
        // Home pressed while the experimental pages (another activity) are open must still go Home
        viewModel.isPickingFile = false
        val alreadyHome = navController.currentDestination?.id == R.id.mainFragment
        // The Home button closes popups too
        if (!viewModel.isPrivateSpaceToggling && !viewModel.isPickingFile) {
            app.olauncher.ui.Sheet.dismissAll()
            app.olauncher.ui.t3ui.HoldMenu.dismissAll()
        }
        app.olauncher.ui.t3ui.BackToApp.clear()
        if (alreadyHome) app.olauncher.ui.HomeFragment.homePressedHook?.invoke()
        if (alreadyHome && app.olauncher.ui.HomeFragment.closeAppRowHook?.invoke() == true) return super.onNewIntent(intent)
        backToHomeScreen()
        val sentHome = app.olauncher.helper.WhereIWas.sentHome(app.olauncher.helper.MyAccessibilityService.sentHomeAt, android.os.SystemClock.elapsedRealtime())
        val action = app.olauncher.helper.WhereIWas.action(prefs.homeOnHome, app.olauncher.helper.WhereIWas.onHome(alreadyHome, isResumed, leftForAnother, sentHome),
            isAccessServiceEnabled(this), app.olauncher.ui.WhereIWasPages.remembered)
        when (action) {
            app.olauncher.helper.WhereIWas.Action.RECENTS -> viewModel.showRecentApps.call()
            app.olauncher.helper.WhereIWas.Action.RESTORE -> app.olauncher.ui.WhereIWasPages.restore(this, navController)
            app.olauncher.helper.WhereIWas.Action.NONE -> {}
        }
        super.onNewIntent(intent)
    }

    private fun openedByCard() {
        val onHome = navController.currentDestination?.id == R.id.mainFragment
        val locked = !onHome && app.olauncher.ui.WhereIWasPages.openLocked(this, navController)
        val prepared = pagePrepared
        pagePrepared = false
        if (prepared && !onHome && !locked) {
            window.decorView.requestApplyInsets()
            return app.olauncher.ui.WhereIWasPages.settleAgain(this, navController)
        }
        when (app.olauncher.helper.RecentsCardRule.open(onHome, app.olauncher.ui.WhereIWasPages.remembered, locked)) {
            app.olauncher.helper.RecentsCardRule.Open.STAY -> {}
            app.olauncher.helper.RecentsCardRule.Open.HOME -> {
                closePopups()
                app.olauncher.ui.WhereIWasPages.clear()
                if (!onHome) navController.popBackStack(R.id.mainFragment, false)
            }
            app.olauncher.helper.RecentsCardRule.Open.RESTORE -> {
                closePopups()
                app.olauncher.ui.WhereIWasPages.restore(this, navController)
            }
        }
    }

    private var pagePrepared = false

    private val cardHost = object : app.olauncher.helper.RecentsCard.Host {
        override fun preparePage(): app.olauncher.helper.RecentsCard.Page? = runCatching {
            val root = window.decorView
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) || isFinishing || isDestroyed || root.width == 0) return null
            if (navController.currentDestination?.id != R.id.mainFragment) {
                if (app.olauncher.ui.WhereIWasPages.openLocked(this@MainActivity, navController)) return null
            } else if (app.olauncher.ui.WhereIWasPages.remembered) {
                closePopups()
                @Suppress("DEPRECATION")
                onStateNotSaved()
                pagePrepared = app.olauncher.ui.WhereIWasPages.restore(this@MainActivity, navController, still = true)
                supportFragmentManager.findFragmentById(R.id.nav_host_fragment)?.childFragmentManager?.executePendingTransactions()
                if (pagePrepared) androidx.fragment.app.OutOfSight.start(this@MainActivity)
                root.rootWindowInsets?.let { root.dispatchApplyWindowInsets(withoutKeyboard(it)) }
            }
            @Suppress("DEPRECATION")
            app.olauncher.helper.RecentsCard.Page(draw(root), root.systemUiVisibility)
        }.getOrNull()

        private fun draw(root: View): android.graphics.Bitmap {
            if (pagePrepared) {
                layOut(root)
                val visibility = root.visibility
                root.visibility = View.VISIBLE
                app.olauncher.ui.WhereIWasPages.settleNow(this@MainActivity, navController)
                root.visibility = visibility
                if (root.isLayoutRequested) layOut(root)
            }
            val picture = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(picture))
            return picture
        }

        override fun forgetPage() {
            if (!pagePrepared) return
            pagePrepared = false
            @Suppress("DEPRECATION")
            onStateNotSaved()
            navController.popBackStack(R.id.mainFragment, false)
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return
            supportFragmentManager.findFragmentById(R.id.nav_host_fragment)?.childFragmentManager?.executePendingTransactions()
            androidx.fragment.app.OutOfSight.stop(this@MainActivity)
        }

        private fun withoutKeyboard(insets: android.view.WindowInsets): android.view.WindowInsets {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return insets
            val keyboard = android.view.WindowInsets.Type.ime()
            return android.view.WindowInsets.Builder(insets).setInsets(keyboard, android.graphics.Insets.NONE).setVisible(keyboard, false).build()
        }

        private fun layOut(root: View) {
            root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, root.width, root.height)
        }
    }

    private fun closePopups() {
        app.olauncher.ui.t3ui.ReplyMediaViewer.dismissAll()
        app.olauncher.ui.Sheet.dismissAll()
        app.olauncher.ui.t3ui.HoldMenu.dismissAll()
    }

    /** From a T3 notification: opens the quiz, approval or summary it is about */
    private fun openT3IfAsked(intent: Intent?): Boolean {
        if (intent?.getBooleanExtra(app.olauncher.t3.T3Push.EXTRA_OPEN, false) != true || !app.olauncher.helper.OwnIntents.isOwn(this, intent)) return false
        if (intent.getBooleanExtra(app.olauncher.t3.T3Push.EXTRA_INBOX, false)) {
            intent.removeExtra(app.olauncher.t3.T3Push.EXTRA_OPEN)
            intent.removeExtra(app.olauncher.t3.T3Push.EXTRA_INBOX)
            app.olauncher.ui.openT3Inbox(this, navController)
            return true
        }
        // From the Personal Assistant sheet: one of its settings pages
        intent.getStringExtra(app.olauncher.t3.T3Push.EXTRA_SETTINGS)?.let { path ->
            intent.removeExtra(app.olauncher.t3.T3Push.EXTRA_OPEN)
            intent.removeExtra(app.olauncher.t3.T3Push.EXTRA_SETTINGS)
            if (navController.currentDestination?.id != R.id.mainFragment) navController.popBackStack(R.id.mainFragment, false)
            runCatching {
                navController.navigate(R.id.settingsFragment, androidx.core.os.bundleOf(app.olauncher.ui.SettingsFragment.PAGE to app.olauncher.ui.SettingsFragment.PROJECTS,
                    app.olauncher.ui.Routes.ITEM to path))
            }
            return true
        }
        val page = intent.getIntExtra(app.olauncher.t3.T3Push.EXTRA_PAGE, 0)
        if (page != 0) {
            val args = intent.getBundleExtra(app.olauncher.t3.T3Push.EXTRA_PAGE_ARGS)
            intent.removeExtra(app.olauncher.t3.T3Push.EXTRA_OPEN)
            intent.removeExtra(app.olauncher.t3.T3Push.EXTRA_PAGE)
            intent.removeExtra(app.olauncher.t3.T3Push.EXTRA_PAGE_ARGS)
            if (app.olauncher.ui.T3Gate.refuses(this, page, args) || app.olauncher.ui.RowGate.refuses(this, page, args)) return true
            if (navController.currentDestination?.id != R.id.mainFragment) navController.popBackStack(R.id.mainFragment, false)
            runCatching { navController.navigate(page, args, app.olauncher.ui.Nav.FADE) }
            return true
        }
        val thread = intent.getStringExtra(app.olauncher.t3.T3Push.EXTRA_THREAD) ?: return false
        val request = intent.getStringExtra(app.olauncher.t3.T3Push.EXTRA_REQUEST)?.takeIf { it.isNotEmpty() }
        val turn = intent.getStringExtra(app.olauncher.t3.T3Push.EXTRA_TURN)?.takeIf { it.isNotEmpty() }
        val key = intent.getStringExtra(app.olauncher.t3.T3Push.EXTRA_KEY)?.takeIf { it.isNotEmpty() }
        intent.removeExtra(app.olauncher.t3.T3Push.EXTRA_OPEN)
        app.olauncher.ui.t3ui.BackToApp.clear()
        val fromApp = if (!isResumed) app.olauncher.ui.t3ui.BackToApp.frontApp(this) else null
        app.olauncher.ui.T3Open.fromNotification(this, navController, thread, request, turn, key, fromApp)
        return true
    }

    /** From lockdown's notification or tile: opens the Lockdown page, at "Lock for a set time" if asked */
    private fun openLockdownIfAsked(intent: Intent?): Boolean {
        if (intent?.getBooleanExtra(app.olauncher.helper.LockdownSystem.EXTRA_OPEN, false) != true || !app.olauncher.helper.OwnIntents.isOwn(this, intent)) return false
        val lockFor = intent.getBooleanExtra(app.olauncher.helper.LockdownSystem.EXTRA_LOCK_FOR, false)
        intent.removeExtra(app.olauncher.helper.LockdownSystem.EXTRA_OPEN)
        if (navController.currentDestination?.id != R.id.mainFragment) navController.popBackStack(R.id.mainFragment, false)
        runCatching {
            navController.navigate(R.id.settingsFragment, androidx.core.os.bundleOf(app.olauncher.ui.SettingsFragment.PAGE to app.olauncher.ui.SettingsFragment.LOCKDOWN,
                app.olauncher.ui.LockdownFragment.LOCK_FOR to lockFor))
        }
        return true
    }


    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppCompatDelegate.setDefaultNightMode(prefs.appTheme)
    }

    private fun initClickListeners() {
    }

    private fun initObservers(viewModel: MainViewModel) {
        viewModel.launcherResetFailed.observe(this) {
            openLauncherChooser(it)
        }
        viewModel.resetLauncherLiveData.observe(this) {
            if (isDefaultLauncher() || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
                resetLauncherViaFakeActivity()
            else
                showLauncherSelector(Constants.REQUEST_CODE_LAUNCHER_SELECTOR)
        }
        viewModel.checkForMessages.observe(this) {
            checkForMessages()
        }
        viewModel.showPause.observe(this) {
            if (navController.currentDestination?.id != R.id.pauseFragment)
                navController.navigate(R.id.action_global_pauseFragment)
        }
        viewModel.showDialog.observe(this) {
            when (it) {
                Constants.Dialog.HIDDEN -> {
                    showMessageDialog(R.string.hidden_apps, R.string.hidden_apps_message, R.string.okay) {
                    }
                }

                Constants.Dialog.KEYBOARD -> {
                    showMessageDialog(R.string.app_name, R.string.keyboard_message, R.string.okay) {
                    }
                }

                Constants.Dialog.DIGITAL_WELLBEING -> {
                    showMessageDialog(R.string.screen_time, R.string.app_usage_message, R.string.permission) {
                        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    }
                }

            }
        }
    }

    private fun showMessageDialog(title: Int, message: Int, action: Int, clickListener: () -> Unit) {
        app.olauncher.ui.Sheet(this)
            .setMascot(app.olauncher.ui.Mascot.SETTINGS)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(action) { _, _ -> clickListener() }
            .show()
    }

    private fun checkForMessages() {
        if (prefs.firstOpenTime == 0L) prefs.firstOpenTime = System.currentTimeMillis()
    }

    @SuppressLint("SourceLockedOrientationActivity")
    private fun setupOrientation() {
        if (isTablet(this) || Build.VERSION.SDK_INT == Build.VERSION_CODES.O)
            return
        // In Android 8.0, windowIsTranslucent cannot be used with screenOrientation=portrait
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    private fun backToHomeScreen() {
        if (viewModel.isPrivateSpaceToggling || viewModel.isPickingFile) return
        app.olauncher.ui.KeptText.leaving()
        app.olauncher.ui.t3ui.BackToApp.clear()
        app.olauncher.ui.t3ui.ReplyMediaViewer.dismissAll()
        if (navController.currentDestination?.id != R.id.mainFragment) {
            // Kept for the next Home press on Home (Where I was)
            app.olauncher.ui.WhereIWasPages.snapshot(this, navController)
            navController.popBackStack(R.id.mainFragment, false)
        }
    }

    private fun setPlainWallpaper() {
        if (this.isDarkThemeOn())
            setPlainWallpaper(this, android.R.color.black)
        else setPlainWallpaper(this, android.R.color.white)
    }

    private fun openLauncherChooser(resetFailed: Boolean) {
        if (resetFailed) {
            val intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            startActivity(intent)
        }
    }

    private fun restartLauncherOrCheckTheme(forceRestart: Boolean = false) {
        if (forceRestart) {
            prefs.launcherRestartTimestamp = System.currentTimeMillis()
            cacheDir.deleteRecursively()
            recreate()
        } else
            checkTheme()
    }

    private fun checkTheme() {
        timerJob?.cancel()
        timerJob = lifecycleScope.launch {
            delay(200)
            if ((prefs.appTheme == AppCompatDelegate.MODE_NIGHT_YES && getColorFromAttr(R.attr.primaryColor) != getColor(R.color.white))
                || (prefs.appTheme == AppCompatDelegate.MODE_NIGHT_NO && getColorFromAttr(R.attr.primaryColor) != getColor(R.color.black))
            )
                restartLauncherOrCheckTheme(true)
        }
    }

    private val assistantApplied: () -> Unit = {
        if (!isFinishing && !isDestroyed) {
            viewModel.refreshHome(true)
            viewModel.toggleDateTime()
            viewModel.updateHomeAlignment(prefs.homeAlignment)
            if (app.olauncher.assistant.AssistantSync.restylePending && (!isResumed || navController.currentDestination?.id == R.id.mainFragment))
                restyleForAssistant()
        }
    }

    private fun restyleForAssistant() {
        if (isFinishing || isDestroyed || !app.olauncher.assistant.AssistantSync.restylePending) return
        app.olauncher.assistant.AssistantSync.restylePending = false
        AppCompatDelegate.setDefaultNightMode(prefs.appTheme)
        recreate()
    }

    override fun onDestroy() {
        if (app.olauncher.helper.RecentsCard.host === cardHost) app.olauncher.helper.RecentsCard.host = null
        if (app.olauncher.assistant.AssistantSync.onApplied === assistantApplied) app.olauncher.assistant.AssistantSync.onApplied = null
        profileReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            Constants.REQUEST_CODE_ENABLE_ADMIN -> {
                if (resultCode == Activity.RESULT_OK)
                    prefs.lockModeOn = true
            }

            Constants.REQUEST_CODE_LAUNCHER_SELECTOR -> {
                if (resultCode == Activity.RESULT_OK)
                    resetLauncherViaFakeActivity()
            }
        }
    }

    companion object {
        @Volatile var inFront = false
            private set
    }
}
