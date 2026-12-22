package app.olauncher.helper

import app.olauncher.t3.T3PhoneSettings
import android.content.Context
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import java.time.Duration

/**
 * Claude, for the journal: cleaning up a day's note when asked (Clean up on its page: rambling, dictated
 * or typed in a hurry, rewritten to read well with every fact and the person's voice kept), and
 * summarising a long note ([JournalSummaries]). Nothing is cleaned up without being asked. Only with an
 * Anthropic API key, which is kept on the phone alone (not in the backup).
 */
object AiTidy {


    private val CLEAN_UP = """
        You clean up someone's private journal entry for the day. Much of it was dictated out loud and written down by a phone's speech recognition while they thought aloud; some may have been typed in a hurry. So it rambles: filler words, false starts, sentences abandoned halfway and started again, the same point circled back to, repeated words, missing or wrong punctuation, capitals in the middle of sentences where the speaker paused, and words the recogniser misheard.

        Rewrite it so it reads well: clear sentences that flow from one to the next, in paragraphs, as if they had sat down and written it properly. Make sense of the mumbling.
        - Work out what they meant in each muddled stretch and write that plainly. Join fragments into whole sentences, drop false starts, filler (um, uh, like, you know, I mean, yeah, sort of, kind of, so yeah) and repeats, and say a point once where they said it twice the same way.
        - Fix words the recogniser clearly misheard when the right word is obvious from context (a medicine, a person, an app or a place named elsewhere in the entry, say). When it isn't obvious, keep the words as they were.
        - Keep every fact: each event, name, place, time, number, dose, amount, plan, decision, worry, feeling and opinion, however small. Shorter is fine only because the rambling has gone, never because something they said was dropped.
        - Keep their voice: first person, their own words and phrases where they work, their tone (blunt, funny, low, excited), their swearing, Australian or British spelling as they use it. Keep things in the order they said them unless a sentence plainly belongs with an earlier one.
        - Don't add anything they didn't say: no advice, comments, conclusions, feelings they didn't express, or details filled in.
        - Plain text only: paragraphs separated by a blank line, no headings, lists, quotation marks around the whole thing, or notes about what you changed.

        Reply with the cleaned-up entry inside <entry></entry> and nothing else.
    """.trimIndent()

    private val SUMMARY = """
        You summarise someone's journal entry for the day, so that scrolling back through their journal they can see at a glance what the day held.

        Write one short sentence of at most 20 words, in the first person, as if they wrote it: the main thing they felt or that happened, and anything they decided. Use their own words where you can. Leave out the rest rather than cramming it in. Don't add advice, judgement or anything they didn't say.

        Reply with the summary inside <summary></summary> and nothing else.
    """.trimIndent()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("ai_tidy", Context.MODE_PRIVATE)

    fun key(context: Context): String? = prefs(context).getString("key", null)?.takeIf { it.isNotBlank() }

    fun setKey(context: Context, key: String?) {
        prefs(context).edit().apply { if (key.isNullOrBlank()) remove("key") else putString("key", key.trim()) }.apply()
    }

    fun isOn(context: Context) = key(context) != null

    /**
     * [note], a day's journal entry, cleaned up; null if it couldn't be (no key, no network, refused, or
     * the reply left too much out), with [lastError] saying why. Blocks: off the main thread.
     */
    fun cleanUp(context: Context, note: String): String? {
        val reply = ask(context, CLEAN_UP, cleanUpMessage(note), BetaOutputConfig.Effort.HIGH) ?: return null
        return readCleanUp(note, reply).also { if (it == null) lastError = whyRejected(note, reply) }
    }

    /** What's sent to Claude with [note] */
    fun cleanUpMessage(note: String) = "<entry>\n${note.trim()}\n</entry>"

    /** The cleaned-up entry in [reply] to [note], or null if there isn't one or it can't stand in for the note */
    fun readCleanUp(note: String, reply: String): String? =
        tagged(reply, "entry")?.let { tidyBlankLines(it) }?.takeIf { Transcript.acceptCleanUp(note, it) }

    private fun whyRejected(note: String, reply: String): String {
        val entry = tagged(reply, "entry") ?: return "Reply had no entry"
        return "Reply was ${Transcript.wordCount(entry)} words for ${Transcript.wordCount(note)}"
    }

    /** [text] with at most one blank line between paragraphs and no spaces at line ends */
    fun tidyBlankLines(text: String): String =
        text.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim()

    /** A sentence or two summing up [note], a day's journal entry; null if it couldn't be. Blocks: off the main thread. */
    fun summarise(context: Context, note: String): String? =
        ask(context, SUMMARY, "<entry>\n$note\n</entry>", BetaOutputConfig.Effort.LOW)?.let { tagged(it, "summary") }

    /** What's inside [reply]'s <[tag]></[tag]>, or null if it isn't there */
    fun tagged(reply: String, tag: String): String? =
        Regex("<$tag>(.*?)</$tag>", RegexOption.DOT_MATCHES_ALL).find(reply)?.groupValues?.get(1)?.trim()?.ifEmpty { null }

    /** Why the last request came back with nothing, to show when something couldn't be done */
    @Volatile
    var lastError: String? = null
        private set

    /** Claude's reply to [message] under [system], thinking as hard as [effort]; null if there's no key, it failed, or it didn't finish */
    private fun ask(context: Context, system: String, message: String, effort: BetaOutputConfig.Effort): String? {
        lastError = null
        val key = key(context) ?: return null.also { lastError = "No API key" }
        val client = AnthropicOkHttpClient.builder()
            .apiKey(key)
            .timeout(Duration.ofMinutes(3))
            // Debug builds only: a stand-in server for testing on the emulator
            .apply { if (app.olauncher.BuildConfig.DEBUG) prefs(context).getString("test_url", null)?.let { baseUrl(it) } }
            .build()
        return try {
            val params = MessageCreateParams.builder()
                .model(T3PhoneSettings.journalModel(context))
                .maxTokens(16_000L)
                .system(system)
                .addUserMessage(message)
                .outputConfig(BetaOutputConfig.builder().effort(effort).build())
                // If the model declines, another one has a go
                .addBeta("server-side-fallback-2026-07-01")
                .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
                .build()
            val reply = client.beta().messages().create(params)
            val stop = reply.stopReason().orElse(null)
            if (stop != BetaStopReason.END_TURN) return null.also { lastError = "Stopped early ($stop)" }
            reply.content().mapNotNull { block -> block.text().orElse(null)?.text() }.joinToString("")
        } catch (e: Exception) {
            e.printStackTrace()
            lastError = when (e) {
                is com.anthropic.errors.UnauthorizedException -> "API key not accepted"
                is com.anthropic.errors.AnthropicIoException -> "No connection"
                // Its message carries the API's own reason (no credit, unknown model, a bad parameter)
                else -> (e.message ?: e.javaClass.simpleName).replace(Regex("\\s+"), " ").take(300)
            }
            null
        } finally {
            client.close()
        }
    }
}
