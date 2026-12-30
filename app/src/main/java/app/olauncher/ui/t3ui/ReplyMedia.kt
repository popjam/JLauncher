package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Media
import app.olauncher.t3.T3MediaCache
import app.olauncher.t3.T3MediaKind
import app.olauncher.t3.T3ReplyMedia
import app.olauncher.ui.PullDismissLayout
import app.olauncher.ui.Sheet
import app.olauncher.ui.Style
import app.olauncher.ui.Mascot
import app.olauncher.ui.StatIcons
import app.olauncher.ui.catchQuickSwipes
import app.olauncher.ui.t3quiz.ZoomImageView
import java.io.File

/**
 * Which reply the pictures and files belong to (they're fetched and kept by it) and what "Ask about it" does: [onAsk] gets the
 * phone's copy of the file (named as the reply names it) and adds it to the draft that's open (the summary's reply, the quick
 * sheet's); null leaves Ask about it out. [media] is in the reply's order.
 */
class ReplyMediaContext(
    val env: String?,
    val threadId: String,
    val turnId: String?,
    val media: List<T3Media>,
    val label: String? = null,
    val onAsk: ((File, T3Media) -> Unit)? = null,
) {
    fun ref(m: T3Media) = T3MediaCache.Ref(env, threadId, turnId, m)

    /** The same, with [first] run before Ask about it (full screen closes itself) */
    fun beforeAsk(first: () -> Unit) =
        ReplyMediaContext(env, threadId, turnId, media, label, onAsk?.let { ask -> { f: File, m: T3Media -> first(); ask(f, m) } })

    /** What full screen swipes through: the pictures, GIFs and videos */
    val gallery: List<T3Media> get() = media.filter { it.picture }

    fun showing(only: List<T3Media>) = ReplyMediaContext(env, threadId, turnId, only, label, onAsk)

    companion object {
        fun earlier(item: T3Item, onAsk: ((File, T3Media) -> Unit)? = null) =
            item.earlier?.let { ReplyMediaContext(item.environmentId, item.threadId, it.turnId, it.media, onAsk = onAsk) }

        /** A finished item's pictures and files (its manifest, or web pictures in its text from an older T3 Mod) */
        fun of(item: T3Item, onAsk: ((File, T3Media) -> Unit)? = null) =
            ReplyMediaContext(item.environmentId, item.threadId, item.turnId, T3ReplyMedia.of(item.media, item.message), onAsk = onAsk)
    }
}

/** The pixel icons of replies' media (11 by 11, as [StatIcons]) */
internal object ReplyMediaIcons {
    private fun icon(vararg rows: String) = rows.joinToString("\n")

    val PLAY = icon(
        "...........",
        "...X.......",
        "...XX......",
        "...XXX.....",
        "...XXXX....",
        "...XXXXX...",
        "...XXXX....",
        "...XXX.....",
        "...XX......",
        "...X.......",
        "...........",
    )
    val PICTURE = icon(
        "...........",
        "XXXXXXXXXXX",
        "X.........X",
        "X......XX.X",
        "X......XX.X",
        "X...X.....X",
        "X..XXX....X",
        "X.XXXXX.X.X",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        "...........",
    )
    val FILE = icon(
        "..XXXXX....",
        "..X...XX...",
        "..X...X.X..",
        "..X...XXXX.",
        "..X......X.",
        "..X.XXXX.X.",
        "..X......X.",
        "..X.XXXX.X.",
        "..X......X.",
        "..XXXXXXXX.",
        "...........",
    )
}

/**
 * The views of a reply's media: a picture shown whole ([PictureView]), a video's tile with a play icon, a file's row
 * ([fileRow]), and what tapping and holding them do. Pictures and files are their own views, not spans in the text, so holding
 * them never starts a text selection.
 */
object ReplyMediaViews {

    private const val GREY = 0xFF2A2B2F.toInt()
    private const val FAINT = 0xFF8A8B90.toInt()

    /** The view for [m] in a reply's text: a picture (or video tile) at full width, or a file's row */
    fun view(context: Context, rc: ReplyMediaContext, m: T3Media, accent: Int, ink: Int): View =
        if (m.picture) PictureView(context, rc, m, square = false) else fileRow(context, rc, m, accent, ink)

