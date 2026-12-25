package app.olauncher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import app.olauncher.R
import app.olauncher.helper.FilePicking
import app.olauncher.helper.ListSearch
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast
import app.olauncher.tama.TamaExperiments
import app.olauncher.tama.TamaLog
import app.olauncher.tama.TamaNative
import app.olauncher.tama.TamaOptions
import app.olauncher.tama.TamaRules
import app.olauncher.tama.TamaSaves
import app.olauncher.tama.TamaSession
import app.olauncher.tama.TamaSnapshots
import app.olauncher.tama.TamaTheme
import app.olauncher.tama.TamaTimeText
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToLong

/** Tools' folders: its pages (each a [TamaToolPage]), Game settings (a link) and Stats' Internals */
internal fun tamaToolFolders(): List<Folder> = with(ProjectFolders) {
    listOf(
        custom("time", R.string.tama_tools_time, TamaToolIcons.TOOLS_TIME) { TamaTimeFragment() },
        custom("actions", R.string.tama_tools_actions, TamaToolIcons.TOOLS_ACTIONS) { TamaActionsFragment() },
        custom("stats", R.string.tama_stats, TamaToolIcons.TOOLS_STATS,
            children = listOf(custom("internals", R.string.tama_internals, TamaToolIcons.TOOLS_STATS) { TamaInternalsFragment() })) { TamaStatsFragment() },
        custom("saves", R.string.tama_tools_saves, TamaToolIcons.TOOLS_SAVES) { TamaSavesFragment() },
        custom("display", R.string.tama_tools_display, TamaToolIcons.TOOLS_DISPLAY) { TamaDisplayFragment() },
        link("game", R.string.tama_tools_game_settings, TamaToolIcons.TOOLS_GAME_SETTINGS) { f -> (f as? TamaToolsFragment)?.openGameSettings() },
        custom("log", R.string.tama_tools_log, TamaToolIcons.TOOLS_LOG) { TamaLogFragment() },
    )
}

/** Tama's hint on the Projects list: Play's, except that at more than 1× the speed ("60×") replaces the stage */
internal fun tamaProjectHint(context: Context): String? {
    val hint = tamaHint(context) ?: return null
    val speed = TamaOptions.speed(context)
    if (speed <= 1) return hint
    val hintKind = TamaSession.snapshot(context)?.hint
    return if (hintKind == TamaRules.Hint.STAGE || hintKind == TamaRules.Hint.EGG) context.getString(R.string.tama_speed_value, speed) else hint
}

/** A number or text from a standard text popup: [onSave] gets the text; it returns an error to show, or null when done */
internal fun TamaToolPage.askText(title: String, current: String, number: Boolean, onSave: (String) -> String?) {
    val context = requireContext()
    val field = EditText(context).apply {
        inputType = if (number) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        isSingleLine = true
        setText(current)
        setSelection(text.length)
    }
    liftMini(true)
    Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title).setView(field).showKeyboard()
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save) { _, _ -> onSave(field.text.toString().trim())?.let { context.showToast(it) } }
        .setOnDismissListener { liftMini(false) }
        .show()
}

/** A standard options popup; [onPick] gets the index. [keepOpen] keeps it open (each pick shows at once) */
internal fun TamaToolPage.askChoice(title: String, options: List<String>, chosen: Int, keepOpen: Boolean = false, onPick: (Int) -> Unit) {
    liftMini(true)
    Sheet(requireContext()).setMascot(Mascot.SETTINGS).setTitle(title)
        .setSingleChoiceItems(options.toTypedArray(), chosen) { dialog, i ->
            if (!keepOpen) dialog.dismiss()
            onPick(i)
        }
        .setOnDismissListener { liftMini(false) }
        .show()
}

/** The standard confirm popup */
internal fun TamaToolPage.confirm(title: Int, button: Int, destructive: Boolean, onYes: () -> Unit) {
    liftMini(true)
    Sheet(requireContext()).setMascot(Mascot.WARNING).setTitle(title)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(button) { _, _ -> onYes() }
        .setDestructive(destructive)
        .setOnDismissListener { liftMini(false) }
        .show()
}

// --- Time ---

/** Pause, Speed and the time skips (greyed while the pet is busy) */
class TamaTimeFragment : TamaToolPage() {
    override val defaultPath = "${TamaToolsFragment.PATH}/time"

