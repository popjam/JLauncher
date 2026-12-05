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

    private val people = holdList<String>(
        onReorder = { shown -> saveOrder(shown, keys) },
        onRemove = { picked -> hideAll(ListPages.PEOPLE, picked) },
        removeLabel = R.string.hide,
    )

    override fun render() {
        val context = requireContext()
        val all = ListSources.people(context)
        keys = all.map { it.key }
        val byKey = all.associateBy { it.key }
        people.attach(rows, scroll)
        val shown = ordered(keys)
        if (shown.isEmpty()) rows.addView(emptyRow(getString(R.string.list_no_people)))
        shown.forEach { key ->
            val person = byKey[key] ?: return@forEach
            val row = row(person.name, ListIcons.PERSON, ListSources.personColor(key), ListSources.agoText(context, person.last))
            rows.addView(row)
            people.item(row, key, label = person.name, onTap = { openPerson(key) }, actions = listOf(
                HoldList.Action(getString(R.string.hide)) { hideItem(key) },
            ))
        }
    }
}
