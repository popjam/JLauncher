package app.olauncher.ui.t3ui

import app.olauncher.t3.T3PhoneSettings
import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.TextUtils
import android.util.Size
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.olauncher.R
import app.olauncher.helper.FilePicking
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Added
import app.olauncher.t3.T3Draft
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Files
import app.olauncher.t3.SheetRules
import app.olauncher.t3.T3Screenshots
import app.olauncher.ui.PullDismissLayout
import app.olauncher.ui.StatIcons
import app.olauncher.ui.StatListFragment
import app.olauncher.ui.Style
import app.olauncher.ui.T3PageIcons
import app.olauncher.ui.T3Pickers
import app.olauncher.ui.cardButton
import app.olauncher.ui.t3quiz.ZoomImageView
import kotlin.concurrent.thread

class ScreenshotAccess(private val fragment: Fragment) {
    private var then: ((Boolean) -> Unit)? = null
    private var once = false
    private val ask = fragment.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        FilePicking.active = false
        val ctx = fragment.context ?: return@registerForActivityResult
        val ok = granted(ctx)
        val quiet = once
        once = false
        if (quiet) ctx.applicationContext.getSharedPreferences("t3shots", Context.MODE_PRIVATE).edit().putBoolean("asked", true).apply()
        then?.invoke(ok)
        then = null
        if (!ok && !quiet) ctx.showToast(ctx.getString(R.string.t3p_no_photos_access))
    }

    fun askOnce(onResult: (Boolean) -> Unit) {
        val ctx = fragment.context ?: return
        if (granted(ctx)) return onResult(true)
        val prefs = ctx.applicationContext.getSharedPreferences("t3shots", Context.MODE_PRIVATE)
        if (prefs.getBoolean("asked", false)) return onResult(false)
        if (FilePicking.active || app.olauncher.helper.Dictation.active || then != null) return onResult(false)
        then = onResult
        once = true
        FilePicking.active = true
        runCatching { ask.launch(wanted()) }.onFailure { FilePicking.active = false; then = null; once = false; onResult(false) }
    }

    fun request(onResult: (Boolean) -> Unit) {
        val ctx = fragment.context ?: return
        if (full(ctx)) return onResult(true)
        then = onResult
        once = false
        FilePicking.active = true
        runCatching { ask.launch(wanted()) }.onFailure { FilePicking.active = false; then = null; onResult(false) }
    }

    companion object {
        fun wanted(): Array<String> = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

        fun granted(c: Context): Boolean = wanted().any { has(c, it) }

        private fun full(c: Context): Boolean = has(c, wanted().first())

        private fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED
    }
}

internal object T3Overlay {

    private val open = ArrayList<() -> Unit>()

    val showing get() = open.isNotEmpty()

    fun closeAll() = open.toList().forEach { it() }

    fun show(fragment: Fragment, page: PullDismissLayout, onGone: () -> Unit = {}): () -> Unit {
        val activity = fragment.requireActivity()
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        activity.currentFocus?.hideKeyboard()
        var closed = false
        var listed: (() -> Unit)? = null
        lateinit var back: OnBackPressedCallback
        lateinit var watch: LifecycleEventObserver
        val owner = fragment.viewLifecycleOwner
        val close: () -> Unit = {
            if (!closed) {
                closed = true
                back.remove()
                owner.lifecycle.removeObserver(watch)
                content.removeView(page)
                open.remove(listed)
                onGone()
            }
        }
        listed = close
        open.add(close)
        back = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = close()
        }
        watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_DESTROY) close() }
        page.onDismiss = close
        page.isClickable = true
        page.isFocusable = true
        activity.onBackPressedDispatcher.addCallback(owner, back)
        owner.lifecycle.addObserver(watch)
        content.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return close
    }

    fun frame(context: Context, column: View, padH: Int = 0): PullDismissLayout = PullDismissLayout(context).apply {
        setBackgroundColor(context.getColorFromAttr(R.attr.primaryInverseColor))
        addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            column.setPadding(padH + bars.left, 20.dpToPx() + bars.top, padH + bars.right, 12.dpToPx() + bars.bottom)
            insets
        }
        doOnAttach { ViewCompat.requestApplyInsets(it) }
    }

    fun header(from: Context, icon: String, title: String): View {
        val context = T3TextContext.lists(from)
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 4.dpToPx(), 24.dpToPx(), 16.dpToPx())
            addView(View(context).apply { background = StatIcons.drawable(icon, T3Colors.AMBER, 24.dpToPx()) },
                LinearLayout.LayoutParams(24.dpToPx(), 24.dpToPx()).apply { marginEnd = 14.dpToPx() })
            addView(app.olauncher.ui.TitleText(context, null, 0, R.style.TextLarge).apply {
                text = title
                textSize = Style.TEXT_LARGE
                least = app.olauncher.helper.TitleFit.ONE_SIZE
                setTextColor(ink)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }
}