    override fun items(): List<Item> {
        val context = requireContext()
        val blocked = TamaSession.blocked != null
        val busy = busyReason()
        val speed = TamaOptions.speed(context)
        fun skip(key: String, name: Int, icon: String, seconds: Double) = Item(key, getString(name), icon, busy, enabled = busy == null) {
            if (TamaNative.advance(seconds, true)) TamaLog.tool(context, getString(name))
            changed()
        }
        return listOf(
            Item("pause", getString(R.string.tama_pause), TamaToolIcons.TIME_PAUSE,
                if (blocked) getString(R.string.tama_why_save_error) else onOff(TamaNative.paused()), enabled = !blocked) {
                val on = !TamaNative.paused()
                TamaNative.setPaused(on)
                TamaLog.tool(context, getString(R.string.tama_pause), if (on) 1 else 0)
                changed()
            },
            Item("speed", getString(R.string.tama_speed), TamaToolIcons.TIME_SPEED, getString(R.string.tama_speed_value, speed)) {
                val speeds = TamaOptions.SPEEDS
                askChoice(getString(R.string.tama_speed), speeds.map { getString(R.string.tama_speed_value, it) }, speeds.indexOf(speed)) { i ->
                    TamaOptions.setSpeed(context, speeds[i])
                    TamaLog.tool(context, getString(R.string.tama_speed), speeds[i])
                    DataLists.changed()
                    tick()
                }
            },
            skip("10m", R.string.tama_plus_10m, TamaToolIcons.TIME_10M, 10 * 60.0),
            skip("1h", R.string.tama_plus_1h, TamaToolIcons.TIME_1H, 60 * 60.0),
            skip("1d", R.string.tama_plus_1d, TamaToolIcons.TIME_1D, 24 * 60 * 60.0),
        )
    }
}

// --- Actions ---

/** The simulator's pet controls: tap, the row flashes Done and the small screen shows the result; greyed with why not */
class TamaActionsFragment : TamaToolPage() {
    override val defaultPath = "${TamaToolsFragment.PATH}/actions"

    private class Def(val action: Int, val key: String, val name: Int, val icon: String)

    private val defs = listOf(
        Def(TamaNative.ACT_MEAL, "meal", R.string.tama_act_meal, TamaToolIcons.ACTION_MEAL),
        Def(TamaNative.ACT_SNACK, "snack", R.string.tama_act_snack, TamaToolIcons.ACTION_SNACK),
        Def(TamaNative.ACT_CLEAN, "clean", R.string.tama_act_clean, TamaToolIcons.ACTION_CLEAN),
        Def(TamaNative.ACT_MEDICINE, "medicine", R.string.tama_act_medicine, TamaToolIcons.ACTION_MEDICINE),
        Def(TamaNative.ACT_LAMP, "lamp", R.string.tama_act_lamp, TamaToolIcons.ACTION_LAMP),
        Def(TamaNative.ACT_PAT, "pat", R.string.tama_act_pat, TamaToolIcons.ACTION_PAT),
        Def(TamaNative.ACT_HUNGRY, "hungry", R.string.tama_act_hungry, TamaToolIcons.ACTION_HUNGRY),
        Def(TamaNative.ACT_UNHAPPY, "unhappy", R.string.tama_act_unhappy, TamaToolIcons.ACTION_UNHAPPY),
        Def(TamaNative.ACT_TIRED, "tired", R.string.tama_act_tired, TamaToolIcons.ACTION_TIRED),
        Def(TamaNative.ACT_SICK, "sick", R.string.tama_act_sick, TamaToolIcons.ACTION_SICK),
        Def(TamaNative.ACT_POO, "poo", R.string.tama_act_poo, TamaToolIcons.ACTION_POO),
        Def(TamaNative.ACT_EVOLVE, "evolve", R.string.tama_act_evolve, TamaToolIcons.ACTION_EVOLVE),
        Def(TamaNative.ACT_RANDOM, "random", R.string.tama_act_random, TamaToolIcons.ACTION_RANDOM),
        Def(TamaNative.ACT_RESTORE, "restore", R.string.tama_act_restore, TamaToolIcons.ACTION_RESTORE),
        Def(TamaNative.ACT_NEW_EGG, "new_egg", R.string.tama_act_new_egg, TamaToolIcons.ACTION_NEW_EGG),
        Def(TamaNative.ACT_UNLOCK, "unlock", R.string.tama_act_unlock, TamaToolIcons.ACTION_UNLOCK),
    )

    private val reasons by lazy { IntArray(TamaNative.actionCount()) }

    override fun items(): List<Item> {
        val blocked = TamaSession.blocked != null
        val fields = DoubleArray(TamaNative.petFieldCount())
        if (!blocked) {
            TamaNative.actionReasons(reasons)
            TamaNative.petFields(fields)
        }
        return defs.map { def ->
            val reason = when {
                def.action == TamaNative.ACT_NEW_EGG -> TamaNative.REASON_OK
                blocked -> -1
                else -> reasons[def.action]
            }
            val ok = reason == TamaNative.REASON_OK
            val hint = when {
                !ok -> reasonText(reason)
                def.action == TamaNative.ACT_LAMP -> onOff(fields[TamaNative.PET_LAMP_ON] != 0.0)
                else -> null
            }
            Item(def.key, getString(def.name), def.icon, hint, enabled = ok) { run(def) }
        }
    }

