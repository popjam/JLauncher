package app.olauncher.helper

import android.content.Context
import android.content.DialogInterface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.data.Supplements
import app.olauncher.ui.Mascot
import app.olauncher.ui.PixelFaceView
import app.olauncher.ui.Sheet
import app.olauncher.ui.Style
import app.olauncher.ui.SupplementDialog
import app.olauncher.ui.t3ui.AvatarView
import java.time.LocalDate

object MoodPrompt {

    private const val ADVANCE_DELAY_MS = 250L

    /**
     * The check-in, in a sheet at the bottom with the mascot showing the face picked: the mood and each
     * daily stat, one at a time. Tapping a face only selects it, then moves on to the next unanswered
     * stat, so the thoughts box isn't skipped by accident. Save (enabled once every stat has a face)
     * passes the faces by stat id and the note to [onResult]. ✕, a tap outside or Back snooze it
     * ([onSnooze]); whatever was typed is kept as a draft for next time ([draft]). Answers already in
     * [today] are filled in. The title is the shown stat's display text, if it has one. [onVoice], if
     * given, records a voice note and hands its words to the function it's given, to add to the thoughts.
     */
    fun show(
        context: Context,
        data: MoodStore.Data,
        today: MoodStore.Day?,
        yesterday: Boolean = false,
        date: LocalDate? = null,
        onVoice: ((addText: (String) -> Unit) -> Unit)? = null,
        onSnooze: () -> Unit,
        onResult: (faces: Map<String, Int>, note: String?) -> Unit,
    ): Sheet {
        val root = LayoutInflater.from(context).inflate(R.layout.view_mood_prompt, null)
        val head = root.findViewById<View>(R.id.moodPromptHead)
        val body = root.findViewById<View>(R.id.moodPromptBody)
        (root as ViewGroup).removeAllViews()
        lateinit var sheet: Sheet
        val names = context.resources.getStringArray(R.array.mood_names)
        val row = body.findViewById<LinearLayout>(R.id.moodPromptFaces)
        val labelRow = body.findViewById<LinearLayout>(R.id.moodPromptLabels)
        val note = body.findViewById<EditText>(R.id.moodPromptNote)
        val nav = body.findViewById<View>(R.id.moodPromptNav)
        val label = body.findViewById<TextView>(R.id.moodPromptStat)
        val prev = body.findViewById<View>(R.id.moodPromptPrev)
        val next = body.findViewById<View>(R.id.moodPromptNext)

        val levels = app.olauncher.ui.AvatarNow.levels(context)
        fun picture(face: Int) = levels?.getOrNull(face)
        val day = date ?: if (yesterday) LocalDate.now().minusDays(1) else LocalDate.now()
        val store = MoodStore(context)
        val list = body.findViewById<LinearLayout>(R.id.moodPromptList)
        val answers = mutableMapOf<String, Int>()
        // The stats with faces, then supplements when any are being taken that day: whether anything changed
        val faceStats = context.dailyStats(data) + listOfNotNull(supplementStep(context).takeIf {
            Supplements.asked(data.supplements, day) || today?.supplementsChanged != null
        })
        val changesStep = StatInfo(MoodStore.SUPPLEMENT_CHANGES, context.getString(R.string.supplements), SUPPLEMENT_COLOR, 2,
            context.getString(R.string.supplement_what_changed))
        // "Changed" adds a step after it, listing them to change
        fun steps() = if (answers[MoodStore.SUPPLEMENTS] == MoodStore.HAPPY) faceStats + changesStep else faceStats
        fun answered(step: StatInfo) = step.id == MoodStore.SUPPLEMENT_CHANGES || step.id in answers
        faceStats.forEach { stat -> today?.face(stat.id)?.let { answers[stat.id] = it } }
        today?.supplementsChanged?.let { answers[MoodStore.SUPPLEMENTS] = if (it) MoodStore.HAPPY else MoodStore.SAD }
        var index = faceStats.indexOfFirst { it.id !in answers }.coerceAtLeast(0)

        val anyLabels = faceStats.any { it.labels.isNotEmpty() }
        val title = head.findViewById<TextView>(R.id.moodPromptTitle)
        fun multiple() = steps().size > 1
        val defaultTitle = context.getString(
            when {
                yesterday -> R.string.how_was_yesterday
                faceStats.size > 1 -> R.string.how_was_today
                else -> R.string.how_are_you_feeling
            }
        )
        row.updateLayoutParams<LinearLayout.LayoutParams> { topMargin = (if (faceStats.size > 1) 8 else 24).dpToPx() }

        lateinit var onFace: (statId: String, face: Int) -> Unit
        var advance: Runnable? = null
        lateinit var render: () -> Unit

        fun nextUnanswered(): Int? {
            val steps = steps()
            return (1..steps.size).map { (index + it) % steps.size }.firstOrNull { !answered(steps[it]) }
        }

        /** The supplements taken that day (and any stopped from it, to undo): change the amount, stop, or add one */
        fun fillList() {
            list.removeAllViews()
            val ink = note.currentTextColor
            fun text(size: Float, alpha: Float, value: String) = TextView(context, null, 0, R.style.TextSmall).apply {
                textSize = size
                setTextColor(ink)
                this.alpha = alpha
                text = value
            }
            val supplements = store.load().supplements.filter { s -> s.isActive(day) || s.changes.any { it.from == day && it.stopped } }
            supplements.forEach { s ->
                val stopped = !s.isActive(day)
                val line = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 6.dpToPx(), 0, 6.dpToPx())
                }
                line.addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(s.color)
                    }
                    alpha = if (stopped) 0.4f else 1f
                }, LinearLayout.LayoutParams(10.dpToPx(), 10.dpToPx()).apply { marginEnd = 12.dpToPx() })
                line.addView(text(Style.TEXT_BODY, if (stopped) 0.5f else 1f, s.name).apply {
                    isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (stopped) {
                    line.addView(text(Style.TEXT_SMALL, 0.6f, context.getString(R.string.supplement_stopped) + " · "))
                    line.addView(text(Style.TEXT_SMALL, 1f, context.getString(R.string.supplement_undo)).apply {
                        setPadding(4.dpToPx(), 6.dpToPx(), 4.dpToPx(), 6.dpToPx())
                        setOnClickListener {
                            store.editSupplement(s.id) { Supplements.undoStop(it, day) }
                            render()
                        }
                    })
                } else {
                    line.addView(text(Style.TEXT_SMALL, 1f, SupplementDialog.amountText(s, s.changeOn(day)!!.amount)).apply {
                        setBackgroundResource(R.drawable.bg_stat_chip)
                        setPadding(12.dpToPx(), 5.dpToPx(), 12.dpToPx(), 5.dpToPx())
                        setOnClickListener { SupplementDialog.askAmount(context, store, s, day) { render() } }
                    })
                    line.addView(text(Style.TEXT_SMALL, 0.6f, context.getString(R.string.supplement_stop)).apply {
                        setPadding(16.dpToPx(), 6.dpToPx(), 4.dpToPx(), 6.dpToPx())
                        setOnClickListener {
                            store.editSupplement(s.id) { Supplements.stop(it, day) }
                            render()
                        }
                    })
                }
                list.addView(line)
            }
            list.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 8.dpToPx(), 0, 8.dpToPx())
                addView(text(Style.TEXT_BODY, 0.6f, "+").apply { setPadding(0, 0, 12.dpToPx(), 0) })
                addView(text(Style.TEXT_BODY, 0.7f, context.getString(R.string.supplement_add)))
                setOnClickListener { SupplementDialog.show(context, store, null, day) { render() } }
            })
        }

        render = render@{
            val steps = steps()
            index = index.coerceIn(0, steps.lastIndex)
            val stat = steps[index]
            val selected = answers[stat.id]
            nav.isVisible = multiple()
            title.text = stat.question.ifEmpty { defaultTitle }
            label.text = context.getString(R.string.stat_step, stat.name, index + 1, steps.size)
            label.setStatDot(stat.color)
            listOf(prev, next).forEach {
                it.isEnabled = multiple()
                it.alpha = 0.6f
            }
            val done = faceStats.all { it.id in answers }
            sheet.getButton(DialogInterface.BUTTON_POSITIVE)?.let { confirm ->
                confirm.isEnabled = done
                confirm.alpha = if (done) 1f else 0.3f
            }
            // The mascot wears the face picked for the stat showing
            val worn = selected?.takeIf { stat.id != MoodStore.SUPPLEMENTS } ?: MoodStore.NEUTRAL
            sheet.setMascot(Mascot.CHECK_IN, worn)
            if (stat.id == MoodStore.MOOD) sheet.setPicture(picture(worn))

            val isList = stat.id == MoodStore.SUPPLEMENT_CHANGES
            row.isVisible = !isList
            labelRow.isVisible = anyLabels && !isList
            list.isVisible = isList
            if (isList) {
                row.tag = null
                fillList()
                return@render
            }
            val faces = stat.faces
            if (row.childCount != faces.size || row.tag != stat.id) {
                row.removeAllViews()
                row.tag = stat.id
                faces.forEachIndexed { place, face ->
                    val drawn = if (stat.id == MoodStore.MOOD) picture(face) else null
                    val view = if (drawn != null) AvatarView(context, drawn) else PixelFaceView(context).apply {
                        mood = if (stat.id == MoodStore.SUPPLEMENTS && face == MoodStore.SAD) MoodStore.NEUTRAL else face
                        color = stat.faceColor(context, face)
                    }
                    row.addView(view.apply {
                        contentDescription = stat.labels.getOrNull(place)?.takeIf { it.isNotEmpty() } ?: names[face]
                        setPadding(if (drawn != null) 2.dpToPx() else 6.dpToPx())
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { onFace(stat.id, face) }
                    }, LinearLayout.LayoutParams(0, 52.dpToPx(), 1f))
                }
            }
            val alphas = faces.map { face -> if (selected == null || selected == face) 1f else 0.3f }
            alphas.forEachIndexed { i, alpha -> row.getChildAt(i).alpha = alpha }
            if (anyLabels) bindFaceLabels(labelRow, stat.labels.ifEmpty { List(faces.size) { "" } }, alphas)
        }

        var saved = false
        fun finish(faces: Map<String, Int>, text: String?) {
            advance?.let { row.removeCallbacks(it) }
            saved = true
            clearDraft(context)
            sheet.dismiss()
            onResult(faces, text)
        }

        onFace = { statId, face ->
            answers[statId] = face
            render()
            // "Changed" goes on to the list of them; anything else to the next one not answered
            val target = if (statId == MoodStore.SUPPLEMENTS && face == MoodStore.HAPPY) steps().indexOfFirst { it.id == MoodStore.SUPPLEMENT_CHANGES }
            else nextUnanswered()
            target?.takeIf { it >= 0 }?.let { to ->
                advance?.let { row.removeCallbacks(it) }
                advance = Runnable {
                    // Skip if another stat was picked in the meantime
                    if (steps().getOrNull(index)?.id == statId) {
                        index = to
                        render()
                    }
                }.also { row.postDelayed(it, ADVANCE_DELAY_MS) }
            }
        }
        prev.setOnClickListener { val n = steps().size; index = (index - 1 + n) % n; render() }
        next.setOnClickListener { val n = steps().size; index = (index + 1) % n; render() }

        // The day's note so far, so answering keeps it rather than replacing it; or what was typed before a snooze
        note.setText(Draft.restore(today?.note, draftDate(context), draftText(context), day))
        val voice = body.findViewById<TextView>(R.id.moodPromptVoice)
        voice.isVisible = onVoice != null
        val ink = note.currentTextColor
        voice.setCompoundDrawablesRelativeWithIntrinsicBounds(app.olauncher.ui.StatIcons.drawable(app.olauncher.ui.StatIcons.MIC, ink, 14.dpToPx()), null, null, null)
        voice.setOnClickListener {
            onVoice?.invoke { text ->
                val now = note.text?.toString().orEmpty().trim()
                note.setText(if (now.isEmpty()) text else now + "\n\n" + text)
                note.setSelection(note.text.length)
            }
        }
        sheet = Sheet(context)
            .setMascot(Mascot.CHECK_IN, MoodStore.NEUTRAL)
            .setPicture(picture(MoodStore.NEUTRAL))
            .setCustomTitle(head)
            .setView(body)
            .setPositiveButton(R.string.save, null)
            .staysOnHome()
            .forgetsText()
            .setOnCancelListener { onSnooze() }
            .setOnDismissListener {
                advance?.let { row.removeCallbacks(it) }
                // Snoozed or closed: what was typed comes back next time
                if (!saved) saveDraft(context, day, note.text?.toString().orEmpty(), today?.note)
            }
            .show()
        sheet.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            if (faceStats.all { it.id in answers }) finish(answers.toMap(), note.text?.toString())
        }
        head.findViewById<View>(R.id.moodPromptClose).setOnClickListener { sheet.cancel() }
        render()
        return sheet
    }

    // --- The draft kept over a snooze ---

    private fun prefs(context: Context) = context.getSharedPreferences("mood_prompt", Context.MODE_PRIVATE)
    private fun draftDate(context: Context) = prefs(context).getString("draft_date", null)
    private fun draftText(context: Context) = prefs(context).getString("draft", null)

    private fun saveDraft(context: Context, day: LocalDate, text: String, saved: String?) = prefs(context).edit {
        if (Draft.worthKeeping(text, saved)) {
            putString("draft_date", day.toString())
            putString("draft", text)
        } else {
            remove("draft_date")
            remove("draft")
        }
    }

    private fun clearDraft(context: Context) = prefs(context).edit { remove("draft_date"); remove("draft") }

    /** What the thoughts box starts with: the pure rules, for tests */
    object Draft {
        /** The draft when it was typed for [day], else the day's saved note */
        fun restore(saved: String?, draftDate: String?, draft: String?, day: LocalDate): String =
            if (draftDate == day.toString() && !draft.isNullOrBlank()) draft else saved.orEmpty()

        /** Only text that differs from the saved note is worth keeping */
        fun worthKeeping(text: String, saved: String?) = text.isNotBlank() && text.trim() != saved.orEmpty().trim()
    }

    private fun View.setPadding(px: Int) = setPadding(px, px, px, px)

    private const val SUPPLEMENT_COLOR = MoodStore.SUPPLEMENTS_COLOR

    /** The check-in's supplements question: two faces, the same as usual or changed */
    private fun supplementStep(context: Context) = StatInfo(
        MoodStore.SUPPLEMENTS, context.getString(R.string.supplements), SUPPLEMENT_COLOR, 2,
        context.getString(R.string.supplement_checkin_question),
        listOf(context.getString(R.string.supplement_checkin_same), context.getString(R.string.supplement_checkin_changed)),
        medicine = true, kind = StatKind.MEDICINE,
    )
}