internal object ScreenshotsPage {

    private const val GAP = 10
    private const val SIDE = 18

    fun open(fragment: Fragment, access: ScreenshotAccess, draftKey: String, onAdded: () -> Unit = {}) {
        val app = fragment.requireContext().applicationContext
        access.request { ok ->
            if (!ok || fragment.view == null) return@request
            thread(name = "t3-shots") {
                val shots = runCatching { query(app) }.getOrDefault(emptyList())
                val added = T3Drafts.get(app, draftKey).files.map { it.name }
                val shown = T3Screenshots.page(shots, added)
                main.post { if (fragment.view != null) show(fragment, draftKey, shown, onAdded) }
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())

    private fun show(fragment: Fragment, draftKey: String, shots: List<T3Screenshots.Shot>, onAdded: () -> Unit) {
        val context = fragment.requireContext()
        val app = context.applicationContext
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val ticked = LinkedHashSet<Long>()
        var close: () -> Unit = {}
        lateinit var add: TextView
        val tiles = HashMap<Long, Pair<View, View>>()

        fun refreshTicks() {
            tiles.forEach { (id, views) -> tickLook(views.first, views.second, id in ticked) }
            add.text = context.getString(R.string.t3p_add_n, ticked.size)
            add.visibility = if (ticked.isEmpty()) View.GONE else View.VISIBLE
        }

        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply {
            overScrollMode = ScrollView.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(grid)
        }
        add = cardButton(context, T3Colors.AMBER, "") {
            val chosen = shots.filter { it.id in ticked }
            close()
            T3Pickers.copyInto(app, draftKey, "t3-shot-add") {
                chosen.map { s -> T3Files.copy(app, uriOf(s.id), T3Drafts.get(app, draftKey)).also { T3Pickers.add(app, draftKey, it) } }
            }
            T3Pickers.whenAdded(draftKey, onAdded)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(T3Overlay.header(context, T3PageIcons.SCREENSHOT, context.getString(R.string.t3p_screenshots)))
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(SIDE.dpToPx(), 10.dpToPx(), SIDE.dpToPx(), 0)
            })
        }
        if (shots.isEmpty()) {
            grid.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = context.getString(R.string.t3p_no_screenshots)
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                alpha = 0.6f
                setPadding(24.dpToPx(), 8.dpToPx(), 24.dpToPx(), 0)
            })
        }
        val metrics = context.resources.displayMetrics
        val tileW = (metrics.widthPixels - (2 * SIDE + GAP).dpToPx()) / 2
        val tileH = (tileW * metrics.heightPixels.toFloat() / metrics.widthPixels.coerceAtLeast(1)).toInt()
        val images = ArrayList<Pair<Long, ImageView>>()
        shots.chunked(2).forEachIndexed { r, pair ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(SIDE.dpToPx(), 0, SIDE.dpToPx(), 0) }
            pair.forEachIndexed { i, s ->
                val image = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(T3Colors.CIRCLE)
                }
                val tick = View(context)
                val tile = FrameLayout(context).apply {
                    clipToOutline = true
                    background = GradientDrawable().apply { cornerRadius = 6.dpToPx().toFloat(); setColor(T3Colors.CIRCLE) }
                    contentDescription = s.name
                    addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    addView(tick, FrameLayout.LayoutParams(24.dpToPx(), 24.dpToPx(), Gravity.TOP or Gravity.END).apply { setMargins(0, 8.dpToPx(), 8.dpToPx(), 0) })
                    setOnClickListener { v ->
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        if (s.id in ticked) ticked -= s.id
                        else {
                            val room = T3Draft.MAX_FILES - T3Drafts.get(app, draftKey).files.size
                            if (ticked.size >= room) return@setOnClickListener context.showToast(context.getString(R.string.t3p_too_many, T3Draft.MAX_FILES))
                            ticked += s.id
                        }
                        refreshTicks()
                    }
                    setOnLongClickListener { v ->
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        showWhole(fragment, s.id)
                        true
                    }
                }
                tiles[s.id] = tile to tick
                images += s.id to image
                row.addView(tile, LinearLayout.LayoutParams(tileW, tileH).apply { if (i > 0) marginStart = GAP.dpToPx() })
            }
            grid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (r > 0) topMargin = GAP.dpToPx()
            })
        }
        refreshTicks()
        val gone = java.util.concurrent.atomic.AtomicBoolean(false)
        close = T3Overlay.show(fragment, T3Overlay.frame(context, column)) { gone.set(true) }
        thread(name = "t3-shot-thumbs") {
            for ((id, view) in images) {
                if (gone.get()) break
                val bmp = picture(app, id, tileW, tileH) ?: continue
                main.post { view.setImageBitmap(bmp) }
            }
        }
    }

    private fun tickLook(tile: View, tick: View, on: Boolean) {
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (on) setColor(T3Colors.AMBER) else { setColor(ColorUtils.setAlphaComponent(0xFF000000.toInt(), 110)); setStroke(2.dpToPx(), Style.INK_ON_DARK) }
        }
        tick.background = if (on) LayerDrawable(arrayOf(ring, StatIcons.drawable(StatIcons.CHECK, T3Colors.ON_AMBER, 14.dpToPx()))).apply {
            setLayerInset(1, 5.dpToPx(), 5.dpToPx(), 5.dpToPx(), 5.dpToPx())
        } else ring
        tile.foreground = GradientDrawable().apply {
            cornerRadius = 6.dpToPx().toFloat()
            if (on) setStroke(3.dpToPx(), T3Colors.AMBER) else setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(Style.INK_ON_DARK, 70))
        }
    }

    private fun showWhole(fragment: Fragment, id: Long) {
        val context = fragment.context ?: return
        val app = context.applicationContext
        val metrics = context.resources.displayMetrics
        thread(name = "t3-shot-whole") {
            val bmp = picture(app, id, metrics.widthPixels, metrics.heightPixels) ?: return@thread
            main.post {
                if (fragment.view == null) return@post
                val page = PullDismissLayout(context).apply {
                    setBackgroundColor(0xFF000000.toInt())
                    addView(ZoomImageView(context).apply { setImageBitmap(bmp) },
                        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
                T3Overlay.show(fragment, page)
            }
        }
    }

    fun uriOf(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

    fun query(c: Context): List<T3Screenshots.Shot> {
        val q = Build.VERSION.SDK_INT >= 29
        @Suppress("DEPRECATION")
        val where = if (q) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_ADDED, where)
        val out = ArrayList<T3Screenshots.Shot>()
        val pending = if (q) " AND ${MediaStore.MediaColumns.IS_PENDING} = 0" else ""
        c.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, "$where LIKE ?$pending", arrayOf("%Screenshots%"),
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { cur ->
            while (cur.moveToNext() && out.size < T3Screenshots.PAGE_MAX * 2) {
                if (!T3Screenshots.isScreenshotFolder(cur.getString(3))) continue
                out += T3Screenshots.Shot(cur.getLong(0), cur.getString(1).orEmpty(), cur.getLong(2) * 1000)
            }
        }
        return out
    }

    fun queryRecent(c: Context, sinceMs: Long): List<T3Screenshots.Shot> {
        val q = Build.VERSION.SDK_INT >= 29
        @Suppress("DEPRECATION")
        val where = if (q) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_ADDED, where)
        val out = ArrayList<T3Screenshots.Shot>()
        val pending = if (q) " AND ${MediaStore.MediaColumns.IS_PENDING} = 0" else ""
        c.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, "${MediaStore.Images.Media.DATE_ADDED} >= ?$pending", arrayOf((sinceMs / 1000).toString()),
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { cur ->
            while (cur.moveToNext() && out.size < T3Draft.MAX_FILES * 3) {
                if (!T3Screenshots.isRecentFolder(cur.getString(3))) continue
                out += T3Screenshots.Shot(cur.getLong(0), cur.getString(1).orEmpty(), cur.getLong(2) * 1000)
            }
        }
        return out
    }

    fun picture(c: Context, id: Long, w: Int, h: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 29) c.contentResolver.loadThumbnail(uriOf(id), Size(w, h), null)
        else @Suppress("DEPRECATION") MediaStore.Images.Thumbnails.getThumbnail(c.contentResolver, id, MediaStore.Images.Thumbnails.MINI_KIND, null)
    }.getOrNull()
}