    private fun run(def: Def) {
        val context = requireContext()
        if (def.action == TamaNative.ACT_NEW_EGG) {
            confirm(R.string.tama_new_egg_confirm, R.string.tama_act_new_egg, destructive = true) {
                TamaSnapshots.take(context, getString(R.string.tama_before_new_egg))
                TamaLog.tool(context, getString(def.name))
                if (TamaSession.reset(context) == TamaSession.Result.NOT_SAVED) context.showToast(getString(R.string.tama_save_failed))
                if (view != null) afterNewPet()
            }
            return
        }
        if (TamaNative.action(def.action) != TamaNative.REASON_OK) return tick()
        TamaLog.tool(context, getString(def.name))
        changed()
        if (def.action != TamaNative.ACT_LAMP) flash(def.key)
    }

    private fun reasonText(reason: Int): String = getString(when (reason) {
        TamaNative.REASON_SETUP -> R.string.tama_why_setup
        TamaNative.REASON_BUSY -> R.string.tama_why_busy
        TamaNative.REASON_ENDED -> R.string.tama_why_ended
        TamaNative.REASON_NOT_HATCHED -> R.string.tama_why_not_hatched
        TamaNative.REASON_ASLEEP -> R.string.tama_why_asleep
        TamaNative.REASON_CLEANING -> R.string.tama_why_cleaning
        TamaNative.REASON_ALREADY_CLEAN -> R.string.tama_why_already_clean
        TamaNative.REASON_NOT_SICK -> R.string.tama_why_not_sick
        TamaNative.REASON_CARE_FIRST -> R.string.tama_why_care_first
        TamaNative.REASON_TOO_TIRED -> R.string.tama_why_too_tired
        TamaNative.REASON_SICK -> R.string.tama_why_sick
        TamaNative.REASON_NEEDS_CARE -> R.string.tama_why_needs_care
        TamaNative.REASON_COOLDOWN -> R.string.tama_why_cooldown
        TamaNative.REASON_ALREADY_HUNGRY -> R.string.tama_why_already_hungry
        TamaNative.REASON_ALREADY_UNHAPPY -> R.string.tama_why_already_unhappy
        TamaNative.REASON_ALREADY_TIRED -> R.string.tama_why_already_tired
        TamaNative.REASON_ALREADY_SICK -> R.string.tama_why_already_sick
        TamaNative.REASON_MAX_POO -> R.string.tama_why_max_poo
        TamaNative.REASON_FINAL_STAGE -> R.string.tama_why_final_stage
        TamaNative.REASON_NONE_LEFT -> R.string.tama_why_none_left
        TamaNative.REASON_ALL_UNLOCKED -> R.string.tama_why_all_unlocked
        -1 -> R.string.tama_why_save_error
        else -> R.string.tama_why_not_now
    })
}

// --- Stats ---

/** The simulator's character stats, editable: few-option ones in place or in an options popup, the rest in a text popup */
class TamaStatsFragment : TamaToolPage() {
    override val defaultPath = "${TamaToolsFragment.PATH}/stats"

    /** The stat table's stats by id (resources/stats/stats.json), in WORDING's order, with their labels */
    private val stats = listOf(
        1 to R.string.tama_stat_hunger, 2 to R.string.tama_stat_happiness, 3 to R.string.tama_stat_energy,
        4 to R.string.tama_stat_weight, 5 to R.string.tama_stat_training, 6 to R.string.tama_stat_points,
        11 to R.string.tama_stat_brains, 12 to R.string.tama_stat_style, 13 to R.string.tama_stat_kindness,
        7 to R.string.tama_stat_stress, 8 to R.string.tama_stat_lives, 9 to R.string.tama_stat_rep,
        10 to R.string.tama_stat_karma, 14 to R.string.tama_stat_fitness, 15 to R.string.tama_stat_charm,
    )
    private val known by lazy { (0 until TamaNative.statCount()).map { TamaNative.statId(it) }.toSet() }

    private val stageNames = listOf("Egg", "Baby", "Child", "Teen", "Adult", "Elder", "Geriatric")