    /** A file: pixel file icon in [accent], its name on one line (cut in the middle), its size on the right */
    fun fileRow(context: Context, rc: ReplyMediaContext, m: T3Media, accent: Int, ink: Int): View {
        val size = TextView(context, null, 0, R.style.TextSmall).apply {
            text = m.sizeBytes?.let { T3ReplyMedia.size(it) }.orEmpty()
            textSize = Style.TEXT_BODY - 1
            setTextColor(FAINT)
            setShadowLayer(0f, 0f, 0f, 0)
            setPadding(10.dpToPx(), 0, 0, 0)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = 44.dpToPx()
            isClickable = true
            isFocusable = true
            contentDescription = m.name
            addView(ImageView(context).apply {
                setImageDrawable(StatIcons.drawable(ReplyMediaIcons.FILE, accent, 22.dpToPx(), liftDark = false))
            }, LinearLayout.LayoutParams(22.dpToPx(), 22.dpToPx()).apply { marginEnd = 14.dpToPx() })
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = m.name
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setShadowLayer(0f, 0f, 0f, 0)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.MIDDLE
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(size)
            setOnClickListener { v -> open(v, rc, m) { p -> size.text = "$p%" } }
            setOnLongClickListener { v -> hold(v, rc, m); true }
        }.also { row ->
            // Back to the size once the file has come (or failed)
            row.tag = Runnable { size.text = m.sizeBytes?.let { T3ReplyMedia.size(it) }.orEmpty() }
        }
    }

