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
    fun musicShowsOnlyWhereAMoodAsksForIt() {
        val withMusic = T3Moods.parse("""[{"name":"music","label":"Music playing","when":[{"signal":"music"}]},
            {"name":"later","label":"Later","when":[{"signal":"notYetKnown","above":1}]}]""")
        val all = avatar("normal", "music", "later")
        fun mood(phone: PhoneNow) = T3Moods.pick(withMusic, all, null, phone, emptyMap())!!.mood
        assertEquals("music", mood(noon.copy(music = true)))
        assertNull(mood(noon))
        assertEquals("music", T3Moods.reported(withMusic, noon.copy(music = true)))
        assertEquals(T3Moods.reported(moods, noon), T3Moods.reported(moods, noon.copy(music = true)))
        assertTrue(T3Moods.watchesMusic(withMusic))
        assertEquals(false, T3Moods.watchesMusic(moods))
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
        val body = """{"enabled":true,"name":"A","avatar":"x","avatarHold":false,"avatarMoves":"always","avatarEverySeconds":7,"avatarBatterySaver":false,"avatarHoldSound":false,"avatarNotificationSound":false,"moodMusicSeconds":9,
            "avatars":[{"name":"x","changedAt":"2"}],"states":[{"name":"hot","why":"Warm","phone":true}],
            "moods":[{"name":"hot","label":"Hot","when":[]}]}"""
        val chat = T3Assistant.parse(T3Assistant.json(T3Assistant.parse(body)!!))!!
        assertEquals("x", chat.avatar)
        assertEquals(false, chat.avatarHold)
        assertEquals("always", chat.avatarMoves)
        assertEquals(7, chat.avatarEverySeconds)
        assertEquals(false, chat.avatarBatterySaver)
        assertEquals(9, chat.moodMusicSeconds)
        assertEquals(false to false, chat.avatarHoldSound to chat.avatarNotificationSound)
        val bare = T3Assistant.parse("""{"enabled":true,"name":"A"}""")!!
        assertTrue(bare.avatarBatterySaver && bare.avatarHoldSound && bare.avatarNotificationSound)
        assertEquals("2", chat.avatars!!.single().changedAt)
        assertEquals("Warm", chat.states.single().why)
        assertTrue(chat.states.single().phone)
        assertEquals("Hot", chat.moods.single().label)
        assertNull(T3Assistant.parse("""{"enabled":true,"name":"A"}""")!!.avatars)
    }

    private fun waitingChat() = T3Assistant.parse("""{"enabled":true,"chat":[],"unread":0,"states":[{"name":"thinking"},{"name":"charging"},{"name":"replying"}]}""")!!

    private fun inbox(assistant: String) = T3Assistant.parseInbox("""{"items":[],"assistant":$assistant}""")

    @Test fun aNewerInboxEndsTheThinkingFaceWhenTheMessagesPushIsMissed() {
        val chat = waitingChat()
        val row = inbox("""{"name":"Pip","unread":1,"states":[{"name":"unread"}]}""")
        assertTrue(T3Moods.waits(T3Moods.statesRead(chat, 1000, null, 0), emptyList()))
        assertEquals(listOf("unread"), T3Moods.statesRead(chat, 1000, row, 2000).states.map { it.name })
        assertEquals(2000L, T3Moods.statesRead(chat, 1000, row, 2000).at)
        assertEquals(chat.states, T3Moods.statesRead(chat, 3000, row, 2000).states)
        assertEquals(chat.states, T3Moods.statesRead(chat, 1000, inbox("""{"name":"Pip","unread":1}"""), 2000).states)
    }

    @Test fun thinkingEndsByItselfWhenNothingConfirmsIt() {
        val read = T3Moods.statesRead(waitingChat(), 1000, null, 0)
        val end = 1000 + T3Moods.WAIT_FRESH_MS
        assertEquals(end, T3Moods.waitEndsAt(read, emptyList()))
        assertEquals(read.states, T3Moods.settled(read, emptyList(), end - 1))
        assertEquals(listOf("charging"), T3Moods.settled(read, emptyList(), end).map { it.name })
    }

    @Test fun aMoodOfHisOwnThatMeansReplyingEndsToo() {
        val moods = T3Moods.parse("""[{"name":"pondering","label":"Pondering","when":[{"signal":"replying"}]}]""")
        val read = StatesRead(listOf(AssistantState("pondering", null)), 0)
        assertTrue(T3Moods.waits(read, moods))
        assertTrue(T3Moods.settled(read, moods, T3Moods.WAIT_FRESH_MS).isEmpty())
        assertNull(T3Moods.waitEndsAt(StatesRead(listOf(AssistantState("unread", null)), 0), moods))
    }

    @Test fun looksForTheAnswerLessAndLessOftenAndThenStops() {
        val waits = generateSequence(0) { it + 1 }.map { T3Moods.lookAgainIn(it) }.takeWhile { it != null }.map { it!! }.toList()
        assertEquals(10_000L, waits.first())
        assertEquals(waits.sorted(), waits)
        assertTrue(waits.sum() < 10 * 60_000L)
    }

    @Test
    fun noConnectionShowsTheOfflineMoodInItsPlace() {
        val list = T3Moods.parse("""[{"name":"locked","label":"Locked","when":[{"signal":"locked"}]},
            {"name":"offline","label":"Offline","when":[{"signal":"finding","like":"x"},{"signal":"usageOut"},{"signal":"noConnection"}]},
            {"name":"landed","label":"Update finished","when":[{"signal":"updateMinutes","below":30}]}]""")
        val set = avatar("normal", "locked", "offline", "landed")
        val landed = T3Moods.serverOn(listOf(AssistantState("landed", now + 60_000, "An update finished")), now, now, "online")
        val gone = noon.copy(away = "Phone offline")
        assertEquals("landed", T3Moods.pick(list, set, null, noon, landed)!!.mood)
        val off = T3Moods.pick(list, set, null, gone, landed)!!
        assertEquals("offline", off.mood)
        assertEquals("Phone offline", off.why)
        assertEquals("locked", T3Moods.pick(list, set, null, gone.copy(locked = true), landed)!!.mood)
        assertEquals("landed", T3Moods.pick(list.reversed(), set, null, gone, landed)!!.mood)
        assertEquals("landed", T3Moods.pick(list.filter { it.name != "offline" }, set, null, gone, landed)!!.mood)
        assertEquals("", T3Moods.reported(list, gone))
    }
}
