package app.olauncher.t3

import android.content.Context
import android.os.Bundle
import app.olauncher.helper.Dictation
import app.olauncher.helper.VoiceNotes
import java.io.File

object T3VoiceSend {

    fun on(context: Context) = T3QuickStore.sendInBackground(context)

    fun join(before: String, words: String): String =
        listOf(before.trimEnd(), words.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    fun restored(before: T3Draft, now: T3Draft): T3Draft = before.merged(now)

    fun notificationId(base: Int, key: String): Int = if (key.isEmpty()) base else base + 1 + (key.hashCode() and 0xFFFF)

    fun words(context: Context, keepOnFailure: Boolean = true, done: (File?, String?) -> Unit) {
        val app = context.applicationContext
        val file = Dictation.recorder?.file
        val said = StringBuilder()
        Dictation.redirect(onText = { said.append(' ').append(it.trim()) }, onEnded = { ok ->
            val words = said.toString().trim()
            done(file, words.takeIf { ok && it.isNotEmpty() })
        })
        Dictation.done(app, keepOnFailure = keepOnFailure)
    }

    private val boxes = mutableMapOf<String, (String) -> Boolean>()

    fun showing(key: String, box: (String) -> Boolean) { boxes[key] = box }

    fun gone(key: String, box: (String) -> Boolean) { if (boxes[key] === box) boxes.remove(key) }

    fun arrived(context: Context, key: String, words: String) {
        if (boxes[key]?.invoke(words) == true) return
        T3Drafts.update(context, key) { it.copy(text = join(it.text, words)) }
        if (key == T3QuickRules.DRAFT_KEY || key == T3AssistantSend.DRAFT_KEY) T3QuickStore.setWordsWaiting(context, true, key)
    }

    fun left(context: Context, key: String, page: Pair<Int, Bundle>? = null) {
        val recorder = Dictation.recorder ?: return
        val app = context.applicationContext
        val keep = recorder.recordedMs >= T3PhoneSettings.discardAskMs(app)
        words(app, keepOnFailure = keep) { file, words ->
            if (words != null) arrived(app, key, words)
            else if (keep && file?.exists() == true) T3Push.voiceNotSent(app, true, page, key.takeIf { page != null }.orEmpty())
        }
    }

    fun send(
        context: Context,
        out: T3Outgoing,
        page: Pair<Int, Bundle>?,
        beforeSend: (T3Outgoing) -> Unit = {},
        needsWords: Boolean = false,
        autoShot: String? = null,
        result: (T3Outgoing, T3SendOutcome, T3Failure?) -> Unit,
    ) {
        val app = context.applicationContext
        val before = out.draft
        val now = System.currentTimeMillis()
        before.files.forEach { f -> f.path?.let { runCatching { File(it).setLastModified(now) } } }
        T3Drafts.update(app, out.draftKey) { T3Draft() }
        words(app) { file, words ->
            val silent = words == null && (before.canSend || needsWords) && (file?.exists() != true || VoiceNotes.nothingHeardIn(file))
            if (silent && needsWords) {
                file?.delete()
                T3Files.delete(before.files)
            } else if (words != null || silent) {
                if (silent) file?.delete()
                val o = out.copy(draft = before.copy(text = join(before.text, words.orEmpty())))
                beforeSend(o)
                T3Outbox.send(app, o, unreachableWaits = true) { outcome, failure -> result(o, outcome, failure) }
            } else {
                T3Files.delete(before.files.filter { it.id == autoShot })
                T3Drafts.update(app, out.draftKey) { d -> restored(if (autoShot == null) before else before.minus(autoShot), d) }
                T3Push.voiceNotSent(app, file?.exists() == true, page, out.draftKey.takeIf { page != null }.orEmpty())
            }
        }
    }
}
