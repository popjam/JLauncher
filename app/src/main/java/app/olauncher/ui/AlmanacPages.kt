package app.olauncher.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.Formats
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast
import app.olauncher.t3.AlmanacCharacter
import app.olauncher.t3.AlmanacEntry
import app.olauncher.t3.AlmanacMood
import app.olauncher.t3.AlmanacRules
import app.olauncher.t3.AlmanacSound
import app.olauncher.t3.AlmanacStore
import app.olauncher.t3.AlmanacSync
import app.olauncher.t3.AvatarBubble
import app.olauncher.t3.AvatarDrawing
import app.olauncher.t3.T3Sound
import app.olauncher.t3.T3Store
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal object AlmanacPages {

    const val PATH = "jlauncher/almanac"
    const val NUMBER = "almanacNumber"

    fun args(number: Int): Bundle = bundleOf(NUMBER to number.toString())

    fun number(args: Bundle?): Int = args?.getString(NUMBER)?.toIntOrNull() ?: 0

    fun character(number: Int, label: String = "") = NavRoute(R.id.almanacCharacterFragment, args(number), label)

    fun moods(number: Int, label: String = "") = NavRoute(R.id.almanacMoodsFragment, args(number), label)

    fun settings(from: Fragment): NavRoute = Routes.itemSettings(from, SettingsFragment.PROJECTS, PATH)

    fun list(context: Context): NavRoute = ProjectFolders.route(context, PATH)

    fun date(date: String): String = runCatching { LocalDate.parse(date).format(DateTimeFormatter.ofPattern("EEE d MMM yyyy")) }.getOrDefault(date)

    fun soundKey(number: Int, mood: String) = "almanac:$number:$mood"

    fun play(context: Context, number: Int, mood: String, sound: AlmanacSound) {
        val app = context.applicationContext
        T3Sound.play(app, soundKey(number, mood)) { found -> AlmanacSync.sound(app, sound.id, found) }
    }

    fun current(context: Context, all: List<AlmanacEntry>): Int? =
        AvatarNow.name(context)?.let { avatar -> all.filter { it.avatar == avatar }.maxOfOrNull { it.number } }
}

abstract class AlmanacBasePage : ListPageFragment() {

    override val loadsOffMain = true
    override val drawsAfterTouch = true
    override val titleIcon = StatIcons.BOOK
    override val titleIconColor: Int? get() = context?.let { AlmanacInk(it).accent }
    override val settingsRoute: NavRoute? get() = AlmanacPages.settings(this)

    private val stored: () -> Unit = { if (view != null) reload() }

    override fun onStart() {
        super.onStart()
        AlmanacStore.listen(stored)
    }

    override fun onStop() {
        AlmanacStore.unlisten(stored)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        AlmanacSync.opened(requireContext())
    }
}

class AlmanacFragment : AlmanacBasePage() {

    private data class Data(val all: List<AlmanacEntry>, val columns: Int, val newestFirst: Boolean, val today: Int?, val signedIn: Boolean)

    override val title get() = getString(R.string.almanac)
    override val headerEnd: String? get() = (loaded as? Data)?.all?.size?.let { Formats.folderCount(it) }

    override fun load(context: Context): Any {
        val all = AlmanacStore.index(context).characters
        val newest = AlmanacStore.newestFirst(context)
        return Data(AlmanacRules.order(all, newest), AlmanacStore.columns(context), newest, AlmanacPages.current(context, all), T3Store(context).signedIn)
    }

    override fun onResume() {
        super.onResume()
        AlmanacSheet.showIfDue(this, AlmanacStore.IN_ALMANAC)
    }

