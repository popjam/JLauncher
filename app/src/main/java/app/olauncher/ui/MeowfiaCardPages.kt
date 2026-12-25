package app.olauncher.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.helper.MeowfiaData
import app.olauncher.helper.dpToPx

/**
 * One Meowfia role or flower (Meowfia › Roles or Flowers › a card), as the site's card page has it: its
 * portrait and card text, then how the simulator reads it, a flower's text-table note and when a role acts
 * at night. The header is in its side's colour with its pixel icon. Swiped through the others of its list
 * ([MeowfiaCardPagerFragment]).
 */
class MeowfiaCardPageFragment : ProjectCardPageFragment() {

    companion object {
        const val CARD = "meowfiaCard"
        fun args(name: String) = bundleOf(CARD to name)
        fun route(name: String) = NavRoute(R.id.meowfiaCardFragment, args(name), name)
    }

    override val projectId = ProjectRegistry.MEOWFIA
    private val name get() = requireArguments().getString(CARD).orEmpty()
    private val card get() = MeowfiaWeb.cards(requireContext(), fetch = false).firstOrNull { it.name == name }
    override val folderPath get() = if (card?.flower == true) "meowfia/flowers" else "meowfia/roles"
    override val title get() = name
    override val icon get() = card?.let(MeowfiaWeb::icon) ?: project?.icon
    override val headerColor get() = card?.let(MeowfiaWeb::color) ?: super.headerColor
    override val headerBanner: ((android.graphics.Canvas, android.graphics.Rect) -> Unit)? get() = null
    override val arrangeName = "page.meowfia.card"
    override val scrollKey: String? get() = name

    override fun ownCards() {
        val c = card ?: return run { Card(name).showNote(getString(R.string.project_loading)) }
        val context = requireContext()
        val kind = if (c.flower) c.group ?: getString(R.string.project_flower) else c.team ?: getString(R.string.project_roles)
        val main = Card(kind)
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        main.addBody(body)
        portrait(context, c)?.let { image ->
            body.addView(image, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 14.dpToPx()
            })
        }
        body.addView(main.textView(Style.TEXT_BODY, 235).apply {
            text = c.text
            setLineSpacing(0f, 1.2f)
        })

        c.reading?.let { textCard(getString(R.string.meowfia_reading), it) }
        c.note?.let { textCard(getString(R.string.meowfia_note), it) }
        if (!c.flower) textCard(getString(R.string.meowfia_night), c.tiers.joinToString(" · ").ifEmpty { getString(R.string.meowfia_no_night) })
    }

    private fun textCard(title: String, text: String) {
        val card = Card(title)
        card.addBody(card.textView(Style.TEXT_SMALL, 210).apply {
            this.text = text
            setLineSpacing(0f, 1.2f)
        })
    }

    /** The card's portrait, square with rounded corners, as wide as the card up to a size; null if the app has none for it */
    private fun portrait(context: Context, c: MeowfiaData.Card): View? {
        val bitmap = runCatching { context.assets.open(c.portrait).use(BitmapFactory::decodeStream) }.getOrNull() ?: return null
        val image = object : ImageView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val side = minOf(MeasureSpec.getSize(widthMeasureSpec), 280.dpToPx())
                setMeasuredDimension(side, side)
            }
        }.apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = c.name
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, Style.radiusSmall)
            }
            clipToOutline = true
        }
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            updatePadding(top = 2.dpToPx())
            addView(image)
        }
    }
}

/** A list's roles or flowers side by side in its order, swiped through */
class MeowfiaCardPagerFragment : DetailPagerFragment() {
    override val listId = DataLists.MEOWFIA_ROLES
    override fun newPage() = MeowfiaCardPageFragment()
    override fun newPage(key: String): androidx.fragment.app.Fragment =
        if (app.olauncher.helper.Lists.pages(requireContext())) DataListPageFragment.of(MeowfiaRows.SOURCE, key) else newPage()
    override fun args(key: String) = MeowfiaCardPageFragment.args(key).apply {
        putString(DataLists.SOURCE, MeowfiaRows.SOURCE)
        putString(DataLists.KEY, key)
    }
    override fun keyOf(args: Bundle) = args.getString(MeowfiaCardPageFragment.CARD).orEmpty()
    override fun listKeys(context: Context): List<String> {
        val cards = MeowfiaWeb.cards(context, fetch = false)
        val flower = cards.firstOrNull { it.name == keyOf(requireArguments()) }?.flower ?: false
        return cards.filter { it.flower == flower }.map { it.name }
    }
}