    override fun items(): List<Item> {
        if (TamaSession.blocked != null) return emptyList()
        val f = DoubleArray(TamaNative.petFieldCount()).also { TamaNative.petFields(it) }
        val ended = f[TamaNative.PET_ENDED] != 0.0
        val icon = TamaToolIcons.TOOLS_STATS
        val out = ArrayList<Item>()
        fun fixed(key: String, name: Int, value: String) = Item(key, getString(name), icon, value)
        out += Item("name", getString(R.string.tama_stat_name), icon, TamaNative.petName()) { editName() }
        out += fixed("form", R.string.tama_stat_form, TamaRules.label(TamaNative.formName()))
        val stage = f[TamaNative.PET_STAGE].toInt()
        out += Item("stage", getString(R.string.tama_stage), icon, stageNames.getOrElse(stage) { stage.toString() }) {
            askChoice(getString(R.string.tama_stage), stageNames, stage) { i -> set(getString(R.string.tama_stage), i) { TamaNative.setPetField(TamaNative.PET_STAGE, i.toDouble()) } }
        }
        out += fixed("pet_id", R.string.tama_stat_pet_id, f[TamaNative.PET_ID].toLong().toString())
        out += Item("generation", getString(R.string.tama_stat_generation), icon, f[TamaNative.PET_GENERATION].toLong().toString()) {
            editNumber(getString(R.string.tama_stat_generation), f[TamaNative.PET_GENERATION], 1.0, 4294967295.0) { TamaNative.setPetField(TamaNative.PET_GENERATION, it) }
        }
        out += Item("stage_age", getString(R.string.tama_stat_stage_age), icon, TamaTimeText.duration(f[TamaNative.PET_STAGE_AGE])) { editAge(f[TamaNative.PET_STAGE_AGE]) }
        stats.filter { it.first in known }.forEach { (id, label) -> out += statItem(id, label) }
        out += fixed("care_mistakes", R.string.tama_stat_care_mistakes, f[TamaNative.PET_CARE_MISSES].toLong().toString())
        out += fixed("meals", R.string.tama_stat_meals, f[TamaNative.PET_MEALS].toLong().toString())
        out += fixed("snacks", R.string.tama_stat_snacks, f[TamaNative.PET_SNACKS].toLong().toString())
        out += fixed("next_stage", R.string.tama_stat_next_stage,
            if (ended || f[TamaNative.PET_NEXT_STAGE] < 0) getString(R.string.tama_next_ended) else TamaTimeText.duration(f[TamaNative.PET_NEXT_STAGE]))
        out += fixed("games", R.string.tama_stat_games, "${f[TamaNative.PET_GAMES_UNLOCKED].toLong()}/${f[TamaNative.PET_GAMES_TOTAL].toLong()}")
        val statuses = listOf(R.string.tama_status_healthy, R.string.tama_status_sleeping, R.string.tama_status_sick).map { getString(it) }
        val status = f[TamaNative.PET_STATUS].toInt()
        out += if (status == TamaNative.STATUS_ENDED) fixed("status", R.string.tama_stat_status, getString(R.string.tama_hint_ended))
        else Item("status", getString(R.string.tama_stat_status), icon, statuses.getOrElse(status) { "" }) {
            askChoice(getString(R.string.tama_stat_status), statuses, status) { i ->
                set(getString(R.string.tama_stat_status), i) { TamaNative.setPetField(TamaNative.PET_STATUS, i.toDouble()) }
            }
        }
        return out
    }

    private fun statItem(id: Int, label: Int): Item {
        val name = getString(label)
        val value = TamaNative.statById(id)
        val whole = value.roundToLong()
        val hint = when (id) {
            4 -> "$whole g"
            5 -> "$whole/100"
            6 -> "$whole P"
            8 -> "$whole/3"
            else -> whole.toString()
        }
        val range = DoubleArray(2).also { TamaNative.statRange(id, it) }
        return Item("stat$id", name, TamaToolIcons.TOOLS_STATS, hint) {
            if (id == 8) {
                // Lives: few options, cycled in place
                val next = if (whole >= range[1].toLong()) range[0] else (whole + 1).toDouble()
                set(name, next.toInt()) { TamaNative.setStat(id, next) }
            } else {
                editNumber(name, value, range[0], range[1].takeIf { it > range[0] } ?: Double.MAX_VALUE) { TamaNative.setStat(id, it) }
            }
        }
    }

    /** Applies a change; logged, saved and shown */
    private fun set(name: String, value: Int, apply: () -> Boolean): Boolean {
        val ok = apply()
        if (ok) {
            TamaLog.tool(requireContext(), name, value)
            changed()
        }
        return ok
    }

    private fun number(value: Double) = if (value == Math.floor(value) && kotlin.math.abs(value) < 1e15) value.toLong().toString() else String.format(Locale.ROOT, "%.1f", value)

    private fun editNumber(name: String, current: Double, min: Double, max: Double, apply: (Double) -> Boolean) {
        askText(name, number(current), number = true) { text ->
            val value = text.replace(',', '.').toDoubleOrNull() ?: return@askText getString(R.string.tama_bad_number)
            if (value < min || value > max) return@askText getString(R.string.tama_bad_range, number(min), if (max == Double.MAX_VALUE) "∞" else number(max))
            if (set(name, value.roundToLong().toInt()) { apply(value) }) null else getString(R.string.tama_bad_range, number(min), number(max))
        }
    }

