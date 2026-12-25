package app.olauncher.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.Arrangement
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Formats
import app.olauncher.helper.Lists
import app.olauncher.helper.StatInfo
import app.olauncher.helper.StatSettings
import app.olauncher.helper.Steps
import app.olauncher.helper.allStats
import app.olauncher.helper.dpToPx

/**
 * A stat's own settings page, Settings › Stats › the stat (what the stat editor was): its name and
 * question, colour, check-in options, faces (invert, scale, labels, summary sentences), whether it's in
 * the Stats list, its page's hidden cards, and Delete; first, any setting that belongs to it alone ([ownRows]:
 * the step goal on Exercise's, the Mac's VLC time on Libido's). The Lockdown stat has none of this: its
 * settings are Lockdown's ([Routes.statSettings] goes there). Changes are saved as they're made (text a moment
 * after typing stops, and when the page goes). [NEW] is a stat being made: nothing's saved until Add.
 */
internal class StatSettingsPage(private val page: SettingsFragment) {

    companion object {
        /** The stat id for a new stat */
        const val NEW = "new"

        /** Darker than this makes lines hard to see on the dark theme */
        private const val MIN_BRIGHTNESS = 0.2f
        private const val SAVE_DELAY = 600L
    }

    /** What's on the page, saved to the stat as it changes */
    private class Draft(
        val id: String, var name: String, var question: String, val hsv: FloatArray, var inverted: Boolean, var daily: Boolean,
        var medicine: Boolean, var nextDay: Boolean, var scale: Int, val labels: MutableMap<Int, String>, val phrases: MutableMap<Int, String>,
    ) {
        var dirty = false
        val color get() = Color.HSVToColor(hsv)
    }

    private var draft: Draft? = null
    private val context: Context get() = page.requireContext()
    private val save = Runnable { flush() }

    /** The stat's page title */
    fun title(id: String): String {
        if (id == NEW) return context.getString(R.string.stat_settings_new)
        if (id == MoodStore.SUPPLEMENTS) return context.getString(R.string.supplements)
        return draftFor(id)?.name?.takeIf { it.isNotBlank() } ?: stat(id)?.name ?: context.getString(R.string.stats_title)
    }

    /** The stat's icon and colour for the header */
    fun icon(id: String): String? = when (id) {
        NEW -> null
        MoodStore.SUPPLEMENTS -> StatIcons.TABLET
        else -> stat(id)?.let { StatIcons.forStat(it) }
    }

    fun color(id: String): Int? = when (id) {
        MoodStore.SUPPLEMENTS -> MoodStore.SUPPLEMENTS_COLOR
        else -> draftFor(id)?.color ?: stat(id)?.color
    }

    private fun stat(id: String) = context.allStats(MoodStore(context).load()).firstOrNull { it.id == id }

    /** The draft for [id], made from the saved stat when it's another one (saving the last one first) */
    private fun draftFor(id: String): Draft? {
        draft?.let { if (it.id == id) return it }
        flush()
        val data = MoodStore(context).load()
        val builtIn = id == MoodStore.MOOD || id == MoodStore.USAGE
        val stat = data.stat(id)
        if (id != NEW && !builtIn && stat == null) {
            draft = null
            return null
        }
        val hsv = FloatArray(3)
        Color.colorToHSV(if (id == NEW) MoodStore.NEW_STAT_COLORS[data.stats.size % MoodStore.NEW_STAT_COLORS.size] else data.colorOf(id), hsv)
        hsv[2] = hsv[2].coerceAtLeast(MIN_BRIGHTNESS)
        val scale = stat?.scale ?: 5
        val labels = mutableMapOf<Int, String>()
        stat?.labels?.forEachIndexed { i, label -> labels[MoodStore.facesFor(scale)[i]] = label }
        val phrases = mutableMapOf<Int, String>()
        stat?.phrases?.forEachIndexed { i, phrase -> phrases[MoodStore.facesFor(scale)[i]] = phrase }
        return Draft(id, stat?.name.orEmpty(), if (id == MoodStore.MOOD) data.moodQuestion else stat?.question.orEmpty(), hsv,
            id != NEW && data.isInverted(id), stat?.daily ?: true, stat?.medicine ?: false, stat?.nextDay ?: false, scale, labels, phrases)
            .also { draft = it }
    }

