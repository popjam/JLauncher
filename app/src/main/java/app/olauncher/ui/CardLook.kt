package app.olauncher.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx

/**
 * How a card's title is drawn, picked in Settings › Cards:
 * - [DIVIDER] (the default): the title, then a thin line across the card, then the content.
 * - [PLAIN]: the title alone over the content.
 * - [TAG]: the title in a small grey tab coming out of the top-left of the bubble, like a folder's.
 */
enum class TitleStyle(val label: Int) {
    DIVIDER(R.string.card_title_divider),
    PLAIN(R.string.card_title_plain),
    TAG(R.string.card_title_tag),
}

/** How big a card's title is, [sp] in sp, always bold; [NORMAL] (a step over body text) unless changed */
enum class TitleSize(val label: Int, val sp: Float) {
    SMALL(R.string.card_title_small, 15f),
    NORMAL(R.string.card_title_normal, 17f),
    LARGE(R.string.card_title_large, 19f),
}

/**
 * [ControlStyle.TAGS]: every option in [ONE] tab (a period one `‹ Week ›` tab), a tab per option and
 * `‹` `Week` `›` as three tabs ([SEPARATE]), or those tabs spread evenly across the bottom edge ([SPREAD])
 */
enum class TagMode(val label: Int) {
    ONE(R.string.card_tags_one),
    SEPARATE(R.string.card_tags_separate),
    SPREAD(R.string.card_tags_spread),
}

/** Which side a card's title is on; the toggles take the other ([CardLook.titleSide]) */
enum class TitleSide(val label: Int) {
    LEFT(R.string.card_side_left),
    RIGHT(R.string.card_side_right),
}

/**
 * How big bottom tags are: [NORMAL], or [LARGE] for bigger tap targets and text. Text sizes are for
 * 1–3 options / 4 or more; [padDp] is a tab's side padding (1–3 options) and [innerPadDp] each label's,
 * [arrowWidthDp] a separate arrow tag's width (Separate) and [spreadArrowWidthDp] its width when Spread.
 */
enum class TagSize(val label: Int, val heightDp: Int, val radiusDp: Int, val textSp: Float, val manyTextSp: Float, val arrowSp: Float,
                   val padDp: Int, val innerPadDp: Int, val arrowWidthDp: Int, val spreadArrowWidthDp: Int, val gapBelowDp: Int) {
    NORMAL(R.string.card_title_normal, 34, 10, 13f, 12.5f, 18f, 8, 4, 36, 44, 16),
    LARGE(R.string.card_title_large, 44, 12, 15f, 14f, 22f, 10, 5, 44, 50, 20),
}

/**
 * The card look picked in Settings › Cards: title style and size, and (with the toggle style,
 * [CardControls]) how toggles show. Kept in the same prefs as the toggle style, which backups include.
 * Every card page reads it through [CardPageFragment.Card], so no page draws its own title or toggles.
 */
object CardLook {
    private const val PREFS = "card_controls"
    private const val TITLE = "title"
    private const val SIZE = "titleSize"
    private const val TAGS = "tags"
    private const val SIDE = "titleSide"
    private const val TAG_SIZE = "tagSize"