    /**
     * Tap: a picture opens full screen among the reply's pictures; a video or file comes to the phone (with [progress]) and
     * opens in the phone's app for it; a web video opens its address
     */
    fun open(v: View, rc: ReplyMediaContext, m: T3Media, progress: ((Int) -> Unit)? = null) {
        val context = v.context
        if (m.kind == T3MediaKind.IMAGE || m.kind == T3MediaKind.GIF) {
            ReplyMediaViewer.show(context, rc, rc.gallery.indexOf(m).coerceAtLeast(0))
            return
        }
        if (m.web) {
            view(context, Intent(Intent.ACTION_VIEW, Uri.parse(m.source)))
            return
        }
        T3MediaCache.download(context, rc.ref(m), original = true, progress = progress) { file, failure ->
            (v.tag as? Runnable)?.run()
            if (file == null) return@download toast(context, failed(context, failure))
            named(context, file, m) { named ->
                view(context, Intent(Intent.ACTION_VIEW).setDataAndType(uri(context, named), mime(m)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        }
    }

    /** Hold (a picture, a video or a file, inline or full screen): Save to phone, Share, Copy (pictures), Ask about it */
    fun hold(v: View, rc: ReplyMediaContext, m: T3Media) {
        val context = v.context
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions += context.getString(R.string.t3m_save) to { save(context, rc, m) }
        actions += context.getString(R.string.t3m_share) to { share(context, rc, m) }
        if (m.kind == T3MediaKind.IMAGE || m.kind == T3MediaKind.GIF) actions += context.getString(R.string.t3m_copy) to { copy(context, rc, m) }
        rc.onAsk?.let { ask -> actions += context.getString(R.string.t3m_ask) to { askAbout(context, rc, m, ask) } }
        Sheet(context)
            .setMascot(Mascot.QUESTION)
            .setTitle(m.name)
            .setItems(actions.map { it.first }.toTypedArray()) { d, i -> d.dismiss(); actions[i].second() }
            .show()
    }

    /** The original for Save and Share (a shrunk picture is fetched again whole); offline, the copy kept */
    private fun original(context: Context, rc: ReplyMediaContext, m: T3Media, then: (File) -> Unit) {
        T3MediaCache.download(context, rc.ref(m), original = true, progress = null) { file, failure ->
            val f = file ?: T3MediaCache.cached(context, rc.ref(m), original = false)
            if (f == null) toast(context, failed(context, failure)) else then(f)
        }
    }

    /** What to say when a picture or file can't be had: never the server's or Java's own words */
    private fun failed(context: Context, f: app.olauncher.t3.T3Failure?): String = context.getString(when {
        f?.unauthorized == true -> R.string.t3_sign_in
        f?.tooLarge == true -> R.string.t3p_too_large
        else -> R.string.t3m_cant_load
    })

    private fun save(context: Context, rc: ReplyMediaContext, m: T3Media) = original(context, rc, m) { file ->
        if (Build.VERSION.SDK_INT >= 29) {
            val app = context.applicationContext
            Thread {
                val ok = runCatching { saveToStore(app, file, m) }.getOrDefault(false)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    toast(app, app.getString(if (ok) R.string.t3m_saved else R.string.t3m_cant_save))
                }
            }.start()
        } else saveWithDialog(context, file, m)
    }

    /** Pictures/T3, Movies/T3 or Download, through MediaStore (no permission needed) */
    private fun saveToStore(context: Context, file: File, m: T3Media): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val resolver = context.contentResolver
        val (collection, folder) = when (m.kind) {
            T3MediaKind.IMAGE, T3MediaKind.GIF -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_PICTURES + "/T3"
            T3MediaKind.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MOVIES + "/T3"
            T3MediaKind.FILE -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_DOWNLOADS
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, m.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime(m))
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: throw IllegalStateException()
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            true
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

    /** Before Android 10: the system's save dialog (over the page, which stays underneath); the copy is made off the main thread */
    private fun saveWithDialog(context: Context, file: File, m: T3Media) {
        val activity = activityOf(context) ?: return toast(context, context.getString(R.string.t3m_cant_save))
        val appContext = activity.applicationContext
        var launcher: androidx.activity.result.ActivityResultLauncher<String>? = null
        launcher = activity.activityResultRegistry.register("t3-save-${System.nanoTime()}", ActivityResultContracts.CreateDocument(mime(m))) { uri ->
            launcher?.unregister()
            if (uri == null) return@register
            io.execute {
                val ok = runCatching { appContext.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } != null }.getOrDefault(false)
                main.post { toast(appContext, appContext.getString(if (ok) R.string.t3m_saved else R.string.t3m_cant_save)) }
            }
        }
        app.olauncher.helper.FilePicking.active = true
        try {
            launcher.launch(T3ReplyMedia.shareName(m.name))
        } catch (_: Exception) {
            app.olauncher.helper.FilePicking.active = false
            launcher.unregister()
            toast(appContext, appContext.getString(R.string.t3m_cant_save))
        }
    }

    /** The activity behind [context] (a dialog's or a themed wrapper's) */
    private fun activityOf(context: Context): ComponentActivity? {
        var c: Context? = context
        while (c is android.content.ContextWrapper) {
            if (c is ComponentActivity) return c
            c = c.baseContext
        }
        return null
    }

    private fun share(context: Context, rc: ReplyMediaContext, m: T3Media) = original(context, rc, m) { file ->
        named(context, file, m) { named ->
            val uri = uri(context, named)
            val send = Intent(Intent.ACTION_SEND).setType(mime(m)).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(m.name, uri)
            view(context, Intent.createChooser(send, null))
        }
    }

    private fun copy(context: Context, rc: ReplyMediaContext, m: T3Media) {
        val f = T3MediaCache.cached(context, rc.ref(m), original = false)
        val go: (File) -> Unit = { file ->
            named(context, file, m) { named ->
                val uri = uri(context, named)
                val clip = ClipData.newUri(context.contentResolver, m.name, uri)
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(clip)
                toast(context, context.getString(R.string.copied))
            }
        }
        if (f != null) go(f) else original(context, rc, m, go)
    }

    private fun askAbout(context: Context, rc: ReplyMediaContext, m: T3Media, ask: (File, T3Media) -> Unit) {
        val kept = T3MediaCache.cached(context, rc.ref(m), original = false)
        if (kept != null) return named(context, kept, m) { ask(it, m) }
        original(context, rc, m) { f -> named(context, f, m) { ask(it, m) } }
    }

    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * A copy named as the reply names it (the cache's names are hashes), for other apps and drafts:
     * `cacheDir/t3-share/<the cache file's hash>/<safe name>`, so two replies' files of the same name don't overwrite each
     * other. Made off the main thread; [then] runs on it (a copy that can't be made is said).
     */
    private fun named(context: Context, file: File, m: T3Media, then: (File) -> Unit) {
        val app = context.applicationContext
        io.execute {
            val out = runCatching {
                val root = File(app.cacheDir, "t3-share")
                val dir = File(root, T3ReplyMedia.shareDir(file.name)).apply { mkdirs() }
                val out = File(dir, T3ReplyMedia.shareName(m.name))
                // Never outside its folder, whatever the name says
                if (out.canonicalFile.parentFile != dir.canonicalFile) throw SecurityException()
                if (!out.exists() || out.length() != file.length()) file.copyTo(out, overwrite = true)
                out
            }.getOrNull()
            main.post { if (out == null) toast(app, app.getString(R.string.t3m_cant_load)) else then(out) }
        }
    }

    fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.t3files", file)

    fun mime(m: T3Media): String = m.mimeType ?: android.webkit.MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(T3ReplyMedia.extension(m.name)) ?: when (m.kind) {
        T3MediaKind.IMAGE -> "image/*"
        T3MediaKind.GIF -> "image/gif"
        T3MediaKind.VIDEO -> "video/*"
        T3MediaKind.FILE -> "application/octet-stream"
    }

    /** Opens another app over the reply; the page stays underneath (as for a file picker), so Back comes back to it */
    internal fun view(context: Context, intent: Intent) {
        app.olauncher.helper.FilePicking.active = true
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            app.olauncher.helper.FilePicking.active = false
            toast(context, context.getString(R.string.t3p_cant_open))
        } catch (_: SecurityException) {
            app.olauncher.helper.FilePicking.active = false
            toast(context, context.getString(R.string.t3p_cant_open))
        }
    }

    internal fun toast(context: Context, text: String) = Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).show()

    internal fun rounded(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

    internal val greyColor get() = GREY
    internal val faintColor get() = FAINT
}

@SuppressLint("ViewConstructor")
class PictureView(
    context: Context,
    private val rc: ReplyMediaContext,
    val media: T3Media,
    private val square: Boolean,
    private val tall: Float = 0.62f,
    private val rowHeight: Int = 0,
    private val rowCount: Int = 1,
) : FrameLayout(context) {

    var rowRoom = 0

    var onFailed: (() -> Unit)? = null

    private val image = ImageView(context).apply {
        scaleType = if (square) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_XY
    }
    private val badge = ImageView(context)
    private val progress = TextView(context, null, 0, R.style.TextSmall).apply {
        textSize = Style.TEXT_SMALL
        setTextColor(Style.INK_ON_DARK)
        gravity = Gravity.CENTER
        visibility = GONE
    }
    private var bitmap: Bitmap? = null
    private var failed = false
    private val radius = (if (square) 10 else 14).dpToPx().toFloat()

    init {
        background = ReplyMediaViews.rounded(ReplyMediaViews.greyColor, radius)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
        clipToOutline = true
        if (rowHeight > 0) foreground = GradientDrawable().apply { cornerRadius = radius; setStroke(2.dpToPx(), app.olauncher.ui.ProjectRegistry.T3_AMBER) }
        isClickable = true
        isFocusable = true
        contentDescription = media.name
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(progress, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER or Gravity.BOTTOM).apply { bottomMargin = 8.dpToPx() })
        (rc.label ?: context.getString(R.string.t3m_gif).takeIf { media.kind == T3MediaKind.GIF })?.let { mark -> addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = mark
            textSize = 10f
            setTextColor(Style.INK_ON_DARK)
            setPadding(5.dpToPx(), 1.dpToPx(), 5.dpToPx(), 1.dpToPx())
            background = ReplyMediaViews.rounded(0x99000000.toInt(), 4.dpToPx().toFloat())
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.BOTTOM).apply {
            marginStart = 8.dpToPx(); bottomMargin = 8.dpToPx()
        }) }
        if (media.kind == T3MediaKind.VIDEO) showPlay()
        setOnClickListener { v ->
            if (failed) { load(); return@setOnClickListener }
            if (media.kind == T3MediaKind.VIDEO) {
                progress.visibility = VISIBLE
                progress.text = "0%"
                tag = Runnable { progress.visibility = GONE }
                ReplyMediaViews.open(v, rc, media) { p -> progress.text = "$p%" }
            } else ReplyMediaViews.open(v, rc, media)
        }
        setOnLongClickListener { v -> ReplyMediaViews.hold(v, rc, media); true }
    }

    private fun showPlay() {
        val size = (if (square) 28 else 48).dpToPx()
        badge.setImageDrawable(StatIcons.drawable(ReplyMediaIcons.PLAY, Style.INK_ON_DARK, (size * 0.55f).toInt(), liftDark = false))
        badge.scaleType = ImageView.ScaleType.CENTER
        badge.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xCC000000.toInt()) }
        badge.layoutParams = LayoutParams(size, size, Gravity.CENTER)
    }

    private fun showFailed() {
        failed = true
        image.setImageDrawable(null)
        val size = (if (square) 18 else 26).dpToPx()
        badge.setImageDrawable(StatIcons.drawable(ReplyMediaIcons.PICTURE, ReplyMediaViews.faintColor, size, liftDark = false))
        badge.background = null
        badge.layoutParams = LayoutParams(size, size, Gravity.CENTER)
        requestLayout()
        onFailed?.invoke()
    }

    private val maxPx get() = if (square) 320 else minOf(resources.displayMetrics.widthPixels, T3MediaCache.SMALL_PX)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (bitmap == null && !failed) load()
    }

    /** Loads (or tries again): videos have no picture yet (no poster frame), the rest come from the cache or the computer */
    fun load() {
        if (media.kind == T3MediaKind.VIDEO) return
        failed = false
        badge.setImageDrawable(null)
        T3MediaCache.inMemory(rc.ref(media), maxPx)?.let { return show(it) }
        T3MediaCache.bitmap(context, rc.ref(media), maxPx) { b -> if (b == null) showFailed() else show(b) }
    }

    private fun show(b: Bitmap) {
        val reshape = bitmap == null || bitmap?.width != b.width || bitmap?.height != b.height
        bitmap = b
        failed = false
        badge.setImageDrawable(null)
        image.setImageBitmap(b)
        if (reshape) requestLayout()
    }

    /** Height over width: the picture's own, else the manifest's, else a video's 16:9 or a placeholder's 3:4 */
    private fun ratio(): Float {
        if (failed) return 1f
        bitmap?.let { return it.height.toFloat() / it.width.coerceAtLeast(1) }
        val w = media.width
        val h = media.height
        if (w != null && h != null && w > 0) return h.toFloat() / w
        return if (media.kind == T3MediaKind.VIDEO) 9f / 16f else 0.75f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (square) {
            val s = MeasureSpec.getSize(widthMeasureSpec)
            super.onMeasure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY))
            return
        }
        if (rowHeight > 0) {
            val shape = when {
                failed -> T3ReplyMedia.Box(1, 1)
                media.width != null && media.height != null -> T3ReplyMedia.Box(media.width, media.height)
                media.kind == T3MediaKind.VIDEO -> T3ReplyMedia.Box(1600, 900)
                else -> bitmap?.let { T3ReplyMedia.Box(it.width, it.height) }
            }
            val density = if (failed) rowHeight.toFloat() else resources.displayMetrics.density
            val box = T3ReplyMedia.rowBox(rowHeight, rowRoom, rowCount, shape, density)
            super.onMeasure(MeasureSpec.makeMeasureSpec(box.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(box.height, MeasureSpec.EXACTLY))
            return
        }
        val available = MeasureSpec.getSize(widthMeasureSpec)
        val r = ratio()
        val cap = (resources.displayMetrics.heightPixels * tall).toInt()
        // A small picture grows to at most its own size in dp (a 96 px GIF isn't blown up to a blur)
        val natural = if (media.kind == T3MediaKind.VIDEO) null else media.width ?: bitmap?.width
        var w = natural?.let { minOf(available, (it * resources.displayMetrics.density).toInt().coerceAtLeast(48.dpToPx())) } ?: available
        var h = (w * r).toInt()
        if (failed) { w = minOf(available, 120.dpToPx()); h = w }
        else if (h > cap) { h = cap; w = (h / r).toInt().coerceAtMost(available) }
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }
}