    /** Saves what's changed on the page, if anything (not for a new stat, which waits for Add) */
    fun flush() {
        page.main.removeCallbacks(save)
        val d = draft ?: return
        if (!d.dirty || d.id == NEW) return
        d.dirty = false
        val store = MoodStore(context)
        val faces = MoodStore.facesFor(d.scale)
        when (d.id) {
            MoodStore.MOOD, MoodStore.USAGE -> store.editBuiltIn(d.id, d.color, d.question, d.inverted)
            else -> {
                val old = store.load().stat(d.id) ?: return
                // An emptied name keeps the old one
                val name = MoodStore.sanitizeName(d.name).ifEmpty { old.name }
                store.editStat(d.id, name, d.color, d.daily, d.question, faces.map { d.labels[it].orEmpty() }, d.inverted,
                    faces.map { d.phrases[it].orEmpty() }, d.medicine, d.nextDay)
            }
        }
    }

    /** Forgets the draft (the stat's gone, or the page left it) */
    fun forget() {
        flush()
        draft = null
    }

    /** A change that's saved a moment later (typing, dragging the colour) */
    private fun changedLater(d: Draft) {
        d.dirty = true
        page.main.removeCallbacks(save)
        page.main.postDelayed(save, SAVE_DELAY)
    }

    /** A change that's saved now, and the page built again (a switch: other rows depend on it) */
    private fun changedNow(d: Draft) {
        d.dirty = true
        flush()
        page.render()
    }

    // --- The page ---