    private fun editName() {
        val length = TamaNative.nameLength()
        askText(getString(R.string.tama_stat_name), TamaNative.petName(), number = false) { text ->
            val name = text.uppercase(Locale.ROOT)
            if (set(getString(R.string.tama_stat_name), 0) { TamaNative.setName(name) }) null else getString(R.string.tama_bad_name, length)
        }
    }

    private fun editAge(current: Double) {
        askText(getString(R.string.tama_stat_stage_age), TamaTimeText.duration(current), number = false) { text ->
            val seconds = TamaTimeText.parse(text) ?: return@askText getString(R.string.tama_bad_age)
            if (set(getString(R.string.tama_stat_stage_age), seconds.toInt()) { TamaNative.setPetField(TamaNative.PET_STAGE_AGE, seconds) }) null
            else getString(R.string.tama_bad_age)
        }
    }

}

// --- Internals ---

/** Every raw field of the live pet, by layer, read-only; saved fields marked ● (from Stats' hold menu) */
class TamaInternalsFragment : TamaToolPage() {
    override val defaultPath = "${TamaToolsFragment.PATH}/stats/internals"

    private enum class Show { ALL, SAVED, NOT_SAVED }

    private var show = Show.ALL
    private val values = HashMap<String, TextView>()

    private class Line(val layer: Int, val path: String, val value: String, val saved: Boolean)

    private fun lines(): List<Line> = if (TamaSession.blocked != null) emptyList() else TamaNative.internals().lineSequence().mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 4) null else Line(p[0].toIntOrNull() ?: 0, p[1], p[2], p[3] == "1")
    }.toList()

    private fun shown(line: Line) = when (show) {
        Show.ALL -> true
        Show.SAVED -> line.saved
        Show.NOT_SAVED -> !line.saved
    }

    private fun valueText(line: Line) = if (line.saved) "${line.value} ●" else line.value

    private val items = holdList<String>()

    override fun render() {
        val context = requireContext()
        values.clear()
        rows.addView(row(getString(R.string.tama_ram), "", ink, getString(R.string.tama_bytes, TamaNative.stateBytes())))
        rows.addView(row(getString(R.string.tama_save_size), "", ink, getString(R.string.tama_bytes, TamaNative.saveBytes())))
        val labels = listOf(R.string.tama_show_all, R.string.tama_show_saved, R.string.tama_show_not_saved).map { getString(it) }
        rows.addView(row(getString(R.string.tama_show_value, labels[show.ordinal]), TamaToolIcons.LOG_FILTER, ink, null, faded = true) {
            askChoice(getString(R.string.tama_show), labels, show.ordinal) { i ->
                show = Show.entries[i]
                rebuild()
            }
        })
        val layers = listOf(R.string.tama_layer_player, R.string.tama_layer_life, R.string.tama_layer_clock, R.string.tama_layer_now)
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rows.addView(list)
        items.attach(list, scroll)
        var layer = -1
        lines().filter(::shown).forEach { line ->
            if (line.layer != layer) {
                layer = line.layer
                list.addView(heading(getString(layers.getOrElse(layer) { layers[0] })))
            }
            val row = row(line.path, "", ink, valueText(line))
            list.addView(row)
            (row as? ViewGroup)?.let { g -> (g.getChildAt(g.childCount - 1) as? TextView)?.let { values[line.path] = it } }
            items.item(row, line.path, selectable = false, onHold = {})
        }
    }

    private fun heading(text: String) = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_SMALL
        setTextColor(ink)
        alpha = 0.6f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(24.dpToPx(), 18.dpToPx(), 24.dpToPx(), 4.dpToPx())
    }

    override fun tick() {
        if (view == null) return
        lines().forEach { line ->
            val view = values[line.path] ?: return@forEach
            val text = valueText(line)
            if (view.text.toString() != text) view.text = text
        }
    }
}

// --- Saves ---

/** Save now, the snapshots (newest first), Export, Import and Reset; Load, Import and Reset take a snapshot first */
class TamaSavesFragment : TamaToolPage() {
    override val defaultPath = "${TamaToolsFragment.PATH}/saves"

