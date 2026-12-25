package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import androidx.fragment.app.Fragment
import app.olauncher.helper.Lists

abstract class ListHostFragment(private val source: String) : DetailPagerFragment() {
    override val listId = source

    internal abstract fun cards(): DetailPageFragment

    override fun newPage(): DetailPageFragment = cards()

    override fun newPage(key: String): Fragment =
        if (Lists.pages(requireContext())) DataListPageFragment.of(source, key) else cards()

    override fun args(key: String): Bundle =
        if (context?.let { Lists.pages(it) } == true) Bundle().apply {
            putString(DataLists.SOURCE, source)
            putString(DataLists.KEY, key)
        } else Bundle()

    override fun keyOf(args: Bundle) = ""

    override fun listKeys(context: Context) = listOf("")
}

class NewsletterRunHostFragment : ListHostFragment(NewsletterRows.RUN) {
    override fun cards() = NewsletterRunPageFragment()
}

class NewsletterScheduleHostFragment : ListHostFragment(NewsletterRows.SCHEDULE) {
    override fun cards() = NewsletterSchedulePageFragment()
}

class JLauncherUseHostFragment : ListHostFragment(UseRows.SOURCE) {
    override fun cards() = JLauncherUsePageFragment()
}