    override fun render() {
        steps.clear()
        val data = loaded as? Data ?: return
        val context = requireContext()
        if (data.all.isEmpty()) {
            rows.addView(row(getString(if (data.signedIn) R.string.almanac_none else R.string.almanac_sign_in), StatIcons.BOOK, AlmanacInk(context).ink, null, faded = true) {
                if (!data.signedIn) Nav.open(this, ProjectFolders.route(context, ProjectRegistry.T3))
            })
            return
        }
        val cells = data.all.map { it.number to it } + AlmanacRules.empty(data.all, data.columns, data.newestFirst).map { it to null }
        val gap = GAP_DP.dpToPx()
        cells.chunked(data.columns).forEach { group ->
            steps.add {
                rows.addView(LinearLayout(context).apply {
                    setPadding(SIDE_DP.dpToPx() - gap / 2, 0, SIDE_DP.dpToPx() - gap / 2, gap)
                    repeat(data.columns) { i ->
                        val slot = group.getOrNull(i)
                        val cell = if (slot == null) View(context) else AlmanacCell(context, slot.first, slot.second, slot.first == data.today).apply {
                            slot.second?.let { entry -> setOnClickListener { Nav.open(this@AlmanacFragment, AlmanacPages.character(entry.number, entry.name)) } }
                        }
                        addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = gap / 2; marginEnd = gap / 2 })
                    }
                })
            }
        }
        buildRows()
    }

    private companion object {
        const val SIDE_DP = 14
        const val GAP_DP = 10
    }
}

class AlmanacPagerFragment : DetailPagerFragment() {
    override val listId = "almanac"
    override fun newPage(): Fragment = AlmanacCharacterPage()
    override fun args(key: String) = AlmanacPages.args(key.toIntOrNull() ?: 0)
    override fun keyOf(args: Bundle) = AlmanacPages.number(args).toString()
    override fun listKeys(context: Context) =
        AlmanacRules.order(AlmanacStore.index(context).characters, AlmanacStore.newestFirst(context)).map { it.number.toString() }
}

class AlmanacCharacterPage : AlmanacBasePage() {

    private data class Data(val entry: AlmanacEntry, val drawing: AvatarDrawing, val bubble: AvatarBubble?, val moods: Int, val sound: Pair<String, AlmanacSound>?,
                            val back: Back)

    private enum class Back { NONE, SHOW, STOP }

    private val number get() = AlmanacPages.number(arguments)
    private var portrait: AlmanacPortrait? = null
    private var button: LinearLayout? = null

    override val title get() = (loaded as? Data)?.entry?.name.orEmpty()
    override val parentRoute: NavRoute? get() = context?.let { AlmanacPages.list(it) }
    override val scrollKey get() = number.toString()
    override val bottomRoom = 24

    override fun load(context: Context): Any? {
        val entry = AlmanacStore.index(context).entry(number) ?: return null
        val character: AlmanacCharacter? = AlmanacStore.character(context, number)
        return Data(entry, character?.normal ?: entry.look, character?.bubble, character?.moods?.size ?: 0, character?.mainSound, backOf(context))
    }

    private fun backOf(context: Context): Back = when {
        !T3Store(context).signedIn -> Back.NONE
        AlmanacStore.back(context)?.number == number -> Back.STOP
        AlmanacPages.current(context, AlmanacStore.index(context).characters) == number -> Back.NONE
        else -> Back.SHOW
    }

    private var asking = false

    private fun bringBack(on: Boolean) {
        if (asking) return
        asking = true
        val app = requireContext().applicationContext
        AlmanacSync.bringBack(app, number.takeIf { on }) { failure ->
            asking = false
            if (failure != null) app.showToast(T3Rename.words(app, failure, null))
            if (view != null) reload()
        }
    }

