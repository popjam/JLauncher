package app.olauncher.ui

import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import kotlin.math.sign

internal fun ViewPager2.catchQuickSwipes() {
    val list = getChildAt(0) as? RecyclerView ?: return
    val snap = list.onFlingListener ?: return
    list.onFlingListener = object : RecyclerView.OnFlingListener() {
        override fun onFling(velocityX: Int, velocityY: Int): Boolean {
            list.scrollBy(velocityX.sign, velocityY.sign)
            return snap.onFling(velocityX, velocityY)
        }
    }
}
