package app.olauncher.t3

import app.olauncher.assistant.AssistantSettings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class T3PagesTest {

    private val settings = T3ServerSettingsRules.parse(File("src/test/resources/t3/settings-pages.json").readText())!!
    private val pages = settings.pages!!
    private val lines = pages.pages.flatMap { it.lines }

    private fun ids(control: T3LineControl): List<String> = when (control) {
        is T3LineControl.Setting -> listOf(control.id)
        is T3LineControl.Member -> listOf(control.id)
        is T3LineControl.Choice -> listOf(control.id)
        is T3LineControl.Own -> listOf(control.id)
        is T3LineControl.Joined -> listOfNotNull(control.on) + control.parts.map { it.id }
        is T3LineControl.Ticks -> control.parts.map { it.id }
        else -> emptyList()
    }

    @Test
    fun everyLineNamesASettingThePhoneHas() {
        val missing = lines.flatMap { ids(it.control) }.filter { settings.get(it) == null }
        assertTrue(missing.toString(), missing.isEmpty())
        val phone = lines.mapNotNull { (it.control as? T3LineControl.Phone)?.id }.filter { AssistantSettings.def(it) == null }
        assertTrue(phone.toString(), phone.isEmpty())
        pages.pages.mapNotNull { it.parent }.forEach { assertNotNull(it, pages.page(it)) }
        lines.mapNotNull { (it.control as? T3LineControl.Page)?.page }.forEach { assertNotNull(it, pages.page(it)) }
    }

    @Test
    fun everyLineOfTheSampleIsKept() {
        val sent = JSONObject(File("src/test/resources/t3/settings-pages.json").readText()).getJSONArray("pages")
        val count = (0 until sent.length()).sumOf { sent.getJSONObject(it).getJSONArray("rows").length() }
        assertEquals(count - 1, pages.pages.sumOf { it.rows.size })
    }

    @Test
    fun theProjectOrderPageKeepsItsProjectsInOrder() {
        val order = pages.page("order")!!
        val values = T3PageValues(settings, projectOrder = { listOf("title:jlauncher", "title:tama") })
        assertEquals(listOf("JLauncher", "Tama"), T3PageRules.rows(order, values).filterIsInstance<T3PageLine>().map { it.name })
    }

    @Test
    fun draggingKeepsWhatThePhoneDoesNotShow() {
        assertEquals(
            listOf("c", "new", "a", "added"),
            T3SettingEdits.apply(T3SettingEdit.Order("x", listOf("c", "a", "added"), addMissing = true),
                settings.get("assistant.moodOrder")!!.copy(value = listOf("a", "new", "c"))),
        )
    }

    @Test
    fun theButtonSettingsAreFadedAsTheirOldRowsWere() {
        fun dim(id: String, vararg values: Pair<String, Any?>) = T3PageRules.phoneDim(id) { key -> values.toMap()[key]?.let { T3PhoneValue(it) } }
        listOf("pa.pillStyle", "pa.pill.file").forEach {
            assertTrue(dim(it, "pa.pills" to false))
            assertFalse(dim(it, "pa.pills" to true))
        }
        assertTrue(dim("pa.iconsOpen", "pa.sideButton" to "chat", "pa.pills" to true))
        assertFalse(dim("pa.iconsOpen", "pa.sideButton" to "chat", "pa.pills" to false))
        assertTrue(dim("pa.iconsOpen", "pa.sideButton" to "card", "pa.pills" to false))
        val off = listOf("file", "photo", "image", "screenshots", "copy").map { "pa.pill.$it" to false }.toTypedArray()
        assertFalse(dim("pa.iconsOpen", "pa.sideButton" to "chat", "pa.pills" to true, *off))
        assertFalse(dim("pa.pills", "pa.pills" to false))
    }

    @Test
    fun theSceneRowsAreFadedWhileTheSceneIsOff() {
        fun dim(id: String, scene: Boolean) = T3PageRules.phoneDim(id) { key -> if (key == "home.scene") T3PhoneValue(scene) else null }
        assertTrue(dim("home.sceneWeather", false))
        assertTrue(dim("home.sceneSleepMinutes", false))
        assertFalse(dim("home.scene", false))
        assertFalse(dim("home.sceneWeather", true))
    }

    @Test
    fun linesThisBuildCannotOpenAreLeftOut() {
        fun line(key: String, control: String) = """{"key":"$key","name":"$key","desc":"","control":$control}"""
        fun page(id: String, vararg rows: String, more: String = "") =
            """{"id":"$id","title":"$id","icon":"gear"$more,"rows":[${rows.joinToString(",")}]}"""
        val json = listOf(
            page(
                "assist",
                """{"heading":"New"}""",
                line("memories", """{"kind":"page","page":"memories"}"""),
                line("changesNew", """{"kind":"page","page":"empty"}"""),
                line("jobs", """{"kind":"action","action":"openJobs"}"""),
                line("later", """{"kind":"somethingNew","id":"x"}"""),
                line("bare", """{"kind":"page"}"""),
                line("phoneNew", """{"kind":"phone","id":"pa.notYet"}"""),
                line("projectNew", """{"kind":"project","project":"title:a","what":"colour"}"""),
                line("chain", """{"kind":"page","page":"outer"}"""),
                """{"heading":"Messages"}""",
                line("chat", """{"kind":"action","action":"chatLook"}"""),
                line("changes", """{"kind":"page","page":"changes"}"""),
                """{"heading":"Last"}""",
            ),
            page("empty", line("jobs2", """{"kind":"action","action":"openJobs"}""")),
            page("outer", line("inner", """{"kind":"page","page":"empty"}""")),
            page("changes", more = ""","each":"changes""""),
        ).joinToString(",", """{"pages":[""", "]}")
        val read = T3PageRules.parse(JSONObject(json))!!
        val assist = read.page("assist")!!
        assertEquals(listOf("chat", "changes"), assist.lines.map { it.key })
        assertEquals(T3LineControl.Action("changes"), assist.lines.last().control)
        assertNull(read.page("changes"))
        assertEquals(listOf("Messages"), assist.rows.filterIsInstance<T3PageHeading>().map { it.heading })
        assertTrue(read.children("assist").isEmpty())
    }

    @Test
    fun thePhoneWordsValuesAsTheServerDoes() {
        val values = T3PageValues(settings, pages.own)
        val different = lines.filter { it.control !is T3LineControl.Phone && it.control !is T3LineControl.Project && it.control !is T3LineControl.Action }
            .mapNotNull { line ->
                val now = T3PageRules.shown(line, values)
                if (now.value.orEmpty() == line.value.orEmpty() && now.on == line.on && now.dim == line.dim) null
                else "${line.key}: ${line.value}/${line.on}/${line.dim} became ${now.value}/${now.on}/${now.dim}"
            }
        assertTrue(different.joinToString("\n"), different.isEmpty())
    }

    @Test
    fun theNumberPopUpUsesTheRowsOwnUnitWord() {
        listOf("min" to "3", "s" to "60", "%" to "20", "days" to "1", "days" to "7", "characters" to "16", "words" to "30").forEach { (unit, number) ->
            assertEquals(T3PageRules.amount(number.toInt(), unit).removePrefix(number).trim(), T3PageRules.unitWord(number, unit))
        }
        assertEquals("", T3PageRules.unitWord("", "min"))
        assertEquals("", T3PageRules.unitWord("4", ""))
    }

    @Test
    fun lockLinesGoThroughTheLocksOwnSettings() {
        val shown = lines.flatMap { ids(it.control) }.filter { it.startsWith("t3Lock.") }.toSet()
        assertEquals(setOf("t3Lock.graceSeconds"), shown.filterNot { T3LockLines.handles(it) }.toSet())
        shown.filter { T3LockLines.handles(it) }.forEach { id ->
            val type = settings.get(id)!!.type
            val choices: List<Any> = if (type.kind == "switch") listOf(true, false) else type.options.map { it.value }
            choices.forEach { choice ->
                val changed = T3LockLines.with(T3Lock.Settings(), id, choice)
                assertEquals(id, choice, T3LockLines.value(changed, id))
                assertEquals(choice, T3LockLines.value(T3Lock.Settings.of(changed.json()), id))
                assertEquals(choice, T3LockLines.over(settings, changed).get(id)!!.value)
            }
        }
    }

    @Test
    fun editingLockLinesDoesNotLoosenARunningLock() {
        val strict = T3Lock.Settings(paReplies = false, notifications = T3Lock.Notify.HOLD)
        var loose = strict
        listOf("t3Lock.quickSheet", "t3Lock.browser", "t3Lock.raycast").forEach { loose = T3LockLines.with(loose, it, false) }
        loose = T3LockLines.with(loose, "t3Lock.notifications", "normal")
        val start = app.olauncher.helper.AppLocks.Now(1_000_000L, 5_000L, 1)
        val (first, snap) = T3Lock.resolve(2_000_000L, false, null, { strict }, null, start)
        val (later, _) = T3Lock.resolve(2_000_000L, false, null, { loose }, snap, app.olauncher.helper.AppLocks.Now(1_100_000L, 105_000L, 1))
        assertEquals(strict, first!!.settings)
        assertEquals(strict, later!!.settings)
        T3Lock.Surface.entries.forEach {
            assertEquals(it.name, T3Lock.locks(first, it), T3Lock.locks(later, it))
            assertEquals(it.name, T3Lock.locks(first, it, pa = true), T3Lock.locks(later, it, pa = true))
        }
        assertFalse(T3Lock.assistantLocked(later))
        val (_, held) = T3Lock.resolve(2_000_000L, false, null, { strict }, null, start) { 60_000L }
        assertEquals(60_000L, T3Lock.resolve(2_000_000L, false, null, { strict }, T3Lock.Snap.of(held!!.json().toString()), start) { 600_000L }.first!!.graceMs)
        val old = T3Lock.Snap.of(held.json().also { it.remove("graceMs") }.toString())!!
        val (updated, kept) = T3Lock.resolve(2_000_000L, false, null, { strict }, old, start) { 30_000L }
        assertEquals(30_000L, updated!!.graceMs)
        assertEquals(30_000L, T3Lock.resolve(2_000_000L, false, null, { strict }, kept, start) { 600_000L }.first!!.graceMs)
    }

    @Test
    fun editingLockLinesDoesNotLoosenARunningLockdown() {
        val strict = T3Lock.Settings(paReplies = false, notifications = T3Lock.Notify.HOLD)
        var loose = strict
        listOf("t3Lock.quickSheet", "t3Lock.browser", "t3Lock.raycast").forEach { loose = T3LockLines.with(loose, it, false) }
        val (first, snap) = T3Lock.resolve(null, true, null, { strict }, null, app.olauncher.helper.AppLocks.Now(1_000_000L, 5_000L, 1))
        val (later, _) = T3Lock.resolve(null, true, null, { loose }, snap, app.olauncher.helper.AppLocks.Now(1_100_000L, 105_000L, 1))
        assertEquals(strict, first!!.settings)
        assertEquals(strict, later!!.settings)
        T3Lock.Surface.entries.forEach {
            assertEquals(it.name, T3Lock.locks(first, it), T3Lock.locks(later, it))
            assertEquals(it.name, T3Lock.locks(first, it, pa = true), T3Lock.locks(later, it, pa = true))
        }
        assertFalse(T3Lock.assistantLocked(later))
    }

    @Test
    fun lockAndPhoneDefaultsAreTheOnesAlreadyStored() {
        assertEquals(
            T3Lock.Settings(true, true, true, true, T3Lock.Notify.URGENT, T3Lock.KindRule.HOLD, T3Lock.KindRule.HOLD, T3Lock.KindRule.NORMAL),
            T3Lock.Settings(),
        )
        assertEquals(
            "screenshotMinutes=5 burstSeconds=60 mediaDays=30 mediaMegabytes=250 imagePx=2000 discardSeconds=10 secretMinutes=5 journalWords=150 statsSeconds=10 rowMinutes=5 pictureHeight=30"
                .split(' ').toSet(),
            T3PhoneKey.entries.map { "${it.id}=${it.default}" }.toSet(),
        )
    }

    @Test
    fun onlyTheSideButtonInLockdownLoosens() {
        val t3 = AssistantSettings.defs.filter { it.id.startsWith("t3") || it.id.startsWith("pa.") || it.id.startsWith("home.draw") || it.id == "home.part.face.opens" }
        assertEquals(listOf("pa.openInLockdown"), (t3 + AssistantSettings.defs.filter { it.id.startsWith("home.scene") }).filter { it.loosens != "never" }.map { it.id })
        listOf("pa.sideButton", "pa.screenOnOpen", "pa.privateApps", "pa.iconsOpen", "pa.iconNames", "pa.afterSending", "pa.recordOnOpen", "home.drawing", "home.drawingSize", "home.drawingBadge",
            "home.bubbleSize", "home.drawingSky", "home.drawingGlass", "home.faces", "home.t3TextSize", "home.assistantTextSize", "home.scene", "home.sceneWeather", "home.sceneLight",
            "home.sceneCreatures", "home.sceneVisits", "home.sceneVisitDays", "home.sceneMoney", "home.sceneScreen", "home.sceneLock", "home.sceneAppointment",
            "home.sceneAppointmentMinutes", "home.sceneSigns", "home.sceneWalk", "home.sceneAlarm", "home.scenePhone", "home.sceneSleepMinutes")
            .forEach { assertNotNull(it, AssistantSettings.def(it)) }
    }

    @Test
    fun aRowAnOlderServerLacksIsAddedOnce() {
        val record = T3PageLine("side/record", "Record", "", T3LineControl.Phone("pa.recordOnOpen", true, T3LineShow()))
        val after = T3PageLine("side/after", "After", "", T3LineControl.Phone("pa.afterSending", false, T3LineShow()))
        val mine = T3PageLine("side/private", "Private apps", "", T3LineControl.Phone("pa.privateApps", false, T3LineShow(count = "apps")))
        val page = T3Page("side", "Side button", "side", "main", null, null, listOf(record, after))
        val with = T3PageRules.withPhone(page, listOf(mine))
        assertEquals(listOf(record, mine, after), with.rows)
        assertEquals(with, T3PageRules.withPhone(with, listOf(mine)))
        assertEquals("2 apps", T3PageRules.phoneShort(T3PhoneValue(listOf("a", "b")), T3LineShow(count = "apps")))
        assertEquals("None", T3PageRules.phoneShort(T3PhoneValue(emptyList<String>()), T3LineShow(count = "apps")))
    }
}
