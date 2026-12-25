package app.olauncher.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.AiTidy
import app.olauncher.helper.JournalSync
import app.olauncher.helper.JournalText
import app.olauncher.helper.Transcript
import app.olauncher.helper.VoiceNotes
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One day's note on a page of its own (a page of [JournalEntriesFragment]), to read or write at length: the whole page scrolls with the
 * text, the line being typed stays above the keyboard, and it's saved as it's written. Record adds
 * spoken words to the end, and Clean up has Claude rewrite it to read well (undoable for a few seconds).
 * Opened from a search, the search's words are marked until it's changed.
 */
class JournalEntryFragment : Fragment() {

    private lateinit var store: MoodStore
    private lateinit var date: LocalDate
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var input: EditText
    private lateinit var words: TextView
    private lateinit var savedWord: SavedWord
    private lateinit var cleanUp: TextView

    /** The note as last saved (or loaded), to tell whether there's anything to save */
    private var saved = ""
    private val handler = Handler(Looper.getMainLooper())
    private val saveSoon = Runnable { save() }
    private var marked = false

    /** The note before the last Clean up, while it can still be undone */
    private var beforeCleanUp: String? = null

    /** The note as Clean up left it: typing anything else ends the chance to undo */
    private var cleanedUp: String? = null
    private var cleaning = false
    private val endUndo = Runnable { endUndo() }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        store = MoodStore(context)
        date = arguments?.getString(DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        fun faint(alpha: Int) = ColorUtils.setAlphaComponent(ink, alpha)
        val day = store.load().days[date.toString()]
        saved = day?.note.orEmpty()

        words = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_SMALL
            setTextColor(faint(150))
        }
        val meta = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            day?.mood?.let { mood ->
                val levels = Faces.levels(context)
                addView(PixelFaceView(context).apply {
                    this.mood = mood
                    wear(levels)
                }, Faces.spot(levels != null, 22).apply { marginEnd = 10.dpToPx() })
            }
            addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            cleanUp = pillButton(context, ink, getString(R.string.journal_clean_up), null) { cleanUpTapped() }
            addView(cleanUp, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 8.dpToPx() })
            addView(pillButton(context, ink, getString(R.string.journal_open_day), null) {
                save()
                openDayFromNote(date)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 8.dpToPx() })
            addView(voiceButton(ink) { record() })
        }
        input = EditText(context).apply {
            setText(saved)
            hint = getString(R.string.note_hint)
            textSize = Style.TEXT_TITLE
            setTextColor(ink)
            setHintTextColor(faint(110))
            setLineSpacing(4.dpToPx().toFloat(), 1.1f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity = Gravity.TOP or Gravity.START
            background = null
            // Grows with the text: the page scrolls, not the box
            isVerticalScrollBarEnabled = false
            setPadding(0, 8.dpToPx(), 0, 8.dpToPx())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (marked && s != null) unmark(s)
                    if (cleanedUp != null && s?.toString() != cleanedUp) endUndo()
                    showWords()
                    if (s?.toString().orEmpty().trim() != saved.trim()) savedWord.show(false)
                    handler.removeCallbacks(saveSoon)
                    handler.postDelayed(saveSoon, SAVE_DELAY_MS)
                    if (hasFocus()) post { keepCursorVisible() }
                }
            })
            setOnFocusChangeListener { _, focused -> if (!focused) save() else post { keepCursorVisible() } }
        }
        content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dpToPx(), 48.dpToPx(), 20.dpToPx(), 96.dpToPx())
            addView(pageHeader(context, StatIcons.BOOK, title(date)) { close() }.also { savedWord = SavedWord(it) }
                .holdOpens(this@JournalEntryFragment) { save(); Routes.settings(this@JournalEntryFragment, SettingsFragment.NOTES) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = (-20).dpToPx() })
            addView(meta, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 4.dpToPx() })
            // Takes the rest of the page, so a tap anywhere below the text starts writing
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                topMargin = 14.dpToPx()
                marginStart = 4.dpToPx()
                marginEnd = 4.dpToPx()
            })
        }
        scroll = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = true
            isFillViewport = true
            addView(content)
        }
        // The keyboard takes the bottom of the page: the text stops above it
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.updatePadding(bottom = maxOf(ime, bars))
            if (input.hasFocus()) view.post { keepCursorVisible() }
            insets
        }
        showWords()
        showCleanUp()
        markSearch(arguments?.getString(QUERY).orEmpty())
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(scroll)
        }
        return page
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        VoiceNotes.addListener(voiceAdded)
        JournalSync.addListener(beforeMac, macTaken)
    }

    override fun onResume() {
        super.onResume()
        // Changed elsewhere meanwhile (on the day page, say) and not here: shown as it is now
        val now = store.load().days[date.toString()]?.note.orEmpty()
        if (now != saved && input.text.toString() == saved) {
            saved = now
            input.setText(now)
        }
    }

    override fun onPause() {
        save()
        // A long note changed here gets its summary made again (nothing happens if it didn't change)
        app.olauncher.helper.JournalSummaries.refreshLater(requireContext(), date)
        super.onPause()
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        VoiceNotes.removeListener(voiceAdded)
        JournalSync.removeListener(beforeMac, macTaken)
        input.hideKeyboard()
        super.onDestroyView()
    }

    private fun close() {
        save()
        input.hideKeyboard()
        findNavController().popBackStack()
    }

    private fun save() {
        handler.removeCallbacks(saveSoon)
        if (view == null) return
        val text = input.text?.toString().orEmpty()
        if (text.trim() == saved.trim()) return
        store.setNote(date, text)
        saved = text
        savedWord.show(true)
    }

    private fun record() {
        save()
        recordVoiceNote(date)
    }

    /** Spoken words, already added to the day's note: onto the end here too, keeping anything typed meanwhile */
    private val voiceAdded: (LocalDate, String) -> Unit = { day, text ->
        if (day == date && view != null) {
            val now = input.text?.toString().orEmpty().trimEnd()
            val cursor = input.selectionEnd
            val typing = input.hasFocus()
            input.setText(if (now.isEmpty()) text else now + "\n\n" + text)
            // Typing meanwhile: the cursor stays where it was
            if (typing && cursor >= 0) input.setSelection(cursor.coerceAtMost(input.length()))
            saved = store.load().days[date.toString()]?.note.orEmpty()
            // Typed meanwhile and not yet saved: saved with the new words
            save()
            if (!typing) scroll.post { scroll.smoothScrollTo(0, content.height) }
        }
    }

    /** Notes from the Mac about to go in: what's typed here is saved first, to go in with them */
    private val beforeMac: () -> Unit = { if (view != null) save() }

    /** Notes from the Mac went in: this one shown as it is now, the cursor kept where it was */
    private val macTaken: (Set<LocalDate>) -> Unit = { dates ->
        if (date in dates && view != null) {
            val now = store.load().days[date.toString()]?.note.orEmpty()
            val cursor = input.selectionEnd
            saved = now
            input.setText(now)
            if (input.hasFocus() && cursor >= 0) input.setSelection(cursor.coerceAtMost(input.length()))
        }
    }

    private fun showWords() {
        val count = Transcript.wordCount(input.text?.toString().orEmpty())
        words.text = if (count == 0) "" else resources.getQuantityString(R.plurals.journal_words, count, count)
        if (::cleanUp.isInitialized) showCleanUp()
    }

    /** Clean up, Cleaning up… while Claude works, or Undo just after; hidden with nothing written */
    private fun showCleanUp() {
        val undoing = beforeCleanUp != null
        cleanUp.text = getString(when {
            cleaning -> R.string.journal_cleaning_up
            undoing -> R.string.journal_clean_up_undo
            else -> R.string.journal_clean_up
        })
        cleanUp.alpha = if (cleaning) 0.5f else 1f
        cleanUp.visibility = if (undoing || cleaning || input.text?.isNotBlank() == true) View.VISIBLE else View.GONE
    }

    private fun cleanUpTapped() {
        if (cleaning) return
        if (beforeCleanUp != null) return undoCleanUp()
        val context = requireContext()
        if (!AiTidy.isOn(context)) return Toast.makeText(context, R.string.journal_clean_up_no_key, Toast.LENGTH_LONG).show()
        save()
        val note = saved
        if (note.isBlank()) return
        cleaning = true
        showCleanUp()
        val app = context.applicationContext
        Thread {
            val cleaned = AiTidy.cleanUp(app, note)
            val why = AiTidy.lastError
            handler.post { cleanedUp(app, note, cleaned, why) }
        }.start()
    }

    /** Claude's answer for [note]: in place of it, if it's still the note, with a few seconds to undo */
    private fun cleanedUp(appContext: android.content.Context, note: String, cleaned: String?, why: String?) {
        cleaning = false
        if (view == null) {
            // Left meanwhile: put in the store if the note is still as it was sent, and its summary made again for it
            if (cleaned != null && store.replaceNote(date, note, cleaned)) app.olauncher.helper.JournalSummaries.refreshLater(appContext, date)
            return
        }
        if (cleaned == null) {
            showCleanUp()
            Toast.makeText(requireContext(), getString(R.string.journal_clean_up_failed, why ?: ""), Toast.LENGTH_LONG).show()
            return
        }
        // Typed in or a recording added meanwhile: left as it is
        if (input.text?.toString()?.trim() != note.trim() || !store.replaceNote(date, note, cleaned)) {
            showCleanUp()
            Toast.makeText(requireContext(), R.string.journal_clean_up_changed, Toast.LENGTH_LONG).show()
            return
        }
        beforeCleanUp = note
        cleanedUp = cleaned
        saved = cleaned
        setTextKeepingEnd(cleaned)
        showCleanUp()
        handler.removeCallbacks(endUndo)
        handler.postDelayed(endUndo, UNDO_MS)
    }

    private fun undoCleanUp() {
        val before = beforeCleanUp ?: return
        endUndo()
        setTextKeepingEnd(before)
        save()
    }

    /** [text] in place of the note; while typing, the cursor goes to its end rather than its start */
    private fun setTextKeepingEnd(text: String) {
        input.setText(text)
        if (input.hasFocus()) input.setSelection(input.length())
    }

    /** The note from before Clean up is gone for good */
    private fun endUndo() {
        handler.removeCallbacks(endUndo)
        beforeCleanUp = null
        cleanedUp = null
        if (view != null) showCleanUp()
    }

    /** Scrolls just enough that the line with the cursor is above the keyboard */
    private fun keepCursorVisible() {
        if (view == null) return
        val layout = input.layout ?: return
        val line = layout.getLineForOffset(input.selectionEnd.coerceAtLeast(0))
        var top = 0
        var v: View = input
        while (v !== content) {
            top += v.top
            v = v.parent as? View ?: return
        }
        val lineBottom = top + input.paddingTop + layout.getLineBottom(line) + 24.dpToPx()
        val lineTop = top + input.paddingTop + layout.getLineTop(line) - 24.dpToPx()
        val visible = scroll.height - scroll.paddingBottom
        when {
            lineBottom > scroll.scrollY + visible -> scroll.scrollTo(0, lineBottom - visible)
            lineTop < scroll.scrollY -> scroll.scrollTo(0, lineTop.coerceAtLeast(0))
        }
    }

    /** Marks each of [query]'s words in the note and scrolls to the first */
    private fun markSearch(query: String) {
        val text = input.text ?: return
        val ranges = JournalText.matchRanges(text.toString(), JournalText.words(query))
        ranges.forEach { range ->
            text.setSpan(BackgroundColorSpan(JournalText.MARK), range.first, range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        marked = ranges.isNotEmpty()
        val first = ranges.firstOrNull()?.first ?: return
        input.post {
            val layout = input.layout ?: return@post
            val y = input.top + input.paddingTop + layout.getLineTop(layout.getLineForOffset(first))
            scroll.scrollTo(0, (y - scroll.height / 3).coerceAtLeast(0))
        }
    }

    private fun unmark(text: Editable) {
        marked = false
        text.getSpans(0, text.length, BackgroundColorSpan::class.java).forEach { text.removeSpan(it) }
    }

    private fun title(date: LocalDate): String {
        val pattern = if (date.year == LocalDate.now().year) "EEE d MMMM" else "EEE d MMM yyyy"
        return date.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
    }

    companion object {
        const val DATE = "date"
        const val QUERY = "query"
        private const val SAVE_DELAY_MS = 1500L

        /** How long Clean up can be undone for */
        private const val UNDO_MS = 8000L

        fun args(date: LocalDate, query: String = "") = bundleOf(DATE to date.toString(), QUERY to query)
    }
}
