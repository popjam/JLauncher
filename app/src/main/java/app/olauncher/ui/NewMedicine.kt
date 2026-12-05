package app.olauncher.ui

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.content.DialogInterface
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.dpToPx

/**
 * Adding a stat: first whether it's something to rate or a medicine. A medicine only needs its name and,
 * if it comes in doses, what they are; it's then asked about in the check-in, taken or not (and how much).
 * Anything finer is in the full editor, holding the stat.
 */
object NewMedicine {

    /** [onNewStat] opens a new stat's settings page (Settings › Stats › New stat) */
    fun pick(context: Context, store: MoodStore, onNewStat: (() -> Unit)? = null, onDone: () -> Unit) {
        Sheet(context)
            .setTitle(R.string.new_stat)
            .setItems(arrayOf(context.getString(R.string.new_kind_stat), context.getString(R.string.new_kind_medicine))) { _, which ->
                if (which == 0) onNewStat?.invoke() else show(context, store, onDone)
            }
            .show()
    }

    private fun show(context: Context, store: MoodStore, onDone: () -> Unit) {
        val name = EditText(context).apply {
            hint = context.getString(R.string.medicine_name_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine()
        }
        val doses = EditText(context).apply {
            hint = context.getString(R.string.medicine_doses_hint)
            setSingleLine()
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(name)
            addView(doses)
            addView(TextView(context).apply {
                setText(R.string.medicine_doses_note)
                textSize = Style.TEXT_SMALL
                alpha = 0.6f
                setPadding(4.dpToPx(), 6.dpToPx(), 4.dpToPx(), 0)
            })
        }
        val dialog = Sheet(context)
            .setTitle(R.string.new_kind_medicine)
            .setView(box)
            .showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val title = name.text.toString().trim()
                if (title.isEmpty()) return@setPositiveButton
                val list = doses.text.toString().split(',', '/', ';').map { it.trim() }.filter { it.isNotEmpty() }.take(4)
                add(context, store, title, list)
                onDone()
            }
            .show()
        // Add only once there's a name
        val add = dialog.getButton(DialogInterface.BUTTON_POSITIVE) ?: return
        fun enable(on: Boolean) { add.isEnabled = on; add.alpha = if (on) 1f else 0.35f }
        enable(false)
        name.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = enable(!s.isNullOrBlank())
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    /**
     * A medicine stat: taken or skipped, or skipped and each dose. Scales come in 2, 3 or 5, so three
     * doses get a fourth for more than that.
     */
    fun add(context: Context, store: MoodStore, name: String, doses: List<String>) {
        val skipped = context.getString(R.string.medicine_skipped)
        val labels = when (doses.size) {
            0 -> listOf(skipped, context.getString(R.string.medicine_taken))
            1 -> listOf(skipped, doses[0])
            2 -> listOf(skipped) + doses
            3 -> listOf(skipped) + doses + context.getString(R.string.medicine_more)
            else -> listOf(skipped) + doses.take(4)
        }
        val used = store.load().stats.map { it.color }
        val color = COLORS.firstOrNull { it !in used } ?: COLORS[used.size % COLORS.size]
        store.addStat(name, color, daily = true, scale = labels.size, question = context.getString(R.string.medicine_question, name),
            labels = labels, inverted = false, phrases = List(labels.size) { i ->
                when {
                    i == 0 -> context.getString(R.string.medicine_phrase_skipped, name)
                    doses.isEmpty() -> context.getString(R.string.medicine_phrase_taken, name)
                    labels[i] == context.getString(R.string.medicine_more) -> context.getString(R.string.medicine_phrase_more, name)
                    else -> context.getString(R.string.medicine_phrase, labels[i], name)
                }
            },
            medicine = true, nextDay = false)
    }

    private val COLORS = listOf(Style.Palette.DEEP_PURPLE, Style.Palette.TEAL, Style.Palette.BLUE, Style.Palette.PINK, Style.Palette.ORANGE, Style.Palette.LIME)
}
