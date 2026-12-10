package app.olauncher.ui

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.TamaEncyclopediaData
import app.olauncher.tama.TamaColors
import app.olauncher.tama.TamaTheme

/**
 * Native Tama encyclopedia inside JLauncher (`tama/encyclopedia`):
 * - Folder tree: Games (first row: games-room overview), Characters, then the website's article groups.
 * - Always-on cross-tree search at the top of the Encyclopedia folder.
 * - Shared asset cache (JSON + deduplicated 1-bit PNGs coloured with [TamaTheme] at display time).
 * - Optional [gameRecordProvider] hook for the phone pet's per-game unlock state and best score.
 */
internal object TamaEncyclopedia {

    const val SOURCE = "tama.encyclopedia"
    const val ASSET_DIR = "tama_encyclopedia"
    const val PROJECT_ID = "tama"

    /** Read-only snapshot of one game for the phone's pet: whether unlocked in this generation and all-time best score (0 = none). */
    data class GameRecord(val unlocked: Boolean, val bestScore: Int)

    /** Set once the native Tama runtime exposes per-game unlock and best score by game bit. */
    @Volatile
    var gameRecordProvider: ((Context, Int) -> GameRecord?)? = null

    @Volatile
    private var cachedData: TamaEncyclopediaData.Encyclopedia? = null

    /** Decoded 1-bit PNGs, in KB (about 2 MB); emptied when the launcher goes out of sight */
    private const val BITMAP_CACHE_KB = 2 * 1024

