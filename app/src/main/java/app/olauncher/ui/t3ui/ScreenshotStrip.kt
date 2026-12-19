package app.olauncher.ui.t3ui

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.FilePicking
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3Screenshots
import app.olauncher.ui.Style
import app.olauncher.ui.T3Pickers
import kotlin.concurrent.thread

/**
 * The phone's photos permission, for the screenshot strip: registered when the Fragment is made (a property of it), so it
 * can ask later from the Screenshots hold action. The page isn't closed underneath Android's prompt.
 */
class ScreenshotAccess(private val fragment: Fragment) {
    private var then: ((Boolean) -> Unit)? = null
    private val ask = fragment.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        FilePicking.active = false
        val ctx = fragment.context ?: return@registerForActivityResult
        val ok = granted(ctx)
        then?.invoke(ok)
        then = null
        if (!ok) ctx.showToast(ctx.getString(R.string.t3p_no_photos_access))
    }

    /** Asks if needed, then [onResult] with whether screenshots can be read */
    fun request(onResult: (Boolean) -> Unit) {
        val ctx = fragment.context ?: return
        // Android 14's partial access asks again, so newer screenshots can be allowed
        if (full(ctx)) return onResult(true)
        then = onResult
        FilePicking.active = true
        runCatching { ask.launch(wanted()) }.onFailure { FilePicking.active = false; then = null; onResult(false) }
    }

    /**
     * The first time any page with the strip opens, asks once (the strip has nothing to show without it); then [onResult]
     * as [request]. Never asks by itself again, whatever the answer: the Screenshots action can.
     */
    fun askOnce(onResult: (Boolean) -> Unit) {
        val ctx = fragment.context ?: return
        val prefs = ctx.applicationContext.getSharedPreferences("t3drafts", Context.MODE_PRIVATE)
        if (granted(ctx) || prefs.getBoolean(ASKED, false)) return
        prefs.edit().putBoolean(ASKED, true).apply()
        then = onResult
        FilePicking.active = true
        runCatching { ask.launch(wanted()) }.onFailure { FilePicking.active = false; then = null }
    }

    companion object {
        private const val ASKED = "screenshotsAsked"

        fun wanted(): Array<String> = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

        /** Full or partial (Android 14's "selected photos") access */
        fun granted(c: Context): Boolean = wanted().any { has(c, it) }

        private fun full(c: Context): Boolean = has(c, wanted().first())

        private fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED
    }
}

/**
 * A row of recent screenshots above a T3 box (newest left, portrait tiles). Tap a tile = add that screenshot to the draft
 * [draftKey] names (shrunk like Attach image) and the tile goes. Hidden when there's nothing to show or no permission;
 * it never asks for the permission itself. [refresh] reads again (on opening; `all` after the Screenshots action).
 */
class ScreenshotStrip(context: Context) : HorizontalScrollView(context) {

    /** The draft tapped screenshots go to */
    var draftKey: () -> String? = { null }

    /** After a tile was tapped (the page redraws its line / added row when the draft changes) */
    var onAdded: () -> Unit = {}

    private val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val main = Handler(Looper.getMainLooper())
    private val tapped = HashSet<Long>()
    /** Whether there are screenshots to show (the strip may be hidden by its page for room) */
    val hasTiles get() = row.childCount > 0

    /** The strip's height when shown */
    val tilesHeight get() = TILE_H.dpToPx() + paddingTop + paddingBottom

