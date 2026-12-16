package app.olauncher

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Build
import android.os.UserHandle
import android.os.UserManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.olauncher.helper.Formats
import app.olauncher.data.AppModel
import app.olauncher.data.Constants
import app.olauncher.data.Prefs
import app.olauncher.helper.AppPause
import app.olauncher.helper.Lockdown
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.Music
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.PhoneHabits
import app.olauncher.helper.Sleep
import app.olauncher.helper.Steps
import app.olauncher.helper.Vibecoding
import app.olauncher.helper.Social
import app.olauncher.helper.SingleLiveEvent
import app.olauncher.helper.Weather
import app.olauncher.helper.getAppsList
import app.olauncher.helper.getPrivateSpaceApps
import app.olauncher.helper.getPrivateSpaceUserHandle
import app.olauncher.helper.hasBeenMinutes
import app.olauncher.helper.isOlauncherDefault
import app.olauncher.helper.isPackageInstalled
import app.olauncher.helper.isPrivateSpaceLocked
import app.olauncher.helper.showToast
import app.olauncher.helper.usageStats.EventLogWrapper
import app.olauncher.helper.usageStats.SimpleUsageStat
import app.olauncher.data.MoodStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean


private const val USAGE_HISTORY_DAYS = 7

/** How long a list of apps read for the drawer counts as fresh */
private const val APP_LIST_FRESH_MS = 5_000L

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext by lazy { application.applicationContext }
    private val prefs = Prefs(appContext)

    val firstOpen = MutableLiveData<Boolean>()
    val refreshHome = MutableLiveData<Boolean>()
    val toggleDateTime = MutableLiveData<Unit>()
    val updateSwipeApps = MutableLiveData<Any>()
    val appList = MutableLiveData<List<AppModel>?>()
    val hiddenApps = MutableLiveData<List<AppModel>?>()
    val isOlauncherDefault = MutableLiveData<Boolean>()
    val launcherResetFailed = MutableLiveData<Boolean>()
    val homeAppAlignment = MutableLiveData<Int>()
    val screenTimeValue = MutableLiveData<String>()
    val screenTimeMillis = MutableLiveData<Long>()
    val weather = MutableLiveData<Weather.Forecast?>()
    val weatherLoading = MutableLiveData(false)
    private val moodStore by lazy { MoodStore(appContext) }

    val privateSpaceApps = MutableLiveData<List<AppModel>?>()
    val privateSpaceLocked = MutableLiveData<Boolean>()
    val privateSpaceAvailable = MutableLiveData<Boolean>()

    // Suppress backToHomeScreen during Private Space lock/unlock auth
    var isPrivateSpaceToggling = false
    // Set while a system file/folder picker is open, so Settings isn't closed underneath it
    var isPickingFile: Boolean
        get() = app.olauncher.helper.FilePicking.active
        set(value) { app.olauncher.helper.FilePicking.active = value }
    // Set by Settings' Move widgets: home starts moving its widgets when it next shows
    var moveHomeWidgets = false

    val showDialog = SingleLiveEvent<String>()
    val checkForMessages = SingleLiveEvent<Unit?>()
    val resetLauncherLiveData = SingleLiveEvent<Unit?>()
    val showRecentApps = SingleLiveEvent<Unit?>()
    val showPause = SingleLiveEvent<Unit?>()

    /** App waiting behind the wellness pause; opened with [openPausedApp]. */
    var pausedApp: AppModel? = null
        private set

    fun selectedApp(appModel: AppModel, flag: Int) {
        if (appModel is AppModel.PrivateSpaceHeader) return
        val launching = flag == Constants.FLAG_LAUNCH_APP || flag == Constants.FLAG_HIDDEN_APPS
        if (launching) Lockdown.blockFor(appContext, appModel.appPackage, opening = true, prefs)?.takeUnless { it.gentle }?.let { block ->
            // The block screen, over the launcher; without the service, a line saying why
            if (!MyAccessibilityService.showBlock(appModel.appLabel, block, appModel.appPackage))
                appContext.showToast(appModel.appLabel + " · " + app.olauncher.ui.LockdownGate.reasonText(appContext, block))
            return
        }
        if (launching
            && AppPause.needsGate(appContext, prefs, appModel.appPackage)
        ) {
            pausedApp = appModel
            // Posted, so it runs after callers like the app drawer have gone back to the home screen
            showPause.postValue(Unit)
            return
        }
        launchSelectedApp(appModel, flag)
    }

    /** Opens the app behind the pause once it has run its course, for [minutes] if a time was chosen. */
    fun openPausedApp(minutes: Int?) {
        val appModel = pausedApp ?: return
        pausedApp = null
        AppPause.grantPass(appModel.appPackage, minutes)
        launchSelectedApp(appModel, Constants.FLAG_LAUNCH_APP)
    }

    fun cancelPausedApp() {
        pausedApp = null
    }

    private fun launchSelectedApp(appModel: AppModel, flag: Int) {
        when (flag) {
            Constants.FLAG_LAUNCH_APP -> {
                when (appModel) {
                    is AppModel.PinnedShortcut -> launchShortcut(appModel)
                    is AppModel.App ->
                        launchApp(appModel.appPackage, appModel.activityClassName, appModel.user)

                    else -> {}
                }
            }

            Constants.FLAG_HIDDEN_APPS -> {
                if (appModel is AppModel.App) {
                    launchApp(appModel.appPackage, appModel.activityClassName, appModel.user)
                }
            }

            Constants.FLAG_SET_HOME_APP_1 -> saveHomeApp(appModel, 1)
            Constants.FLAG_SET_HOME_APP_2 -> saveHomeApp(appModel, 2)
            Constants.FLAG_SET_HOME_APP_3 -> saveHomeApp(appModel, 3)
            Constants.FLAG_SET_HOME_APP_4 -> saveHomeApp(appModel, 4)
            Constants.FLAG_SET_HOME_APP_5 -> saveHomeApp(appModel, 5)
            Constants.FLAG_SET_HOME_APP_6 -> saveHomeApp(appModel, 6)
            Constants.FLAG_SET_HOME_APP_7 -> saveHomeApp(appModel, 7)
            Constants.FLAG_SET_HOME_APP_8 -> saveHomeApp(appModel, 8)

            Constants.FLAG_SET_SWIPE_LEFT_APP -> saveSwipeApp(appModel, isLeft = true)
            Constants.FLAG_SET_SWIPE_RIGHT_APP -> saveSwipeApp(appModel, isLeft = false)
            Constants.FLAG_SET_CLOCK_APP -> saveClockApp(appModel)
            Constants.FLAG_SET_CALENDAR_APP -> saveCalendarApp(appModel)
            Constants.FLAG_SET_SCREEN_TIME_APP -> saveScreenTimeApp(appModel)
        }
    }

    private fun launchShortcut(appModel: AppModel.PinnedShortcut) {
        val launcher = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val query = LauncherApps.ShortcutQuery().apply {
            setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        }
        launcher.getShortcuts(query, appModel.user)?.find { it.id == appModel.shortcutId }
            ?.let { shortcut ->
                launcher.startShortcut(shortcut, null, null)
            }
    }

    private fun saveHomeApp(appModel: AppModel, position: Int) {
        when (appModel) {
            is AppModel.PrivateSpaceHeader -> return
            is AppModel.App -> {
                when (position) {
                    1 -> {
                        prefs.appName1 = appModel.appLabel
                        prefs.appPackage1 = appModel.appPackage
                        prefs.appUser1 = appModel.user.toString()
                        prefs.appActivityClassName1 = appModel.activityClassName
                        prefs.isShortcut1 = false
                        prefs.shortcutId1 = ""
                    }

                    2 -> {
                        prefs.appName2 = appModel.appLabel
                        prefs.appPackage2 = appModel.appPackage
                        prefs.appUser2 = appModel.user.toString()
                        prefs.appActivityClassName2 = appModel.activityClassName
                        prefs.isShortcut2 = false
                        prefs.shortcutId2 = ""
                    }

                    3 -> {
                        prefs.appName3 = appModel.appLabel
                        prefs.appPackage3 = appModel.appPackage
                        prefs.appUser3 = appModel.user.toString()
                        prefs.appActivityClassName3 = appModel.activityClassName
                        prefs.isShortcut3 = false
                        prefs.shortcutId3 = ""
                    }

                    4 -> {
                        prefs.appName4 = appModel.appLabel
                        prefs.appPackage4 = appModel.appPackage
                        prefs.appUser4 = appModel.user.toString()
                        prefs.appActivityClassName4 = appModel.activityClassName
                        prefs.isShortcut4 = false
                        prefs.shortcutId4 = ""
                    }

                    5 -> {
                        prefs.appName5 = appModel.appLabel
                        prefs.appPackage5 = appModel.appPackage
                        prefs.appUser5 = appModel.user.toString()
                        prefs.appActivityClassName5 = appModel.activityClassName
                        prefs.isShortcut5 = false
                        prefs.shortcutId5 = ""
                    }

                    6 -> {
                        prefs.appName6 = appModel.appLabel
                        prefs.appPackage6 = appModel.appPackage
                        prefs.appUser6 = appModel.user.toString()
                        prefs.appActivityClassName6 = appModel.activityClassName
                        prefs.isShortcut6 = false
                        prefs.shortcutId6 = ""
                    }

                    7 -> {
                        prefs.appName7 = appModel.appLabel
                        prefs.appPackage7 = appModel.appPackage
                        prefs.appUser7 = appModel.user.toString()
                        prefs.appActivityClassName7 = appModel.activityClassName
                        prefs.isShortcut7 = false
                        prefs.shortcutId7 = ""
                    }

                    8 -> {
                        prefs.appName8 = appModel.appLabel
                        prefs.appPackage8 = appModel.appPackage
                        prefs.appUser8 = appModel.user.toString()
                        prefs.appActivityClassName8 = appModel.activityClassName
                        prefs.isShortcut8 = false
                        prefs.shortcutId8 = ""
                    }
                }
            }

            is AppModel.PinnedShortcut -> {
                when (position) {
                    1 -> {
                        prefs.appName1 = appModel.appLabel
                        prefs.appPackage1 = appModel.appPackage
                        prefs.appUser1 = appModel.user.toString()
                        prefs.appActivityClassName1 = null
                        prefs.isShortcut1 = true
                        prefs.shortcutId1 = appModel.shortcutId
                    }

                    2 -> {
                        prefs.appName2 = appModel.appLabel
                        prefs.appPackage2 = appModel.appPackage
                        prefs.appUser2 = appModel.user.toString()
                        prefs.appActivityClassName2 = null
                        prefs.isShortcut2 = true
                        prefs.shortcutId2 = appModel.shortcutId
                    }

                    3 -> {
                        prefs.appName3 = appModel.appLabel
                        prefs.appPackage3 = appModel.appPackage
                        prefs.appUser3 = appModel.user.toString()
                        prefs.appActivityClassName3 = null
                        prefs.isShortcut3 = true
                        prefs.shortcutId3 = appModel.shortcutId
                    }

                    4 -> {
                        prefs.appName4 = appModel.appLabel
                        prefs.appPackage4 = appModel.appPackage
                        prefs.appUser4 = appModel.user.toString()
                        prefs.appActivityClassName4 = null
                        prefs.isShortcut4 = true
                        prefs.shortcutId4 = appModel.shortcutId
                    }

                    5 -> {
                        prefs.appName5 = appModel.appLabel
                        prefs.appPackage5 = appModel.appPackage
                        prefs.appUser5 = appModel.user.toString()
                        prefs.appActivityClassName5 = null
                        prefs.isShortcut5 = true
                        prefs.shortcutId5 = appModel.shortcutId
                    }

                    6 -> {
                        prefs.appName6 = appModel.appLabel
                        prefs.appPackage6 = appModel.appPackage
                        prefs.appUser6 = appModel.user.toString()
                        prefs.appActivityClassName6 = null
                        prefs.isShortcut6 = true
                        prefs.shortcutId6 = appModel.shortcutId
                    }

                    7 -> {
                        prefs.appName7 = appModel.appLabel
                        prefs.appPackage7 = appModel.appPackage
                        prefs.appUser7 = appModel.user.toString()
                        prefs.appActivityClassName7 = null
                        prefs.isShortcut7 = true
                        prefs.shortcutId7 = appModel.shortcutId
                    }

                    8 -> {
                        prefs.appName8 = appModel.appLabel
                        prefs.appPackage8 = appModel.appPackage
                        prefs.appUser8 = appModel.user.toString()
                        prefs.appActivityClassName8 = null
                        prefs.isShortcut8 = true
                        prefs.shortcutId8 = appModel.shortcutId
                    }
                }
            }
        }
        refreshHome(false)
    }

    private fun saveSwipeApp(appModel: AppModel, isLeft: Boolean) {
        app.olauncher.helper.SwipeTargets.set(appContext, isLeft, app.olauncher.helper.SwipeTargets.Target.APP)
        when (appModel) {
            is AppModel.PrivateSpaceHeader -> return
            is AppModel.App -> {
                if (isLeft) {
                    prefs.appNameSwipeLeft = appModel.appLabel
                    prefs.appPackageSwipeLeft = appModel.appPackage
                    prefs.appUserSwipeLeft = appModel.user.toString()
                    prefs.appActivityClassNameSwipeLeft = appModel.activityClassName
                    prefs.isShortcutSwipeLeft = false
                    prefs.shortcutIdSwipeLeft = ""
                } else {
                    prefs.appNameSwipeRight = appModel.appLabel
                    prefs.appPackageSwipeRight = appModel.appPackage
                    prefs.appUserSwipeRight = appModel.user.toString()
                    prefs.appActivityClassNameRight = appModel.activityClassName
                    prefs.isShortcutSwipeRight = false
                    prefs.shortcutIdSwipeRight = ""
                }
            }

            is AppModel.PinnedShortcut -> {
                if (isLeft) {
                    prefs.appNameSwipeLeft = appModel.appLabel
                    prefs.appPackageSwipeLeft = appModel.appPackage
                    prefs.appUserSwipeLeft = appModel.user.toString()
                    prefs.appActivityClassNameSwipeLeft = null
                    prefs.isShortcutSwipeLeft = true
                    prefs.shortcutIdSwipeLeft = appModel.shortcutId
                } else {
                    prefs.appNameSwipeRight = appModel.appLabel
                    prefs.appPackageSwipeRight = appModel.appPackage
                    prefs.appUserSwipeRight = appModel.user.toString()
                    prefs.appActivityClassNameRight = null
                    prefs.isShortcutSwipeRight = true
                    prefs.shortcutIdSwipeRight = appModel.shortcutId
                }
            }
        }
        updateSwipeApps()
    }

    private fun saveClockApp(appModel: AppModel) {
        if (appModel is AppModel.App) {
            prefs.clockAppPackage = appModel.appPackage
            prefs.clockAppUser = appModel.user.toString()
            prefs.clockAppClassName = appModel.activityClassName
        }
    }

    private fun saveCalendarApp(appModel: AppModel) {
        if (appModel is AppModel.App) {
            prefs.calendarAppPackage = appModel.appPackage
            prefs.calendarAppUser = appModel.user.toString()
            prefs.calendarAppClassName = appModel.activityClassName
        }
    }

    private fun saveScreenTimeApp(appModel: AppModel) {
        if (appModel is AppModel.App) {
            prefs.screenTimeAppPackage = appModel.appPackage
            prefs.screenTimeAppUser = appModel.user.toString()
            prefs.screenTimeAppClassName = appModel.activityClassName
        }
    }

    fun firstOpen(value: Boolean) {
        firstOpen.postValue(value)
    }

    fun refreshHome(appCountUpdated: Boolean) {
        refreshHome.value = appCountUpdated
    }

    fun toggleDateTime() {
        toggleDateTime.postValue(Unit)
    }

    private fun updateSwipeApps() {
        updateSwipeApps.postValue(Unit)
    }

    private fun launchApp(packageName: String, activityClassName: String?, userHandle: UserHandle) {
        val launcher = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val activityInfo = launcher.getActivityList(packageName, userHandle)

        val isActivityValid = activityClassName.isNullOrBlank().not()
                && activityInfo.any { it.componentName.className == activityClassName }

        val component = if (isActivityValid)
            ComponentName(packageName, activityClassName)
        else {
            when (activityInfo.size) {
                0 -> {
                    appContext.showToast(appContext.getString(R.string.app_not_found))
                    return
                }

                1 -> ComponentName(packageName, activityInfo[0].name)
                else -> ComponentName(packageName, activityInfo[activityInfo.size - 1].name)
            }.also { prefs.updateAppActivityClassName(packageName, it.className) }
        }

        try {
            launcher.startMainActivity(component, userHandle, null, null)
        } catch (e: SecurityException) {
            try {
                launcher.startMainActivity(component, android.os.Process.myUserHandle(), null, null)
            } catch (e: Exception) {
                appContext.showToast(appContext.getString(R.string.unable_to_open_app))
            }
        } catch (e: Exception) {
            appContext.showToast(appContext.getString(R.string.unable_to_open_app))
        }
    }

    /** [includeLocked]: picking an app for home lists every app, locked ones too (they stay locked there) */
    fun getAppList(includeHiddenApps: Boolean = false, includeLocked: Boolean = false) {
        app.olauncher.helper.InstalledApps.invalidate()
        appListFetched = android.os.SystemClock.elapsedRealtime()
        appListHidden = includeHiddenApps
        viewModelScope.launch {
            val list = getAppsList(appContext, prefs, includeRegularApps = true, includeHiddenApps)
            // The drawer shows the last list at once; it's only drawn again when something changed
            if (list != appList.value) appList.value = list
        }
        getPrivateSpaceAppList()
    }

    /**
     * For opening the drawer: the list already read is shown straight away, and read again (off the main
     * thread) unless it was read moments ago the same way.
     */
    fun refreshAppList(includeHiddenApps: Boolean = false) {
        val fresh = appList.value != null && appListHidden == includeHiddenApps &&
            android.os.SystemClock.elapsedRealtime() - appListFetched < APP_LIST_FRESH_MS
        if (!fresh) getAppList(includeHiddenApps)
    }

    private var appListFetched = 0L
    private var appListHidden = false

    fun getHiddenApps() {
        viewModelScope.launch {
            hiddenApps.value =
                getAppsList(appContext, prefs, includeRegularApps = false, includeHiddenApps = true)
        }
    }

    /** Asks the system off the main thread; posts only when the answer changed */
    fun isOlauncherDefault() {
        viewModelScope.launch {
            val value = withContext(Dispatchers.IO) { runCatching { isOlauncherDefault(appContext) }.getOrNull() } ?: return@launch
            if (isOlauncherDefault.value != value) isOlauncherDefault.value = value
        }
    }

    /** The old daily wallpaper download is gone; stops it where it was still scheduled */
    fun cancelWallpaperWorker() {
        WorkManager.getInstance(appContext).cancelUniqueWork(Constants.WALLPAPER_WORKER_NAME)
        prefs.dailyWallpaperUrl = ""
        prefs.dailyWallpaper = false
    }

    fun updateHomeAlignment(gravity: Int) {
        prefs.homeAlignment = gravity
        homeAppAlignment.value = prefs.homeAlignment
    }

    private val weatherFetching = AtomicBoolean(false)

    /** Shows today's cached forecast straight away, then refreshes it at most hourly unless [force]d. */
    fun getWeather(force: Boolean = false) {
        if (!Weather.isEnabled(appContext)) {
            weather.value = null
            return
        }
        val cached = Weather.cached(appContext)
        weather.value = cached
        if (!force && cached != null && prefs.weatherLastUpdated.hasBeenMinutes(60).not()) return
        if (!force && System.currentTimeMillis() - lastWeatherTry < 30 * 60_000L) return
        lastWeatherTry = System.currentTimeMillis()
        if (!weatherFetching.compareAndSet(false, true)) return
        weatherLoading.value = true

        viewModelScope.launch(Dispatchers.IO) {
            try {
                Weather.fetch(appContext)?.let { forecast ->
                    weather.postValue(forecast)
                    // Kept for the mood tracker's day summary
                    forecast.today?.let { moodStore.setWeather(it.date, it.code) }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                weatherFetching.set(false)
                weatherLoading.postValue(false)
            }
        }
    }

    private val screenTimeLoading = AtomicBoolean(false)

    /** When the stats' own refreshes last ran */
    @Volatile private var lastStatsRefresh = 0L
    private val STATS_REFRESH_MS = 10 * 60_000L

    /** When the weather was last tried, so a phone offline doesn't try on every visit home */
    private var lastWeatherTry = 0L

    /** [force] skips the once-a-minute limit, e.g. when the day rolls over. */
    fun getTodaysScreenTime(force: Boolean = false) {
        // The timestamp outlives this ViewModel (activity recreated, process restarted), so only
        // skip the refresh when there's already a value to show
        if (!force && screenTimeMillis.value != null && prefs.screenTimeLastUpdated.hasBeenMinutes(1).not()) return
        if (!screenTimeLoading.compareAndSet(false, true)) return

        // Reading the day's usage events can take a while on a busy day, so keep it off the main thread
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val eventLogWrapper = EventLogWrapper(appContext)
                // Start of today in millis
                val calendar = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val startTime = calendar.timeInMillis
                val endTime = System.currentTimeMillis()

                val appStats = eventLogWrapper.aggregateForegroundStats(
                    eventLogWrapper.getForegroundStatsByTimestamps(startTime, endTime)
                )
                val timeSpent = eventLogWrapper.aggregateSimpleUsageStats(appStats)
                prefs.screenTimeLastUpdated = endTime
                saveUsage(LocalDate.now(), appStats, timeSpent)
                // The home screen shows every device's screen time together: the phone's now, the rest as last read
                postCombinedScreenTime(timeSpent)
                refreshRecentUsage(eventLogWrapper)
                // The rest change slowly: every 10 minutes is plenty, not every time home shows
                val now = System.currentTimeMillis()
                if (now - lastStatsRefresh < STATS_REFRESH_MS) return@launch
                lastStatsRefresh = now
                // Sleep comes from the same usage access; quiet days for Music are filled in alongside
                runCatching { Sleep.refresh(appContext) }.onFailure { it.printStackTrace() }
                runCatching { Music.fillQuietDays(appContext) }.onFailure { it.printStackTrace() }
                runCatching { Social.refresh(appContext) }.onFailure { it.printStackTrace() }
                runCatching { app.olauncher.helper.People.refresh(appContext) }.onFailure { it.printStackTrace() }
                runCatching { app.olauncher.helper.WeatherHistory.refresh(appContext) }.onFailure { it.printStackTrace() }
                runCatching { PhoneHabits.refresh(appContext) }.onFailure { it.printStackTrace() }
                // The listener keeps steps up to date while it runs
                if (!app.olauncher.helper.StepWatcher.running) runCatching { Steps.refresh(appContext) }.onFailure { it.printStackTrace() }
                runCatching { DeviceTime.refresh(appContext) }.onFailure { it.printStackTrace() }
                // Again once the Mac's and TV's are fresh
                postCombinedScreenTime(timeSpent)
                runCatching { Vibecoding.refresh(appContext) }.onFailure { it.printStackTrace() }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                screenTimeLoading.set(false)
            }
        }
    }

    /**
     * Android keeps only about a week of detailed usage events, so the mood tracker stores each day's
     * total itself. Today's value is saved on every refresh; this re-reads the last few full days so
     * time spent after the last refresh of a day is not lost. Runs at most once an hour, on the
     * caller's background thread.
     */
    private fun refreshRecentUsage(eventLogWrapper: EventLogWrapper) {
        if (prefs.usageHistoryLastUpdated.hasBeenMinutes(60).not()) return
        prefs.usageHistoryLastUpdated = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        for (daysAgo in 1..USAGE_HISTORY_DAYS) {
            try {
                val day = LocalDate.now().minusDays(daysAgo.toLong())
                val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
                val appStats = eventLogWrapper.aggregateForegroundStats(
                    eventLogWrapper.getForegroundStatsByTimestamps(start, end)
                )
                val timeSpent = eventLogWrapper.aggregateSimpleUsageStats(appStats)
                if (timeSpent > 0) saveUsage(day, appStats, timeSpent)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** Saves a day's screen time with the app used most, by name in case it's uninstalled later. */
    private fun postCombinedScreenTime(phoneMs: Long) {
        val total = runCatching { moodStore.load().days[LocalDate.now().toString()]?.totalUsageMs }.getOrNull() ?: phoneMs
        if (screenTimeMillis.value == total) return
        screenTimeValue.postValue(Formats.biggestUnit(total))
        screenTimeMillis.postValue(total)
    }

    private fun saveUsage(day: LocalDate, appStats: List<SimpleUsageStat>, timeSpent: Long) {
        val byApp = appStats.groupBy { it.applicationId }
            .mapValues { (_, stats) -> stats.sumOf { it.timeUsed } }
        val top = byApp.maxByOrNull { it.value }
        fun label(packageName: String) = try {
            val pm = appContext.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (e: Exception) {
            packageName
        }
        moodStore.setUsage(day, timeSpent, top?.let { label(it.key) }, top?.value)
        // Each app's time too, for Screen time's list of apps
        runCatching {
            val named = byApp.entries.sortedByDescending { it.value }.take(50)
                .groupBy({ label(it.key) }, { it.value }).mapValues { (_, times) -> times.sum() }
            app.olauncher.helper.PhoneApps.save(appContext, day, named)
        }
    }

    /** Private Space's state and apps, read off the main thread; each posts only when it changed */
    fun getPrivateSpaceAppList() {
        viewModelScope.launch {
            val (available, locked) = withContext(Dispatchers.IO) {
                val handle = runCatching { getPrivateSpaceUserHandle(appContext) }.getOrNull()
                (handle != null) to (handle == null || runCatching { isPrivateSpaceLocked(appContext, handle) }.getOrDefault(true))
            }
            val apps = if (available) getPrivateSpaceApps(appContext, prefs) else emptyList()
            if (privateSpaceAvailable.value != available) privateSpaceAvailable.value = available
            if (privateSpaceLocked.value != locked) privateSpaceLocked.value = locked
            if (privateSpaceApps.value != apps) privateSpaceApps.value = apps
        }
    }

    fun openPrivateSpaceSettings() {
        try {
            val intent = Intent("android.settings.PRIVATE_SPACE_SETTINGS")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
        } catch (_: Exception) {
            try {
                val intent = Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(intent)
            } catch (_: Exception) {
                appContext.showToast(appContext.getString(R.string.unable_to_open_app))
            }
        }
    }

    fun togglePrivateSpaceLock() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val handle = getPrivateSpaceUserHandle(appContext) ?: return
        try {
            isPrivateSpaceToggling = true
            val userManager = appContext.getSystemService(Context.USER_SERVICE) as UserManager
            val currentlyLocked = userManager.isQuietModeEnabled(handle)
            userManager.requestQuietModeEnabled(!currentlyLocked, handle)
        } catch (e: Exception) {
            isPrivateSpaceToggling = false
            e.printStackTrace()
        }
    }

    fun setDefaultClockApp() {
        viewModelScope.launch {
            try {
                Constants.CLOCK_APP_PACKAGES.firstOrNull { appContext.isPackageInstalled(it) }?.let { packageName ->
                    appContext.packageManager.getLaunchIntentForPackage(packageName)?.component?.className?.let {
                        prefs.clockAppPackage = packageName
                        prefs.clockAppClassName = it
                        prefs.clockAppUser = android.os.Process.myUserHandle().toString()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}