    private fun wideRow(view: View) = rows.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = 4.dpToPx()
        marginStart = -SIDE_DP.dpToPx()
        marginEnd = -SIDE_DP.dpToPx()
    })

    private val heard: () -> Unit = { drawButton() }

    override fun onResume() {
        super.onResume()
        (loaded as? Data)?.sound?.let { T3Sound.watch(AlmanacPages.soundKey(number, it.first), heard) }
        portrait?.running = true
        drawButton()
    }

    override fun onPause() {
        portrait?.running = false
        T3Sound.unwatch(heard)
        super.onPause()
    }

    override fun onDestroyView() {
        portrait = null
        button = null
        super.onDestroyView()
    }

    private fun held(view: View) = view.setOnLongClickListener {
        it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        Nav.open(this, settingsRoute)
        true
    }

    override fun ownHeader(): View {
        val context = requireContext()
        return AlmanacNumber(context, number.toString(), HEAD_PIXEL_DP, AlmanacInk(context).accent).apply {
            contentDescription = number.toString()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END).apply {
                marginEnd = SIDE_DP.dpToPx()
                bottomMargin = 10.dpToPx()
            }
            held(this)
        }
    }

    override fun render() {
        portrait = null
        button = null
        val data = loaded as? Data ?: return
        val context = requireContext()
        val look = AlmanacInk(context)
        val screen = resources.displayMetrics
        val side = minOf(screen.widthPixels - 2 * SIDE_DP.dpToPx(), (screen.heightPixels * PICTURE_SHARE).toInt())
        rows.setPadding(SIDE_DP.dpToPx(), 0, SIDE_DP.dpToPx(), 0)
        rows.addView(AlmanacPortrait(context, side, moves = true).apply {
            show(data.drawing, data.bubble)
            contentDescription = data.entry.name
            portrait = this
            running = isResumed
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        rows.addView(TitleText(context, null, 0, R.style.TextLarge).apply {
            text = data.entry.name
            textSize = Style.TEXT_LARGE
            setTextColor(look.ink)
            held(this)
        }, wide(10))
        if (data.entry.what.isNotBlank()) rows.addView(line(data.entry.what, Style.TEXT_BODY, look.accent), wide(0))
        rows.addView(line(AlmanacPages.date(data.entry.date), Style.TEXT_SMALL, look.ink).apply { alpha = 0.6f }, wide(2))
        data.entry.about?.let { rows.addView(line(it, Style.TEXT_BODY, look.ink), wide(8)) }
        data.sound?.let { (mood, sound) ->
            rows.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER
                minimumHeight = 48.dpToPx()
                background = GradientDrawable().apply { cornerRadius = Style.radiusSmall; setColor(look.accent) }
                addView(View(context), LinearLayout.LayoutParams(18.dpToPx(), 18.dpToPx()).apply { marginEnd = 10.dpToPx() })
                addView(line("", Style.TEXT_BODY, look.onAccent).apply { setShadowLayer(0f, 0f, 0f, 0) })
                setOnClickListener { AlmanacPages.play(context, number, mood, sound) }
                button = this
            }, wide(12))
            drawButton()
            if (isResumed) T3Sound.watch(AlmanacPages.soundKey(number, mood), heard)
        }
        if (data.moods > 0) wideRow(row(getString(R.string.almanac_moods), StatIcons.MOOD, look.accent, data.moods.toString()) {
            Nav.open(this, AlmanacPages.moods(number, data.entry.name))
        })
        if (data.back != Back.NONE) wideRow(row(getString(if (data.back == Back.SHOW) R.string.almanac_show_today else R.string.almanac_stop_showing), StatIcons.HOME, look.accent, null) {
            bringBack(data.back == Back.SHOW)
        })
    }

    private fun drawButton() {
        val button = button ?: return
        val mood = (loaded as? Data)?.sound?.first ?: return
        val look = AlmanacInk(button.context)
        val phase = T3Sound.of(AlmanacPages.soundKey(number, mood)).phase
        val on = phase == T3Sound.Phase.PLAYING || phase == T3Sound.Phase.LOADING
        button.getChildAt(0).background = StatIcons.drawable(if (on) StatIcons.PAUSE else FolderIcons.PLAY, look.onAccent, 18.dpToPx(), liftDark = false)
        (button.getChildAt(1) as TextView).setText(when {
            on -> R.string.almanac_stop
            phase == T3Sound.Phase.FAILED -> R.string.almanac_sound_failed
            else -> R.string.almanac_play
        })
    }

    private fun line(text: String, sp: Float, color: Int) = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = sp
        setTextColor(color)
    }

    private fun wide(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top.dpToPx() }

    private companion object {
        const val SIDE_DP = 24
        const val HEAD_PIXEL_DP = 2f
        const val PICTURE_SHARE = 0.42f
    }
}

