package app.olauncher.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.DayRange
import app.olauncher.helper.Lists
import app.olauncher.helper.getColorFromAttr
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The day pages ([DayPageFragment]), side by side from the first day with anything in it up to today:
 * swiping goes a day either way, pulling down closes them.
 */
class DayFragment : Fragment(), PageHost {

    private var pager: ViewPager2? = null

    override val scrolls = HashMap<String, Int>()

    override fun lock(on: Boolean) {
        pager?.isUserInputEnabled = !on
    }

    private val voiceAdded: (LocalDate, String) -> Unit = { _, _ -> DataLists.changed(DayList.SOURCE) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app.olauncher.helper.VoiceNotes.addListener(voiceAdded)
    }

    override fun onDestroyView() {
        app.olauncher.helper.VoiceNotes.removeListener(voiceAdded)
        DayList.facesOpen = null
        pager = null
        super.onDestroyView()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val today = LocalDate.now()
        val opened = arguments?.getString(DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.coerceAtMost(today) ?: today
        val earliest = DayRange.earliest(MoodStore(context).let { it.known() ?: it.load() }.days.keys, today)
        val first = DayRange.first(earliest, today, opened)
        val dates = RowGate.unlocked(context, (0..ChronoUnit.DAYS.between(first, today)).map { first.plusDays(it) }, opened) { NavRoute(R.id.dayFragment, args(it)) }
        val lists = Lists.pages(context)
        val pager = ViewPager2(context).apply {
            catchQuickSwipes()
            // With an id its pages are kept while a page opened from it is on top, and reused coming back
            id = R.id.siblingPager
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            neighboursAfterFirstFrame()
            adapter = object : FragmentStateAdapter(this@DayFragment) {
                override fun getItemCount() = dates.size
                override fun createFragment(position: Int): Fragment =
                    if (lists) DataListPageFragment.of(DayList.SOURCE, dates[position].toString())
                    else DayPageFragment().apply { arguments = bundleOf(DATE to dates[position].toString()) }
            }
            setCurrentItem(dates.indexOf(opened).coerceAtLeast(0), false)
            // Remembered, so coming back (from a stat's page, say) returns to the day swiped to
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val before = arguments?.getString(DATE)
                    val now = dates[position].toString()
                    if (now != before && RowGate.refuses(context, R.id.dayFragment, bundleOf(DATE to now))) {
                        post { setCurrentItem(dates.indexOfFirst { it.toString() == before }.coerceAtLeast(0), true) }
                        return
                    }
                    if (now != before) DayList.facesOpen = null
                    arguments?.putString(DATE, now)
                }
            })
        }
        this.pager = pager
        if (lists) return pager
        return PullDismissLayout(context).apply {
            addView(pager)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            // Pulling up: the Days list at the day shown ([Routes.days])
            pullUpTo(this@DayFragment) {
                val shown = arguments?.getString(DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
                Routes.days(this@DayFragment, shown)
            }
        }
    }

    companion object {
        const val DATE = "date"

        fun args(date: LocalDate) = bundleOf(DATE to date.toString())
    }
}
