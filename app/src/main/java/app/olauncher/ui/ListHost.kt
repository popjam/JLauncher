package app.olauncher.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.getColorFromAttr

internal fun Fragment.listHost(create: () -> Fragment): View {
    val context = requireContext()
    val owner = this
    return ViewPager2(context).apply {
        id = R.id.siblingPager
        setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
        adapter = object : FragmentStateAdapter(owner) {
            override fun getItemCount() = 1
            override fun createFragment(position: Int): Fragment = create()
        }
        (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
    }
}