    /** Each choice as last read: cards read them on every layout and draw. Dropped when the prefs change (a restore too). */
    @PublishedApi internal val cache = java.util.concurrent.ConcurrentHashMap<String, Enum<*>>()
    private var watching = false
    private val dropCache = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null) cache.clear() else cache.remove(key)
    }

    @PublishedApi internal fun prefs(context: Context): android.content.SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs ->
            if (!watching) synchronized(this) {
                if (!watching) {
                    watching = true
                    prefs.registerOnSharedPreferenceChangeListener(dropCache)
                }
            }
        }

    /** The choice kept under [key] in Settings › Cards' prefs, from memory after the first read */
    inline fun <reified E : Enum<E>> read(context: Context, key: String, default: E): E {
        (cache[key] as? E)?.let { return it }
        val value = prefs(context).getString(key, null)?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default
        cache[key] = value
        return value
    }

    fun write(context: Context, key: String, value: Enum<*>) {
        prefs(context).edit().putString(key, value.name).apply()
        cache[key] = value
        app.olauncher.data.BackupManager.requestSync(context)
    }

    fun titleStyle(context: Context): TitleStyle = read(context, TITLE, TitleStyle.DIVIDER)
    fun setTitleStyle(context: Context, style: TitleStyle) = write(context, TITLE, style)

    fun titleSize(context: Context): TitleSize = read(context, SIZE, TitleSize.NORMAL)
    fun setTitleSize(context: Context, size: TitleSize) = write(context, SIZE, size)

    fun tagMode(context: Context): TagMode = read(context, TAGS, TagMode.ONE)
    fun setTagMode(context: Context, mode: TagMode) = write(context, TAGS, mode)

    fun titleSide(context: Context): TitleSide = read(context, SIDE, TitleSide.LEFT)
    fun setTitleSide(context: Context, side: TitleSide) = write(context, SIDE, side)

    /** Title on the right, toggles on the left */
    fun swapped(context: Context): Boolean = titleSide(context) == TitleSide.RIGHT

    fun tagSize(context: Context): TagSize = read(context, TAG_SIZE, TagSize.NORMAL)
    fun setTagSize(context: Context, size: TagSize) = write(context, TAG_SIZE, size)

    /** The tabs' grey: 8% ink over the bubble's own colour */
    fun tabColor(ink: Int): Int = ColorUtils.setAlphaComponent(ink, 20)

    /** How far tabs (the title's, the bottom tags) keep in from the bubble's sides, clear of its round corners */
    val tabInset get() = 22.dpToPx()

    /** The round of a tab's outer corners (the title tab's; bottom tags' follow their size) */
    val tabRadius get() = 10.dpToPx().toFloat()

    /** The round of a bottom tag's outer corners */
    fun tagRadius(context: Context) = tagSize(context).radiusDp.dpToPx().toFloat()

    /** How tall a bottom tag is, at the size picked */
    fun tagHeight(context: Context) = tagSize(context).heightDp.dpToPx()
}

// --- Buttons on cards ---

/** The text colour that reads on a fill of [color] */
internal fun onColor(color: Int): Int =
    if (ColorUtils.calculateLuminance(color) > 0.45) Style.INK_ON_LIGHT else Style.INK_ON_DARK

/**
 * The standard card button: [text] on a rounded fill of [color] (the page's or project's colour) with
 * text that reads on it, so it's never taken for text or a setting row; [secondary] makes it outlined in
 * [color] instead, for the less important action beside it. Use [CardPageFragment.Card.button] on a card.
 */
internal fun cardButton(context: Context, color: Int, text: String, secondary: Boolean = false, onTap: () -> Unit): TextView =
    TextView(context, null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_BODY
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        minHeight = 42.dpToPx()
        // A fill of its own: no text shadow
        setShadowLayer(0f, 0f, 0f, 0)
        setPadding(14.dpToPx(), 8.dpToPx(), 14.dpToPx(), 8.dpToPx())
        val shape = GradientDrawable().apply {
            cornerRadius = Style.radiusSmall
            if (secondary) setStroke((1.5f * context.resources.displayMetrics.density).toInt().coerceAtLeast(1), color) else setColor(color)
        }
        val mask = GradientDrawable().apply {
            cornerRadius = Style.radiusSmall
            setColor(android.graphics.Color.WHITE)
        }
        val textColor = if (secondary) color else onColor(color)
        setTextColor(textColor)
        background = RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(textColor, 60)), shape, mask)
        isClickable = true
        isFocusable = true
        setOnClickListener { onTap() }
    }

/**
 * A row of card buttons sharing the width (each [cardButton]); two or three fit side by side on a 320dp
 * screen, and more wrap onto further rows of up to [perRow].
 */
internal fun cardButtonRow(context: Context, buttons: List<View>, perRow: Int = 3): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    buttons.chunked(perRow.coerceAtLeast(1)).forEachIndexed { r, chunk ->
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            chunk.forEachIndexed { i, button ->
                (button.parent as? ViewGroup)?.removeView(button)
                addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = 8.dpToPx()
                })
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (r > 0) topMargin = 8.dpToPx()
        })
    }
}
