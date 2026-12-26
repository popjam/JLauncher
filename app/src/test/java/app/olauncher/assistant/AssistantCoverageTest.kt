package app.olauncher.assistant

import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AssistantCoverageTest {

    private val ui = File("src/main/java/app/olauncher/ui")
    private val ops = JSONObject(File("src/main/assets/assistant/ops.json").readText())
    private val opNames = AssistantRules.opsOf(ops).toSet()

    private val scanned: List<File> = ui.listFiles()!!.filter { f ->
        val n = f.name
        n.endsWith(".kt") && (n.contains("Settings") || n.startsWith("Lockdown") || n.startsWith("ItemSettings") ||
            n == "StatSettingsPage.kt" || n == "ProjectSettingsPage.kt" || n == "QuickSheetSettings.kt")
    }

    private val keyCall = Regex("""\b(?:switch|segment|cycle|row|addRow|noneRow|chips|rowText|SettingRow)\(\s*"([^"]*)""")

    private fun keys(): Map<String, Set<String>> = scanned.associate { f ->
        f.name to keyCall.findAll(f.readText()).map { m -> m.groupValues[1].substringBefore('$') }.toSet()
    }

    private val rows = AssistantSettings.defs.map { it.row }.toSet()

    private fun covered(key: String): Boolean {
        val template = key.endsWith(".") || key.endsWith(":")
        if (template && rows.any { it.startsWith(key) }) return true
        if (key in rows || key in AssistantSettings.elsewhere) return true
        return AssistantSettings.elsewhere.keys.any { (it.endsWith(".") || it.endsWith(":")) && key.startsWith(it) }
    }

    @Test
    fun scansTheSettingsFiles() {
        val names = scanned.map { it.name }.toSet()
        listOf("SettingsFragment.kt", "LockdownBaseFragment.kt", "LockdownPageFragment.kt", "ItemSettings.kt", "StatSettingsPage.kt",
            "ProjectSettingsPage.kt", "QuickSheetSettings.kt", "SettingsCards.kt", "T3SettingsPages.kt").forEach {
            assertTrue("$it not scanned", it in names)
        }
        assertTrue(keys().values.sumOf { it.size } > 150)
    }

    @Test
    fun everySettingsRowHasAnAssistantEntry() {
        val missing = keys().flatMap { (file, ks) -> ks.filterNot { covered(it) }.map { "$file: $it" } }
        assertTrue("Settings rows with no assistant setting, op or phone-only reason:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    @Test
    fun everyRegistrySettingIsARealRow() {
        val text = scanned.joinToString("\n") { it.readText() } + File("src/main/java/app/olauncher/helper/StatSettings.kt").readText()
        val pages = JSONObject(File("src/test/resources/t3/settings-pages.json").readText()).getJSONArray("pages").toString()
        val served = AssistantSettings.defs.filter { pages.contains("\"${it.id}\"") || it.id == "home.drawingSize" }.map { it.row }.toSet()
        val stale = (rows - served).filterNot { r -> text.contains("\"" + r) || (r.contains('.') && text.contains("\"" + r.substringBeforeLast('.') + ".$")) }
        assertTrue("Registry settings whose row is gone:\n" + stale.joinToString("\n"), stale.isEmpty())
    }

    @Test
    fun registryIdsAreUnique() {
        val ids = AssistantSettings.defs.map { it.id }
        assertTrue(ids.groupBy { it }.filter { it.value.size > 1 }.keys.toString(), ids.size == ids.toSet().size)
    }

    @Test
    fun elsewhereNamesRealOpsOrReasons() {
        val bad = AssistantSettings.elsewhere.filter { (_, where) ->
            when {
                where in AssistantSettings.PHONE_ONLY_REASON -> false
                where.startsWith("setting:") -> AssistantSettings.def(where.removePrefix("setting:")) == null
                else -> where !in opNames
            }
        }
        assertTrue("Entries naming no op, setting or reason: $bad", bad.isEmpty())
    }

    @Test
    fun everyHoldButtonIsAnOpOrPhoneOnly() {
        val source = File("src/main/java/app/olauncher/ui/HoldRow.kt").readText()
        val ids = Regex("""Kind\(R\.string\.\w+, "([^"]+)"""").findAll(source).map { it.groupValues[1] }.toSet()
        assertTrue(ids.size > 20)
        val map = ops.getJSONObject("holdButtons")
        val missing = ids.filterNot { map.has(it) }
        assertTrue("Hold buttons missing from ops.json holdButtons: $missing", missing.isEmpty())
        val unknown = ids.flatMap { id ->
            val v = map.get(id)
            if (v is org.json.JSONArray) (0 until v.length()).map { v.getString(it) }.filter { !it.startsWith("phoneOnly:") && it !in opNames }
            else emptyList()
        }
        assertTrue("holdButtons names ops that don't exist: $unknown", unknown.isEmpty())
    }

    @Test
    fun everyOpInOpsJsonHasAPhoneHandler() {
        val handled = AssistantOps.names.toSet()
        val missing = opNames - handled
        assertTrue("ops.json ops without a phone handler: $missing", missing.isEmpty())
        val extra = handled - opNames
        assertTrue("Phone handlers missing from ops.json: $extra", extra.isEmpty())
    }

    @Test
    fun everyOpSaysWhichRowsLocksStopIt() {
        val silent = AssistantOps.all.values.filter { it.locks == null || it.locks.free?.isBlank() == true }.map { it.name }
        assertTrue("Ops without a lock check (Locks) or a reason to have none: $silent", silent.isEmpty())
    }

    @Test
    fun opsThatChangeALockableRowCheckItsLock() {
        val rows = listOf("lists.row.", "cards.", "places.", "stats.", "supplements.", "journal.", "money.shop.", "money.icon.", "apps.")
        val free = setOf("lists.row.lock", "places.night.set", "places.history.delete", "supplements.day.set")
        val open = AssistantOps.all.values.filter { op -> rows.any { op.name.startsWith(it) } && op.locks?.free != null }.map { it.name }.toSet()
        assertTrue("Ops that skip the lock check: ${open - free}", open == free)
    }
}