    private val bitmaps = object : LruCache<String, Bitmap>(BITMAP_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    @Volatile
    private var trimWatched = false

    /** Empties [bitmaps] once the UI is hidden or memory runs low (registered on the first decode) */
    private fun watchTrim(context: Context) {
        if (trimWatched) return
        synchronized(this) {
            if (trimWatched) return
            trimWatched = true
            context.applicationContext.registerComponentCallbacks(object : ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) {
                    if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) bitmaps.evictAll()
                }
                override fun onConfigurationChanged(newConfig: Configuration) {}
                @Deprecated("Deprecated in Java")
                override fun onLowMemory() = bitmaps.evictAll()
            })
        }
    }

    init {
        TamaTheme.watch { DataLists.changed() }
    }

    /** Loads and caches the bundled encyclopedia JSON from assets. */
    fun load(context: Context): TamaEncyclopediaData.Encyclopedia {
        cachedData?.let { return it }
        synchronized(this) {
            cachedData?.let { return it }
            val json = runCatching {
                context.applicationContext.assets.open("$ASSET_DIR/encyclopedia.json").bufferedReader().use { it.readText() }
            }.getOrNull()
            val parsed = if (json != null) {
                runCatching { TamaEncyclopediaData.parse(json) }.getOrNull()
            } else null
            return (parsed ?: TamaEncyclopediaData.Encyclopedia(1, "", emptyList(), emptyList(), emptyMap())).also {
                if (parsed != null) cachedData = it
            }
        }
    }

    /** Decodes and caches a bundled 1-bit PNG (unscaled, nearest-neighbor ready). */
    fun bitmap(context: Context, relPath: String?): Bitmap? {
        if (relPath.isNullOrEmpty()) return null
        bitmaps.get(relPath)?.let { return it }
        watchTrim(context)
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val decoded = runCatching {
            context.applicationContext.assets.open("$ASSET_DIR/$relPath").use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull() ?: return null
        bitmaps.put(relPath, decoded)
        return decoded
    }

    /** A 1-bit game sprite/icon coloured with [theme] for list rows and table rows. */
    fun iconDrawable(context: Context, relPath: String?, theme: TamaTheme = TamaTheme.current(context)): Drawable? {
        val bmp = bitmap(context, relPath) ?: return null
        return TamaPixelDrawable(bmp, theme, tile = true, padFraction = 0.14f)
    }

    /** The Encyclopedia folder attached under the Tama project root. */
    fun folder(): Folder = with(ProjectFolders) {
        fun groupHint(groupId: String, skipOverview: Boolean = false): (Context) -> String? = { c ->
            val group = load(c).groups.firstOrNull { it.id == groupId }
            val count = group?.slugs?.count { !skipOverview || it != "games" } ?: 0
            count.takeIf { it > 0 }?.toString()
        }
        folder(
            name = "encyclopedia",
            title = R.string.tama_encyclopedia,
            icon = StatIcons.BOOK,
            searchRows = ::searchRows,
            children = listOf(
                data("games", R.string.tama_enc_games, FolderIcons.PLAY, SOURCE, "games", hint = groupHint("games", skipOverview = true)),
                data("characters", R.string.tama_enc_characters, StatIcons.MOOD, SOURCE, "characters", hint = groupHint("characters")),
                data("start-here", R.string.tama_enc_start_here, FolderIcons.LIST, SOURCE, "start-here", hint = groupHint("start-here")),
                data("daily-care", R.string.tama_enc_daily_care, StatIcons.HEART, SOURCE, "daily-care", hint = groupHint("daily-care")),
                data("discover", R.string.tama_enc_discover, FolderIcons.SPARKLES_OR_STAR, SOURCE, "discover", hint = groupHint("discover")),
                data("around-town", R.string.tama_enc_around_town, FolderIcons.GLOBE, SOURCE, "around-town", hint = groupHint("around-town")),
            ),
        )
    }

    /** DataLists source backing each Encyclopedia sub-folder (key = group id). */
    fun dataSource(): DataLists.Source = DataLists.Source(
        title = { context, groupId ->
            load(context).groups.firstOrNull { it.id == groupId }?.title ?: groupTitleFallback(context, groupId)
        },
        icon = { _, groupId -> groupIcon(groupId) },
        iconColor = { _, _ -> TamaColors.OLIVE },
        siblings = { _, _ -> listOf("games", "characters", "start-here", "daily-care", "discover", "around-town") },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "tama/encyclopedia") } },
        load = { context, groupId ->
            val enc = load(context)
            val group = enc.groups.firstOrNull { it.id == groupId } ?: return@Source emptyList()
            group.slugs.mapNotNull { slug -> enc.bySlug[slug]?.let { pageRow(context, it, showGroup = false) } }
        },
    )

    /** Cross-tree search rows for the Encyclopedia root folder's always-visible search box. */
    private fun searchRows(context: Context, query: String): List<DataRow> {
        val enc = load(context)
        return TamaEncyclopediaData.search(enc, query).map { pageRow(context, it, showGroup = true) }
    }

    private fun pageRow(context: Context, page: TamaEncyclopediaData.Page, showGroup: Boolean): DataRow {
        val hint = when {
            showGroup -> page.group
            page.kind == TamaEncyclopediaData.KIND_CHARACTER -> page.stageName
            page.kind == TamaEncyclopediaData.KIND_GAME -> gameHint(context, page)
            else -> null
        }
        val iconPath = page.icon
        return DataRow(
            key = page.slug,
            name = page.title,
            icon = groupIcon(page.groupId),
            color = TamaColors.OLIVE,
            value = hint,
            open = TamaEncyclopediaPageFragment.route(page.slug, page.title),
            searchText = page.searchText,
            iconDrawable = if (iconPath != null) ({ c -> iconDrawable(c, iconPath) }) else null,
        )
    }

    private fun gameHint(context: Context, page: TamaEncyclopediaData.Page): String? {
        if (!page.implemented) return context.getString(R.string.tama_enc_not_available)
        val rec = page.bit.takeIf { it >= 0 }?.let { bit ->
            runCatching { gameRecordProvider?.invoke(context, bit) }.getOrNull()
        } ?: return null
        return when {
            rec.bestScore > 0 -> rec.bestScore.toString()
            rec.unlocked -> context.getString(R.string.tama_enc_unlocked)
            else -> context.getString(R.string.tama_enc_locked)
        }
    }

    /** Opens an internal encyclopedia link (page slug or `"characters"` folder) via [Nav.open]. */
    fun openLink(from: Fragment, slug: String) {
        val context = from.context ?: return
        if (slug == "characters") {
            Nav.open(from, ProjectFolders.route(context, "tama/encyclopedia/characters"))
            return
        }
        val page = load(context).bySlug[slug] ?: return
        Nav.open(from, TamaEncyclopediaPageFragment.route(page.slug, page.title))
    }

    private fun groupIcon(groupId: String): String = when (groupId) {
        "games" -> FolderIcons.PLAY
        "characters" -> StatIcons.MOOD
        "start-here" -> FolderIcons.LIST
        "daily-care" -> StatIcons.HEART
        "discover" -> FolderIcons.SPARKLES_OR_STAR
        "around-town" -> FolderIcons.GLOBE
        else -> StatIcons.BOOK
    }

    private fun groupTitleFallback(context: Context, groupId: String): String = when (groupId) {
        "games" -> context.getString(R.string.tama_enc_games)
        "characters" -> context.getString(R.string.tama_enc_characters)
        "start-here" -> context.getString(R.string.tama_enc_start_here)
        "daily-care" -> context.getString(R.string.tama_enc_daily_care)
        "discover" -> context.getString(R.string.tama_enc_discover)
        "around-town" -> context.getString(R.string.tama_enc_around_town)
        else -> context.getString(R.string.tama_encyclopedia)
    }

    private val FolderIcons.SPARKLES_OR_STAR: String get() = StatIcons.DIAMOND
}
