package app.olauncher.ui

import android.content.Context
import android.view.View
import app.olauncher.R
import app.olauncher.helper.Formats
import app.olauncher.t3.AssistantRemind
import app.olauncher.t3.RemindChoice
import app.olauncher.t3.T3ChatAct
import app.olauncher.t3.T3ChatCards
import app.olauncher.t3.T3ChatRequests
import app.olauncher.t3.T3Inbox
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3Store
import app.olauncher.t3.WaitingCard
import app.olauncher.ui.t3quiz.QStatus
import app.olauncher.ui.t3quiz.QuizDraftStore
import app.olauncher.ui.t3quiz.QuizLogic
import app.olauncher.ui.t3quiz.QuizSession
import app.olauncher.ui.t3ui.AssistantCardView
import app.olauncher.ui.t3ui.HoldAction
import app.olauncher.ui.t3ui.HoldMenu
import app.olauncher.ui.t3ui.T3Colors

internal object AssistantCards {

    class Count(val answered: Int, val total: Int)

    fun waiting(items: List<T3Item>) = items.map { WaitingCard(it.key, it.at, it.snoozedUntil) }

    private var followUpsRead: Pair<String, Boolean>? = null

    private fun followUps(context: Context): Boolean {
        val inbox = T3Store(context).inboxJson ?: return true
        followUpsRead?.let { (read, on) -> if (read == inbox) return on }
        return T3Models.inboxQuizSettings(inbox).followUps.also { followUpsRead = inbox to it }
    }

    fun quizCount(context: Context, item: T3Item): Count? {
        val quiz = item.quiz?.takeIf { item.kind == T3Kind.QUIZ && it.questions.size > 1 } ?: return null
        val request = item.requestId ?: return null
        val followUps = followUps(context)
        val key = QuizSession.key(item.threadId, request)
        val local = QuizDraftStore.load(context, key)
        val server = item.progress
        val saved = server?.let { QuizLogic.fromProgress(quiz, it) }.orEmpty()
        val meta = QuizDraftStore.meta(context, key)
        val unsent = local.isNotEmpty() && T3Models.progressJson(QuizLogic.progress(quiz, local, emptySet(), followUps)).toString() != meta.sentSig
        val newer = local.isNotEmpty() && QuizLogic.useServerProgress(server, T3Inbox.millis(server?.updatedAt), true, meta.editedAt, unsent, false)
        val drafts = if (newer) saved else saved + local
        val shown = QuizLogic.shown(quiz, drafts, QuizLogic.order(emptyList(), quiz), followUps)
        val answered = shown.count { q ->
            val status = drafts[q.id]?.let { QuizLogic.status(quiz, q, it) }
            status == QStatus.ANSWERED || status == QStatus.YOU_DECIDE
        }
        return Count(answered, shown.size)
    }

    private fun canRemind(item: T3Item) = item.kind == T3Kind.QUIZ || item.kind == T3Kind.APPROVAL || item.kind == T3Kind.WAITING

    private fun canDrop(item: T3Item) = item.kind == T3Kind.QUIZ || item.kind == T3Kind.YESNO || item.kind == T3Kind.SECRET

    private fun title(item: T3Item) = T3ChatRequests.card(item).title ?: item.threadTitle.ifBlank { item.projectTitle }

    private fun icon(item: T3Item) = when (item.kind) {
        T3Kind.QUIZ -> if ((item.quiz?.questions?.size ?: 0) > 1) "quiz" else "question"
        T3Kind.YESNO -> "yesno"
        T3Kind.SECRET -> "password"
        T3Kind.APPROVAL -> "allow"
        else -> "waiting"
    }

    private fun word(context: Context, item: T3Item): String = context.getString(when (icon(item)) {
        "quiz" -> R.string.t3j_quiz
        "question" -> R.string.t3j_question
        "yesno" -> R.string.t3j_yesno
        "password" -> R.string.t3c_password
        "allow" -> R.string.t3c_allow
        else -> R.string.t3j_on_you
    })

