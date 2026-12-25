package app.olauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HoldWordsTest {

    private class Kind(val res: String, val id: String, val icon: String, val short: String?)

    private val strings = File("src/main/res/values").listFiles { f -> f.name.startsWith("strings") }!!.flatMap { f ->
        Regex("""<string name="(\w+)"[^>]*>(.*?)</string>""").findAll(f.readText()).map { it.groupValues[1] to it.groupValues[2].replace("\\'", "'") }
    }.toMap()

    private val kinds = Regex("""Kind\(R\.string\.(\w+), "([^"]+)", R\.drawable\.(\w+)(?:, R\.string\.(\w+))?\)""")
        .findAll(File("src/main/java/app/olauncher/ui/HoldRow.kt").readText())
        .map { Kind(it.groupValues[1], it.groupValues[2], it.groupValues[3], it.groupValues[4].ifEmpty { null }) }.toList()

    private fun word(k: Kind) = strings.getValue(k.short ?: k.res)

    @Test
    fun everyWordFitsUnderItsIcon() {
        assertTrue(kinds.size > 50)
        val long = kinds.map { word(it) }.filter { it.length > 9 || '%' in it }
        assertTrue("Words too long for a hold button: $long", long.isEmpty())
    }

    @Test
    fun noneShowsThePlainDot() {
        assertEquals(emptyList<String>(), kinds.filter { it.icon == "ic_hold_dot" }.map { it.res })
        kinds.forEach { assertTrue(it.icon, File("src/main/res/drawable/${it.icon}.xml").exists()) }
    }

    @Test
    fun oneThingAndAllOfThemLookDifferent() {
        val of = kinds.associateBy { it.res }
        val money = listOf("essential_this", "essential_not_this", "essential_group", "essential_not_group", "essential_reset_this", "essential_reset_group", "money_open_category")
            .map { of.getValue(it) }
        assertEquals(money.size, money.map { it.icon }.toSet().size)
        assertEquals(money.size, money.map { word(it) }.toSet().size)
        assertNotEquals(of.getValue("subscription_is").icon, of.getValue("subscription_not").icon)
    }

    @Test
    fun everyActionInTheAppIsKnown() {
        val known = kinds.map { strings.getValue(it.res) }.toSet()
        val asked = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { f ->
            f.readLines().filter { "icon =" !in it && "R.drawable." !in it }.flatMap { line ->
                Regex("""\b(?:HoldList\.|DataLists\.)?(?:Action|DataAction)\((?:\w+\.)*(?:getString)\(R\.string\.(\w+)""").findAll(line).map { it.groupValues[1] to f.name }
            }
        }.toList()
        assertTrue(asked.size > 20)
        assertEquals(emptyList<Pair<String, String>>(), asked.filter { strings.getValue(it.first) !in known }.distinct())
    }
}