class RecentShotView(context: Context) : FrameLayout(context) {
    private val image = ImageView(context)
    private val badge = TextView(context, null, 0, R.style.TextSmall)
    private val main = Handler(Looper.getMainLooper())
    private var shots: List<T3Screenshots.Shot> = emptyList()
    private var host: Fragment? = null
    private var access: ScreenshotAccess? = null
    private var draftKey: () -> String = { "" }
    private var onAdded: () -> Unit = {}
    private var offeredAt: Long? = null
    private var looked = false
    private var waiting: (() -> Unit)? = null
    private var attached = false
    private var observer: ContentObserver? = null
    private var pass = 0
    private val again = Runnable { if (host?.view != null && ScreenshotAccess.granted(context)) look() }

    init {
        visibility = GONE
        clipChildren = false
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        image.clipToOutline = true
        image.background = GradientDrawable().apply { cornerRadius = 4.dpToPx().toFloat(); setColor(T3Colors.CIRCLE) }
        val frame = FrameLayout(context).apply {
            setPadding(2.dpToPx(), 2.dpToPx(), 2.dpToPx(), 2.dpToPx())
            background = GradientDrawable().apply { cornerRadius = 6.dpToPx().toFloat(); setStroke(2.dpToPx(), T3Colors.AMBER) }
            addView(image, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        addView(frame, LayoutParams(W.dpToPx(), H.dpToPx(), Gravity.BOTTOM or Gravity.START).apply { setMargins(0, 7.dpToPx(), 7.dpToPx(), 0) })
        badge.apply {
            text = "+"
            textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(T3Colors.ON_AMBER)
            gravity = Gravity.CENTER
            setShadowLayer(0f, 0f, 0f, 0)
            includeFontPadding = false
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(T3Colors.AMBER) }
        }
        addView(badge, LayoutParams(16.dpToPx(), 16.dpToPx(), Gravity.TOP or Gravity.END))
        setPaddingRelative((TOUCH_DP - W - 7).coerceAtLeast(0).dpToPx(), 0, 0, 0)
        minimumHeight = TOUCH_DP.dpToPx()
        contentDescription = context.getString(R.string.t3p_add_screenshot)
        setOnClickListener { add() }
    }

    fun bind(fragment: Fragment, access: ScreenshotAccess, draftKey: () -> String, onAdded: () -> Unit) {
        host = fragment
        this.access = access
        this.draftKey = draftKey
        this.onAdded = onAdded
        watch()
    }

    private fun watch() {
        val on = attached && windowVisibility == VISIBLE && host != null
        if (on == (observer != null)) return
        if (!on) {
            offeredAt = null
            looked = false
            observer?.let { context.contentResolver.unregisterContentObserver(it) }
            observer = null
            main.removeCallbacks(again)
            return
        }
        observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = lookSoon(SETTLE_MS)
        }.also { context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, it) }
        lookSoon(0L)
    }

    private fun lookSoon(delayMs: Long) {
        main.removeCallbacks(again)
        main.postDelayed(again, delayMs)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        watch()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        watch()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && observer != null) lookSoon(0L)
    }

    fun whenLooked(then: () -> Unit) {
        if (looked || !attached || !ScreenshotAccess.granted(context)) return then()
        waiting = then
        main.postDelayed({ looked() }, LOOK_MS)
    }

    private fun looked() {
        looked = true
        waiting?.also { waiting = null }?.invoke()
    }

    fun refresh() {
        val f = host ?: return
        val a = access ?: return
        if (f.view == null) return
        a.askOnce { ok -> if (ok) look() }
    }

    private fun look() {
        val f = host ?: return
        val app = f.context?.applicationContext ?: return
        val key = draftKey()
        val mine = ++pass
        val offered = offeredAt
        thread(name = "t3-recent-shot") {
            val now = System.currentTimeMillis()
            val freshMs = SheetRules.freshFor(T3PhoneSettings.screenshotFreshMs(app), offered, now)
            val fresh = runCatching { ScreenshotsPage.queryRecent(app, now - freshMs) }.getOrDefault(emptyList())
            val files = T3Drafts.get(app, key).files
            val all = if (files.size >= T3Draft.MAX_FILES) emptyList() else T3Screenshots.burst(fresh, files.map { it.name }, now, freshMs, T3PhoneSettings.burstMs(app))
            val found = all.lastOrNull()
            val bmp = found?.let { ScreenshotsPage.picture(app, it.id, W.dpToPx() * 2, H.dpToPx() * 2) }
            main.post {
                if (!isAttachedToWindow || mine != pass) return@post
                shots = all
                if (found == null) {
                    hideShot()
                    return@post looked()
                }
                if (offeredAt == null) offeredAt = now
                if (bmp != null) image.setImageBitmap(bmp)
                badge.text = if (all.size > 1) all.size.toString() else "+"
                visibility = VISIBLE
                looked()
            }
        }
    }

    private fun hideShot() {
        shots = emptyList()
        offeredAt = null
        visibility = GONE
        image.setImageDrawable(null)
    }

    private fun add() {
        val all = shots.takeIf { it.isNotEmpty() } ?: return
        val app = context.applicationContext
        val key = draftKey()
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        pass++
        hideShot()
        T3Pickers.copyInto(app, key, "t3-recent-shot-add") {
            all.map { s -> T3Files.copy(app, ScreenshotsPage.uriOf(s.id), T3Drafts.get(app, key)).also { T3Pickers.add(app, key, it) } }
        }
        T3Pickers.whenAdded(key) { onAdded() }
    }

    override fun onDetachedFromWindow() {
        attached = false
        watch()
        super.onDetachedFromWindow()
    }

    companion object {
        const val TOUCH_DP = 48
        const val W = 24
        const val H = 42
        private const val SETTLE_MS = 400L
        private const val LOOK_MS = 200L
    }
}

