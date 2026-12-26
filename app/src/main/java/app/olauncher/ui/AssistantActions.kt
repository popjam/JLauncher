package app.olauncher.ui

import android.content.DialogInterface
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.AssistantList
import app.olauncher.t3.AssistantListsData
import app.olauncher.t3.AssistantListsRules
import app.olauncher.t3.AssistantListsStore
import app.olauncher.t3.JobTimes
import app.olauncher.t3.JobView
import app.olauncher.t3.MemoryView
import org.json.JSONObject
import java.time.LocalDate

internal class AssistantAction(val label: String, val enabled: Boolean, val run: () -> Unit)

internal object AssistantActions {

    fun of(page: Fragment, list: AssistantList, id: String): List<AssistantAction> {
        val context = page.requireContext()
        val data = AssistantListsStore.kept(context) ?: return emptyList()
        val online = !AssistantListsStore.offline(context)
        fun action(words: Int, run: () -> Unit) = AssistantAction(context.getString(words), online, run)
        return when (list) {
            AssistantList.MEMORIES -> data.memories.firstOrNull { it.id == id }?.let { m ->
                listOfNotNull(
                    action(R.string.edit) { editMemory(page, m) },
                    if (!m.canForget) null else action(R.string.al_forget) {
                        ask(page, context.getString(R.string.al_forget_title, m.title), R.string.al_forget) {
                            send(page, AssistantListsRules.action(list, "forget", id))
                        }
                    },
                )
            }.orEmpty()
            AssistantList.CHANGES -> data.changes.firstOrNull { it.id == id }?.takeIf { it.undo }?.let {
                listOf(action(R.string.undo) { send(page, AssistantListsRules.action(list, "undo", id)) })
            }.orEmpty()
            AssistantList.JOBS -> data.jobs.firstOrNull { it.id == id }?.let { j ->
                listOfNotNull(
                    action(R.string.edit) { editJob(page, j) },
                    if (j.canPause) action(if (j.paused) R.string.al_resume else R.string.al_pause) {
                        send(page, AssistantListsRules.action(list, if (j.paused) "resume" else "pause", id))
                    } else null,
                    if (j.canRemove) action(R.string.remove) {
                        ask(page, context.getString(R.string.al_remove_title, j.title), R.string.remove) {
                            send(page, AssistantListsRules.action(list, "remove", id))
                        }
                    } else null,
                )
            }.orEmpty()
        }
    }

    private fun send(page: Fragment, body: JSONObject, done: (Boolean, String?) -> Unit = { _, words -> words?.let { page.context?.showToast(it) } }) {
        val app = page.context?.applicationContext ?: return
        if (T3Gate.listsShut(app)) return done(false, null)
        AssistantListsStore.act(app, body) { words -> done(words == null, words) }
    }

    private fun ask(page: Fragment, title: String, yes: Int, run: () -> Unit) {
        val context = page.context ?: return
        Sheet(context).setMascot(Mascot.WARNING).setTitle(title)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(yes) { _, _ -> run() }
            .setDestructive()
            .show()
    }

