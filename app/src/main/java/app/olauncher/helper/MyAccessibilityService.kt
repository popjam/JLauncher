package app.olauncher.helper

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import app.olauncher.MainActivity
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.databinding.FragmentPauseBinding
import app.olauncher.ui.LockdownGate
import app.olauncher.ui.PauseScreen

/**
 * Handles the lock and recents gestures, and the wellness screen for apps opened from outside the
 * launcher (links, recent apps, notifications), which it covers with an overlay.
 */
class MyAccessibilityService : AccessibilityService() {

    private var gateView: View? = null
    private var gatePackage: String? = null
    private var gateScreen: PauseScreen? = null

    // The app on screen, ignoring windows that sit on top of it like the status bar and keyboard
    @Volatile
    private var foregroundPackage: String? = null
    private var keyboardPackages = emptySet<String>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        CrashLog.install(this)
        instance = this
        keyboardPackages = (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .enabledInputMethodList.map { it.packageName }.toSet()
        watch(PowerRules.ALL_EVENTS)
        main.postDelayed(recheck, PowerRules.CHECK_MS)
        main.post { CrashLog.guard { Behind.unseen?.invoke() } }
        // The quick sheet's side key, when it's caught here
        QuickKey.apply(this)
        runCatching { registerReceiver(unlocked, android.content.IntentFilter(Intent.ACTION_USER_PRESENT)) }
        runCatching { registerReceiver(screenOff, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)) }
        runCatching { registerReceiver(screenOn, android.content.IntentFilter(Intent.ACTION_SCREEN_ON)) }
        breakBubble.start()
        ReplyBubble.attach(this)
        app.olauncher.ui.Faces.warm(this)
    }

    /** The break's countdown over every app, when it's turned on */
    private val breakBubble by lazy { BreakBubble(this) }

    /** The screen went off: a break taken on the phone ends, when that's chosen */
    private val screenOff = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = CrashLog.guard {
            app.olauncher.t3.OffPhoneStore.putDown(context)
            ReplyBubble.screenOff()
            if (Lockdown.screenOff(context)) {
                LockdownSystem.syncLater(context)
                breakBubble.refresh()
            }
        }
    }

    private val screenOn = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            lookSoon()
            checkNowIfSlow()
            ReplyBubble.refresh()
        }
    }

    private var slowly = false

    private fun checkNowIfSlow() {
        if (!slowly) return
        slowly = false
        main.removeCallbacks(recheck)
        main.post(recheck)
    }

    private fun nextCheck(): Long {
        val seconds = Prefs(this).screenOffCheckSeconds
        if (seconds * 1_000L <= PowerRules.CHECK_MS || mayBlock) return PowerRules.CHECK_MS.also { slowly = false }
        val on = (getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
        val audio = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val sound = audio.isMusicActive || audio.mode != android.media.AudioManager.MODE_NORMAL
        return PowerRules.nextCheckMs(seconds, on, mayBlock, sound).also { slowly = it > PowerRules.CHECK_MS }
    }

    private var watched = 0
    private var lookPending = false
    private val look = Runnable {
        lookPending = false
        CrashLog.guard { watchWhatMatters() }
    }

    private fun lookSoon() {
        if (lookPending) return
        lookPending = true
        main.postDelayed(look, 300)
    }

    private fun watchWhatMatters() {
        val fewer = Prefs(this).fewerScreenChanges
        val blocks = mayBlock || runCatching { Lockdown.isOn(this) }.getOrDefault(true)
        val id = ++lookId
        if (!fewer || blocks || foregroundPackage?.let { isWatched(it) } == true) return watch(PowerRules.eventTypes(fewer, blocks, watchedOnScreen = true))
        runCatching {
            looker.execute {
                if (id != lookId) return@execute
                val shown = appsOnScreen()
                main.post {
                    if (id != lookId || instance !== this) return@post
                    CrashLog.guard { watch(PowerRules.eventTypes(fewer, mayBlock, shown.isEmpty() || shown.any { it == null || isWatched(it) } || browsers.isEmpty())) }
                }
            }
        }.onFailure { watch(PowerRules.ALL_EVENTS) }
    }

    @Volatile private var lookId = 0
    private val looker = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "windows").apply { isDaemon = true } }

    private fun watch(types: Int) {
        if (types == watched) return
        val info = runCatching { serviceInfo }.getOrNull() ?: return
        info.eventTypes = types
        serviceInfo = info
        watched = types
    }

    private fun isWatched(pkg: String) = pkg in SETTINGS_PACKAGES || pkg in INSTALLER_PACKAGES || pkg in RESOLVER_PACKAGES || isBrowser(pkg)

    private fun appsOnScreen(): List<String?> = runCatching {
        windows.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }.map { it.root?.packageName?.toString() }
    }.getOrDefault(emptyList())

    private fun lookAt(event: AccessibilityEvent) {
        if (watched == PowerRules.ALL_EVENTS && mayBlock) return
        val pkg = event.packageName?.toString()
        if (pkg != null && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isWatched(pkg) && !mayBlock) {
            lookId++
            watch(PowerRules.eventTypes(Prefs(this).fewerScreenChanges, mayBlock, watchedOnScreen = true))
        }
        lookSoon()
    }

    /** The phone was unlocked: a moment the Mac's requests are read, as it's in use */
    private val unlocked = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            app.olauncher.t3.SecretMemory.sweepLater()
            ReplyBubble.refresh()
            CrashLog.guard { app.olauncher.t3.OffPhoneStore.look(context, unlocked = true) }
            LockdownSync.pull(context)
        }
    }

    private fun checkFront() {
        val pkg = (foregroundPackage?.takeIf { it != packageName } ?: Behind.pkg) ?: return
        if (!BehindRules.checks(blockView != null, blockToHome, blockSticky) || systemOnTop) return
        val prefs = Prefs(this)
        val block = Lockdown.blockFor(this, pkg, opening = false, prefs)
        if (block != null) {
            removeGate()
            showBlock(appLabel(pkg), block, pkg)
        } else warnIfLow(pkg, prefs)
    }

    private val frontLooker = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "front").apply { isDaemon = true } }
    private var frontLook = 0
    private var frontPending = false
    private var windowEvents = 0

    private fun lookInFront() {
        if (!runCatching { (getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive }.getOrDefault(true)) return
        val id = ++frontLook
        val events = windowEvents
        main.postDelayed({ if (id == frontLook && events == windowEvents) CrashLog.guard { inFront(id, null) } }, FRONT_LOOK_MS)
        if (frontPending) return
        frontPending = true
        runCatching {
            frontLooker.execute {
                val top = topApp()
                main.post {
                    frontPending = false
                    if (id == frontLook && events == windowEvents) CrashLog.guard { inFront(id, top) }
                }
            }
        }.onFailure { frontPending = false }
    }

    private fun topApp(): String? {
        val top = topWindow()
        return if (FrontRules.hides(top, packageName, app.olauncher.MainActivity.inFront)) resumed { _, _ -> true } ?: top else top
    }

    private fun topWindow(): String? = runCatching {
        val metrics = resources.displayMetrics
        val bounds = android.graphics.Rect()
        FrontRules.top(windows.map { w ->
            w.getBoundsInScreen(bounds)
            val app = w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
            FrontRules.Window(if (app) w.root?.packageName?.toString() else null, app, w.isFocused, w.layer,
                bounds.width() >= metrics.widthPixels * 0.9f && bounds.height() >= metrics.heightPixels * 0.8f)
        })
    }.getOrNull()

    private fun inFront(id: Int, top: String?) {
        if (instance !== this || id != frontLook) return
        frontLook++
        if (blockView != null || Behind.pkg != null) return
        val calling = (getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).mode != android.media.AudioManager.MODE_NORMAL
        val front = FrontRules.front(top, foregroundPackage, packageName, calling) { Lockdown.canBlock(this, it) }
        if (top == packageName) {
            if (foregroundPackage == null) foregroundPackage = packageName
            return
        }
        foregroundPackage = front.pkg
        systemOnTop = front.held
        if (!front.held) Behind.unseen?.invoke()
        checkFront()
    }

    private val recheck = object : Runnable {
        override fun run() {
            val service = this@MyAccessibilityService
            CrashLog.guard {
                Limits.refresh(service)
                checkSystemOnTop()
                Behind.unseen?.invoke()
                checkFront()
                if (FrontRules.looks(mayBlock, foregroundPackage, packageName, systemOnTop, app.olauncher.MainActivity.inFront) && blockView == null && Behind.pkg == null) lookInFront()
                // Looking through every window for a browser's address bar is slow (and on the main thread):
                // only when the app in front may be a browser
                if (blockView == null && browserInFront()) checkSite()
                LockdownSystem.syncLater(service)
                ReplyBubble.refresh()
            }
            if (runCatching { (getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive }.getOrDefault(true)) lookSoon()
            main.postDelayed(this, runCatching { nextCheck() }.getOrDefault(PowerRules.CHECK_MS))
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = QuickKey.onKey(this, event)

    override fun onAccessibilityEvent(event: AccessibilityEvent) = CrashLog.guard {
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> lookAt(event)
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                lookAt(event)
                onWindowChanged(event)
                ReplyBubble.refresh()
                guardSoon(event)
                siteSoon(event)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                guardSoon(event)
                siteSoon(event)
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> if (event.packageName == packageName) onLauncherClick(event)
        }
    }

    private fun onLauncherClick(event: AccessibilityEvent) {
        try {
            val source: AccessibilityNodeInfo = event.source ?: return
            if (source.className != "android.widget.FrameLayout") return

            when (source.contentDescription) {
                getString(R.string.lock_layout_description) -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                        performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                }
                getString(R.string.recents_layout_description) -> {
                    performGlobalAction(GLOBAL_ACTION_RECENTS)
                }
            }
        } catch (e: Exception) {
            return
        }
    }

    private fun onWindowChanged(event: AccessibilityEvent) {
        windowEvents++
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) {
            // Only the home screen counts, not the launcher's other windows such as the overlay
            if (event.className != MainActivity::class.java.name) return
            homeInFront()
            systemOnTop = false
            AppPause.onHomeShown()
            LockdownSync.pull(this)
            removeGate()
            if (!blockSticky) removeBlock()
            return
        }
        if (pkg == SYSTEM_UI || pkg in keyboardPackages) return
        if (pkg in RESOLVER_PACKAGES) guardNow()
        if (!Lockdown.canBlock(this, pkg)) {
            // A system screen (a call, a permission dialog, the share sheet, recents) isn't an app: it's
            // never covered, and going back to the app from it isn't a new open. An app that was blocked
            // is blocked again when it comes back.
            if (!blockSticky) blockPackage?.let { coveredBefore = it }
            systemOnTop = true
            if (!blockSticky) removeBlock()
            if (gatePackage != null) removeGate()
            return
        }
        val opening = pkg != foregroundPackage || pkg == coveredBefore
        coveredBefore = null
        systemOnTop = false
        foregroundPackage = pkg
        // The block screen is already over this app
        if (blockPackage == pkg && !blockSticky) return
        removeBlock()
        val prefs = Prefs(this)
        // Another launcher can't be opened during lockdown, so it can't ask to become the default. One that
        // already is the default (chosen before) is left alone, unless JLauncher takes Home back.
        if (Lockdown.isLocked(this, Lockdown.Lock.LAUNCHER, prefs) && Launchers.isOther(this, pkg)) {
            val isDefault = Launchers.defaultHome(this) == pkg
            if (isDefault && prefs.lockdownKeepHome) {
                removeGate()
                Launchers.openJLauncher(this)
                return
            }
            if (!isDefault) {
                removeGate()
                Lockdown.countBlocked(this)
                showSheet(appLabel(pkg), listOf(getString(R.string.lockdown_other_launcher_line)), BlockScreen.BLOCKED, BlockScreen.SHADE_BLOCK, pkg,
                    toHome = true, sticky = false, quiet = true)
                return
            }
        }
        Lockdown.blockFor(this, pkg, opening, prefs)?.let { block ->
            removeGate()
            showBlock(appLabel(pkg), block, pkg)
            return
        }
        if (opening && Limits.ruleFor(prefs, pkg).hasOpens) Limits.countOpen(this, pkg)
        warnIfLow(pkg, prefs)
        // Left for another app (or recents) without choosing
        if (gatePackage != null && gatePackage != pkg) removeGate()
        if (gatePackage == null && AppPause.needsGate(this, prefs, pkg)) showGate(pkg)
    }

    // --- Lockdown ---

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Says once a day when an app has only a few minutes of its limit left */
    private fun warnIfLow(pkg: String, prefs: Prefs) {
        val rule = Limits.ruleFor(prefs, pkg)
        if (!Limits.shouldWarn(rule, Limits.usedByFamily(this, pkg), Limits.warnedToday(this, pkg))) return
        Limits.setWarned(this, pkg)
        val left = rule.minutesOn(java.time.LocalDate.now().dayOfWeek) * 60_000L - Limits.usedByFamily(this, pkg)
        // Over the app, which carries on once it's closed
        showSheet(appLabel(pkg), listOf(getString(R.string.lockdown_left_today_line, Formats.duration(left))),
            BlockScreen.WARNING, BlockScreen.SHADE_DIM, pkg, toHome = false, sticky = false, quiet = false)
    }

    // The block screen: over a blocked app or site, with why and until when, and Close
    val coversScreen: Boolean get() = blockView != null || gateView != null

    val frontPackage: String? get() = foregroundPackage

    val mayBlockNow: Boolean get() = mayBlock

    fun keyboardUp(): Boolean = runCatching { windows.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD } }.getOrDefault(false)

    fun behind(): String? {
        val front = BehindRules.front(foregroundPackage, systemOnTop, ::lastResumed)
        if (front != null) foregroundPackage = front
        return front
    }

    private fun lastResumed(): String? = resumed { own, pkg -> pkg == own || Lockdown.canBlock(this, pkg) }

    private fun resumed(counts: (String, String) -> Boolean): String? = runCatching {
        val manager = getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
        val now = System.currentTimeMillis()
        val events = manager.queryEvents(now - 24 * 60 * 60_000L, now)
        val own = packageName
        val event = android.app.usage.UsageEvents.Event()
        val resumed = ArrayList<Pair<String, String?>>()
        while (events.getNextEvent(event)) {
            @Suppress("DEPRECATION")
            if (event.eventType == android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND) resumed.add(event.packageName to event.className)
        }
        BehindRules.lastResumed(resumed, setOf(app.olauncher.QuickSheetActivity::class.java.name, app.olauncher.RecentsCardActivity::class.java.name)) { counts(own, it) }
    }.getOrNull()

    private var blockView: View? = null
    private var blockPackage: String? = null
    /** The app the block screen was over when a system screen came up */
    private var coveredBefore: String? = null
    /** A system screen (a call, a permission dialog) is in front of the app, so nothing is put over it */
    private var systemOnTop = false

    private fun homeInFront() {
        foregroundPackage?.takeIf { it != packageName }?.let { lastApp = it; lastAppLeft = System.currentTimeMillis() }
        foregroundPackage = packageName
    }

    private fun checkSystemOnTop() {
        if (!systemOnTop) return
        val active = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull() ?: return
        if (active == SYSTEM_UI || active in keyboardPackages) return
        if (active == packageName || Lockdown.canBlock(this, active)) {
            systemOnTop = false
            if (active == packageName) homeInFront() else foregroundPackage = active
            // Back to the app the block screen was over: it's checked as an open, as when its window comes back
            if (active == coveredBefore) {
                coveredBefore = null
                Lockdown.blockFor(this, active, opening = true)?.let { block ->
                    removeGate()
                    showBlock(appLabel(active), block, active)
                }
            }
        }
    }
    private var lastCounted: String? = null
    private var lastCountedAt = 0L

    private fun showBlock(name: String, block: Lockdown.Block, pkg: String?) {
        // One attempt, not one for every window the app opens
        val key = pkg ?: name
        val now = android.os.SystemClock.uptimeMillis()
        if (key != lastCounted || now - lastCountedAt > 5_000) Lockdown.countBlocked(this)
        lastCounted = key
        lastCountedAt = now
        // A gentle limit offers a minute more, or leaving it for the day, instead of only Close
        val limited = block.pkg
        val actions = if (block.gentle && limited != null) listOf(
            getString(R.string.limit_one_more_minute) to { Limits.oneMoreMinute(this, limited); removeBlock() },
            getString(R.string.limit_ignore_today) to { Limits.ignoreToday(this, limited); removeBlock() },
        ) else emptyList()
        showSheet(name, listOf(LockdownGate.reasonText(this, block), LockdownGate.detailText(this, block, pkg)),
            if (block.gentle) BlockScreen.WARNING else BlockScreen.BLOCKED, BlockScreen.SHADE_BLOCK, pkg, toHome = true, sticky = false, quiet = true,
            actions = actions)
        Behind.closeFor(pkg)
    }

    /**
     * Shows lockdown's sheet over the screen until it's closed. [toHome]: closing goes home, as the
     * app under it is blocked. [sticky]: it stays when home or a system screen comes up underneath,
     * for sheets put up as the page under them is closed. [quiet]: playback underneath is stopped.
     * [actions]: buttons above Close, each with what it does.
     */
    private fun showSheet(title: String, lines: List<String>, mood: Int, shade: Int, pkg: String?, toHome: Boolean, sticky: Boolean, quiet: Boolean,
                          actions: List<Pair<String, () -> Unit>> = emptyList()) {
        removeBlock()
        try {
            val context = themedContext()
            val root = object : FrameLayout(context) {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
                    if (event.action == KeyEvent.ACTION_UP) closeBlock()
                    return true
                }
            }
            root.addView(BlockScreen.view(context, title, lines, mood, shade, actions) { closeBlock() },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(root, params)
            blockView = root
            ReplyBubble.refresh()
            blockToHome = toHome
            blockSticky = sticky
            if (quiet) holdAudio()
            blockPackage = pkg ?: foregroundPackage
        } catch (e: Exception) {
            e.printStackTrace()
            if (toHome) goHome()
        }
    }

    /** Whether closing the sheet goes home */
    private var blockToHome = true

    /** Whether the sheet stays when the screen under it changes */
    private var blockSticky = false

    private fun closeBlock() {
        val home = blockToHome && !blockSticky
        removeBlock()
        if (home) goHome()
    }

    private fun removeBlock() {
        val view = blockView ?: return
        blockView = null
        blockPackage = null
        blockSticky = false
        releaseAudio()
        runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(view) }
        ReplyBubble.refresh()
    }

    // Taking audio focus while the block screen shows stops a blocked app's video or music playing underneath
    private var audioFocus: Any? = null

    private fun holdAudio() {
        if (audioFocus != null || android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        val request = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener { }
            .build()
        runCatching { (getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).requestAudioFocus(request) }
        audioFocus = request
    }

    private fun releaseAudio() {
        val request = audioFocus ?: return
        audioFocus = null
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        runCatching { (getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).abandonAudioFocusRequest(request as android.media.AudioFocusRequest) }
    }

    /** Shows the block screen from the launcher, for an app it was asked to open */
    private fun blockFromLauncher(name: String, block: Lockdown.Block, pkg: String) {
        removeGate()
        showBlock(name, block, pkg)
        // So leaving the launcher for the app (if it opens anyway) doesn't count as a new open
        blockPackage = pkg
    }

    // Websites: the address in Chrome or Firefox, once the page settles
    private var sitePending = false
    private val siteCheck = Runnable {
        sitePending = false
        CrashLog.guard { checkSite() }
    }

    /**
     * Checks the address a moment after a browser changes. A page that never stops changing (videos,
     * feeds) mustn't put the check off for good, so a check already waiting isn't moved back.
     */
    private fun siteSoon(event: AccessibilityEvent) {
        if (!isBrowser(event.packageName?.toString() ?: return)) return
        if (sitePending) return
        sitePending = true
        main.postDelayed(siteCheck, 400)
    }

    @Volatile private var browsers: Set<String> = emptySet()
    private var browsersRead = 0L

    /**
     * Whether the app in front may be a browser: the one last seen, or when that's not known, the active
     * window's app (looking through every window is slow, and on the main thread)
     */
    private fun browserInFront(): Boolean {
        val pkg = foregroundPackage ?: runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull() ?: return false
        return isBrowser(pkg)
    }

    private fun isBrowser(pkg: String): Boolean {
        if (pkg in BROWSERS) return true
        val now = android.os.SystemClock.elapsedRealtime()
        if (browsersRead == 0L || now - browsersRead > 10 * 60_000L) {
            browsersRead = now
            val pm = packageManager
            Thread {
                runCatching {
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"))
                    pm.queryIntentActivities(intent, android.content.pm.PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()
                }.getOrNull()?.let { browsers = it; main.post(look) }
            }.start()
        }
        return pkg in browsers
    }

    private fun checkSite() {
        // The browser's window: usually the active one, but a phone can make something else active
        // (a tab strip, a popup), so the other windows on screen are looked through as well
        val root = runCatching { rootInActiveWindow }.getOrNull()?.takeIf { r -> r.packageName?.toString()?.let { isBrowser(it) } == true }
            ?: runCatching { windows.mapNotNull { it.root }.firstOrNull { r -> r.packageName?.toString()?.let { isBrowser(it) } == true } }.getOrNull()
            ?: return
        val pkg = root.packageName?.toString() ?: return
        val ids = BROWSERS[pkg].orEmpty()
        val bar = ids.asSequence().flatMap { runCatching { root.findAccessibilityNodeInfosByViewId(it) }.getOrNull().orEmpty().asSequence() }.firstOrNull()
            ?: findBar(root, 0)
        // Not while an address is being typed
        if (bar?.isFocused == true) return
        // Newer Firefox reads its address and hint together ("reddit.com/… Search or enter address"); the address comes first
        val shown = bar?.let { textIn(it, 0)?.trim()?.substringBefore(' ') }
        if (blockView != null) return
        Lockdown.blockForT3Site(this, shown)?.let { return showBlock(app.olauncher.t3.T3Lock.hostPort(shown) ?: shown.orEmpty(), it, null) }
        val host = shown?.let { Limits.host(it) }
            ?: hostInControls(root, 0)
        if (host == null) return
        Lockdown.blockForSite(this, host)?.let { showBlock(host, it, null) }
    }

    /** The first text outside any web page under [node] that reads as a site's address */
    private fun hostInControls(node: AccessibilityNodeInfo, depth: Int): String? {
        if (node.className?.toString()?.contains("WebView") == true || depth > 30) return null
        if (!node.isEditable || !node.isFocused) {
            (node.text ?: node.contentDescription)?.toString()?.trim()?.substringBefore(' ')?.let { Limits.host(it) }?.let { return it }
        }
        for (i in 0 until node.childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            hostInControls(child, depth + 1)?.let { return it }
        }
        return null
    }

    /**
     * The address bar under [node], by the ids browsers give it: for bars drawn with Compose, which the
     * id search misses, and for browsers not listed by name (Firefox builds, Chromium browsers, Samsung)
     */
    private fun findBar(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        val id = node.viewIdResourceName
        if (id != null && (id in BAR_TAGS || BAR_IDS.any { id.endsWith(":id/$it") })) return node
        if (depth > 30) return null
        for (i in 0 until node.childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            findBar(child, depth + 1)?.let { return it }
        }
        return null
    }

    /** [node]'s text, or else the first text under it: Compose bars keep it in a child */
    private fun textIn(node: AccessibilityNodeInfo, depth: Int): String? {
        (node.text ?: node.contentDescription)?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
        if (depth > 6) return null
        for (i in 0 until node.childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            textIn(child, depth + 1)?.let { return it }
        }
        return null
    }

    private var guardPending = false
    private var lastLeft = 0L
    private val guard = Runnable {
        guardPending = false
        CrashLog.guard { guardNow() }
    }

    /**
     * When the settings or an installer changes what it shows, checks it: straight away when a page
     * opens, then at most every 100ms while it draws. Never put off by further changes, as pages keep
     * changing while they open and a locked page would stay usable meanwhile.
     */
    private fun guardSoon(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in SETTINGS_PACKAGES && pkg !in INSTALLER_PACKAGES && pkg !in RESOLVER_PACKAGES) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) guardNow()
        if (guardPending) return
        guardPending = true
        main.postDelayed(guard, 100)
    }

    /**
     * While lockdown protects JLauncher, leaves its app info, accessibility and uninstall pages; while
     * it locks system settings, leaves the pages that could undo it (Date & time and the like).
     */
    private fun guardNow() {
        val protect = Lockdown.isLocked(this, Lockdown.Lock.PROTECT)
        val system = Lockdown.isLocked(this, Lockdown.Lock.SYSTEM_SETTINGS)
        val launcher = Lockdown.isLocked(this, Lockdown.Lock.LAUNCHER)
        if (!protect && !system && !launcher) return
        // Already showing: the page under it is being closed
        if (blockView != null && blockSticky) return
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return
        val pkg = root.packageName?.toString() ?: return
        // Pressing Home with no default asks which home app to use: JLauncher is opened instead
        if (pkg in RESOLVER_PACKAGES) {
            if (launcher && choosesHome(root)) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                Launchers.openJLauncher(this)
            }
            return
        }
        val installer = pkg in INSTALLER_PACKAGES
        if (!installer && pkg !in SETTINGS_PACKAGES) return
        // JLauncher's own pages (app info, storage, accessibility, uninstall) could undo lockdown too, so either lock leaves them
        val leave = ((protect || system) && showsJLauncher(root, pkg, installer)) || (system && !installer && showsSystemPage(root, pkg)) ||
            (launcher && pkg in PERMISSION_PACKAGES && asksForHome(root, pkg))
        if (!leave) return
        // Checked often while a page draws, so it leaves once, not again while the page is closing
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastLeft < 1_000) {
            // Looked at again once the second's up, in case the page is still there and quiet
            main.removeCallbacks(guard)
            guardPending = true
            main.postDelayed(guard, 1_000 - (now - lastLeft))
            return
        }
        lastLeft = now
        // The sheet covers the page at once, so nothing on it can be tapped while it closes underneath
        Lockdown.countBlocked(this)
        showSheet(getString(R.string.lockdown_suspicious_line), listOf(LockdownGate.lockedMessage(this)),
            BlockScreen.BLOCKED, BlockScreen.SHADE_DIM, null, toHome = false, sticky = true, quiet = false)
        performGlobalAction(GLOBAL_ACTION_BACK)
        goHome()
    }

    /** Whether a settings page's title is one of the pages that could undo lockdown */
    private fun showsSystemPage(root: AccessibilityNodeInfo, pkg: String): Boolean {
        val titles = words("com.android.settings", listOf("date_and_time", "development_settings_title", "manage_device_admin",
            "high_power_apps", "home_app", "default_home_app_title", "usage_access_title", "usage_access"),
            "Date & time", "Developer options", "Device admin apps", "Battery optimization", "Battery optimisation", "Home app", "Default home app",
            "Usage access", "Device & app usage")
        if (pageTitles(root).any { title -> titles.any { it.equals(title, ignoreCase = true) } }) return true
        // The default apps pages belong to the permission controller, whose title isn't always on the page as text:
        // any of its pages naming the home app is left, which is the picker and the list it's chosen from
        if (pkg !in PERMISSION_PACKAGES) return false
        val home = words(pkg, listOf("role_home_label", "role_home_short_label", "home_app"), "Default home app", "Home app")
        return anyText(root) { text -> home.any { it.equals(text, ignoreCase = true) } }
    }

    /**
     * Whether the permission controller is asking to make an app the default home app ("Set Nova as your
     * default home app?"), or showing the home app picker
     */
    private fun asksForHome(root: AccessibilityNodeInfo, pkg: String): Boolean {
        val home = words(pkg, listOf("role_home_label", "role_home_short_label", "home_app"), "Default home app", "Home app")
        return anyText(root) { text -> home.any { text.contains(it, ignoreCase = true) } }
    }

    /** Whether the chooser lists another launcher beside JLauncher: the home app being chosen */
    private fun choosesHome(root: AccessibilityNodeInfo): Boolean {
        val others = Launchers.others(this).map { appLabel(it) }.toSet()
        if (others.isEmpty()) return false
        val label = appLabel(packageName)
        var ours = false
        var other = false
        anyText(root) { text ->
            if (text == label) ours = true
            if (text in others) other = true
            ours && other
        }
        return ours && other
    }

    private fun goHome() {
        sentHomeAt = android.os.SystemClock.elapsedRealtime()
        if (Launchers.takesHomeBack(this)) Launchers.openJLauncher(this) else performGlobalAction(GLOBAL_ACTION_HOME)
    }

    /** Whether any text on the page matches [match] */
    private fun anyText(root: AccessibilityNodeInfo, match: (String) -> Boolean): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < 400) {
            val node = queue.removeFirst()
            seen++
            if (listOfNotNull(node.text?.toString(), node.contentDescription?.toString()).any { match(it.trim()) }) return true
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        return false
    }

    /** What a settings page shows as its title: the collapsing toolbar's or action bar's, and the first text on the page */
    private fun pageTitles(root: AccessibilityNodeInfo): List<String> {
        val found = mutableListOf<String>()
        var first: String? = null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < 300) {
            val node = queue.removeFirst()
            seen++
            val id = node.viewIdResourceName.orEmpty()
            val text = node.text?.toString()?.trim().orEmpty()
            if (id.endsWith("collapsing_toolbar")) node.contentDescription?.toString()?.trim()?.let { found += it }
            if ((id.endsWith("action_bar_title") || id.endsWith("toolbar_title")) && text.isNotEmpty()) found += text
            if (first == null && text.isNotEmpty()) first = text
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        return found + listOfNotNull(first)
    }

    /**
     * Whether the page is about JLauncher: an installer asking to uninstall it (not to update it), or
     * a settings page with its name and either its accessibility description or an app info button
     * (Uninstall, Force stop).
     */
    private fun showsJLauncher(root: AccessibilityNodeInfo, pkg: String, installer: Boolean): Boolean {
        val label = appLabel(packageName)
        val description = getString(R.string.accessibility_service_description)
        val words = if (installer) words(pkg, listOf("uninstall_application_text", "uninstall_application_text_all_users",
            "uninstall_application_text_user", "uninstall_update_text", "uninstall_application_title"), "Uninstall")
        // App info's buttons, and its Storage page's, where clearing storage would wipe lockdown
        else words("com.android.settings", listOf("uninstall_text", "force_stop", "clear_user_data_text", "clear_cache_btn_text", "disable_text"),
            "Uninstall", "Force stop", "Disable", "Clear storage", "Clear data", "Clear cache")
        var named = false
        var aboutApp = false
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < 400) {
            val node = queue.removeFirst()
            seen++
            listOfNotNull(node.text?.toString(), node.contentDescription?.toString()).map { it.trim() }.forEach { text ->
                if (if (installer) text.contains(label) else text == label) named = true
                if (installer) {
                    if (words.any { text.contains(it, ignoreCase = true) }) aboutApp = true
                } else if (text == description || words.any { it.equals(text, ignoreCase = true) }) aboutApp = true
            }
            if (named && aboutApp) return true
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        return false
    }

    private val words = HashMap<String, Pair<java.util.Locale, List<String>>>()

    /** The strings [names] as the app [pkg] words them in the phone's language, and [fallback] */
    private fun words(pkg: String, names: List<String>, vararg fallback: String): List<String> {
        val locale = resources.configuration.locales[0]
        words[pkg]?.takeIf { it.first == locale }?.let { return it.second }
        val found = runCatching {
            val res = packageManager.getResourcesForApplication(pkg)
            names.mapNotNull { name -> res.getIdentifier(name, "string", pkg).takeIf { it != 0 }?.let { res.getString(it) } }
        }.getOrDefault(emptyList())
            // Some are formats with the app's name in them; the words before it are enough
            .map { it.substringBefore("%").trim() }.filter { it.length >= 4 }
        val list = (found + fallback).distinct()
        words[pkg] = locale to list
        return list
    }

    // --- Wellness screen ---

    private fun showGate(pkg: String) {
        try {
            val prefs = Prefs(this)
            val context = themedContext()
            val root = object : FrameLayout(context) {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
                    if (event.action == KeyEvent.ACTION_UP) cancelGate()
                    return true
                }
            }
            val binding = FragmentPauseBinding.inflate(LayoutInflater.from(context), root, true)
            // Nearly black, like a blocked app's sheet, so the app barely shows through
            binding.root.setBackgroundColor(BlockScreen.SHADE_BLOCK)
            val screen = PauseScreen(
                binding,
                pkg,
                appLabel(pkg),
                pauseSeconds = AppPause.startPause(this, prefs, pkg),
                askUseFor = AppPause.asksUseFor(prefs, pkg),
                onOpen = { minutes ->
                    AppPause.grantPass(pkg, minutes)
                    removeGate()
                },
                onCancel = { cancelGate() },
            )
            // Focusable, so the back button reaches it instead of the app underneath
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(root, params)
            gateView = root
            ReplyBubble.refresh()
            gatePackage = pkg
            gateScreen = screen
            screen.start()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun cancelGate() {
        removeGate()
        goHome()
    }

    private fun removeGate() {
        val view = gateView ?: return
        gateScreen?.stop()
        gateView = null
        gatePackage = null
        gateScreen = null
        try {
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(view)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        ReplyBubble.refresh()
    }

    /** Closes [pkg] if it's still on screen when its time runs out. */
    private fun timeUp(pkg: String) {
        checkSystemOnTop()
        if (foregroundPackage != pkg || systemOnTop) return
        removeGate()
        goHome()
        showSheet(appLabel(pkg), listOf(getString(R.string.time_up_line)), BlockScreen.BLOCKED, BlockScreen.SHADE_DIM, null,
            toHome = false, sticky = true, quiet = false)
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    /** Always the dark theme, whatever the launcher uses, so the text reads on the black overlay. */
    private fun themedContext(): Context {
        val config = Configuration(resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        return ContextThemeWrapper(createConfigurationContext(config), R.style.AppTheme)
    }

    override fun onInterrupt() {

    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        runCatching { unregisterReceiver(unlocked) }
        runCatching { unregisterReceiver(screenOff) }
        runCatching { unregisterReceiver(screenOn) }
        ReplyBubble.detach()
        breakBubble.stop()
        main.removeCallbacks(guard)
        main.removeCallbacks(recheck)
        main.removeCallbacks(siteCheck)
        main.removeCallbacks(look)
        removeBlock()
        removeGate()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        runCatching { unregisterReceiver(unlocked) }
        runCatching { unregisterReceiver(screenOff) }
        runCatching { unregisterReceiver(screenOn) }
        ReplyBubble.detach()
        breakBubble.stop()
        main.removeCallbacks(guard)
        main.removeCallbacks(recheck)
        main.removeCallbacks(siteCheck)
        main.removeCallbacks(look)
        looker.shutdownNow()
        removeBlock()
        removeGate()
        super.onDestroy()
    }

    companion object {
        @Volatile var lastApp: String? = null
        @Volatile var lastAppLeft: Long = 0L
        @Volatile var sentHomeAt: Long? = null
            private set

        private const val SYSTEM_UI = "com.android.systemui"

        /** Where JLauncher can be turned off or uninstalled from */
        private val SETTINGS_PACKAGES = setOf("com.android.settings", "com.miui.securitycenter",
            "com.google.android.permissioncontroller", "com.android.permissioncontroller")
        /** Where the default apps, the home app among them, are chosen */
        private val PERMISSION_PACKAGES = setOf("com.google.android.permissioncontroller", "com.android.permissioncontroller")
        /** Browsers whose address bar is read for blocked sites, with the bar's view ids */
        /** Address bar ids, after the package's ":id/" */
        private val BAR_IDS = listOf("url_bar", "mozac_browser_toolbar_url_view", "url_bar_title", "location_bar_edit_text", "url_field", "url")

        /** Address bar tags in browsers drawn with Compose */
        private val BAR_TAGS = setOf("ADDRESSBAR_URL_BOX")

        private val BROWSERS = mapOf(
            "com.android.chrome" to listOf("com.android.chrome:id/url_bar"),
            "org.mozilla.firefox" to listOf("org.mozilla.firefox:id/mozac_browser_toolbar_url_view", "org.mozilla.firefox:id/url_bar_title", "ADDRESSBAR_URL_BOX"),
            "org.mozilla.firefox_beta" to listOf("org.mozilla.firefox_beta:id/mozac_browser_toolbar_url_view", "org.mozilla.firefox_beta:id/url_bar_title", "ADDRESSBAR_URL_BOX"),
            "org.mozilla.fenix" to listOf("org.mozilla.fenix:id/mozac_browser_toolbar_url_view", "org.mozilla.fenix:id/url_bar_title", "ADDRESSBAR_URL_BOX"),
        )

        /** Android's chooser, which asks for the home app when none is the default */
        private val RESOLVER_PACKAGES = setOf("android", "com.android.intentresolver")

        private val INSTALLER_PACKAGES = setOf("com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.samsung.android.packageinstaller")

        // Runs in the launcher's process, so the launcher can reach it directly
        private var instanceRef: java.lang.ref.WeakReference<MyAccessibilityService>? = null
        private var instance: MyAccessibilityService?
            get() = instanceRef?.get()
            set(value) {
                instanceRef = value?.let { java.lang.ref.WeakReference(it) }
            }

        val isRunning get() = instance != null

        val front: String? get() = instance?.frontPackage

        /** The service, for the quick sheet: Add screen's screenshot ([ScreenGrab]) and the side key ([QuickKey]) */
        val service: AccessibilityService? get() = instance

        private const val FRONT_LOOK_MS = 2_000L

        @Volatile private var mayBlock = true

        fun setMayBlock(now: Boolean) {
            if (mayBlock == now) return
            mayBlock = now
            refreshWatching()
        }

        fun refreshWatching() {
            val service = instance ?: return
            service.main.post {
                service.look.run()
                if (mayBlock) service.checkNowIfSlow()
            }
        }

        /** Shows or hides the break's countdown now, after a break or its setting changes */
        fun refreshBreakBubble() {
            instance?.breakBubble?.refresh()
        }

        fun closeIfShowing(packageName: String) {
            instance?.timeUp(packageName)
        }

        /** Shows lockdown's sheet saying something in JLauncher is locked; false when the service isn't running */
        fun showLocked(message: String): Boolean {
            val service = instance ?: return false
            service.showSheet(service.getString(R.string.lockdown), listOf(message), BlockScreen.BLOCKED, BlockScreen.SHADE_DIM, null,
                toHome = false, sticky = true, quiet = false)
            return true
        }

        fun showT3Block(title: String, lines: List<String>): Boolean {
            val service = instance ?: return false
            service.showSheet(title, lines, BlockScreen.BLOCKED, BlockScreen.SHADE_DIM, null, toHome = false, sticky = true, quiet = false)
            return true
        }

        /** Shows the block screen for an app the launcher was asked to open; false when the service isn't running */
        fun showBlock(name: String, block: Lockdown.Block, packageName: String): Boolean {
            val service = instance ?: return false
            service.blockFromLauncher(name, block, packageName)
            return true
        }
    }
}
