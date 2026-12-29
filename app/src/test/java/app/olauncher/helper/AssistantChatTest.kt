package app.olauncher.helper

import app.olauncher.helper.AssistantChat.Shut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantChatTest {

    private val on = setOf(AssistantChat.PKG, "com.reddit")

    @Test
    fun blockedInLockdownAndOpenInABreak() {
        assertEquals(Shut.ON_BREAKS_OPEN, AssistantChat.shut(true, false, true, on, emptySet()))
        assertNull(AssistantChat.shut(true, true, true, on, emptySet()))
        assertNull(AssistantChat.shut(false, false, true, on, on))
    }

    @Test
    fun hardOrWithoutBreaksItNeverOpens() {
        assertEquals(Shut.ALWAYS, AssistantChat.shut(true, true, true, on, on))
        assertEquals(Shut.ALWAYS, AssistantChat.shut(true, false, false, on, emptySet()))
    }

    @Test
    fun openUnlessTicked() {
        assertNull(AssistantChat.shut(true, false, true, setOf("com.reddit"), emptySet()))
    }

    @Test
    fun itsKeyIsTheToolsKey() {
        assertEquals("a_assistantchat", BlockItems.idFor(BlockItems.Kind.APP, AssistantChat.NAME))
    }

    @Test
    fun theWebPagesPath() {
        assertTrue(AssistantChat.blocksPath("http://100.64.0.3:3773/assistant"))
        assertTrue(AssistantChat.blocksPath("100.64.0.3:3773/assistant?x=1"))
        assertFalse(AssistantChat.blocksPath("100.64.0.3:3773/"))
        assertFalse(AssistantChat.blocksPath("100.64.0.3:3773/assistants"))
        assertFalse(AssistantChat.blocksPath(null))
    }
}
