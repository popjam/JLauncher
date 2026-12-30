package app.olauncher.ui

import app.olauncher.R
import app.olauncher.assistant.RowLockOps
import app.olauncher.t3.T3PageHeading
import app.olauncher.t3.T3PageLine
import app.olauncher.t3.T3PageRules
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantMenuTest {

    private val t3 = ProjectFolders.find(ProjectRegistry.T3)!!
    private val menu = t3.children.first { it.name == "assistant" }
    private val chat = menu.children.first { it.name == "chat" }
    private val brain = menu.children.first { it.name == "brain" }

    @Test fun theRowIsAMenuOfChatSettingsAndBrain() {
        assertEquals(listOf("chat", "settings", "brain"), menu.children.map { it.name })
        assertEquals(listOf("always", "memories", "jobs", "changes"), brain.children.map { it.name })
        assertEquals(AssistantMenu.PATH, menu.path)
        assertEquals(AssistantMenu.BRAIN, brain.path)
    }

    @Test fun holdingLockOnMaeAndOnAssistantLocksTheChat() {
        assertEquals(R.id.assistantFragment, menu.lock?.destination)
        assertEquals(R.id.assistantFragment, chat.lock?.destination)
    }

    @Test fun theAssistantsLockOpGoesToTheSameRoute() {
        assertEquals(R.id.assistantFragment, RowLockOps.folderChild("folder.t3", "assistant")?.lock?.destination)
        assertEquals(R.id.assistantFragment, RowLockOps.folderChild("folder.t3/assistant", "chat")?.lock?.destination)
        brain.children.forEach { assertTrue(it.name, RowLockOps.folderChild("folder.t3/assistant/brain", it.name)?.lock != null) }
        assertNull(RowLockOps.folderChild("folder.t3/assistant", "settings")?.lock)
    }

    @Test fun everyPageUnderTheMenuSitsBehindTheChatsLock() {
        listOf(AssistantMenu.PATH, "${AssistantMenu.PATH}/chat", AssistantMenu.BRAIN, "${AssistantMenu.BRAIN}/memories").forEach { path ->
            assertEquals(path, listOf(R.id.assistantFragment), ProjectFolders.gates(path).map { it.destination })
        }
        assertTrue(ProjectFolders.gates("t3").isEmpty())
        assertTrue(ProjectFolders.gates("t3/usage").isEmpty())
    }

    @Test fun swipingNeverReachesALockedOrUnusableMenu() {
        fun gone(from: String, shown: Boolean = true, locked: Boolean = false) =
            ProjectFolders.unreachable(t3.children, from, { it.name != "assistant" || shown }, { locked })
        assertTrue(gone("t3/inbox").isEmpty())
        assertEquals(setOf("assistant"), gone("t3/inbox", locked = true))
        assertEquals(setOf("assistant"), gone("t3/inbox", shown = false))
        assertTrue(gone(AssistantMenu.PATH, locked = true).isEmpty())
        assertTrue(menu.isList)
    }

    @Test fun aHiddenMenuIsNotSwipedTo() {
        val order = t3.children.map { it.name }
        val lists = t3.children.filter { it.isList }.map { it.name }.toSet()
        assertFalse(AssistantMenu.PATH in app.olauncher.helper.FolderPaths.siblings("t3", order, setOf("assistant"), lists, "t3/inbox"))
        assertTrue(AssistantMenu.PATH in app.olauncher.helper.FolderPaths.siblings("t3", order, emptySet(), lists, "t3/inbox"))
    }

    @Test fun theMenuAndBrainNeverOpenTheSideButtonsSettings() {
        assertTrue(menu.settingsTo != null && brain.settingsTo != null)
        assertEquals(AssistantMenu.PATH, QuickSheetSettings.PATH)
        assertEquals("t3/set/assist", AssistantPageFragment.settingsPath())
    }

    @Test fun nothingUnderTheMenuCanBeRenamed() {
        listOf(menu, chat, brain, brain.children.first()).forEach { assertNull(it.path, RowLooks.folder(it.path)) }
    }

    @Test fun anOlderServersThreeLinesAndTheirHeadingAreLeftOut() {
        fun line(action: String) = JSONObject().put("key", action).put("name", action).put("control", JSONObject().put("kind", "action").put("action", action))
        val rows = org.json.JSONArray()
            .put(line("chatLook"))
            .put(JSONObject().put("heading", "Lists"))
            .put(line("memories")).put(line("changes")).put(line("jobs"))
        val page = JSONObject().put("id", "assist").put("title", "Assistant").put("icon", "smile").put("parent", "main").put("rows", rows)
        val shown = T3PageRules.parse(JSONObject().put("pages", org.json.JSONArray().put(page)))!!.page("assist")!!
        assertEquals(listOf("chatLook"), shown.rows.filterIsInstance<T3PageLine>().map { it.key })
        assertTrue(shown.rows.none { it is T3PageHeading })
    }
}
