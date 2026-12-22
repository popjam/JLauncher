package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3SettingsEditTest {

    private val body = """{"groups":[{"id":"models","label":"Models"},{"id":"assistant","label":"Assistant"}],
        "settings":[
        {"id":"assistant.name","label":"Name","group":"assistant","type":{"kind":"text","max":40},"value":"Pip","help":"What it is called"},
        {"id":"assistant.topics","label":"Topics","group":"assistant","type":{"kind":"list","options":[{"value":"mail","label":"Mail"},{"value":"day","label":"Day"}]},"value":["day"]},
        {"id":"models.fallbackOrder","label":"Backup order","group":"models","type":{"kind":"models"},"value":["newest:opus","claudeAgent/claude-sonnet-5-5"]},
        {"id":"watchdog.after","label":"After","group":"models","type":{"kind":"numbers","min":1},"value":[5,10]},
        {"id":"assistant.words","label":"Words","group":"assistant","type":{"kind":"texts"},"value":["a","b"]},
        {"id":"assistant.plain","label":"Plain","group":"assistant","type":{"kind":"switch"},"value":true}],"machines":[]}"""

    private val settings = T3ServerSettingsRules.parse(body)!!

    @Test fun helpIsKeptWhenSentAndAbsentOtherwise() {
        assertEquals("What it is called", settings.get("assistant.name")!!.help)
        assertNull(settings.get("assistant.plain")!!.help)
    }

    @Test fun everyRowKindIsEditable() {
        assertTrue(settings.settings.all { T3ServerSettingsRules.editable(it) })
    }

    @Test fun neonIsOfferedAndAstraIsNot() {
        assertEquals(listOf("opus", "sonnet", "haiku", "neon"), T3ServerSettingsRules.NEWEST)
        assertEquals("Newest Neon", T3ServerSettingsRules.newestLabel("neon"))
    }

    @Test fun modelLabelsShowNewestOrTheModelName() {
        assertEquals("Newest Opus", T3ServerSettingsRules.modelLabel("newest:opus"))
        assertEquals("claude-sonnet-5-5", T3ServerSettingsRules.modelLabel("claudeAgent/claude-sonnet-5-5"))
    }

    @Test fun movingStopsAtTheEnds() {
        val l = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), T3ServerSettingsRules.moved(l, 1, -1))
        assertEquals(listOf("a", "c", "b"), T3ServerSettingsRules.moved(l, 1, 1))
        assertEquals(l, T3ServerSettingsRules.moved(l, 0, -1))
        assertEquals(l, T3ServerSettingsRules.moved(l, 2, 1))
        assertEquals(l, T3ServerSettingsRules.moved(l, 5, 1))
    }

    @Test fun togglingKeepsTheOptionsOrder() {
        val options = listOf(T3SettingOption("a", "A"), T3SettingOption("b", "B"), T3SettingOption("c", "C"))
        assertEquals(listOf("a", "b"), T3ServerSettingsRules.toggled(options, listOf("b"), "a", true))
        assertEquals(listOf("a"), T3ServerSettingsRules.toggled(options, listOf("a", "b"), "b", false))
        assertEquals(listOf("a", "b"), T3ServerSettingsRules.toggled(options, listOf("a", "b"), "b", true))
    }

    @Test fun numbersNeedWholeValuesAtOrAboveTheMinimum() {
        assertEquals(listOf(5, 10, 30), T3ServerSettingsRules.parseNumbers("5, 10 30", 1))
        assertNull(T3ServerSettingsRules.parseNumbers("5, x", 1))
        assertNull(T3ServerSettingsRules.parseNumbers("0, 5", 1))
        assertEquals(emptyList<Int>(), T3ServerSettingsRules.parseNumbers("", 1))
        assertFalse(T3ServerSettingsRules.parseNumbers("1.5", null) != null)
    }

    @Test fun listValuesReadAsTextsAndNumbers() {
        assertEquals(listOf("a", "b"), T3ServerSettingsRules.texts(settings.get("assistant.words")!!.value))
        assertEquals(listOf(5, 10), T3ServerSettingsRules.numbers(settings.get("watchdog.after")!!.value).map { it.toInt() })
    }
}