    fun rows(id: String): SettingsBaseFragment.Rows {
        if (id == MoodStore.SUPPLEMENTS) return listRows(id) + hiddenCards(Arrangement.SUPPLEMENTS_PAGE)
        val d = draftFor(id) ?: return SettingsBaseFragment.Rows(page.noneRow("none"))
        if (Lists.on(context)) return plainRows(id, d)
        val builtIn = id == MoodStore.MOOD || id == MoodStore.USAGE
        val isNew = id == NEW
        val custom = !builtIn
        val items = mutableListOf<SettingItem?>()
        var addButton: TextView? = null
        if (custom) items += SettingView(field(R.string.stat_name, d.name, null, MoodStore.MAX_NAME_LENGTH, InputType.TYPE_TEXT_FLAG_CAP_WORDS, kept("name", isNew)) {
            d.name = it
            addButton?.isEnabled = MoodStore.sanitizeName(it).isNotEmpty()
            addButton?.alpha = if (MoodStore.sanitizeName(it).isNotEmpty()) 1f else 0.4f
            if (!isNew) changedLater(d)
        }, "name")
        if (id != MoodStore.USAGE) items += SettingView(field(R.string.stat_display_text, d.question,
            context.getString(if (id == MoodStore.MOOD && MoodStore(context).load().dailyStats.isEmpty()) R.string.how_are_you_feeling else R.string.how_was_today),
            null, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, kept("question", isNew)) {
            d.question = it
            if (!isNew) changedLater(d)
        }, "question")

        if (!isNew) stat(id)?.let { items += ownRows(it) }

        // Colour
        items += SettingLabel("")
        items += page.row("colour", context.getString(R.string.stat_colour), R.string.info_stat_colour)
        items += SettingView(colourPicker(d) { if (!isNew) changedLater(d) }, "colourWheel")

        // Check-in
        if (custom) {
            items += SettingLabel(context.getString(R.string.stat_daily_check))
            items += page.switch("daily", context.getString(R.string.stat_include_daily), R.string.info_stat_daily, d.daily) { d.daily = it; changedNow(d) }
            items += page.switch("medicine", context.getString(R.string.stat_medicine), R.string.stat_medicine_hint, d.medicine) { d.medicine = it; changedNow(d) }
            items += page.switch("nextDay", context.getString(R.string.stat_next_day), R.string.stat_next_day_hint, d.nextDay, level = 1, enabled = d.medicine) {
                d.nextDay = it
                changedNow(d)
            }
        }

        // Faces
        items += SettingLabel(context.getString(R.string.stat_faces))
        items += page.switch("invert", context.getString(R.string.stat_invert), R.string.stat_invert_hint, d.inverted) { d.inverted = it; changedNow(d) }
        if (custom) {
            items += page.row("scale", context.getString(R.string.stat_scale), R.string.info_stat_scale,
                value = context.getString(R.string.out_of, d.scale), enabled = isNew)
            if (isNew) items += SettingView(scales(d), "scales")
            items += SettingLabel("")
            items += page.row("labels", context.getString(R.string.stat_labels), R.string.info_stat_labels)
            items += SettingView(faceTexts(d, d.labels, null, kept("label", isNew)) { if (!isNew) changedLater(d) }, "labelBoxes")
            items += SettingView(buttons(listOf(
                context.getString(R.string.stat_default_labels) to {
                    val words = context.resources.getStringArray(R.array.mood_names)
                    MoodStore.facesFor(d.scale).zip(rowFaces(d)).forEach { (place, face) -> d.labels[place] = words[face] }
                    if (isNew) page.render() else changedNow(d)
                },
                context.getString(R.string.clear) to {
                    d.labels.clear()
                    if (isNew) page.render() else changedNow(d)
                },
            )), "labelButtons")
            items += SettingLabel("")
            items += page.row("phrases", context.getString(R.string.stat_summary_sentences), R.string.stat_phrases_hint)
            items += SettingView(faceTexts(d, d.phrases, MoodStore.MAX_PHRASE_LENGTH, kept("phrase", isNew)) { if (!isNew) changedLater(d) }, "phraseBoxes")
            items += SettingView(buttons(listOf(context.getString(R.string.clear) to {
                d.phrases.clear()
                if (isNew) page.render() else changedNow(d)
            })), "phraseButtons")
        }

        if (isNew) {
            items += SettingLabel("")
            val add = Sheet.pillButton(context, R.string.add, boxed = true) { add(d) }
            val ok = MoodStore.sanitizeName(d.name).isNotEmpty()
            add.isEnabled = ok
            add.alpha = if (ok) 1f else 0.4f
            addButton = add
            items += SettingView(add, "add")
            return SettingsBaseFragment.Rows(items)
        }

        var rows = SettingsBaseFragment.Rows(items) + listRows(id) + hiddenCards(stat(id)?.let { Arrangement.statPage(it.kind.name) })
        if (custom) rows += SettingsBaseFragment.Rows(
            SettingLabel(""),
            page.row("delete", context.getString(R.string.stat_delete), R.string.info_stat_delete, danger = true) { delete(id) },
        )
        return rows
    }

    private fun restoreTexts(app: Context, d: Draft, labels: Boolean) {
        val store = MoodStore(app)
        val now = store.load().stat(d.id) ?: return
        val texts = MoodStore.facesFor(d.scale).map { (if (labels) d.labels else d.phrases)[it].orEmpty() }
        store.editStat(now.id, now.name, now.color, now.daily, now.question, if (labels) texts else now.labels, now.inverted,
            if (labels) now.phrases else texts, now.medicine, now.nextDay)
    }

