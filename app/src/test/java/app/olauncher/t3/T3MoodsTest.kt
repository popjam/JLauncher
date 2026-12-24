package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3MoodsTest {

    private val now = 1_800_000_000_000L

    private fun drawing(n: Int) = AvatarDrawing(listOf(0xFF000000.toInt() + n), List(24) { "a".repeat(24) })

    private fun avatar(vararg ids: String) = Avatar("x", "1", ids.mapIndexed { i, id -> id to drawing(i + 1) }.toMap())

    private val moods = T3Moods.parse(
        """[{"name":"locked","label":"Locked","when":[{"signal":"locked"}]},
        {"name":"listening","label":"Listening","when":[{"signal":"listening"}]},
        {"name":"bedtime","label":"Bedtime","when":[{"signal":"bedtimeMode"},{"signal":"clock","from":"23:00","to":"07:00"}]},
        {"name":"needs-you","label":"Needs you","when":[{"signal":"needsYou"}]},
        {"name":"battery-low","label":"Battery low","when":[{"signal":"battery","below":20}]},
        {"name":"charging","label":"Charging","when":[{"signal":"charging"}]},
        {"name":"level-1","label":"One","when":[{"signal":"screenMinutes","below":30}]},
        {"name":"level-2","label":"Two","when":[{"signal":"screenMinutes","above":30,"below":60}]},
        {"name":"level-3","label":"Three","when":[{"signal":"screenMinutes","above":60,"below":120}]},
        {"name":"level-5","label":"Five","when":[{"signal":"screenMinutes","above":240}]}]""")

    private fun pick(avatar: Avatar, phone: PhoneNow, states: List<AssistantState> = emptyList(), signs: Avatar? = null, readAt: Long = now) =
        T3Moods.pick(moods, avatar, signs, phone, T3Moods.serverOn(states, now, readAt, "online"))

    private val all = avatar("normal", "locked", "listening", "bedtime", "needs-you", "battery-low", "charging", "level-1", "level-2", "level-5")
    private val noon = PhoneNow(12 * 60, screenMinutes = 10)

    @Test
    fun firstMoodOnInOrderWins() {
        val state = listOf(AssistantState("needs-you", null, "A question is open"))
        assertEquals("locked", pick(all, noon.copy(locked = true, listening = true, charging = true), state)!!.mood)
        assertEquals("listening", pick(all, noon.copy(listening = true, charging = true), state)!!.mood)
        val asked = pick(all, noon.copy(charging = true), state)!!
        assertEquals("needs-you", asked.mood)
        assertEquals("A question is open", asked.why)
        assertEquals("charging", pick(all, noon.copy(charging = true))!!.mood)
    }

    @Test
    fun aMoodWithoutADrawingIsPassedOverUnlessASignExists() {
        val plain = avatar("normal", "level-1")
        assertEquals("level-1", pick(plain, noon.copy(charging = true))!!.mood)
        val signed = pick(plain, noon.copy(charging = true), signs = avatar("charging"))!!
        assertEquals("charging", signed.mood)
        assertEquals(plain.moods["normal"], signed.drawing)
        assertNotNull(signed.sign)
        assertTrue(signed.moves.isEmpty())
    }

    @Test
    fun theClockPassesMidnight() {
        assertEquals("bedtime", pick(all, noon.copy(minute = 23 * 60 + 30))!!.mood)
        assertEquals("bedtime", pick(all, noon.copy(minute = 3 * 60))!!.mood)
        assertEquals("level-1", pick(all, noon.copy(minute = 7 * 60))!!.mood)
        assertEquals("bedtime", pick(all, noon.copy(bedtimeMode = true))!!.mood)
    }

    @Test
    fun levelLimitsComeFromTheMoods() {
        fun level(minutes: Int) = pick(all, noon.copy(screenMinutes = minutes))!!
        assertEquals("level-1", level(29).mood)
        assertEquals("level-2", level(30).mood)
        assertEquals("level-2", level(59).mood)
        assertEquals("level-3", level(60).mood)
        assertEquals(all.moods["normal"], level(60).drawing)
        assertEquals("level-5", level(240).mood)
        assertNull(level(150).mood)
        assertNull(pick(all, noon.copy(screenMinutes = null))!!.mood)
    }

    @Test
    fun batteryOnlyCountsUnplugged() {
        assertEquals("battery-low", pick(all, noon.copy(battery = 19))!!.mood)
        assertEquals("level-1", pick(all, noon.copy(battery = 20))!!.mood)
        assertEquals("charging", pick(all, noon.copy(battery = 5, charging = true))!!.mood)
    }

    @Test
    fun staleServerStatesAreDropped() {
        val standing = listOf(AssistantState("needs-you", null))
        assertEquals("needs-you", pick(all, noon, standing)!!.mood)
        assertEquals("level-1", pick(all, noon, standing, readAt = now - T3Moods.STATES_FRESH_MS)!!.mood)
        assertEquals("level-1", pick(all, noon, listOf(AssistantState("needs-you", now - 1)))!!.mood)
        assertEquals("needs-you", pick(all, noon, listOf(AssistantState("needs-you", now + 1)), readAt = 0)!!.mood)
    }

    @Test
    fun theServersViewOfThePhoneIsIgnored() {
        assertEquals("level-1", pick(all, noon, listOf(AssistantState("charging", null, phone = true)))!!.mood)
    }

    @Test
    fun aLockdownWithNoConnectionStillShowsLocked() {
        val stale = listOf(AssistantState("needs-you", null))
        assertEquals("locked", pick(all, noon.copy(locked = true), stale, readAt = 0)!!.mood)
    }

    @Test
    fun noMoodsShowsNormalAndNothingDrawableShowsNothing() {
        assertEquals(all.moods["normal"], T3Moods.pick(emptyList(), all, null, noon, emptyMap())!!.drawing)
        assertNull(T3Moods.pick(moods, avatar(), null, noon, emptyMap()))
    }

    @Test
    fun checkInNeedsAllFiveLevels() {
        assertEquals(5, T3Moods.levels(avatar("normal", "level-1", "level-2", "level-4", "level-5"))!!.size)
        assertNull(T3Moods.levels(avatar("normal", "level-1", "level-2", "level-5")))
    }

    @Test
    fun signalsChangeOnlyWithThePhonesMoods() {
        val first = T3Moods.reported(moods, noon)
        assertEquals(first, T3Moods.reported(moods, noon.copy(screenMinutes = 20, locked = true)))
        assertEquals("charging,level-1", T3Moods.reported(moods, noon.copy(charging = true)))
    }

    @Test
    fun thePauseHasAReason() {
        val still = Portrait(drawing(1), null, "bedtime", null)
        val moving = still.copy(drawing = drawing(1).copy(hold = listOf(AvatarFrame(List(24) { "a".repeat(24) }, 100))))
        for (mode in listOf(T3Moods.MOVES_HOME, T3Moods.MOVES_SOMETIMES, T3Moods.MOVES_ALWAYS, "later")) {
            fun reason(portrait: Portrait?, saver: Boolean = false, inSaver: Boolean = true) =
                T3Moods.paused(mode, portrait, saver, inSaver)
            assertNull(reason(moving))
            assertNull(reason(moving, saver = true))
            assertNull(reason(moving, inSaver = false))
            assertEquals(AvatarPause.BATTERY_SAVER, reason(moving, saver = true, inSaver = false))
            assertEquals(AvatarPause.STILL_MOOD, reason(still))
            assertEquals(AvatarPause.STILL_MOOD, reason(moving.copy(sign = drawing(2))))
            assertNull(reason(null, saver = true, inSaver = false))
        }
        assertNull(T3Moods.paused(T3Moods.MOVES_OFF, moving, true, false))
        assertNull(T3Moods.paused(null, moving, true, false))
    }

    @Test
    fun theScheduledFaceDecidesTheAvatar() {
        val face = AssistantFace.DEFAULT
        val schedule = listOf(AssistantFaceAt(now - 10, face, avatar = "a"), AssistantFaceAt(now + 10, face, avatar = "b"))
        assertEquals("a", T3Moods.avatarName(schedule, "z", now))
        assertEquals("b", T3Moods.avatarName(schedule, "z", now + 10))
        assertEquals("z", T3Moods.avatarName(emptyList(), "z", now))
        assertNull(T3Moods.avatarName(listOf(AssistantFaceAt(now, face)), "z", now))
    }

    @Test
    fun drawingsAreChecked() {
        fun json(row: String, extra: String = "") = org.json.JSONObject(
            """{"colors":["#FF0000"],"rows":[${List(24) { "\"$row\"" }.joinToString(",")}]$extra}""")
        val rows = List(24) { "\"${".".repeat(24)}\"" }.joinToString(",")
        val good = AvatarDrawing.parse(json("a".repeat(24), ""","hold":[{"rows":[$rows],"ms":10}]"""))!!
        assertEquals(50L, good.hold.single().ms)
        assertEquals(0xFFFF0000.toInt(), good.pixels(good.rows)[0])
        assertNull(AvatarDrawing.parse(json("b".repeat(24))))
        assertNull(AvatarDrawing.parse(json("a".repeat(23))))
        assertTrue(AvatarDrawing.parse(json("a".repeat(24), ""","hold":[{"rows":[],"ms":100}]"""))!!.hold.isEmpty())
    }

    @Test
    fun theChatKeepsTheAvatarFields() {
        val body = """{"enabled":true,"name":"A","avatar":"x","avatarHold":false,"avatarMoves":"always","avatarEverySeconds":7,"avatarBatterySaver":false,
            "avatars":[{"name":"x","changedAt":"2"}],"states":[{"name":"hot","why":"Warm","phone":true}],
            "moods":[{"name":"hot","label":"Hot","when":[]}]}"""
        val chat = T3Assistant.parse(T3Assistant.json(T3Assistant.parse(body)!!))!!
        assertEquals("x", chat.avatar)
        assertEquals(false, chat.avatarHold)
        assertEquals("always", chat.avatarMoves)
        assertEquals(7, chat.avatarEverySeconds)
        assertEquals(false, chat.avatarBatterySaver)
        assertTrue(T3Assistant.parse("""{"enabled":true,"name":"A"}""")!!.avatarBatterySaver)
        assertEquals("2", chat.avatars!!.single().changedAt)
        assertEquals("Warm", chat.states.single().why)
        assertTrue(chat.states.single().phone)
        assertEquals("Hot", chat.moods.single().label)
        assertNull(T3Assistant.parse("""{"enabled":true,"name":"A"}""")!!.avatars)
    }
}
