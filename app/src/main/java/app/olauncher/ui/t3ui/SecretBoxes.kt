package app.olauncher.ui.t3ui

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import app.olauncher.t3.SecretMemory

class SecretBoxes(context: Context, private val key: String, private val boxes: List<Pair<String, EditText>>) {

    private val app = context.applicationContext
    private var on = false

    init {
        for ((name, box) in boxes) box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (on) SecretMemory.write(key, name, s ?: "")
            }
        })
    }

    fun start() {
        if (on) return
        SecretMemory.arrive(key, this)
        for ((name, box) in boxes) {
            val kept = SecretMemory.read(key, name)
            if (kept.isEmpty()) continue
            box.setText(kept)
            box.setSelection(box.length())
        }
        on = true
        for ((name, box) in boxes) SecretMemory.write(key, name, box.text ?: "")
    }

    fun stop() {
        if (!on) return
        on = false
        boxes.forEach { (_, box) -> blank(box) }
        SecretMemory.leave(app, key, this)
    }

    fun finish() {
        on = false
        boxes.forEach { (_, box) -> blank(box) }
        SecretMemory.drop(key)
    }

    companion object {
        fun blank(box: EditText) {
            val e = box.text ?: return
            if (e.isNotEmpty()) e.replace(0, e.length, "\u0000".repeat(e.length))
            e.clear()
        }
    }
}