    private fun plainRows(id: String, d: Draft): SettingsBaseFragment.Rows {
        val builtIn = id == MoodStore.MOOD || id == MoodStore.USAGE
        val isNew = id == NEW
        fun now() = if (isNew) page.render() else changedNow(d)
        fun text(key: String, title: String, about: String, value: String, hint: String?, most: Int?, kept: String, mark: View? = null, type: Int = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                 onText: (String) -> Unit) = page.textRow(TextRow(key, title, value, about, mark = mark, hint = hint, maxLength = most, type = type, kept = kept(kept, isNew), saves = !isNew) {
            onText(it)
            d.dirty = true
            flush()
        })
        val items = mutableListOf<SettingItem?>()
        val add = if (!isNew) null else Sheet.pillButton(context, R.string.add, boxed = true) { add(d) }
        fun ready() {
            val ok = MoodStore.sanitizeName(d.name).isNotEmpty()
            add?.isEnabled = ok
            add?.alpha = if (ok) 1f else 0.4f
        }
        ready()
        if (!builtIn) items += text("name", context.getString(R.string.stat_name), context.getString(R.string.info_item_name), d.name, null, MoodStore.MAX_NAME_LENGTH, "name",
            type = InputType.TYPE_TEXT_FLAG_CAP_WORDS) { d.name = it; ready() }
        if (id != MoodStore.USAGE) items += text("question", context.getString(R.string.stat_display_text), "", d.question,
            context.getString(if (id == MoodStore.MOOD && MoodStore(context).load().dailyStats.isEmpty()) R.string.how_are_you_feeling else R.string.how_was_today), null, "question") { d.question = it }
        if (!isNew) stat(id)?.let { items += ownRows(it) }
        items += page.row("colour", context.getString(R.string.stat_colour), R.string.info_stat_colour).copy(control = Control.Colour(d.color) { c ->
            Color.colorToHSV(c, d.hsv)
            d.hsv[2] = d.hsv[2].coerceAtLeast(MIN_BRIGHTNESS)
            now()
        })
        if (!builtIn) {
            items += page.switch("daily", context.getString(R.string.stat_include_daily), R.string.info_stat_daily, d.daily) { d.daily = it; now() }
            items += page.switch("medicine", context.getString(R.string.stat_medicine), R.string.stat_medicine_hint, d.medicine) { d.medicine = it; now() }
            items += page.switch("nextDay", context.getString(R.string.stat_next_day), R.string.stat_next_day_hint, d.nextDay, level = 1, enabled = d.medicine) { d.nextDay = it; now() }
        }
        items += page.switch("invert", context.getString(R.string.stat_invert), R.string.stat_invert_hint, d.inverted) { d.inverted = it; now() }
        if (!builtIn) {
            items += page.picked(page.row("scale", context.getString(R.string.stat_scale), R.string.info_stat_scale, value = context.getString(R.string.out_of, d.scale), enabled = isNew),
                MoodStore.SCALES.map { context.getString(R.string.out_of, it) }, MoodStore.SCALES.indexOf(d.scale)) { d.scale = MoodStore.SCALES[it]; page.render() }
            val words = context.resources.getStringArray(R.array.mood_names)
            val faces = rowFaces(d)
            val levels = if (d.medicine) null else Faces.levels(context)
            fun faceRows(name: String, texts: MutableMap<Int, String>, about: Int, most: Int?) = MoodStore.facesFor(d.scale).zip(faces).map { (place, face) ->
                val mark = PixelFaceView(context).apply {
                    mood = face
                    color = PixelFaceView.faceColor(context, face, faces, d.medicine)
                    wear(levels)
                }
                text("$name.$place", words[face], context.getString(about), texts[place].orEmpty(), null, most, "$name|$place", mark) { texts[place] = it }
            }
            fun replace(texts: MutableMap<Int, String>, done: Int, with: Map<Int, String> = emptyMap()) {
                val before = texts.toMap()
                texts.clear()
                texts.putAll(with)
                now()
                val app = context.applicationContext
                page.undoBar(context.getString(done)) {
                    texts.clear()
                    texts.putAll(before)
                    val here = page.isAdded && page.view != null
                    if (here && (isNew || draft === d)) return@undoBar now()
                    if (isNew) return@undoBar
                    if (here) flush()
                    restoreTexts(app, d, texts === d.labels)
                    if (here) {
                        draft = null
                        page.render()
                    }
                }
            }
            items += page.row("labels", context.getString(R.string.stat_labels), R.string.info_stat_labels)
            items += faceRows("label", d.labels, R.string.info_stat_labels, null)
            items += page.row("labelsDefault", context.getString(R.string.settings_labels_default), R.string.info_stat_labels, level = 1) {
                replace(d.labels, R.string.settings_labels_default, MoodStore.facesFor(d.scale).zip(faces).associate { (place, face) -> place to words[face] })
            }
            items += page.row("labelsClear", context.getString(R.string.settings_labels_clear), R.string.info_stat_labels, level = 1, enabled = d.labels.values.any { it.isNotBlank() }) {
                replace(d.labels, R.string.settings_labels_cleared)
            }
            items += page.row("phrases", context.getString(R.string.stat_summary_sentences), R.string.stat_phrases_hint)
            items += faceRows("phrase", d.phrases, R.string.stat_phrases_hint, MoodStore.MAX_PHRASE_LENGTH)
            items += page.row("phrasesClear", context.getString(R.string.settings_sentences_clear), R.string.stat_phrases_hint, level = 1, enabled = d.phrases.values.any { it.isNotBlank() }) {
                replace(d.phrases, R.string.settings_sentences_cleared)
            }
        }
        if (add != null) return SettingsBaseFragment.Rows(items + SettingView(add, "add"))
        return SettingsBaseFragment.Rows(items) + listRows(id) + hiddenCards(stat(id)?.let { Arrangement.statPage(it.kind.name) }) +
            (if (builtIn) SettingsBaseFragment.Rows() else SettingsBaseFragment.Rows(page.row("delete", context.getString(R.string.stat_delete), R.string.info_stat_delete, danger = true) { delete(id) }))
    }