    /** Showing the newest of any age (after the Screenshots action) */
    var all = false
        private set
    private var generation = 0

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        visibility = GONE
        addView(row)
    }

    /** Reads the screenshots again; [showAll] = the newest of any age (the Screenshots action), kept until the page goes */
    fun refresh(showAll: Boolean = all, done: ((Int) -> Unit)? = null) {
        all = showAll
        val app = context.applicationContext
        val key = draftKey()
        if (key == null || !ScreenshotAccess.granted(app)) {
            show(app, emptyList())
            return done?.invoke(0) ?: Unit
        }
        val gen = ++generation
        val wantAll = all
        val tappedNow = tapped.toSet()
        thread(name = "t3-shots") {
            val shots = runCatching { query(app) }.getOrDefault(emptyList())
            val added = T3Drafts.get(app, key).files.map { it.name }
            val shown = T3Screenshots.shown(shots, System.currentTimeMillis(), wantAll, added, tappedNow)
            val thumbs = shown.map { it to thumbnail(app, it.id) }
            main.post {
                if (gen != generation || !isAttachedToWindow) return@post
                show(app, thumbs.map { it.first }, thumbs.map { it.second })
                done?.invoke(shown.size)
            }
        }
    }

    private fun show(app: Context, shots: List<T3Screenshots.Shot>, thumbs: List<Bitmap?> = emptyList()) {
        row.removeAllViews()
        val w = TILE_W.dpToPx()
        val h = TILE_H.dpToPx()
        shots.forEachIndexed { i, s ->
            val tile = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = 4.dpToPx().toFloat(); setColor(T3Colors.CIRCLE) }
                // A faint edge, so a dark screenshot doesn't vanish into the dark page
                foreground = GradientDrawable().apply {
                    cornerRadius = 4.dpToPx().toFloat()
                    setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(Style.INK_ON_DARK, 70))
                }
                thumbs.getOrNull(i)?.let(::setImageBitmap)
                contentDescription = s.name
                setOnClickListener { v -> add(app, s, v) }
            }
            row.addView(tile, LinearLayout.LayoutParams(w, h).apply { if (i > 0) marginStart = 6.dpToPx() })
        }
        visibility = if (shots.isEmpty()) GONE else VISIBLE
        if (shots.isNotEmpty()) scrollTo(0, 0)
    }

    private fun add(app: Context, s: T3Screenshots.Shot, tile: View) {
        val key = draftKey() ?: return
        tile.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        tapped += s.id
        row.removeView(tile)
        if (row.childCount == 0) visibility = GONE
        val uri = uriOf(s.id)
        thread(name = "t3-shot-add") {
            val result = T3Files.copy(app, uri, T3Drafts.get(app, key))
            T3Pickers.add(app, key, result)
            T3Pickers.report(app, listOf(result))
            main.post {
                // Not added (too many, too large, unreadable): its tile comes back
                if (result !is T3Files.Result.Added) {
                    tapped -= s.id
                    if (isAttachedToWindow) refresh()
                }
                onAdded()
            }
        }
    }

    companion object {
        private const val TILE_W = 36
        private const val TILE_H = 64

        private fun uriOf(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

        /** The newest screenshots (blocks) */
        fun query(c: Context): List<T3Screenshots.Shot> {
            val q = Build.VERSION.SDK_INT >= 29
            @Suppress("DEPRECATION")
            val where = if (q) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA
            val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_ADDED, where)
            val out = ArrayList<T3Screenshots.Shot>()
            // Not ones still being written (Android 10+)
            val pending = if (q) " AND ${MediaStore.MediaColumns.IS_PENDING} = 0" else ""
            c.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, "$where LIKE ?$pending", arrayOf("%Screenshots%"),
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { cur ->
                while (cur.moveToNext() && out.size < T3Screenshots.ALL_MAX * 3) {
                    if (!T3Screenshots.isScreenshotFolder(cur.getString(3))) continue
                    out += T3Screenshots.Shot(cur.getLong(0), cur.getString(1).orEmpty(), cur.getLong(2) * 1000)
                }
            }
            return out
        }

        private fun thumbnail(c: Context, id: Long): Bitmap? = runCatching {
            val px = TILE_H.dpToPx() * 2
            if (Build.VERSION.SDK_INT >= 29) c.contentResolver.loadThumbnail(uriOf(id), Size(px / 2, px), null)
            else @Suppress("DEPRECATION") MediaStore.Images.Thumbnails.getThumbnail(c.contentResolver, id, MediaStore.Images.Thumbnails.MINI_KIND, null)
        }.getOrNull()
    }
}