/**
 * A reply's pictures, videos and files as a row of small squares that scrolls sideways past four (the quick sheet, under its
 * short summary; mockup `reply-pictures-sheet.png`). Claims sideways swipes like a table does. Use: `ReplyMediaStrip(context)`,
 * then [bind] with the reply's [ReplyMediaContext] (`ReplyMediaContext.of(item) { file, media -> … }`); it hides itself when
 * the reply shows none. Tap = full screen (pictures) or open (files, videos); hold = Save to phone, Share, Copy, Ask about it.
 */
class ReplyMediaStrip(context: Context) : TableScroller(context) {

    private val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(row)
    }

    /** Shows [rc]'s media; [accent] colours the file icon. Squares are [sizeDp] across. */
    fun bind(rc: ReplyMediaContext, accent: Int = 0xFFF59E0B.toInt(), ink: Int = Style.INK_ON_DARK, sizeDp: Int = 64) {
        row.removeAllViews()
        visibility = if (rc.media.isEmpty()) GONE else VISIBLE
        val s = sizeDp.dpToPx()
        rc.media.forEachIndexed { i, m ->
            val v: View = if (m.picture) PictureView(context, rc, m, square = true) else fileSquare(rc, m, accent, ink)
            row.addView(v, LinearLayout.LayoutParams(s, s).apply { if (i > 0) marginStart = 8.dpToPx() })
        }
    }

    private fun fileSquare(rc: ReplyMediaContext, m: T3Media, accent: Int, ink: Int): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = ReplyMediaViews.rounded(ReplyMediaViews.greyColor, 10.dpToPx().toFloat())
        setPadding(4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 4.dpToPx())
        isClickable = true
        contentDescription = m.name
        addView(ImageView(context).apply { setImageDrawable(StatIcons.drawable(ReplyMediaIcons.FILE, accent, 20.dpToPx(), liftDark = false)) },
            LinearLayout.LayoutParams(20.dpToPx(), 20.dpToPx()))
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = m.name
            textSize = 9f
            setTextColor(ink)
            setShadowLayer(0f, 0f, 0f, 0)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        setOnClickListener { v -> ReplyMediaViews.open(v, rc, m) }
        setOnLongClickListener { v -> ReplyMediaViews.hold(v, rc, m); true }
    }
}