internal object T3AddedPage {

    fun open(fragment: Fragment, draftKey: String, onView: (T3Added) -> Unit, onRemove: (T3Added) -> Unit) {
        val context = fragment.requireContext()
        val app = context.applicationContext
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply {
            overScrollMode = ScrollView.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(rows)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(T3Overlay.header(context, T3PageIcons.PAPERCLIP, context.getString(R.string.t3p_added_title)))
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        var close: () -> Unit = {}
        val remove = context.getString(R.string.t3p_remove_x)
        fun draw() {
            val files = T3Drafts.get(app, draftKey).files
            if (files.isEmpty()) return close()
            rows.removeAllViews()
            for (a in files) {
                val row = StatListFragment.statRow(context, a.name, T3PageIcons.of(a), T3Colors.AMBER, remove) { onView(a) }
                (row as? ViewGroup)?.getChildAt(2)?.setOnClickListener { onRemove(a) }
                rows.addView(row)
            }
        }
        val listener: (String) -> Unit = { k -> if (k == draftKey) main.post { draw() } }
        T3Drafts.addListener(listener)
        close = T3Overlay.show(fragment, T3Overlay.frame(context, column)) { T3Drafts.removeListener(listener) }
        draw()
    }

    private val main = Handler(Looper.getMainLooper())
}