    private val exportFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val context = context?.applicationContext ?: return@registerForActivityResult
        uri ?: return@registerForActivityResult
        val bytes = TamaSession.export()
        val written = bytes != null && runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null
        }.getOrDefault(false)
        if (!written) context.showToast(getString(R.string.tama_export_failed))
    }

    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val context = context ?: return@registerForActivityResult
        uri ?: return@registerForActivityResult
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        val result = if (bytes == null) TamaSession.Result.NOT_A_SAVE else TamaSession.import(context, bytes)
        if (result == TamaSession.Result.NOT_A_SAVE) {
            context.showToast(getString(R.string.tama_import_failed))
            return@registerForActivityResult
        }
        if (result == TamaSession.Result.NOT_SAVED) context.showToast(getString(R.string.tama_save_failed))
        TamaLog.tool(context, getString(R.string.tama_import))
        afterNewPet()
    }

    private val held = holdList<String>()

    override fun render() {
        val context = requireContext()
        val blocked = TamaSession.blocked != null
        rows.addView(row(getString(R.string.tama_save_now), TamaToolIcons.SAVES_SAVE_NOW, ink, null, faded = true) {
            if (blocked) return@row
            if (TamaSnapshots.take(context) == null) context.showToast(getString(R.string.tama_save_failed))
            rebuild()
        })
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rows.addView(list)
        held.attach(list, scroll)
        TamaSnapshots.list(context).forEach { snap ->
            val row = row(snap.name, TamaToolIcons.TOOLS_SAVES, ink, TamaTimeText.duration(snap.ageSeconds))
            thumbnail(snap.id)?.let { (row as? ViewGroup)?.getChildAt(0)?.apply {
                background = it
                layoutParams = (layoutParams as LinearLayout.LayoutParams).apply { width = THUMB_W_DP.dpToPx(); height = THUMB_H_DP.dpToPx() }
            } }
            list.addView(row)
            val options = listOf(
                HoldList.Action(getString(R.string.tama_load)) { load(snap) },
                HoldList.Action(getString(R.string.rename)) { rename(snap) },
                HoldList.Action(getString(R.string.tama_delete)) { delete(snap) },
            )
            held.item(row, snap.id, label = snap.name, actions = options, selectable = false, onTap = {
                liftMini(true)
                Sheet(context).setTitle(snap.name)
                    .setItems(options.map { it.label }.toTypedArray()) { _, i -> options[i].run() }
                    .setOnDismissListener { liftMini(false) }
                    .show()
            })
        }
        rows.addView(row(getString(R.string.tama_export), TamaToolIcons.SAVES_EXPORT, ink,
            if (blocked) getString(R.string.tama_why_save_error) else null, faded = blocked) { if (!blocked) export() })
        rows.addView(row(getString(R.string.tama_import), TamaToolIcons.SAVES_IMPORT, ink, null) {
            confirm(R.string.tama_import_confirm, R.string.tama_import, destructive = false) {
                if (TamaSession.blocked == null) TamaSnapshots.take(context, getString(R.string.tama_before_import))
                FilePicking.active = true
                pickingFile = true
                importFile.launch(arrayOf("*/*"))
            }
        })
        rows.addView(row(getString(R.string.tama_reset), TamaToolIcons.SAVES_RESET, ink, null) {
            confirm(R.string.tama_reset_confirm, R.string.tama_reset, destructive = true) {
                if (TamaSession.blocked == null) TamaSnapshots.take(context, getString(R.string.tama_before_reset))
                TamaLog.tool(context, getString(R.string.tama_reset))
                if (TamaSession.reset(context) == TamaSession.Result.NOT_SAVED) context.showToast(getString(R.string.tama_save_failed))
                if (view != null) afterNewPet()
            }
        })
    }

    /** The pet's screen when the snapshot was taken, in the theme's colours */
    private fun thumbnail(id: String): BitmapDrawable? {
        val bits = TamaSnapshots.frame(requireContext(), id) ?: return null
        val w = TamaNative.width()
        val h = TamaNative.height()
        if (bits.size < w * h / 8) return null
        val pixels = IntArray(w * h)
        TamaTheme.current(requireContext()).colors(bits, w, h, pixels)
        val bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        return BitmapDrawable(resources, bitmap).apply { isFilterBitmap = false }
    }

    private fun load(snap: TamaSnapshots.Snapshot) {
        val context = requireContext()
        confirm(R.string.tama_load_confirm, R.string.tama_load, destructive = false) {
            val bytes = TamaSnapshots.bytes(context, snap.id) ?: return@confirm context.showToast(getString(R.string.tama_import_failed))
            if (TamaSession.blocked == null) TamaSnapshots.take(context, getString(R.string.tama_before_load))
            when (TamaSession.loadSnapshot(context, bytes)) {
                TamaSession.Result.NOT_A_SAVE -> return@confirm context.showToast(getString(R.string.tama_import_failed))
                TamaSession.Result.NOT_SAVED -> context.showToast(getString(R.string.tama_save_failed))
                else -> {}
            }
            TamaLog.tool(context, getString(R.string.tama_load) + ": " + snap.name)
            if (view != null) afterNewPet()
        }
    }

    private fun rename(snap: TamaSnapshots.Snapshot) {
        askText(getString(R.string.tama_rename_snapshot), snap.name, number = false) { text ->
            if (text.isNotEmpty()) TamaSnapshots.rename(requireContext(), snap.id, text)
            rebuild()
            null
        }
    }

    private fun delete(snap: TamaSnapshots.Snapshot) {
        confirm(R.string.tama_delete_confirm, R.string.tama_delete, destructive = true) {
            TamaSnapshots.delete(requireContext(), snap.id)
            rebuild()
        }
    }

    private fun export() {
        FilePicking.active = true
        pickingFile = true
        exportFile.launch("tama-${LocalDate.now()}.tama")
    }

    override fun tick() {}

    private companion object {
        const val THUMB_W_DP = 28
        const val THUMB_H_DP = 24
    }
}