class ReplyPictureRow(context: Context, rc: ReplyMediaContext, height: Int) : TableScroller(context) {

    private val pictures = rc.gallery.map { PictureView(context, rc, it, square = false, rowHeight = height, rowCount = rc.gallery.size) }

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFillViewport = true
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            pictures.forEachIndexed { i, p ->
                addView(p, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = 8.dpToPx() })
            }
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        pictures.forEach { p ->
            if (p.rowRoom != room) {
                p.rowRoom = room
                p.forceLayout()
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    companion object {
        fun of(context: Context, rc: ReplyMediaContext): ReplyPictureRow? {
            val height = app.olauncher.t3.T3PhoneSettings.pictureHeightPx(context)
            return if (height <= 0 || rc.gallery.isEmpty()) null else ReplyPictureRow(context, rc, height)
        }
    }
}

/**
 * Full screen: the reply's pictures and videos on black, swiped sideways; pinch or double-tap to zoom (zoomed, a drag moves the
 * picture instead of swiping); swipe down or Back closes. GIFs move here (Android 9 and up). Hold = the same options sheet.
 */
object ReplyMediaViewer {

    private var open: java.lang.ref.WeakReference<Dialog>? = null

    val showing get() = open?.get()?.isShowing == true

    fun dismissAll() {
        open?.get()?.let { d -> runCatching { d.dismiss() } }
        open = null
    }

    fun show(context: Context, reply: ReplyMediaContext, index: Int) {
        val gallery = reply.gallery
        if (gallery.isEmpty()) return
        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val rc = reply.beforeAsk { dialog.dismiss() }
        val pull = PullDismissLayout(context).apply {
            setBackgroundColor(0xFF000000.toInt())
            onDismiss = { dialog.dismiss() }
        }
        val pager = ViewPager2(context).apply {
            catchQuickSwipes()
            offscreenPageLimit = 1
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = gallery.size
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(FrameLayout(parent.context).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }) {}
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    val frame = holder.itemView as FrameLayout
                    frame.removeAllViews()
                    frame.addView(page(frame.context, rc, gallery[position]), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            }
            setCurrentItem(index.coerceIn(0, gallery.lastIndex), false)
        }
        pull.addView(pager, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.setContentView(pull)
        dismissAll()
        open = java.lang.ref.WeakReference(dialog)
        dialog.show()
    }

    private fun page(context: Context, rc: ReplyMediaContext, m: T3Media): View {
        if (m.kind == T3MediaKind.VIDEO) return FrameLayout(context).apply {
            addView(PictureView(context, rc, m, square = false), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        val zoom = ZoomImageView(context)
        val longest = maxOf(context.resources.displayMetrics.widthPixels, context.resources.displayMetrics.heightPixels)
        val ref = rc.ref(m)
        val shown = T3MediaCache.inMemory(ref, longest)
        if (shown != null) zoom.setImageBitmap(shown)
        else T3MediaCache.bitmap(context, ref, longest) { b -> if (b != null) zoom.setImageBitmap(b) }
        // A GIF moves here: decoded again as an animation from the kept file
        if (m.kind == T3MediaKind.GIF && Build.VERSION.SDK_INT >= 28) T3MediaCache.download(context, ref, original = false, progress = null) { file, _ ->
            if (file == null) return@download
            runCatching {
                val d = android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(file))
                zoom.setImageDrawable(d)
                (d as? android.graphics.drawable.AnimatedImageDrawable)?.start()
            }
        }
        zoom.isLongClickable = true
        zoom.setOnLongClickListener { v -> ReplyMediaViews.hold(v, rc, m); true }
        return zoom
    }
}
