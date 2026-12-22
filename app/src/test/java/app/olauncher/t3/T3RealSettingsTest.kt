package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3RealSettingsTest {

    private val body = javaClass.getResource("/t3/settings.json")!!.readText()
    private val real = T3ServerSettingsRules.parse(body)!!
    private val pc = "93187f7c-ce9f-4722-9ffb-cdf5bd769073"
    private val mac = "7145fb64-c74a-4479-ab20-b9fffa099888"

    @Test fun everyRowOfTheServerIsReadAndEditable() {
        assertEquals(188, real.settings.size)
        assertEquals(7, real.groups.size)
        assertTrue(real.settings.all { s -> real.groups.any { it.id == s.group } && s.label.isNotBlank() && T3ServerSettingsRules.editable(s) })
    }

    @Test fun rowsOfOneMachineSayWhichInWords() {
        val rows = real.settings.filter { it.id.endsWith(".gradleBuilds") }
        assertEquals(listOf("Builds at once · Scratch PC", "Builds at once · Scratch Mac"), rows.map { T3ServerSettingsRules.rowLabel(it, real.machines) })
        assertTrue(real.settings.filter { it.machine != null }.none { "{" in T3ServerSettingsRules.rowLabel(it, real.machines) })
        assertNull(real.get("presenceMinutes")!!.machine)
    }

    @Test fun numbersKeepTheirLimitsAndNone() {
        val most = real.get("quiz.maxQuestionsPerRound")!!
        assertNull(most.value)
        assertEquals("No limit", most.type.none)
        assertEquals(1 to 120, real.get("presenceMinutes")!!.type.let { it.min to it.max })
        assertNull(real.get("threadList.order")!!.type.max)
    }

    @Test fun quietHoursAreTheServersOwn() {
        assertEquals(true, T3Quiet.now(real, null, 23 * 60))
        assertEquals(true, T3Quiet.now(real, null, 7 * 60 + 30))
        assertEquals(false, T3Quiet.now(real, null, 8 * 60))
        val off = T3SettingEdits.overlay(real, listOf(T3SettingEdit.Put("quiet.enabled", false)))
        assertEquals(false, T3Quiet.now(off, """{"settings":{"quietHours":{"enabled":true,"start":"22:00","end":"07:00"}}}""", 23 * 60))
    }

    @Test fun orderedRowsAreDragged() {
        val dragged = real.settings.filter { T3ServerSettingsRules.draggable(it) }.map { it.id }
        assertEquals(setOf("models.secondOpinions", "models.fallbackOrder", "threadList.order", "watchdog.checks.machineHealth.stayOnline", "watchdog.agent.models"), dragged.toSet())
    }

    @Test fun entriesShowTheServersWords() {
        val order = T3ServerSettingsRules.entryLabels(real.get("threadList.order")!!, real.machines)
        assertEquals("needsYou" to "Needs you", order.first())
        assertEquals("Open chats", order.toMap()["openChat"])
        val exact = real.get("models.fallbackOrder")!!.copy(value = listOf("newest:opus", "claudeAgent/claude-sonnet-5-5"), valueLabel = "Newest Opus, Claude Sonnet 5.5")
        assertEquals(listOf("Newest Opus", "Claude Sonnet 5.5"), T3ServerSettingsRules.entryLabels(exact, real.machines).map { it.second })
        val stay = real.get("watchdog.checks.machineHealth.stayOnline")!!
        assertTrue(T3ServerSettingsRules.entryLabels(stay, real.machines).isEmpty())
        assertEquals(listOf(pc, mac), T3ServerSettingsRules.optionsOf(stay, real.machines).map { it.value })
        assertEquals("", T3ServerSettingsRules.optionsOf(real.get("machines.heavy")!!, real.machines).first().value)
    }

    @Test fun aHeadingIsLeftOutWhenARowUnderItSaysTheSame() {
        val watchdog = T3ServerSettingsRules.sections(real.inGroup("watchdog"))
        assertTrue(watchdog.none { (name, rows) -> name.isNotEmpty() && rows.any { it.label == name } })
        assertEquals(real.inGroup("watchdog"), watchdog.flatMap { it.second })
        val assistant = T3ServerSettingsRules.sections(real.inGroup("assistant"))
        assertFalse("Personality" in assistant.map { it.first })
        assertTrue("Details" in assistant.map { it.first })
    }

    @Test fun modelsOfferedDependOnTheRow() {
        assertEquals(listOf("opus", "sonnet", "haiku"), T3ServerSettingsRules.newestFor("models.journal"))
        assertTrue("astra" in T3ServerSettingsRules.newestFor("models.computerUse"))
        assertFalse("astra" in T3ServerSettingsRules.newestFor("models.routine"))
        assertFalse(T3ServerSettingsRules.offersModel("models.journal", T3Model("codex", "gpt-6.3-astra")))
        assertTrue(T3ServerSettingsRules.offersModel("models.journal", T3Model("claudeAgent", "claude-haiku-5-5")))
        assertTrue(T3ServerSettingsRules.offersModel("models.routine", T3Model("codex", "gpt-6.3-astra")))
    }

    @Test fun quickEditsOfOneListAllLand() {
        val edits = listOf(
            T3SettingEdit.Toggle("threadList.folded", "settled", false),
            T3SettingEdit.Toggle("threadList.folded", "toRead", true),
            T3SettingEdit.Toggle("threadList.folded", "openChat", true),
        )
        val shown = T3SettingEdits.overlay(real, edits).get("threadList.folded")!!
        assertEquals(listOf("working", "toRead", "openChat"), shown.value)
        assertEquals("Working, To read, Open chats", shown.valueLabel)
        assertEquals(listOf("working", "settled"), real.get("threadList.folded")!!.value)
    }

    @Test fun anEditAppliesToTheLatestListNotTheOneOnScreen() {
        val row = real.get("models.fallbackOrder")!!
        val changedElsewhere = row.copy(value = listOf("newest:opus", "newest:sonnet", "newest:neon"))
        assertEquals(listOf("newest:neon", "newest:sonnet", "newest:opus"), T3SettingEdits.apply(T3SettingEdit.Order(row.id, listOf("newest:neon", "newest:opus")), changedElsewhere))
        assertEquals(listOf("newest:sonnet", "newest:neon"), T3SettingEdits.apply(T3SettingEdit.Remove(row.id, "newest:opus"), changedElsewhere))
        assertEquals(changedElsewhere.value, T3SettingEdits.apply(T3SettingEdit.Add(row.id, "newest:sonnet"), changedElsewhere))
        val removedElsewhere = row.copy(value = listOf("newest:neon"))
        assertEquals(listOf("newest:neon"), T3SettingEdits.apply(T3SettingEdit.Order(row.id, listOf("newest:opus", "newest:neon")), removedElsewhere))
    }

    @Test fun aDraggedListKeepsItsOrderWhenAnEntryIsAdded() {
        val dragged = T3SettingEdit.Order("threadList.order", listOf("settled", "needsYou", "working", "waiting", "toRead", "openChat"))
        val shown = T3SettingEdits.overlay(real, listOf(dragged)).get("threadList.order")!!
        assertEquals(dragged.values, shown.value)
        assertEquals("Settled, Needs you, Working, Waiting, To read, Open chats", shown.valueLabel)
    }

    @Test fun anEditShowsItsWordsBeforeTheServerAnswers() {
        fun label(edit: T3SettingEdit) = T3SettingEdits.overlay(real, listOf(edit)).get(edit.id)!!.valueLabel
        assertEquals("No limit", label(T3SettingEdit.Put("quiz.maxQuestionsPerRound", null)))
        assertEquals("7 min", label(T3SettingEdit.Put("presenceMinutes", 7)))
        assertEquals("Off", label(T3SettingEdit.Put("escalateMinutes", 0)))
        assertEquals("Claude Sonnet 5.5", label(T3SettingEdit.Put("models.routine", "claudeAgent/claude-sonnet-5-5", "Claude Sonnet 5.5")))
        assertEquals("Scratch Mac", label(T3SettingEdit.Add("watchdog.checks.machineHealth.stayOnline", mac)))
    }

    @Test fun anEditToTheSameValueReadsJustLikeTheServersRow() {
        val changed = real.settings.filter { s -> T3SettingEdits.overlay(real, listOf(T3SettingEdit.Put(s.id, s.value))).get(s.id) != s }
        assertEquals(emptyList<String>(), changed.map { s -> s.id + ": " + s.valueLabel + " / " + T3SettingEdits.overlay(real, listOf(T3SettingEdit.Put(s.id, s.value))).get(s.id)!!.valueLabel })
    }
}
