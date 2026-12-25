package app.olauncher.ui

import app.olauncher.R

/**
 * The People list page: everyone in touch often enough ([app.olauncher.helper.PeopleList.people]) with
 * a person icon in their colour and when you were last in touch, most recent first until rows are
 * dragged. Tap opens their page; the hold menu has Hide.
 */
class PeopleListFragment : ListPageFragment() {

    override val title: String get() = getString(R.string.list_people)
    override val titleIcon: String get() = StatIcons.SOCIAL
    override val settingsRoute: NavRoute get() = Routes.settings(this, Routes.SETTINGS_PEOPLE)
    override val arrangeName: String get() = ListSources.arrangeName(ListPages.PEOPLE)

    private var keys = emptyList<String>()

    /** What the rows show, read off the main thread: each person's name and last day in touch, most recent first */
    private data class Row(val key: String, val name: String, val last: java.time.LocalDate)

    override val loadsOffMain = true

    override fun load(context: android.content.Context): Any = ListSources.people(context).map { Row(it.key, it.name, it.last) }

    private val people = holdList<String>(
        onReorder = { shown -> saveOrder(shown, keys) },
        onRemove = { picked -> hideAll(ListPages.PEOPLE, picked) },
        removeLabel = R.string.hide,
    )

    override fun render() {
        val context = requireContext()
        @Suppress("UNCHECKED_CAST") val all = loaded as? List<Row> ?: return
        keys = all.map { it.key }
        val byKey = all.associateBy { it.key }
        people.attach(rows, scroll)
        val shown = ordered(keys)
        if (shown.isEmpty()) rows.addView(emptyRow(getString(R.string.list_no_people)))
        shown.forEach { key ->
            val person = byKey[key] ?: return@forEach
            val row = row(person.name, ListIcons.PERSON, ListSources.personColor(key), ListSources.agoText(context, person.last))
            rows.addView(row)
            people.item(row, key, label = person.name, open = NavRoute(R.id.personPageFragment, PersonPageFragment.args(key)), onTap = { openPerson(key) }, actions = listOfNotNull(
                settingsAction { Routes.itemSettings(this, Routes.SETTINGS_PEOPLE, key) },
                HoldList.Action(getString(R.string.hide)) { hideItem(key) },
            ))
        }
    }
}