    fun line(context: Context, items: List<T3Item>, now: Long): AssistantCardView.Line {
        val item = items.first()
        if (items.size > 1) return AssistantCardView.Line("question", items.size, context.getString(R.string.t3j_line_several, items.size), null)
        fun made(words: String, side: String? = null) = AssistantCardView.Line(icon(item), 1, words, side)
        val named = word(context, item)
        item.snoozedUntil?.takeIf { T3ChatCards.isSnoozedAt(it, now) }?.let { T3Inbox.millis(it) }?.let {
            return made(context.getString(R.string.t3j_line_reminder, named, Formats.time(context, it)))
        }
        val closes = T3Inbox.millis(item.closesAt)?.takeIf { it > now }
        if (closes != null && (item.kind == T3Kind.YESNO || item.kind == T3Kind.SECRET))
            return made(named, context.getString(R.string.t3j_line_closes, Formats.time(context, closes)))
        quizCount(context, item)?.let { return made(context.getString(R.string.t3j_line_quiz, it.answered, it.total)) }
        if (item.kind == T3Kind.APPROVAL) return made("$named ${title(item)}")
        return made(context.getString(R.string.t3j_line_title, named, title(item)))
    }

    private fun menuIcon(context: Context, name: String) =
        app.olauncher.t3.CardArt.get(context).icon(name).joinToString("\n") { it.replace('#', 'X') }

    fun menu(context: Context, anchor: View, items: List<T3Item>, remind: AssistantRemind) {
        val later = items.filter { canRemind(it) }
        val drop = items.singleOrNull()?.takeIf { canDrop(it) }
        val actions = listOfNotNull(
            drop?.let { item ->
                HoldAction(context.getString(R.string.t3j_drop_this), menuIcon(context, "failed"), color = T3Colors.RED, key = "cardDrop") {
                    if (!T3Gate.refusesItem(context, item)) confirmDrop(context, item)
                }
            },
            if (later.isEmpty()) null else HoldAction(context.getString(R.string.t3j_remind_later), menuIcon(context, "clock"), key = "cardRemind") {
                times(context, anchor, later, remind)
            },
        )
        HoldMenu.show(anchor, actions)
    }

    private fun times(context: Context, anchor: View, items: List<T3Item>, remind: AssistantRemind) {
        val now = System.currentTimeMillis()
        val actions = T3ChatCards.remindTimes(remind, now).map { time ->
            val words = when (time.choice) {
                RemindChoice.SOON -> if (remind.minutes % 60 == 0) context.resources.getQuantityString(R.plurals.t3j_in_hours, remind.minutes / 60, remind.minutes / 60)
                    else context.resources.getQuantityString(R.plurals.t3j_in_minutes, remind.minutes, remind.minutes)
                RemindChoice.TONIGHT -> context.getString(R.string.t3j_tonight)
                RemindChoice.TOMORROW -> context.getString(R.string.t3j_tomorrow)
            }
            HoldAction(words + "\n" + Formats.time(context, time.atMs), menuIcon(context, "clock"), key = "cardTime${time.choice.ordinal}") {
                val allowed = items.filterNot { T3Gate.refusesItem(context, it) }
                val at = if (time.choice == RemindChoice.SOON) System.currentTimeMillis() + remind.minutes * 60_000L else time.atMs
                if (allowed.isNotEmpty()) T3ChatAct.snooze(context, allowed, at)
            }
        }
        HoldMenu.show(anchor, actions.reversed())
    }

    private fun confirmDrop(context: Context, item: T3Item) {
        val answered = quizCount(context, item)?.answered ?: 0
        val deleted = if (answered > 0) context.resources.getQuantityString(R.plurals.t3j_drop_answers, answered, answered) else null
        val then = context.getString(when {
            item.runEnded -> R.string.t3j_drop_stopped
            item.kind == T3Kind.SECRET -> R.string.t3j_drop_password
            (item.quiz?.questions?.size ?: 0) > 1 && item.kind == T3Kind.QUIZ -> R.string.t3j_drop_goes_on
            else -> R.string.t3j_drop_no_answer
        })
        Sheet(context).setMascot(Mascot.WARNING).setTitle(R.string.t3j_drop_title)
            .setMessage(listOfNotNull(deleted, then).joinToString(" "))
            .setNegativeButton(R.string.t3j_keep_it, null)
            .setPositiveButton(R.string.t3j_drop_it) { _, _ -> T3ChatAct.drop(context, item) }
            .setDestructive().show()
    }
}