class AlmanacMoodsFragment : AlmanacBasePage() {

    private data class Data(val name: String, val character: AlmanacCharacter, val moods: List<AlmanacMood>)

    private val number get() = AlmanacPages.number(arguments)
    private val cells = HashMap<String, AlmanacMoodCell>()

    override val title get() = getString(R.string.almanac_moods)
    override val headerEnd: String? get() = (loaded as? Data)?.name
    override val parentRoute: NavRoute? get() = AlmanacPages.character(number)

    override fun load(context: Context): Any? {
        val index = AlmanacStore.index(context)
        val character = AlmanacStore.character(context, number) ?: return null
        return Data(index.entry(number)?.name ?: character.name, character, AlmanacRules.moods(character, index.moods))
    }

    private val heard: () -> Unit = {
        cells.forEach { (mood, cell) ->
            val phase = T3Sound.of(AlmanacPages.soundKey(number, mood)).phase
            cell.playing = phase == T3Sound.Phase.PLAYING || phase == T3Sound.Phase.LOADING
        }
    }

    override fun onPause() {
        T3Sound.unwatch(heard)
        super.onPause()
    }

    override fun onDestroyView() {
        cells.clear()
        super.onDestroyView()
    }

    private fun tap(cell: AlmanacMoodCell, mood: String, sound: AlmanacSound?) {
        cell.move()
        sound ?: return
        T3Sound.watch(AlmanacPages.soundKey(number, mood), heard)
        AlmanacPages.play(requireContext(), number, mood, sound)
    }

    override fun render() {
        steps.clear()
        cells.clear()
        val data = loaded as? Data ?: return
        val context = requireContext()
        val gap = GAP_DP.dpToPx()
        val side = SIDE_DP.dpToPx()
        val width = (resources.displayMetrics.widthPixels - side * 2 - gap * (COLUMNS - 1)) / COLUMNS
        data.moods.chunked(COLUMNS).forEach { group ->
            steps.add {
                val made = group.map { mood ->
                    val sound = data.character.soundOf(mood.name)
                    AlmanacMoodCell(context, mood.label, data.character.moods.getValue(mood.name), sound != null).apply {
                        setOnClickListener { tap(this, mood.name, sound) }
                        cells[mood.name] = this
                    }
                }
                val lines = made.maxOf { it.linesAt(width) }
                rows.addView(LinearLayout(context).apply {
                    setPadding(side, 0, side, gap)
                    made.forEachIndexed { i, cell ->
                        cell.lines = lines
                        addView(cell, LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = gap })
                    }
                })
            }
        }
        steps.add { heard() }
        buildRows()
    }

    private companion object {
        const val COLUMNS = 2
        const val SIDE_DP = 14
        const val GAP_DP = 8
    }
}

internal class AlmanacNumber(context: Context, private val text: String, pixelDp: Float, color: Int) : View(context) {

    private val pixel = pixelDp * resources.displayMetrics.density
    private val paint = android.graphics.Paint().apply { isAntiAlias = false; this.color = color }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension((PixelMoneyView.width(text, pixel) + pixel).toInt(), (PixelMoneyView.height(pixel) + pixel).toInt())

    override fun onDraw(canvas: android.graphics.Canvas) = PixelMoneyView.draw(canvas, text, 0f, 0f, pixel, paint)
}
