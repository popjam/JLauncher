package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Test

class T3OnlyWhenTest {

    private fun shown(moves: String, rule: String = ""","onlyWhen":{"id":"moves","is":["sometimes"]}"""): List<String> {
        val all = T3ServerSettingsRules.parse("""{"groups":[],"settings":[
            {"id":"moves","label":"Moves","group":"a","type":{"kind":"text","max":9},"value":"$moves","valueLabel":""},
            {"id":"every","label":"Every","group":"a","type":{"kind":"number","min":2,"max":9,"unit":"s"},"value":3,"valueLabel":"3 s"$rule}]}""")!!
        return all.settings.filter { T3ServerSettingsRules.applies(it, all) }.map { it.id }
    }

    @Test
    fun aRowShowsOnlyForTheValuesItNames() {
        assertEquals(listOf("moves", "every"), shown("sometimes"))
        assertEquals(listOf("moves"), shown("home"))
    }

    @Test
    fun aRowWithoutARuleOrWithOneAboutAnUnknownSettingShows() {
        assertEquals(listOf("moves", "every"), shown("home", ""))
        assertEquals(listOf("moves", "every"), shown("home", ""","onlyWhen":{"id":"gone","is":["x"]}"""))
    }
}