    private fun box(page: Fragment, hint: Int, text: String, max: Int, lines: Boolean): EditText {
        val context = page.requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        return EditText(context, null, 0, R.style.TextSmall).apply {
            isFocusableInTouchMode = true
            setHint(hint)
            setText(text)
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            setHintTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 110))
            filters = arrayOf(InputFilter.LengthFilter(maxOf(max, text.length)))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                if (lines) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
            if (lines) {
                maxLines = 6
                gravity = Gravity.TOP or Gravity.START
            } else isSingleLine = true
        }
    }

    private fun form(views: List<View>) = LinearLayout(views.first().context).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
    }

    private fun save(page: Fragment, view: LinearLayout, body: () -> JSONObject?) {
        val context = page.context ?: return
        val refusal = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(Style.WARNING)
            setPadding(4.dpToPx(), 8.dpToPx(), 4.dpToPx(), 0)
            visibility = View.GONE
        }
        view.addView(refusal)
        val sheet = Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.edit).setView(view)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
            .show()
        val button = sheet.getButton(DialogInterface.BUTTON_POSITIVE) ?: return
        button.setOnClickListener {
            val change = body() ?: return@setOnClickListener run { sheet.dismiss() }
            button.isEnabled = false
            button.alpha = 0.4f
            refusal.visibility = View.GONE
            send(page, change) { sent, words ->
                if (sent) runCatching { sheet.dismiss() } else {
                    refusal.text = words
                    refusal.visibility = if (words == null) View.GONE else View.VISIBLE
                    button.isEnabled = true
                    button.alpha = 1f
                }
            }
        }
    }

    private fun editMemory(page: Fragment, m: MemoryView) {
        val title = box(page, R.string.al_title, m.title, AssistantListsRules.TITLE_MAX, false)
        val words = box(page, R.string.al_words, m.words, m.most, true)
        save(page, form(if (m.isPage) listOf(words) else listOf(title, words))) { AssistantListsRules.memoryEdit(m, title.text.toString(), words.text.toString()) }
    }

    private fun editJob(page: Fragment, j: JobView) {
        val context = page.requireContext()
        val title = box(page, R.string.al_title, j.title, AssistantListsRules.TITLE_MAX, false)
        val words = box(page, R.string.al_words, j.words, AssistantListsRules.WORDS_MAX, true)
        var times = j.edit.times
        var days = j.edit.days
        var date = j.edit.date
        val views = mutableListOf<View>(title, words)
        times?.indices?.forEach { i ->
            views += pick(page, R.string.al_time, AssistantListsRules.listTime(times!![i])) { value ->
                val now = times!![i]
                Sheet.pickTime(context, context.getString(R.string.al_time), now.take(2).toInt() * 60 + now.takeLast(2).toInt()) { minutes ->
                    val picked = "%02d:%02d".format(java.util.Locale.ROOT, minutes / 60, minutes % 60)
                    times = times!!.mapIndexed { at, t -> if (at == i) picked else t }
                    value.text = AssistantListsRules.listTime(picked)
                }
            }
        }
        if (days != null) views += pick(page, R.string.al_days, AssistantListsRules.daysWords(days!!)) { value ->
            val names = AssistantListsRules.PLAN_DAYS.map { AssistantListsRules.daysWords(listOf(it)) }.toTypedArray()
            val ticked = BooleanArray(names.size) { days!!.isEmpty() || AssistantListsRules.PLAN_DAYS[it] in days!! }
            Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.al_days)
                .setMultiChoiceItems(names, ticked) { _, which, on -> ticked[which] = on }
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.okay) { _, _ ->
                    val chosen = AssistantListsRules.PLAN_DAYS.filterIndexed { at, _ -> ticked[at] }
                    days = if (chosen.size == names.size) emptyList() else chosen
                    value.text = AssistantListsRules.daysWords(days!!)
                }
                .show()
        }
        date?.let { day ->
            val today = LocalDate.now()
            views += pick(page, R.string.al_date, AssistantListsRules.listDay(day, today.toString())) { value ->
                val now = runCatching { LocalDate.parse(date) }.getOrDefault(today)
                Sheet.pickDate(context, context.getString(R.string.al_date), now, minOf(today, now), today.plusYears(5)) { picked ->
                    date = picked.toString()
                    value.text = AssistantListsRules.listDay(picked.toString(), today.toString())
                }
            }
        }
        save(page, form(views)) { AssistantListsRules.jobEdit(j, title.text.toString(), words.text.toString(), JobTimes(times, days, date)) }
    }

    private fun pick(page: Fragment, label: Int, value: String, onTap: (TextView) -> Unit): View {
        val context = page.requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val shown = TextView(context, null, 0, R.style.TextSmall).apply {
            text = value
            textSize = Style.TEXT_BODY
            setTextColor(ProjectRegistry.T3_AMBER)
            gravity = Gravity.END
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = 48.dpToPx()
            setPadding(4.dpToPx(), 0, 4.dpToPx(), 0)
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                setText(label)
                textSize = Style.TEXT_BODY
                setTextColor(ink)
            })
            addView(shown, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 12.dpToPx() })
            setOnClickListener { onTap(shown) }
        }
    }
}
