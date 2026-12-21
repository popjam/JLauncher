package app.olauncher.ui.t3ui

import android.content.Context
import android.text.InputType
import android.view.ActionMode
import android.view.DragEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.appcompat.widget.AppCompatEditText

class SecretField(context: Context, val secret: Boolean) : AppCompatEditText(context) {

    var shown = false
        private set

    private val strip = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            strip(menu)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            strip(menu)
            return true
        }

        override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?) = false
        override fun onDestroyActionMode(mode: ActionMode?) {}
    }

    init {
        isSaveEnabled = false
        freezesText = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
        isSingleLine = true
        customSelectionActionModeCallback = strip
        customInsertionActionModeCallback = strip
        setOnDragListener { _, _ -> true }
        applyType()
    }

    private fun strip(menu: Menu?) {
        menu ?: return
        for (id in BLOCKED) menu.removeItem(id)
        for (i in menu.size() - 1 downTo 0) {
            val item = menu.getItem(i)
            if (item.intent?.action == android.content.Intent.ACTION_PROCESS_TEXT) menu.removeItem(item.itemId)
        }
    }

    fun show(visible: Boolean) {
        if (!secret) return
        shown = visible
        val at = selectionEnd.coerceAtLeast(0)
        applyType()
        setSelection(at.coerceAtMost(length()))
    }

    private fun applyType() {
        val variation = when {
            !secret -> InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            shown -> InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            else -> InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val face = typeface
        inputType = InputType.TYPE_CLASS_TEXT or variation or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        typeface = face
    }

    fun value(): String = text?.toString().orEmpty()

    fun wipe() {
        val e = text ?: return
        if (e.isNotEmpty()) e.replace(0, e.length, "\u0000".repeat(e.length))
        e.clear()
    }

    override fun getAutofillType(): Int = View.AUTOFILL_TYPE_NONE

    override fun onTextContextMenuItem(id: Int): Boolean = if (id in BLOCKED) false else super.onTextContextMenuItem(id)

    override fun onDragEvent(event: DragEvent?): Boolean = false

    companion object {
        private val BLOCKED = intArrayOf(android.R.id.copy, android.R.id.cut, android.R.id.shareText)
    }
}
