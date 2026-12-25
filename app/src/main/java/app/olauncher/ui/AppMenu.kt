package app.olauncher.ui

import android.content.res.ColorStateList
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import app.olauncher.helper.Lists

internal object AppMenu {

    fun warn(button: TextView) {
        if (!Lists.on(button.context)) return
        button.setTextColor(Style.DANGER)
        TextViewCompat.setCompoundDrawableTintList(button, ColorStateList.valueOf(Style.DANGER))
    }
}