    /**
     * The settings that belong to [stat] alone ([StatSettings.ownKeys]), kept under their old keys and prefs:
     * the step goal (was in Settings › Stats) and the Mac's VLC time as porn (was in Settings › Stats)
     */
    fun ownRows(stat: StatInfo): List<SettingItem> {
        val steps = Steps.hasSensor(context) || Steps.days(context).isNotEmpty()
        val mac = DeviceTime.updated(context, DeviceTime.Device.MAC) > 0
        return StatSettings.ownKeys(stat.kind, steps, mac).map { key ->
            when (key) {
                StatSettings.STEP_GOAL -> stepGoalRow()
                else -> page.switch(StatSettings.PORN_FROM_MAC, context.getString(R.string.porn_from_mac), R.string.info_porn_from_mac,
                    DeviceTime.pornOn(context)) {
                    DeviceTime.setPornOn(context, it)
                    page.render()
                }
            }
        }
    }

    /** The day's step goal, picked from a few (and the one set, if it's another) */
    private fun stepGoalRow(): SettingRow {
        val goals = (listOf(5_000, 6_000, 8_000, 10_000, 12_000, 15_000) + Steps.goal(context)).distinct().sorted()
        fun steps(n: Int) = String.format(java.util.Locale.getDefault(), "%,d", n)
        return page.numbered(page.row(StatSettings.STEP_GOAL, context.getString(R.string.step_goal), R.string.info_step_goal, value = if (Lists.on(context)) Formats.count(Steps.goal(context)) else steps(Steps.goal(context))) {
            page.choose(context.getString(R.string.step_goal), goals.map { steps(it) }, goals.indexOf(Steps.goal(context))) {
                Steps.setGoal(context, goals[it])
                page.render()
            }
        }, Steps.goal(context), 1000, 50_000) {
            Steps.setGoal(context, it)
            page.render()
        }
    }

    /** Whether it's shown in the Stats list */
    private fun listRows(id: String): SettingsBaseFragment.Rows {
        val hidden = Arrangement.hidden(context, Arrangement.STATS_LIST)
        return SettingsBaseFragment.Rows(
            SettingLabel(context.getString(R.string.stats_title)),
            page.switch("inList", context.getString(R.string.stat_in_list), R.string.info_stat_in_list, id !in hidden) { on ->
                Arrangement.setHidden(context, Arrangement.STATS_LIST, if (on) hidden - id else hidden + id)
                page.render()
            },
        )
    }