// --- Display ---

/** Theme (previewed live on the small screen while its popup is open), Detailed icons, Vibrate, Floating screen */
class TamaDisplayFragment : TamaToolPage() {
    override val defaultPath = "${TamaToolsFragment.PATH}/display"

    override fun items(): List<Item> {
        val context = requireContext()
        return listOf(
            Item("theme", getString(R.string.tama_theme), TamaToolIcons.DISPLAY_THEME, TamaTheme.current(context).label) {
                val themes = TamaTheme.entries
                askChoice(getString(R.string.tama_theme), themes.map { it.label }, themes.indexOf(TamaTheme.current(context)), keepOpen = true) { i ->
                    TamaTheme.choose(context, themes[i])
                    tick()
                }
            },
            Item("detailed", getString(R.string.tama_detailed), TamaToolIcons.DISPLAY_DETAILED, onOff(TamaOptions.detailed(context))) {
                TamaOptions.setDetailed(context, !TamaOptions.detailed(context))
                runner.redraw()
                tick()
            },
            Item("vibrate", getString(R.string.tama_vibrate), TamaToolIcons.DISPLAY_VIBRATE, onOff(TamaOptions.vibrate(context))) {
                TamaOptions.setVibrate(context, !TamaOptions.vibrate(context))
                tick()
            },
            Item("floating", getString(R.string.tama_mini), TamaToolIcons.DISPLAY_FLOATING, onOff(TamaOptions.mini(context))) {
                TamaOptions.setMini(context, !TamaOptions.mini(context))
                showMini()
                tick()
            },
        )
    }
}

// --- Log ---

/** Every game event, newest first, its time as the hint; Show: picks a group; tap → its details */
class TamaLogFragment : TamaToolPage() {
    override val defaultPath = "${TamaToolsFragment.PATH}/log"

    private var filter = TamaLog.Filter.ALL
    private var query = ""
    private var searchBox: SearchBox? = null
    private var body: LinearLayout? = null
    private var count = -1
    private val items = holdList<Int>()

    private val searchId = "tama.log"

    private fun matching(): List<TamaLog.Event> = TamaLog.events(requireContext()).filter { TamaLog.matches(it, filter) }

    override fun render() {
        val context = requireContext()
        TamaLog.drain(context)
        val events = matching()
        count = TamaLog.events(context).size
        if (ListSearch.shows(ListSearch.mode(context, searchId), ListSearch.autoOn(context), events.size)) {
            val box = searchBox ?: SearchBox(context, getString(R.string.search_hint), ink, onText = { text ->
                if (text != query) {
                    query = text
                    body?.let { drawEvents(it) }
                }
            }).also { it.setText(query); searchBox = it; KeptText.bind(it.input, searchId, lasting = false) }
            (box.parent as? ViewGroup)?.removeView(box)
            rows.addView(box)
        } else {
            searchBox = null
            query = ""
        }
        val labels = filterLabels()
        rows.addView(row(getString(R.string.tama_show_value, labels[filter.ordinal]), TamaToolIcons.LOG_FILTER, ink, null, faded = true) {
            askChoice(getString(R.string.tama_show), labels, filter.ordinal) { i ->
                filter = TamaLog.Filter.entries[i]
                rebuild()
            }
        })
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rows.addView(list)
        body = list
        drawEvents(list)
    }

    private fun filterLabels() = listOf(R.string.tama_show_all, R.string.tama_log_care, R.string.tama_log_games, R.string.tama_log_health, R.string.tama_log_life)
        .map { getString(it) }

    private fun drawEvents(list: LinearLayout) {
        list.removeAllViews()
        items.attach(list, scroll)
        val all = matching()
        val shown = ListSearch.filter(all.asReversed(), query, { false }) { "${it.name} ${it.category}" }.take(MAX_ROWS)
        if (shown.isEmpty()) {
            list.addView(emptyRow(getString(if (query.isBlank()) R.string.tama_log_empty else R.string.list_no_match)))
            return
        }
        shown.forEachIndexed { i, event ->
            val row = row(event.name, TamaToolIcons.LOG_EVENT, ink, TamaToolPage.whenText(requireContext(), event.wallMs, withTime = true))
            list.addView(row)
            items.item(row, i, selectable = false, onHold = {}, onTap = { details(event) })
        }
    }

