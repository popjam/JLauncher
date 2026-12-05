package app.olauncher.ui

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import app.olauncher.R
import app.olauncher.helper.Websites
import app.olauncher.helper.showToast

// Adding a website from the app list's search, and changing a website's address from its hold menu

private fun field(context: Context, text: String, hint: Int, type: Int) = EditText(context).apply {
    setText(text)
    setHint(hint)
    setSingleLine()
    inputType = type
    setSelection(this.text.length)
}

private fun column(context: Context, vararg fields: EditText) = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    fields.forEach { addView(it) }
}

/** "Add website": its address and a name made from it, both editable; [onAdd] gets them when they're usable */
internal fun askNewWebsite(context: Context, address: String, onAdd: (address: String, name: String) -> Unit) {
    val addressField = field(context, address, R.string.website_address, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
    val nameField = field(context, Websites.nameFor(address), R.string.website_name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
    Sheet(context)
        .setTitle(R.string.website_add)
        .showKeyboard()
        .setView(column(context, addressField, nameField))
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.add) { _, _ ->
            val typed = Websites.addressFrom(addressField.text.toString())
                ?: return@setPositiveButton context.showToast(context.getString(R.string.website_not_address))
            val name = nameField.text.toString().trim().ifEmpty { Websites.nameFor(typed) }
            onAdd(typed, name)
        }
        .show()
}

/** A website's address, to change; [onSave] gets the new one when it's usable */
internal fun askWebsiteAddress(context: Context, current: String, onSave: (String) -> Unit) {
    val addressField = field(context, current, R.string.website_address, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
    Sheet(context)
        .setMascot(Mascot.SETTINGS)
        .setTitle(R.string.website_address)
        .showKeyboard()
        .setView(column(context, addressField))
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save) { _, _ ->
            val typed = Websites.addressFrom(addressField.text.toString())
                ?: return@setPositiveButton context.showToast(context.getString(R.string.website_not_address))
            onSave(typed)
        }
        .show()
}