    /** The hidden cards of the stat's kind of page ([name]), each turned back on here */
    private fun hiddenCards(name: String?): SettingsBaseFragment.Rows {
        name ?: return SettingsBaseFragment.Rows()
        val hidden = Arrangement.hidden(context, name).sorted()
        if (hidden.isEmpty()) return SettingsBaseFragment.Rows()
        if (Lists.on(context)) return SettingsBaseFragment.Rows(listOf(SettingLabel(context.getString(R.string.stat_hidden_cards))) + page.grouped(hidden.map { key ->
            SettingRow("card:$key", key.substringBefore('#'), context.getString(R.string.info_hidden_card), control = Control.Switch(false, inPlace = true) { on ->
                val now = Arrangement.hidden(context, name)
                Arrangement.setHidden(context, name, if (on) now - key else now + key)
            })
        }))
        return SettingsBaseFragment.Rows(listOf(SettingLabel(context.getString(R.string.stat_hidden_cards))) + hidden.map { key ->
            page.switch("card:$key", key.substringBefore('#'), R.string.info_hidden_card, false) {
                Arrangement.setHidden(context, name, Arrangement.hidden(context, name) - key)
                page.render()
            }
        })
    }

    private fun add(d: Draft) {
        val name = MoodStore.sanitizeName(d.name)
        if (name.isEmpty()) return
        val faces = MoodStore.facesFor(d.scale)
        val added = MoodStore(context).addStat(name, d.color, d.daily, d.scale, d.question, faces.map { d.labels[it].orEmpty() }, d.inverted,
            faces.map { d.phrases[it].orEmpty() }, d.medicine, d.nextDay)
        draft = null
        page.showStat(added.id)
    }

    private fun delete(id: String) {
        val stat = MoodStore(context).load().stat(id) ?: return
        Sheet.confirmDelete(context, context.getString(R.string.delete_what, stat.name), context.getString(R.string.stat_delete_detail)) {
            page.main.removeCallbacks(save)
            draft = null
            MoodStore(context).deleteStat(id)
            page.statDeleted()
        }
    }

    // --- Views ---