    private fun details(event: TamaLog.Event) {
        val lines = listOf(
            getString(R.string.tama_log_time) to TamaToolPage.whenText(requireContext(), event.wallMs, withTime = true),
            getString(R.string.tama_log_pet_time) to TamaTimeText.duration(event.petSeconds),
            getString(R.string.tama_log_category) to event.category,
            getString(R.string.tama_log_detail) to event.value.toString(),
        ).joinToString("\n") { (k, v) -> "$k: $v" }
        liftMini(true)
        Sheet(requireContext()).setTitle(event.name).setMessage(lines)
            .setPositiveButton(R.string.tama_close, null)
            .setOnDismissListener { liftMini(false) }
            .show()
    }

    private var ticks = 0

    /** New events drawn in (every couple of seconds), unless something is being searched */
    override fun tick() {
        if (view == null || ++ticks < LOG_TICKS) return
        ticks = 0
        val context = context ?: return
        TamaLog.drain(context)
        if (TamaLog.events(context).size != count && query.isBlank()) rebuild()
    }

    private companion object {
        const val MAX_ROWS = 300
        const val LOG_TICKS = 8
    }
}

// --- Experiments (Experimental Tools only) ---

/**
 * The experimental core's experiments, a row each (name, On or Off; tap flips it on the live pet at once; hold: About), then
 * Copy real pet and New egg, which keep the switches
 */
class TamaExperimentsFragment : TamaToolPage() {
    override val defaultPath = "${TamaExpTools.PATH}/experiments"

    override fun items(): List<Item> {
        val context = requireContext()
        val blocked = TamaSession.blocked != null
        val experiments = if (blocked) emptyList() else TamaExperiments.list(context).map { e ->
            Item("exp.${e.id}", e.name, FolderIcons.FLASK, onOff(e.on),
                actions = listOf(HoldList.Action(getString(R.string.tama_exp_about)) { about(e) })) { toggle(e) }
        }
        return experiments + listOf(
            Item("copy", getString(R.string.tama_copy_real), TamaToolIcons.IMPORT) { copyRealPet() },
            Item("new_egg", getString(R.string.tama_act_new_egg), TamaToolIcons.ACTION_NEW_EGG) { newEgg() },
        )
    }

    private fun toggle(e: TamaExperiments.Entry) {
        val context = requireContext()
        val on = !TamaNative.experimentOn(e.id)
        TamaNative.experimentSet(e.id, on)
        TamaLog.tool(context, e.name, if (on) 1 else 0)
        changed()
    }

    private fun about(e: TamaExperiments.Entry) {
        liftMini(true)
        Sheet(requireContext()).setTitle(e.name).setMessage(e.about.ifBlank { "#${e.id}" })
            .setPositiveButton(R.string.tama_close, null)
            .setOnDismissListener { liftMini(false) }
            .show()
    }

    /** The main pet's newest save becomes the experimental pet (after a snapshot); refused when there's none or it doesn't load */
    private fun copyRealPet() {
        val context = requireContext()
        confirm(R.string.tama_copy_real_confirm, R.string.tama_copy_confirm, destructive = true) {
            if (TamaSaves.readMain(context).newest == null) return@confirm context.showToast(getString(R.string.tama_copy_failed))
            if (TamaSession.blocked == null) TamaSnapshots.take(context, getString(R.string.tama_before_copy))
            val result = TamaSession.copyMainPet(context)
            if (result == TamaSession.Result.NOT_A_SAVE) return@confirm context.showToast(getString(R.string.tama_copy_failed))
            if (result == TamaSession.Result.NOT_SAVED) context.showToast(getString(R.string.tama_save_failed))
            TamaLog.tool(context, getString(R.string.tama_copy_real))
            if (view != null) afterNewPet()
        }
    }

    private fun newEgg() {
        val context = requireContext()
        confirm(R.string.tama_new_egg_confirm, R.string.tama_act_new_egg, destructive = true) {
            TamaSnapshots.take(context, getString(R.string.tama_before_new_egg))
            TamaLog.tool(context, getString(R.string.tama_act_new_egg))
            if (TamaSession.reset(context) == TamaSession.Result.NOT_SAVED) context.showToast(getString(R.string.tama_save_failed))
            if (view != null) afterNewPet()
        }
    }
}

/** Experimental Tools' folder path */
internal object TamaExpTools {
    const val PATH = "tama/experimental-tools"
}
