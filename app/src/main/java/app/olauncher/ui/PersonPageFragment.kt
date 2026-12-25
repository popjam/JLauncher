package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.PeopleList
import app.olauncher.helper.PeriodMode
import java.time.LocalDate

internal fun personRoute(name: String) = NavRoute(R.id.personPageFragment, PersonPageFragment.args(app.olauncher.helper.People.nameKey(name)), name)

/** Opens the page of the person [name] (any spelling of their name) by [Nav.open]'s rule */
internal fun Fragment.openPerson(name: String) =
    openPage(R.id.personPageFragment, PersonPageFragment.args(app.olauncher.helper.People.nameKey(name)))

/**
 * One person, from the People list or held wherever people show (People's cards, a day's People card):
 * when you were last in touch, messages and calls over a period, contact over time, the days in touch on
 * a calendar and by weekday, and mood on those days against the others. Cards without data aren't shown.
 */
class PersonPageFragment : DetailPageFragment() {

    companion object {
        /** Argument: the person's key ([app.olauncher.helper.People.nameKey] of their name) */
        const val PERSON = "person"
        fun args(key: String) = bundleOf(PERSON to key)

        private val PERIODS = listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL)
    }

    private val key get() = requireArguments().getString(PERSON).orEmpty()

    override val title: String get() = PeopleList.names(ListSources.peopleDays(requireContext()))[key] ?: key
    override val icon: String get() = ListIcons.PERSON
    override val arrangeName get() = "page.person"
    override val headerColor: Int get() = ListSources.personColor(key)
    override val parentRoute get() = Routes.list(this, ListPages.PEOPLE)
    override val settingsRoute get() = Routes.itemSettings(this, Routes.SETTINGS_PEOPLE, key)

    override fun render() {
        val days = ListSources.peopleDays(requireContext())
        val byDay = PeopleList.byPerson(days)[key].orEmpty().filterValues { it.total > 0 }
        if (byDay.isEmpty()) {
            Card(getString(R.string.person_last)).showNote(getString(R.string.person_none))
            return
        }
        val first = days.keys.minOrNull() ?: byDay.keys.min()
        lastCard(byDay)
        contactCard(byDay, first)
        val series = DailySeries(byDay.mapValues { it.value.total.toFloat() }, first, DailyUnit.COUNT, headerColor)
        dailyTrendCard(series)
        dailyHowOftenCard(series)
        dailyWeekdayCard(series)
        moodCard(byDay.keys, days.keys)
    }

    /** The last day in touch, and what it was */
    private fun lastCard(byDay: Map<LocalDate, PeopleList.Contact>) {
        val last = byDay.keys.max()
        val contact = byDay.getValue(last)
        val card = Card(getString(R.string.person_last))
        card.scene.visibility = android.view.View.GONE
        card.headline(ListSources.agoText(requireContext(), last), contactText(contact))
    }

    private fun contactText(c: PeopleList.Contact) = listOfNotNull(
        resources.getQuantityString(R.plurals.people_messages, c.messages, c.messages).takeIf { c.messages > 0 },
        resources.getQuantityString(R.plurals.people_calls, c.calls, c.calls).takeIf { c.calls > 0 },
        duration(c.talkMs).takeIf { c.talkMs > 0 }?.let { getString(R.string.people_talking, it) },
    ).joinToString(" · ")

    /** Messages and calls in the period chosen, side by side */
    private fun contactCard(byDay: Map<LocalDate, PeopleList.Contact>, first: LocalDate) {
        val anyCalls = byDay.values.any { it.calls > 0 }
        periodCard(getString(R.string.person_contact), PERIODS, first, PeriodMode.MONTH) { card, shown ->
            val inPeriod = byDay.filterKeys { it in shown }.values
            val total = inPeriod.fold(PeopleList.Contact(0, 0, 0L)) { a, b -> a + b }
            tiles(card, null, if (anyCalls) listOf(
                total.messages.toString() to getString(R.string.person_messages),
                total.calls.toString() to getString(R.string.person_calls),
                duration(total.talkMs) to getString(R.string.person_on_calls),
            ) else listOf(
                total.messages.toString() to getString(R.string.person_messages),
                inPeriod.size.toString() to getString(R.string.person_days),
            ))
        }
    }

    /** Average mood on days in touch against the other days counted, when both have a few */
    private fun moodCard(inTouch: Set<LocalDate>, counted: Set<LocalDate>) {
        val data = MoodStore(requireContext()).load()
        fun mood(date: LocalDate) = data.days[date.toString()]?.face(MoodStore.MOOD)?.let { MoodStore.score(it).toFloat() }
        val (with, without) = counted.partition { it in inTouch }
        val moodWith = with.mapNotNull { mood(it) }
        val moodWithout = without.mapNotNull { mood(it) }
        if (moodWith.size < 2 || moodWithout.size < 2) return
        tiles(Card(getString(R.string.person_mood)), null, listOf(
            decimal(moodWith.average().toFloat()) to getString(R.string.person_mood_with),
            decimal(moodWithout.average().toFloat()) to getString(R.string.person_mood_without),
        ))
    }
}

/** The people's pages side by side, in the People list's order */
class PersonPagerFragment : DetailPagerFragment() {
    override val listId = ListPages.PEOPLE
    override val listSource = PersonList.SOURCE
    override fun newPage() = PersonPageFragment()
    override fun args(key: String): Bundle = PersonPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(PersonPageFragment.PERSON).orEmpty()
    override fun listKeys(context: Context): List<String> = ListSources.people(context).map { it.key }
}

/** A day's People card: who you were in touch with that day; holding one opens their page */
internal fun CardPageFragment.dayPeopleCard(date: LocalDate) {
    val days = ListSources.peopleDays(requireContext())
    val day = days[date] ?: return
    val one = PeopleList.byPerson(mapOf(date to day)).mapNotNull { (key, d) -> d[date]?.takeIf { it.total > 0 }?.let { key to it } }
    if (one.isEmpty()) return
    val names = PeopleList.names(days)
    val sorted = one.sortedWith(compareByDescending<Pair<String, PeopleList.Contact>> { it.second.total }.thenBy { it.first })
    val card = Card(getString(R.string.day_people), icon = StatIcons.CHAT, iconColor = faint(200))
    card.topList(sorted.size, more = card.moreList(date.toString(), StatIcons.CHAT) {
        sorted.map { (key, c) -> DataRow(key, names[key] ?: key, StatIcons.CHAT, ListSources.personColor(key), c.total.toString(),
            open = NavRoute(R.id.personPageFragment, PersonPageFragment.args(key))) }
    }) { n ->
        val top = sorted.take(n)
        card.describe = { i ->
            val (key, c) = top[i as Int]
            listOfNotNull(names[key] ?: key,
                resources.getQuantityString(R.plurals.people_messages, c.messages, c.messages).takeIf { c.messages > 0 },
                resources.getQuantityString(R.plurals.people_calls, c.calls, c.calls).takeIf { c.calls > 0 },
                duration(c.talkMs).takeIf { c.talkMs > 0 }).joinToString("\n")
        }
        card.opens = { i -> top.getOrNull(i as Int)?.let { (key, _) -> openPage(R.id.personPageFragment, PersonPageFragment.args(key)) } }
        horizontalBars(card, top.map { (key, c) -> Triple(names[key] ?: key, c.total, ListSources.personColor(key)) }) { it.toString() }
    }
}