    /** [title] over a box holding [text]; [onChange] as it's typed */
    private fun field(title: Int, text: String, hint: String?, maxLength: Int?, capitals: Int, kept: String?, onChange: (String) -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(4.dpToPx(), 10.dpToPx(), 4.dpToPx(), 12.dpToPx())
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            setText(title)
            textSize = Style.TEXT_SMALL
            setTextColor(page.faint(170))
            updatePadding(bottom = 6.dpToPx())
        })
        addView(textBox(text, maxLength, capitals, kept, onChange).apply { this.hint = hint },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun kept(name: String, isNew: Boolean) = "stat.new|$name".takeIf { isNew }

    private fun textBox(text: String, maxLength: Int?, capitals: Int, kept: String?, onChange: (String) -> Unit) = EditText(context).apply {
        textSize = Style.TEXT_BODY
        inputType = InputType.TYPE_CLASS_TEXT or capitals
        imeOptions = EditorInfo.IME_ACTION_DONE
        isSingleLine = true
        if (maxLength != null) filters = arrayOf(InputFilter.LengthFilter(maxLength))
        setTextColor(page.ink)
        setHintTextColor(page.faint(110))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        setText(text)
        Sheet.box(this)
        setPadding(12.dpToPx(), 10.dpToPx(), 12.dpToPx(), 10.dpToPx())
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = onChange(s?.toString().orEmpty())
        })
        if (kept != null) KeptText.bind(this, kept)
    }

    /** The colour wheel (hue and saturation), a swatch, and brightness under them */
    private fun colourPicker(d: Draft, onChange: () -> Unit): View {
        val swatch = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setStroke(2.dpToPx(), page.faint(128))
        }
        val wheel = ColorWheelView(context)
        fun show() {
            swatch.setColor(d.color)
            wheel.knobColor = d.color
        }
        wheel.setColor(d.hsv[0], d.hsv[1])
        scrollFriendly(wheel)
        wheel.onChange = { hue, saturation ->
            d.hsv[0] = hue
            d.hsv[1] = saturation
            show()
            onChange()
        }
        val brightness = SeekBar(context).apply {
            max = 100
            progress = ((d.hsv[2] - MIN_BRIGHTNESS) / (1 - MIN_BRIGHTNESS) * 100).toInt()
            contentDescription = context.getString(R.string.stat_brightness)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    d.hsv[2] = MIN_BRIGHTNESS + (1 - MIN_BRIGHTNESS) * progress / 100f
                    show()
                    onChange()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar) {}
                override fun onStopTrackingTouch(seekBar: SeekBar) {}
            })
        }
        show()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 12.dpToPx())
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(wheel, LinearLayout.LayoutParams(140.dpToPx(), 140.dpToPx()))
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER
                    addView(View(context).apply { background = swatch }, LinearLayout.LayoutParams(46.dpToPx(), 46.dpToPx()))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
            addView(brightness, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 12.dpToPx() })
        }
    }

    /**
     * On a long page the wheel mustn't grab a scroll that starts on it: it takes the finger only once it
     * moves sideways, stays still a moment, or taps; a drag up or down scrolls the page instead.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun scrollFriendly(wheel: ColorWheelView) {
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        var x0 = 0f
        var y0 = 0f
        var t0 = 0L
        var taking = false
        fun take(view: View, event: android.view.MotionEvent) {
            taking = true
            val down = android.view.MotionEvent.obtain(event).apply { action = android.view.MotionEvent.ACTION_DOWN }
            view.onTouchEvent(down)
            down.recycle()
        }
        wheel.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    x0 = event.x
                    y0 = event.y
                    t0 = event.eventTime
                    taking = false
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (!taking) {
                        val dx = Math.abs(event.x - x0)
                        val dy = Math.abs(event.y - y0)
                        if (dx > slop && dx > dy || event.eventTime - t0 > 200 && dy < slop) take(view, event)
                    }
                    if (taking) view.onTouchEvent(event) else true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (!taking) take(view, event)
                    view.onTouchEvent(event)
                }
                else -> if (taking) view.onTouchEvent(event) else true
            }
        }
    }

    /** The faces in the order they show, inverted or not */
    private fun rowFaces(d: Draft) = MoodStore.facesFor(d.scale).let { if (d.inverted) it.reversed() else it }

    /** A box per face for its label or sentence, kept by its place in the row so inverting doesn't move them */
    private fun faceTexts(d: Draft, texts: MutableMap<Int, String>, maxLength: Int?, kept: String?, onChange: () -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 4.dpToPx())
        val faces = rowFaces(d)
        val levels = if (d.medicine) null else Faces.levels(context)
        MoodStore.facesFor(d.scale).zip(faces).forEach { (place, face) ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(PixelFaceView(context).apply {
                    mood = face
                    color = PixelFaceView.faceColor(context, face, faces, d.medicine)
                    wear(levels)
                }, Faces.spot(levels != null, 24))
                addView(textBox(texts[place].orEmpty(), maxLength, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, kept?.let { "$it|$place" }) {
                    texts[place] = it
                    onChange()
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 10.dpToPx() })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 6.dpToPx() })
        }
    }

    /** Small buttons in a row, at the end */
    private fun buttons(actions: List<Pair<String, () -> Unit>>) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        setPadding(4.dpToPx(), 8.dpToPx(), 0, 10.dpToPx())
        actions.forEach { (label, run) -> addView(page.pill(label) { page.view?.findFocus()?.clearFocus(); run() }) }
    }

    /** The scales to pick from for a new stat */
    private fun scales(d: Draft) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 12.dpToPx())
        MoodStore.SCALES.forEach { option ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(4.dpToPx(), 8.dpToPx(), 4.dpToPx(), 8.dpToPx())
                setBackgroundResource(if (option == d.scale) R.drawable.bg_day_selected else R.drawable.rounded_box)
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    MoodStore.facesFor(option).forEach { face ->
                        addView(PixelFaceView(context).apply { mood = face }, LinearLayout.LayoutParams(13.dpToPx(), 13.dpToPx()).apply {
                            marginStart = 1.dpToPx()
                            marginEnd = 1.dpToPx()
                        })
                    }
                })
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = context.getString(R.string.out_of, option)
                    textSize = Style.TEXT_SMALL
                    gravity = Gravity.CENTER
                    setTextColor(page.ink)
                    updatePadding(top = 4.dpToPx())
                })
                setOnClickListener {
                    if (d.scale == option) return@setOnClickListener
                    d.scale = option
                    page.render()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = if (option == MoodStore.SCALES.last()) 0 else 6.dpToPx()
            })
        }
    }
}
