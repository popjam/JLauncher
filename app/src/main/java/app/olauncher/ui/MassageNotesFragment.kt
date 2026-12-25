package app.olauncher.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.MassageSync
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.showToast
import java.util.concurrent.Executors

class MassageNotesFragment : Fragment() {

    private val id get() = arguments?.getString(ID).orEmpty()
    private val client get() = arguments?.getBoolean(CLIENT) == true
    private val keptKey get() = "massage.notes|$client|$id"
    private val route get() = if (client) MassageRoutes.client(id) else MassageRoutes.appointment(id)

    private var input: EditText? = null
    private var savedWord: SavedWord? = null
    private var sent = ""
    private val handler = Handler(Looper.getMainLooper())
    private val saveSoon = Runnable { save() }

    private fun stored(): String = MassageSync.cached(requireContext()).let { if (client) it.client(id)?.notes else it.appointment(id)?.sessionNotes }.orEmpty()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        sent = stored()
        val unsent = KeptText.take(context, keptKey)
        val header = pageHeader(context, StatIcons.BOOK, arguments?.getString(TITLE).orEmpty()) { close() }.holdOpens(this) {
            save()
            ProjectFolders.settingsRoute(this, if (client) "massage/clients" else "massage/appointments")
        }
        savedWord = SavedWord(header)
        val box = EditText(context).apply {
            setText(unsent ?: sent)
            textSize = Style.TEXT_TITLE
            setTextColor(ink)
            setHintTextColor(ColorUtils.setAlphaComponent(ink, 110))
            setLineSpacing(4.dpToPx().toFloat(), 1.1f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity = Gravity.TOP or Gravity.START
            background = null
            isVerticalScrollBarEnabled = false
            setPadding(24.dpToPx(), 14.dpToPx(), 24.dpToPx(), 8.dpToPx())
            doAfterTextChanged {
                savedWord?.show(false)
                handler.removeCallbacks(saveSoon)
                handler.postDelayed(saveSoon, SAVE_DELAY_MS)
            }
        }
        input = box
        val scroll = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 48.dpToPx(), 0, 96.dpToPx())
                addView(header)
                addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            view.updatePadding(bottom = maxOf(insets.getInsets(WindowInsetsCompat.Type.ime()).bottom, insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom))
            insets
        }
        if (unsent != null) handler.postDelayed(saveSoon, SAVE_DELAY_MS)
        return PullDismissLayout(context).apply {
            addView(FrameLayout(context).apply {
                setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
                isClickable = true
                addView(scroll)
            })
            onDismiss = { close() }
            pullUpTo(this@MassageNotesFragment) { route }
        }
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        input?.hideKeyboard()
        input = null
        savedWord = null
        super.onDestroyView()
    }

    private fun close() {
        if (isAdded) findNavController().popBackStack()
    }

    private fun save() {
        handler.removeCallbacks(saveSoon)
        val text = input?.text?.toString()?.trim() ?: return
        val before = sent
        if (text == before.trim()) return
        sent = text
        val app = requireContext().applicationContext
        val id = id
        val client = client
        val key = keptKey
        KeptText.remember(app, key, text, before)
        saver.execute {
            val ok = runCatching { MassageSync.saveNotes(app, id, text, client) }.getOrDefault(false)
            main.post {
                if (ok) {
                    if (sent == text) KeptText.forget(app, key)
                    DataLists.changed()
                } else app.showToast(app.getString(R.string.massage_not_saved))
                if (view == null) return@post
                if (!ok) {
                    if (sent == text) sent = before
                } else if (input?.text?.toString()?.trim() == text) savedWord?.show(true)
            }
        }
    }

    companion object {
        private const val ID = "notesOf"
        private const val CLIENT = "notesClient"
        private const val TITLE = "notesTitle"
        private const val SAVE_DELAY_MS = 1500L

        private val saver = Executors.newSingleThreadExecutor { Thread(it, "massage-notes").apply { isDaemon = true } }
        private val main = Handler(Looper.getMainLooper())

        fun route(id: String, title: String, client: Boolean) =
            NavRoute(R.id.massageNotesFragment, bundleOf(ID to id, CLIENT to client, TITLE to title), title)
    }
}
